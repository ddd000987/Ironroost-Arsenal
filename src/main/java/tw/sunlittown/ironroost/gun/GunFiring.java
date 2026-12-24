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
import tw.sunlittown.turrets.platform.ProjectileLook;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.random.RandomGenerator;

/**
 * Shooting (G02, plan 5.1): the fire modes, the rounds a shot takes, the spread, bullets that hit at once or fly, hit
 * zones, damage and the protection rules. Rewritten from WeaponMechanics' {@code ShootHandler}, {@code FullAutoTask},
 * {@code HitHandler} and {@code DamageHandler} (MIT, see NOTICE) onto Ironroost-Arsenal's own clock, damage path and protection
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

    /**
     * What a fired bullet knows: who fired which gun, from where, and the share of its damage left ({@code scale}: less
     * after going through entities, more for a stab in the back; G07).
     */
    public record Shot(UUID shooter, String gunType, DamageSpec damage, World world, Vector origin, double scale) {

        public Shot(UUID shooter, String gunType, DamageSpec damage, World world, Vector origin) {
            this(shooter, gunType, damage, world, origin, 1);
        }

        /** This shot with its damage times {@code factor}. */
        public Shot scaled(double factor) {
            return factor == 1 ? this : new Shot(shooter, gunType, damage, world, origin, scale * factor);
        }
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
    private final java.util.Map<UUID, Integer> autoShots = new java.util.HashMap<>();
    private final java.util.Map<Long, Integer> tracerBullets = new java.util.HashMap<>();
    private int flyingImpactsThisTick;
    private int activeShotImpactCount;
    private int activeShotImpactRemaining;

    private final BulletFlights.Events<Shot> events = new BulletFlights.Events<>() {
        public void launched(Bullet<Shot> b) {
            ProjectileSpec spec = b.spec();
            if (spec.look() == ProjectileSpec.Look.ITEM) {
                core.port().showBullet(b.id(), b.world(), b.position(), b.motion(), spec.lookItem(),
                        ProjectileLook.ROCKET.unlessChanged(spec.lookItem(), null));
            }
        }

        public void moved(Bullet<Shot> b, Bullet.Step step) {
            trail(b.world(), step.from(), step.to(), b.spec().trail());
            Integer tracerLeft = tracerBullets.get(b.id());
            if (tracerLeft != null && tracerLeft > 0) {
                double stepLen = step.from().distance(step.to());
                double prior = Math.max(0.0, b.travelled() - stepLen);
                int used = GunVisualEffects.autoTracerSegment(visualEmitter(), b.world(), step.from(), step.to(), prior,
                        Math.min(tracerLeft, GunVisualEffects.MAX_FLYING_TRACER_POINTS_PER_TICK));
                int remain = tracerLeft - used;
                if (remain <= 0) {
                    tracerBullets.remove(b.id());
                } else {
                    tracerBullets.put(b.id(), remain);
                }
            }
            if (b.spec().look() == ProjectileSpec.Look.ITEM) {
                core.port().moveBullet(b.id(), step.to());
            }
        }

        public void hit(Bullet<Shot> b, BulletHit hit, double distance) {
            land(b.shot(), hit, distance, b.motion());
        }

        public void hit(Bullet<Shot> b, BulletHit hit, double distance, double damageScale) {
            land(b.shot().scaled(damageScale), hit, distance, b.motion()); // after going through others (G07)
        }

        public void gone(Bullet<Shot> b) {
            tracerBullets.remove(b.id());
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
                if (h.ready(delay(fire, FireMode.SEMI), now)) {
                    fireShot(use.player(), h, use.type(), now);
                }
            }
            case BURST -> {
                if (h.burstLeft() > 0 || !h.ready(delay(fire, FireMode.BURST), now)) {
                    return;
                }
                if (fireShot(use.player(), h, use.type(), now) && fire.burstShots() > 1) {
                    h.setBurst(fire.burstShots() - 1, now + fire.burstTicks());
                }
            }
            case AUTO -> {
                h.setLastShootPress(now);
                // not ready yet: a key still held sends another press, which starts it
                if (!h.firing() && h.ready(delay(fire, FireMode.AUTO), now)) {
                    h.setFiring(true);
                    h.setAutoTick(0);
                    autoTick(use.player(), h, use.type(), now);
                }
            }
        }
    }

    /**
     * The ticks a gun takes between two of its own shots in a mode: {@code delay-between-shots}, or for an automatic gun
     * the gap of its {@code shots-per-second}, rounded up so that pressing again is never faster than holding the key.
     */
    static int delay(FireSpec fire, FireMode mode) {
        return mode == FireMode.AUTO ? Math.ceilDiv(20, fire.shotsPerSecond()) : fire.delayTicks();
    }

    /** One tick: held automatic guns and bursts fire, and the bullets in the air move. */
    void tick(Collection<? extends Player> online, long now) {
        flyingImpactsThisTick = 0;
        for (Player p : List.copyOf(online)) { // a shot may get someone kicked, which changes the server's list
            GunHolder mainHand = core.holderIfAny(p.getUniqueId());
            if (mainHand == null) {
                continue;
            }
            for (GunHolder h : mainHand.hands()) { // both hands while dual wielding (G07b)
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
            GunHolder mainHand = core.holderIfAny(p.getUniqueId());
            if (mainHand == null || p.isDead()) {
                continue;
            }
            float yaw = 0;
            float pitch = 0;
            for (GunHolder h : mainHand.hands()) { // both guns kick while dual wielding (G07b): one turn a tick
                if (h.recoil.settled()) {
                    continue;
                }
                float[] turn = h.recoil.advance(steps);
                yaw += turn[0];
                pitch += turn[1];
            }
            if (Math.abs(yaw) >= tw.sunlittown.ironroost.gun.shoot.RecoilController.EPSILON
                    || Math.abs(pitch) >= tw.sunlittown.ironroost.gun.shoot.RecoilController.EPSILON) {
                core.port().rotateView(p, yaw, pitch);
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
     * One shot: takes a round (none with {@code ironroost.arsenal.gun.ammo.infinite}), plays the shot, and sends the bullets.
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
        if (explosive && core.explosions().flyingCount() + flights.flying() >= settings.maxProjectiles()) {
            return false; // the server's projectile limit (plan V11): nothing is fired or used up
        }
        boolean wears = core.maxDurability(type) > 0 && !thrown.consumeItem();
        if (wears && stack.durability() <= 0) {
            broken(p, h, type, now); // worn out: it can't fire until it is repaired (G06)
            return false;
        }
        MeleeSpec melee = MeleeSpec.of(type);
        InjectionSpec injection = InjectionSpec.of(type);
        boolean usesRounds = !thrown.consumeItem() && !melee.enabled(); // a knife needs no rounds (G07)
        if (usesRounds && stack.magazine() <= 0 && !infinite) {
            empty(p, h, type, now);
            return false;
        }
        if (injection.enabled() && injection.onlyWhenHurt() && core.port().fullHealth(p)) {
            return false; // nothing to heal: nothing is used up (G07)
        }
        if (!explosive && !melee.enabled() && !injection.enabled() && !fireSpec.projectile().hitscan()
                && !flights.hasRoom()) {
            // G08b (V11): the flying bullets are at the server's limit and as many wait; the shot would send nothing,
            // so nothing is fired, used up or worn. This covers a thrown item that doesn't explode (G08b review): it
            // flies as a bullet too, and would otherwise be used up for nothing
            return false;
        }
        if (core.platform().callEvent(new tw.sunlittown.ironroost.api.event.GunShootEvent(p,
                core.view(type, stack, h.reloading()))).isCancelled()) {
            return false; // another plugin said no (G06): nothing is fired, used up or worn
        }
        double healBy = injection.enabled() ? injection.heal() : 0;
        if (healBy > 0) {
            // G08a: asked before the item is used up, so a plugin that blocks healing (in combat) can say no and the
            // player keeps it; the amount it sets is the amount healed
            org.bukkit.event.entity.EntityRegainHealthEvent regain = core.platform().callEvent(
                    new org.bukkit.event.entity.EntityRegainHealthEvent(p, healBy,
                            org.bukkit.event.entity.EntityRegainHealthEvent.RegainReason.CUSTOM));
            if (regain.isCancelled()) {
                p.sendActionBar(core.lang().get("gun.heal-blocked", "gun", core.name(type)));
                return false; // nothing is used up, no effect is given
            }
            double left = regain.getAmount();
            healBy = left > 0 && !Double.isNaN(left) ? left : 0; // a NaN from another plugin heals nothing
        }
        if (thrown.consumeItem()) {
            // a grenade: the item itself is used up, first (G05); the magazine isn't used
            if (!infinite && !core.port().takeOne(p, h.slot(), stack.gunId())) {
                return false;
            }
        } else {
            GunStack after = infinite || !usesRounds ? stack : stack.withMagazine(stack.magazine() - 1);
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
        h.shot(now, delay(fireSpec, stack.mode()));
        core.reloading().afterShot(p, h, type, now); // a pump or bolt is worked, a slide locks open on the last round
        tw.sunlittown.ironroost.gun.shoot.RecoilSpec kick = type.part(tw.sunlittown.ironroost.gun.shoot.RecoilSpec.class);
        if (kick != null) {
            h.recoil.shot(kick, random); // G04: the view is turned over the next ticks
        }
        Location eye = core.port().eye(p);
        if (eye == null || eye.getWorld() == null) {
            if (injection.enabled()) {
                inject(p, injection, healBy); // the item is already used up: it still heals, only without sound
            }
            return true;
        }
        ShotEffects fx = effects(type);
        core.sound(type, "shoot", eye, fx.shoot());
        for (ShotEffects.Particle s : fx.shootParticles()) {
            core.platform().visuals().particle(eye.clone().add(eye.getDirection().multiply(0.6)), s.name(), s.count(),
                    s.spread());
        }
        GunVisualEffects.muzzleAndEjection(visualEmitter(), eye, h.hand(), type, fx, explosive, melee.enabled(),
                injection.enabled(), thrown.consumeItem());
        if (injection.enabled()) {
            inject(p, injection, healBy); // the item was used up above; nothing is fired (G07)
            return true;
        }
        FireSpec fire = type.shoot().fire();
        Set<GunSituation> now2 = h.situations(p, h.current());
        double spread = fire.spread().spreadFor(now2);
        DamageSpec damage = damage(type);
        Vector origin = eye.toVector();
        Shot shot = new Shot(p.getUniqueId(), type.id(), damage, eye.getWorld(), origin);
        ProjectileSpec spec = fire.projectile();
        if (melee.enabled()) {
            stab(p, shot, eye, melee);
            core.scoping().afterShot(p, h, type);
            return true;
        }
        boolean autoTracer = false;
        if (!explosive && stack.mode() == FireMode.AUTO && GunVisualEffects.trailEnabled(spec.trail())) {
            int n = autoShots.merge(p.getUniqueId(), 1, Integer::sum);
            autoTracer = GunVisualEffects.shouldEmitAutoTracer(stack.mode(), spec.trail(), n);
        }
        int pellets = fire.projectilesPerShot();
        activeShotImpactCount = pellets > 1 ? GunVisualEffects.PELLET_BLOCK_IMPACT_COUNT
                : GunVisualEffects.SINGLE_BLOCK_IMPACT_COUNT;
        activeShotImpactRemaining = pellets > 1 ? GunVisualEffects.MAX_PELLET_IMPACTS_PER_SHOT
                : Math.min(3, 1 + spec.ricochet());
        try {
            for (int i = 0; i < pellets; i++) {
                Vector dir = Spread.direction(eye.getYaw(), eye.getPitch(), spread, random);
                if (explosive) {
                    core.explosions().launch(p, type, blast, shot, eye, dir, settings.maxProjectiles(), flights.flying());
                } else if (spec.hitscan()) {
                    hitscan(shot, eye.getWorld(), origin, dir, spec, blast, autoTracer && i == 0);
                } else {
                    Bullet<Shot> bullet = new Bullet<>(flights.nextId(), eye.getWorld(), p.getUniqueId(), origin, dir, spec, shot);
                    if (autoTracer && i == 0) {
                        tracerBullets.put(bullet.id(), GunVisualEffects.MAX_TRACER_POINTS);
                    }
                    if (!flights.launch(bullet, events)) {
                        tracerBullets.remove(bullet.id());
                    }
                }
            }
        } finally {
            activeShotImpactCount = 0;
            activeShotImpactRemaining = 0;
        }
        core.scoping().afterShot(p, h, type); // scope.unscope-after-shot, after the scoped spread was used (G04)
        return true;
    }

    /**
     * A bullet that hits at once: the first thing on its line. A piercing bullet goes on through the entities it may pass
     * (each further one hurt by less) and a ricochet turns it off a block, while the range lasts (G07); an explosive
     * shot goes off at the first thing it hits (G05).
     */
    private void hitscan(Shot shot, World world, Vector origin, Vector direction, ProjectileSpec spec,
                         tw.sunlittown.ironroost.gun.explode.ExplosionSpec blast, boolean autoTracer) {
        Vector from = origin.clone();
        Vector dir = direction.clone();
        double left = spec.range();
        double flown = 0;
        int pierced = 0;
        int ricochets = 0;
        int tracerBudget = autoTracer ? GunVisualEffects.MAX_TRACER_POINTS : 0;
        Shot now = shot;
        java.util.Set<UUID> passed = new java.util.HashSet<>();
        for (int guard = 0; left > 0 && guard < 64; guard++) {
            BulletHit hit = world().trace(world, from, dir, left, spec.size(), shot.shooter(), passed);
            double distance = hit == null ? left : Math.max(0, Math.min(left, hit.along()));
            Vector segmentEnd = from.clone().add(dir.clone().multiply(distance));
            trail(world, from, segmentEnd, spec.trail());
            if (tracerBudget > 0 && ricochets == 0) {
                tracerBudget -= GunVisualEffects.autoTracerSegment(visualEmitter(), world, from, segmentEnd, flown,
                        tracerBudget);
            }
            if (hit == null) {
                return;
            }
            flown += distance;
            left -= distance;
            if (hit.isEntity()) {
                land(now, hit, flown, dir);
                if (blast.enabled()) {
                    core.explosions().impact(now, hit); // a gun whose explosive shots hit at once (G05)
                    return;
                }
                if (pierced >= spec.pierce()) {
                    return;
                }
                pierced++;
                passed.add(hit.entity().getUniqueId());
                now = now.scaled(spec.pierceDamage());
                from = hit.point().clone();
                continue;
            }
            if (blast.enabled()) {
                core.explosions().impact(now, hit);
                return;
            }
            land(now, hit, flown, dir); // a turret block takes the hit (R3)
            if (hit.face() == null || ricochets >= spec.ricochet()) {
                return;
            }
            ricochets++;
            dir = Bullet.reflect(dir, hit.face());
            from = hit.point().clone().add(hit.face().clone().multiply(0.01));
            left *= spec.ricochetSpeed();
        }
    }

    /**
     * A melee weapon's use key (G07): the first living thing within reach in front of the eyes is hit as by a bullet
     * (protection, hit zone, damage in the player's name), harder from behind with {@code melee.backstab-multiplier}.
     */
    private void stab(Player p, Shot shot, Location eye, MeleeSpec melee) {
        Vector dir = eye.getDirection();
        BulletHit hit = world().trace(eye.getWorld(), shot.origin(), dir, melee.range(), 0.2, p.getUniqueId());
        if (hit == null) {
            return; // a swing at the air
        }
        if (!hit.isEntity()) {
            // a wall: a turret block there takes the blow as from the player's own hand (with its cooldown; R3)
            core.turrets().struckAt(GunsCore.blockHit(eye.getWorld(), hit.point(), hit.face(), dir), p);
            return;
        }
        Shot blow = shot;
        Vector facing = hit.entity().getLocation().getDirection();
        if (melee.backstab() > 1 && facing != null && facing.lengthSquared() > 1e-9) {
            Vector flat = dir.clone().setY(0);
            Vector theirs = facing.clone().setY(0);
            if (flat.lengthSquared() > 1e-9 && theirs.lengthSquared() > 1e-9
                    && flat.normalize().dot(theirs.normalize()) > 0.5) {
                blow = shot.scaled(melee.backstab()); // they face the same way as the blow: it comes from behind
            }
        }
        land(blow, hit, hit.along(), dir);
    }

    /**
     * An injection (G07): heals the player by {@code healBy} (the amount the {@code EntityRegainHealthEvent} left, G08a)
     * and gives its effects (the item is already used up).
     */
    private void inject(Player p, InjectionSpec injection, double healBy) {
        if (healBy > 0) {
            core.port().heal(p, healBy);
        }
        for (EffectSpec fx : injection.effects()) {
            fx.give(core.port(), p);
        }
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
            hitBlock(shot, hit, direction);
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
        tw.sunlittown.ironroost.drone.DroneBodies.Tag drone = core.droneTag(target);
        if (drone != null) {
            // a drone body (G07): it counts as a hit on the drone, as a sword or arrow would, never as damage to the stand
            double amount = shot.damage().base() * shot.scale();
            String no = droneHit(shooter, shot.gunType(), amount, drone, target, from, at, false);
            report(new HitReport(target, HitZone.BODY, no == null ? amount : 0, distance, no, DamageResult.NONE));
            return;
        }
        String refusal = refusal(shooter, target, from, at);
        HitZone zone = hit.box() == null ? HitZone.BODY
                : settings.hitZones().zone(target.getType().name(), hit.box(), hit.point(), direction,
                target.getLocation().getDirection());
        if (refusal != null) {
            report(new HitReport(target, zone, 0, distance, refusal, DamageResult.NONE));
            return;
        }
        double amount = GunDamage.of(shot.damage(), settings.damage(), zone, distance,
                core.port().targetSituations(target)) * shot.scale();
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

    /**
     * A bullet hit a block (R3): a turret there takes it as a projectile hit in the shooter's name (turret health's
     * projectile rules, who-can-damage, the peacekeeping record), as an arrow would. A shooter who left deals nothing.
     */
    private void hitBlock(Shot shot, BulletHit hit, Vector direction) {
        Player shooter = core.platform().player(shot.shooter());
        if (shooter == null || !shooter.isValid()) {
            return;
        }
        double amount = shot.damage().base() * shot.scale();
        if (amount > 0) {
            core.turrets().shotAt(GunsCore.blockHit(shot.world(), hit.point(), hit.face(), direction), shooter, amount);
        }
        GunType type = core.registry().get(shot.gunType());
        if (GunVisualEffects.blockImpactEnabled(type)) {
            int count = claimBlockImpactCount(type);
            if (count > 0) {
                GunVisualEffects.blockImpact(visualEmitter(), shot.world(), hit, direction, count);
            }
        }
    }

    private int claimBlockImpactCount(GunType type) {
        if (activeShotImpactCount > 0) {
            if (activeShotImpactRemaining <= 0) {
                return 0;
            }
            activeShotImpactRemaining--;
            return activeShotImpactCount;
        }
        if (flyingImpactsThisTick >= GunVisualEffects.MAX_FLYING_IMPACTS_PER_TICK) {
            return 0;
        }
        flyingImpactsThisTick++;
        return type.shoot().fire().projectilesPerShot() > 1
                ? GunVisualEffects.PELLET_BLOCK_IMPACT_COUNT
                : GunVisualEffects.SINGLE_BLOCK_IMPACT_COUNT;
    }

    private GunVisualEffects.Emitter visualEmitter() {
        return GunVisualEffects.emitter(core.platform().visuals());
    }

    /**
     * A gun's bullet or blast reached one of Ironroost-Arsenal's drone bodies (G07, the hit the G02 review left for later):
     * where the shooter may hurt the drone's owner it counts as one hit on the drone, through the drones' own hit
     * counting (the drone type's hit damage, its hit cooldown, the world's and protection plugins' PvP rules where the
     * drone is). Not the shooter's own drone; with friendly fire off, not a drone of a friend, a town mate or an ally.
     * A bullet or blast that does no damage (a flashbang) doesn't count. Other plugins can cancel it with
     * {@code GunHitEvent} (zone {@code drone}). Returns why it didn't count, or null.
     */
    String droneHit(Player shooter, String gunType, double amount, tw.sunlittown.ironroost.drone.DroneBodies.Tag drone,
                    LivingEntity body, Location from, Location at, boolean explosion) {
        UUID me = shooter.getUniqueId();
        UUID owner = drone.owner();
        if (owner == null || owner.equals(me)) {
            return "own-drone";
        }
        if (!(amount > 0)) {
            return "no-damage"; // a blast that hurts nobody (a flashbang) knocks no drone down either
        }
        ProtectionHooks protection = core.turrets().protection();
        if (protection != null) {
            String no = protection.pvpRefusal(me, from, at, body.getLocation());
            if (no != null) {
                return no;
            }
        }
        if (!settings.friendlyFire()) {
            if (friends.test(me, owner) || friends.test(owner, me)) {
                return "friend"; // either one trusts the other: a drone list's friends never shoot each other's drones down
            }
            if (protection != null) {
                String rel = protection.relationRefusal(me, owner);
                if (rel != null) {
                    return rel;
                }
            }
        }
        if (!core.droneHits().wouldCount(drone, shooter)) {
            return "not-counted"; // in the drone's hit cooldown, or it is going away: no GunHitEvent for it (R3)
        }
        if (core.platform().callEvent(new tw.sunlittown.ironroost.api.event.GunHitEvent(shooter, gunType, body,
                amount, "drone", explosion)).isCancelled()) {
            return "cancelled";
        }
        return core.droneHits().hit(drone, shooter) ? null : "not-counted";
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
    /** A world is unloaded: its bullets vanish (R5). */
    void worldUnloading(org.bukkit.World world) {
        flights.removeWorld(world, events);
    }

    void removeShooter(UUID shooter) {
        autoShots.remove(shooter);
        flights.removeShooter(shooter, events);
    }

    /** Ends what the players' guns were doing and removes every bullet (the plugin stops). */
    void stopAll() {
        autoShots.clear();
        tracerBullets.clear();
        flyingImpactsThisTick = 0;
        flights.clear(events);
        recent.clear();
    }
}
