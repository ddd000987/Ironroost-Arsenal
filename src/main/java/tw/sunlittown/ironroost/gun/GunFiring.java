package tw.sunlittown.ironroost.gun;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Ambient;
import org.bukkit.entity.Animals;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.WaterMob;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.combat.DamageResult;
import tw.sunlittown.ironroost.gun.damage.DamageSpec;
import tw.sunlittown.ironroost.gun.damage.GunDamage;
import tw.sunlittown.ironroost.gun.damage.HitZone;
import tw.sunlittown.ironroost.gun.projectile.Bullet;
import tw.sunlittown.ironroost.gun.projectile.BulletFlights;
import tw.sunlittown.ironroost.gun.projectile.BulletHit;
import tw.sunlittown.ironroost.gun.projectile.BulletWorld;
import tw.sunlittown.ironroost.gun.projectile.ProjectileSpec;
import tw.sunlittown.ironroost.gun.shoot.FireRate;
import tw.sunlittown.ironroost.gun.shoot.FireSpec;
import tw.sunlittown.ironroost.gun.shoot.Spread;
import tw.sunlittown.ironroost.hooks.ProtectionHooks;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.random.RandomGenerator;

/**
 * Shooting (G02, plan 5.1): the fire modes, the rounds a shot takes, the spread, bullets that hit at once or fly, hit
 * zones, damage and the protection rules. Rewritten from WeaponMechanics' {@code ShootHandler}, {@code FullAutoTask},
 * {@code HitHandler} and {@code DamageHandler} (MIT, see NOTICE) onto Ironroost's own clock, damage path and protection
 * hooks; no file was copied whole.
 * <p>
 * A shot only ever takes rounds away, and only in memory ({@link GunHolder#remember} with {@code changed}): the item
 * is written at the write-back points (plan 6.5), so a magazine can lose rounds there, never gain them.
 */
public final class GunFiring {

    /**
     * How long after the last right-click a player still counts as holding the key: the client repeats a held use key
     * every 4 ticks; WeaponMechanics waits 215 ms (more with a high ping), which is 5 ticks.
     */
    public static final int HOLD_TICKS = 5;

    /** What a fired bullet knows: who fired which gun, from where. */
    public record Shot(UUID shooter, String gunType, DamageSpec damage, World world, Vector origin) {
    }

    /** What one hit came to (for tests and the API events of G06). */
    public record HitReport(LivingEntity target, HitZone zone, double damage, double distance, String refusal,
                            DamageResult result) {
    }

    private final GunsCore core;
    private final RandomGenerator random;
    private final BulletFlights<Shot> flights = new BulletFlights<>(GunCombatSettings.DEFAULTS.maxProjectiles());
    private final List<HitReport> recent = new ArrayList<>();
    private GunCombatSettings settings = GunCombatSettings.DEFAULTS;
    private BiPredicate<UUID, UUID> friends = (a, b) -> false;

    private final BulletFlights.Events<Shot> events = new BulletFlights.Events<>() {
        public void launched(Bullet<Shot> b) {
            ProjectileSpec spec = b.spec();
            if (spec.look() == ProjectileSpec.Look.ITEM) {
                core.port().showBullet(b.id(), b.world(), b.position(), spec.lookItem());
            }
        }

        public void moved(Bullet<Shot> b, Bullet.Step step) {
            trail(b.world(), step.from(), step.to(), b.spec().trail());
            if (b.spec().look() == ProjectileSpec.Look.ITEM) {
                core.port().moveBullet(b.id(), step.to());
            }
        }

        public void hit(Bullet<Shot> b, BulletHit hit, double distance) {
            land(b.shot(), hit, distance, b.motion());
        }

        public void gone(Bullet<Shot> b) {
            if (b.spec().look() == ProjectileSpec.Look.ITEM) {
                core.port().hideBullet(b.id());
            }
        }
    };

    GunFiring(GunsCore core, RandomGenerator random) {
        this.core = core;
        this.random = random;
    }

    /** The new settings after a start or reload. */
    void apply(GunCombatSettings next) {
        settings = next;
        flights.setMax(next.maxProjectiles());
    }

    public GunCombatSettings settings() {
        return settings;
    }

    /** Who counts as a player's friend besides towns (the drone friends list; plan 5.2). */
    void friends(BiPredicate<UUID, UUID> friends) {
        this.friends = friends == null ? (a, b) -> false : friends;
    }

    /** Bullets in the air and waiting. */
    public BulletFlights<Shot> flights() {
        return flights;
    }

    /** The hits of the last ticks, newest last (kept for 64 hits; tests and later phases read them). */
    public List<HitReport> recentHits() {
        return List.copyOf(recent);
    }

    // ------------------------------------------------------------------ the shoot key

    /** The shoot key with this gun in hand ({@link GunAction#SHOOT}). */
    void shoot(GunUse use) {
        GunHolder h = use.holder();
        FireSpec fire = use.type().shoot().fire();
        long now = use.tick();
        if (core.reloading().holdsFire(use.player(), h, use.type(), use.stack(), now)) {
            return; // reloading, or the action is being worked (G03)
        }
        if (core.scoping().holdsFire(h, use.type(), now)) {
            return; // just zoomed in: scope.shoot-delay-after-ticks (G04)
        }
        switch (use.stack().mode()) {
            case SEMI -> {
                if (delayPassed(h, fire, now)) {
                    fireShot(use.player(), h, use.type(), now);
                }
            }
            case BURST -> {
                if (h.burstLeft() > 0 || !delayPassed(h, fire, now)) {
                    return;
                }
                if (fireShot(use.player(), h, use.type(), now) && fire.burstShots() > 1) {
                    h.setBurst(fire.burstShots() - 1, now + fire.burstTicks());
                }
            }
            case AUTO -> {
                h.setLastShootPress(now);
                if (!h.firing()) {
                    h.setFiring(true);
                    h.setAutoTick(0);
                    autoTick(use.player(), h, use.type(), now);
                }
            }
        }
    }

    private static boolean delayPassed(GunHolder h, FireSpec fire, long now) {
        return h.lastShotTick() == Long.MIN_VALUE || now - h.lastShotTick() >= fire.delayTicks();
    }

    /** One tick: held automatic guns and bursts fire, and the bullets in the air move. */
    void tick(Iterable<? extends Player> online, long now) {
        for (Player p : online) {
            GunHolder h = core.holderIfAny(p.getUniqueId());
            if (h == null) {
                continue;
            }
            if (h.firing() || h.burstLeft() > 0) {
                GunType type = h.holding() ? core.registry().get(h.typeId()) : null;
                if (type == null || h.reloading()) {
                    stop(h);
                    continue;
                }
                if (h.firing()) {
                    if (now - h.lastShootPress() > holdTicks(p) || h.current() == null
                            || h.current().mode() != FireMode.AUTO) {
                        h.setFiring(false); // the key was let go
                    } else if (h.lastShotTick() != now) {
                        autoTick(p, h, type, now);
                    }
                }
                if (h.burstLeft() > 0 && now >= h.nextBurstShot()) {
                    FireSpec fire = type.shoot().fire();
                    if (fireShot(p, h, type, now)) {
                        h.setBurst(h.burstLeft() - 1, now + fire.burstTicks());
                    } else {
                        h.setBurst(0, 0);
                    }
                }
            }
        }
        recoil(online, now);
        flights.tick(world(), events);
    }

    /**
     * Turns the views of players whose recoil is still moving (G04): the steps of WeaponMechanics' 20 ms recoil clock
     * that fall in this tick, added up into one turn ({@link tw.sunlittown.ironroost.gun.shoot.RecoilController}).
     */
    private void recoil(Iterable<? extends Player> online, long now) {
        int steps = tw.sunlittown.ironroost.gun.shoot.RecoilController.stepsInTick(now);
        for (Player p : online) {
            GunHolder h = core.holderIfAny(p.getUniqueId());
            if (h == null || h.recoil.settled() || p.isDead()) {
                continue;
            }
            float[] turn = h.recoil.advance(steps);
            if (Math.abs(turn[0]) >= tw.sunlittown.ironroost.gun.shoot.RecoilController.EPSILON
                    || Math.abs(turn[1]) >= tw.sunlittown.ironroost.gun.shoot.RecoilController.EPSILON) {
                core.port().rotateView(p, turn[0], turn[1]);
            }
        }
    }

    private static void stop(GunHolder h) {
        h.setFiring(false);
        h.setBurst(0, 0);
    }

    private static int holdTicks(Player p) {
        int ping;
        try {
            ping = p.getPing();
        } catch (RuntimeException e) {
            ping = 0;
        }
        return ping > 215 ? Math.max(HOLD_TICKS, (int) Math.ceil((ping + 15) / 50.0)) : HOLD_TICKS;
    }

    /** One tick of an automatic gun: the shots the rate table gives this tick of the second. */
    private void autoTick(Player p, GunHolder h, GunType type, long now) {
        int shots = FireRate.shotsOnTick(type.shoot().fire().shotsPerSecond(), h.autoTick());
        h.setAutoTick((h.autoTick() + 1) % 20);
        for (int i = 0; i < shots; i++) {
            if (!fireShot(p, h, type, now)) {
                h.setFiring(false);
                return;
            }
        }
    }

    /**
     * One shot: takes a round (none with {@code ironroost.gun.ammo.infinite}), plays the shot, and sends the bullets.
     * An empty magazine clicks instead and stops automatic fire. Returns false if nothing was fired.
     */
    boolean fireShot(Player p, GunHolder h, GunType type, long now) {
        GunStack stack = h.current();
        if (stack == null || h.job() != null) {
            return false; // no gun, or its action is being worked after the last shot (G03)
        }
        boolean infinite = p.hasPermission(GunsCore.PERM_INFINITE);
        tw.sunlittown.ironroost.gun.explode.ThrowSpec thrown = GunExplosions.flight(type);
        tw.sunlittown.ironroost.gun.explode.ExplosionSpec blast = GunExplosions.explosion(type);
        FireSpec fireSpec = type.shoot().fire();
        boolean explosive = blast.enabled() && !fireSpec.projectile().hitscan();
        if (explosive && core.explosions().flying().size() + flights.flying() >= settings.maxProjectiles()) {
            return false; // the server's projectile limit (plan V11): nothing is fired or used up
        }
        boolean wears = type.durability() > 0 && !thrown.consumeItem();
        if (wears && stack.durability() <= 0) {
            broken(p, h, type, now); // worn out: it can't fire until it is repaired (G06)
            return false;
        }
        if (!thrown.consumeItem() && stack.magazine() <= 0 && !infinite) {
            empty(p, h, type, now);
            return false;
        }
        if (core.platform().callEvent(new tw.sunlittown.ironroost.api.event.GunShootEvent(p,
                core.view(type, stack, h.reloading()))).isCancelled()) {
            return false; // another plugin said no (G06): nothing is fired, used up or worn
        }
        if (thrown.consumeItem()) {
            // a grenade: the item itself is used up, first (G05); the magazine isn't used
            if (!infinite && !core.port().takeOne(p, h.slot(), stack.gunId())) {
                return false;
            }
        } else {
            GunStack after = infinite ? stack : stack.withMagazine(stack.magazine() - 1);
            if (wears) {
                // every shot wears the gun by one point (G06), with infinite ammo too, as drones wear by the rounds they
                // would have used
                after = after.withDurability(stack.durability() - 1);
            }
            if (after != stack) {
                h.remember(after, true); // memory only; written back later (plan 6.5)
            }
            if (wears && after.durability() <= 0) {
                p.sendActionBar(core.lang().get("gun.broke", "gun", core.name(type)));
            }
        }
        h.setLastShotTick(now);
        core.reloading().afterShot(p, h, type, now); // a pump or bolt is worked, a slide locks open on the last round
        tw.sunlittown.ironroost.gun.shoot.RecoilSpec kick = type.part(tw.sunlittown.ironroost.gun.shoot.RecoilSpec.class);
        if (kick != null) {
            h.recoil.shot(kick, random); // G04: the view is turned over the next ticks
        }
        Location eye = core.port().eye(p);
        if (eye == null || eye.getWorld() == null) {
            return true;
        }
        ShotEffects fx = effects(type);
        core.sound(type, "shoot", eye, fx.shoot());
        for (ShotEffects.Particle s : fx.shootParticles()) {
            core.platform().visuals().particle(eye.clone().add(eye.getDirection().multiply(0.6)), s.name(), s.count(),
                    s.spread());
        }
        FireSpec fire = type.shoot().fire();
        Set<GunSituation> now2 = h.situations(p, h.current());
        double spread = fire.spread().spreadFor(now2);
        DamageSpec damage = damage(type);
        Vector origin = eye.toVector();
        Shot shot = new Shot(p.getUniqueId(), type.id(), damage, eye.getWorld(), origin);
        ProjectileSpec spec = fire.projectile();
        for (int i = 0; i < fire.projectilesPerShot(); i++) {
            Vector dir = Spread.direction(eye.getYaw(), eye.getPitch(), spread, random);
            if (explosive) {
                core.explosions().launch(p, type, blast, shot, eye, dir, settings.maxProjectiles(), flights.flying());
            } else if (spec.hitscan()) {
                BulletHit hit = world().trace(eye.getWorld(), origin, dir, spec.range(), spec.size(), p.getUniqueId());
                double distance = hit == null ? spec.range() : hit.along();
                trail(eye.getWorld(), origin, origin.clone().add(dir.clone().multiply(distance)), spec.trail());
                if (hit != null) {
                    land(shot, hit, distance, dir);
                    if (blast.enabled()) {
                        core.explosions().impact(shot, hit); // a gun whose explosive shots hit at once (G05)
                    }
                }
            } else {
                flights.launch(new Bullet<>(flights.nextId(), eye.getWorld(), p.getUniqueId(), origin, dir, spec, shot),
                        events);
            }
        }
        core.scoping().afterShot(p, h, type); // scope.unscope-after-shot, after the scoped spread was used (G04)
        return true;
    }

    /** A worn-out gun's shoot key: one click and a line per press, as for an empty magazine (G06). */
    private void broken(Player p, GunHolder h, GunType type, long now) {
        stop(h);
        if (h.lastShotTick() != Long.MIN_VALUE && now - h.lastShotTick() < HOLD_TICKS) {
            return;
        }
        h.setLastShotTick(now);
        core.sound(type, "empty", p.getLocation(), effects(type).empty());
        p.sendActionBar(core.lang().get("gun.broken", "gun", core.name(type)));
    }

    private void empty(Player p, GunHolder h, GunType type, long now) {
        stop(h);
        if (h.lastShotTick() != Long.MIN_VALUE && now - h.lastShotTick() < HOLD_TICKS) {
            return; // one click per press, not one per repeat of a held key
        }
        h.setLastShotTick(now);
        Location at = p.getLocation();
        core.sound(type, "empty", at, effects(type).empty());
        p.sendActionBar(core.lang().get("gun.empty", "gun", core.name(type)));
    }

    // ------------------------------------------------------------------ hits

    /** A bullet of {@code shot} reached {@code hit} after flying {@code distance} blocks along {@code direction}. */
    void land(Shot shot, BulletHit hit, double distance, Vector direction) {
        if (!hit.isEntity()) {
            return;
        }
        LivingEntity target = hit.entity();
        Player shooter = core.platform().player(shot.shooter());
        // A shooter who left or died deals nothing: without a living shooter the server would deal the hit with no
        // attacker, which the protection plugins and the server's own PvP and team rules never get to see.
        if (shooter == null || !shooter.isValid() || target.isDead() || target.getUniqueId().equals(shot.shooter())) {
            return;
        }
        Location from = shot.origin().toLocation(shot.world());
        Location at = hit.point().toLocation(shot.world());
        String refusal = refusal(shooter, target, from, at);
        HitZone zone = hit.box() == null ? HitZone.BODY
                : settings.hitZones().zone(target.getType().name(), hit.box(), hit.point(), direction,
                target.getLocation().getDirection());
        if (refusal != null) {
            report(new HitReport(target, zone, 0, distance, refusal, DamageResult.NONE));
            return;
        }
        double amount = GunDamage.of(shot.damage(), settings.damage(), zone, distance,
                core.port().targetSituations(target));
        var event = core.platform().callEvent(new tw.sunlittown.ironroost.api.event.GunHitEvent(shooter, shot.gunType(), target,
                amount, zone.configName(), false));
        if (event.isCancelled()) {
            report(new HitReport(target, zone, 0, distance, "cancelled", DamageResult.CANCELLED));
            return; // another plugin said no (G06)
        }
        amount = event.damage();
        GunPort port = core.port();
        port.clearHurtCooldown(target);
        DamageResult result = core.platform().damager().damageBy(target, amount, shooter, from, shot.damage().type());
        if (result.landed()) {
            port.clearHurtCooldown(target); // the next bullet may hurt at once (WeaponMechanics does the same)
            if (shot.damage().armorWear() > 0) {
                port.wearArmor(target, GunDamage.armorSlot(zone), shot.damage().armorWear(), random.nextDouble());
            }
        }
        if (result.outcome() == tw.sunlittown.ironroost.combat.DamageOutcome.KILLED) {
            core.platform().callEvent(new tw.sunlittown.ironroost.api.event.GunKillEvent(shooter, shot.gunType(), target, false));
        }
        report(new HitReport(target, zone, amount, distance, null, result));
    }

    private void report(HitReport r) {
        recent.add(r);
        if (recent.size() > 64) {
            recent.removeFirst();
        }
    }

    /**
     * Why the shooter's bullet may not hurt this target here, or null (plan 5.2): the protection plugins' no-PvP areas
     * and the world's pvp setting for players (where the shooter stands, where the bullet lands, where the target
     * stands); with friendly fire off, players of the shooter's own town, nation or allies and their friends list, and
     * pets of the shooter or of their friends; claimed animals, water mobs and bats (as for drones). The damage then still goes through the server's damage event, which other plugins may cancel.
     */
    String refusal(Player shooter, LivingEntity target, Location from, Location at) {
        ProtectionHooks protection = core.turrets().protection();
        UUID owner = shooter.getUniqueId();
        if (target instanceof Player victim) {
            if (protection != null) {
                String no = protection.pvpRefusal(owner, from, at, victim.getLocation());
                if (no != null) {
                    return no;
                }
            }
            if (!settings.friendlyFire()) {
                if (friends.test(owner, victim.getUniqueId())) {
                    return "friend";
                }
                if (protection != null) {
                    String rel = protection.relationRefusal(owner, victim.getUniqueId());
                    if (rel != null) {
                        return rel;
                    }
                }
            }
            return null;
        }
        if (!settings.friendlyFire() && target instanceof Tameable pet && pet.getOwnerUniqueId() != null
                && (pet.getOwnerUniqueId().equals(owner) || friends.test(owner, pet.getOwnerUniqueId()))) {
            return "own-pet"; // the shooter's pets and their friends' pets, as drones spare their owner's pets
        }
        if (claimable(target) && protection != null) {
            return protection.animalRefusal(owner, target);
        }
        return null;
    }

    /** The animals the protection plugins' claims protect: the drones' animal group (animals, water mobs, bats). */
    static boolean claimable(LivingEntity target) {
        return target instanceof Animals || target instanceof WaterMob || target instanceof Ambient;
    }

    // ------------------------------------------------------------------ helpers

    private BulletWorld world() {
        return core.port().bulletWorld();
    }

    private void trail(World world, Vector from, Vector to, String particle) {
        if (particle == null || particle.isEmpty() || world == null) {
            return;
        }
        Vector d = to.clone().subtract(from);
        double len = d.length();
        if (len < 1e-6) {
            return;
        }
        int points = (int) Math.min(64, Math.ceil(len));
        Vector step = d.multiply(1.0 / points);
        Vector at = from.clone();
        String name = particle.toUpperCase(java.util.Locale.ROOT);
        for (int i = 0; i < points; i++) {
            at.add(step);
            core.platform().visuals().particle(at.toLocation(world), name, 1, 0);
        }
    }

    private static DamageSpec damage(GunType type) {
        DamageSpec d = type.part(DamageSpec.class);
        return d == null ? DamageSpec.DEFAULTS : d;
    }

    private static ShotEffects effects(GunType type) {
        ShotEffects e = type.part(ShotEffects.class);
        return e == null ? ShotEffects.NONE : e;
    }

    /** Removes the bullets a player fired (they left). */
    void removeShooter(UUID shooter) {
        flights.removeShooter(shooter, events);
    }

    /** Ends what the players' guns were doing and removes every bullet (the plugin stops). */
    void stopAll() {
        flights.clear(events);
        recent.clear();
    }
}
