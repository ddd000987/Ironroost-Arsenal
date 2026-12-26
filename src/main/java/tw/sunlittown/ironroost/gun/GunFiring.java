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
import tw.sunlittown.ironroost.gun.damage.ShotDamage;
import tw.sunlittown.ironroost.gun.projectile.Bullet;
import tw.sunlittown.ironroost.gun.projectile.BulletFlights;
import tw.sunlittown.ironroost.gun.projectile.BulletHit;
import tw.sunlittown.ironroost.gun.projectile.BulletWorld;
import tw.sunlittown.ironroost.gun.projectile.ProjectileSpec;
import tw.sunlittown.ironroost.gun.shoot.FireRate;
import tw.sunlittown.ironroost.gun.shoot.FireSpec;
import tw.sunlittown.ironroost.gun.shoot.Spread;
import tw.sunlittown.ironroost.hooks.ProtectionHooks;
import tw.sunlittown.turrets.platform.Tracer;
import tw.sunlittown.turrets.platform.ProjectileLook;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.random.RandomGenerator;

/**
 * Shooting: the fire modes, the rounds a shot takes, the spread, bullets that hit at once or fly, hit
 * zones, damage and the protection rules. Rewritten from WeaponMechanics' {@code ShootHandler}, {@code FullAutoTask},
 * {@code HitHandler} and {@code DamageHandler} (MIT, see NOTICE) onto Ironroost-Arsenal's own clock, damage path and protection
 * hooks; no file was copied whole.
 * <p>
 * A shot only ever takes rounds away, and only in memory ({@link GunHolder#remember} with {@code changed}): the item
 * is written at the write-back points, so a magazine can lose rounds there, never gain them.
 */
public final class GunFiring {

    /**
     * How long after the last right-click a player still counts as holding the key: the client repeats a held use key
     * every 4 ticks; WeaponMechanics waits 215 ms (more with a high ping), which is 5 ticks.
     */
    public static final int HOLD_TICKS = 5;

    /**
     * What a fired bullet knows: who fired which gun, from where, and the share of its damage left ({@code scale}: less
     * after going through entities, more for a stab in the back).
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

    /** What one hit came to (for tests and the API events). */
    public record HitReport(LivingEntity target, HitZone zone, double damage, double distance, String refusal,
                            DamageResult result) {
    }

    private record Later(long due, World world, Muzzle.View view, Vector end, Vector direction, String trail, int dots) {
    }

    /** Blocks from the start on which what flies is drawn from the muzzle's side back onto its real path. */
    private static final double JOINS_PATH = 10;

    /** Receives a per-shot recoil kick for a companion client; returns true when the client handles smoothing itself. */
    @FunctionalInterface
    public interface RecoilConsumer {
        boolean accept(Player player, float yaw, float pitchUp, float smoothing);
    }

    private final GunsCore core;
    private final RandomGenerator random;
    private final BulletFlights<Shot> flights = new BulletFlights<>(GunCombatSettings.DEFAULTS.maxProjectiles());
    private final List<HitReport> recent = new ArrayList<>();
    private GunCombatSettings settings = GunCombatSettings.DEFAULTS;
    private BiPredicate<UUID, UUID> friends = (a, b) -> false;
    private RecoilConsumer companionRecoil = (p, yaw, pitchUp, smoothing) -> false;
    /** Who sees each flying bullet where: the start of each view is how far beside the real path it is drawn at first. */
    private final java.util.Map<Long, List<Muzzle.View>> bulletViews = new java.util.HashMap<>();
    /** The tracers of bullets that glanced off a block, waiting for the one that flies there. */
    private final List<Later> later = new ArrayList<>();
    private int flyingImpactsThisTick;
    private int activeShotImpactCount;
    private int activeShotImpactRemaining;

    private final BulletFlights.Events<Shot> events = new BulletFlights.Events<>() {
        public void launched(Bullet<Shot> b) {
            ProjectileSpec spec = b.spec();
            if (spec.look() == ProjectileSpec.Look.ITEM) {
                core.port().showBullet(b.id(), b.world(), beside(b.position(), offset(b.id()), 0), b.motion(), spec.lookItem(),
                        ProjectileLook.ROCKET.unlessChanged(spec.lookItem(), null));
            }
        }

        public void moved(Bullet<Shot> b, Bullet.Step step) {
            double before = Math.max(0, b.travelled() - step.from().distance(step.to()));
            double after = step.hit() != null ? JOINS_PATH : b.travelled(); // it lands where it really lands
            for (Muzzle.View v : bulletViews.getOrDefault(b.id(), List.of())) {
                if (GunVisualEffects.trailEnabled(b.spec().trail())) {
                    GunVisualEffects.line(core.platform().visuals(), b.world(), v.from(beside(step.from(), v.start(), before)),
                            beside(step.to(), v.start(), after), b.motion(), b.spec().trail(), 1);
                }
            }
            if (b.spec().look() == ProjectileSpec.Look.ITEM) {
                core.port().moveBullet(b.id(), beside(step.to(), offset(b.id()), after));
            }
        }

        public void hit(Bullet<Shot> b, BulletHit hit, double distance) {
            land(b.shot(), hit, distance, b.motion());
        }

        public void hit(Bullet<Shot> b, BulletHit hit, double distance, double damageScale) {
            land(b.shot().scaled(damageScale), hit, distance, b.motion()); // after going through others
        }

        public void gone(Bullet<Shot> b) {
            bulletViews.remove(b.id());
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

    /** Who counts as a player's friend besides towns (the drone friends list). */
    void friends(BiPredicate<UUID, UUID> friends) {
        this.friends = friends == null ? (a, b) -> false : friends;
    }

    /** Delivers smooth client-side recoil vectors to connected companion clients. */
    public void companionRecoil(RecoilConsumer consumer) {
        this.companionRecoil = consumer == null ? (p, yaw, pitchUp, smoothing) -> false : consumer;
    }

    /** Bullets in the air and waiting. */
    public BulletFlights<Shot> flights() {
        return flights;
    }

    /** The hits of the last ticks, newest last (kept for 64 hits; for tests). */
    public List<HitReport> recentHits() {
        return List.copyOf(recent);
    }

    // ------------------------------------------------------------------ the shoot key

    /** The shoot key with this gun in hand ({@link GunAction#SHOOT}). */
    void shoot(GunUse use) {
        GunHolder h = use.holder();
        FireSpec fire = use.type().shoot().fire();
        long now = use.tick();
        boolean guided = GuidedSpec.of(use.type()) != null;
        if (guided) {
            h.setLastShootPress(now); // held, whatever comes of it
            if (core.locks().spent(use.player().getUniqueId())) {
                return; // still held from before the last shot
            }
        }
        if (core.reloading().holdsFire(use.player(), h, use.type(), use.stack(), now)) {
            return; // reloading, or the action is being worked
        }
        if (core.scoping().holdsFire(h, use.type(), now)) {
            return; // just zoomed in: scope.shoot-delay-after-ticks
        }
        if (guided) { // held, this key locks on; the scope key then fires
            if (h.ready(delay(fire, use.stack().mode()), now) && canFire(use.player(), h, use.type(), use.stack(), shotKind(use.type()),
                    use.player().hasPermission(GunsCore.PERM_INFINITE), now)) {
                core.locks().hold(use.player(), h, use.type(), now);
            }
            return;
        }
        switch (use.stack().mode()) {
            case SEMI, DIRECT, TOP -> {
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

    /** The ticks to the next shot that follows by itself in a mode, or 0 if none does. */
    static int pause(FireSpec fire, FireMode mode) {
        return switch (mode) {
            case AUTO -> Math.ceilDiv(20, fire.shotsPerSecond());
            case BURST -> fire.burstTicks();
            default -> 0;
        };
    }

    /** One tick: held automatic guns and bursts fire, and the bullets in the air move. */
    void tick(Collection<? extends Player> online, long now) {
        flyingImpactsThisTick = 0;
        for (Player p : List.copyOf(online)) { // a shot may get someone kicked, which changes the server's list
            GunHolder mainHand = core.holderIfAny(p.getUniqueId());
            if (mainHand == null) {
                continue;
            }
            for (GunHolder h : mainHand.hands()) { // both hands while dual wielding
            if (h.firing() || h.burstLeft() > 0) {
                GunType type = h.holding() ? core.registry().get(h.typeId()) : null;
                if (type == null || h.reloading() || out(p) || !core.hands().mayUse(p, type)
                        || type.shoot().circumstances().blockedBy(h.situations(p, h.current())) != null) {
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
        later.removeIf(l -> {
            if (l.due() > now) {
                return false;
            }
            GunVisualEffects.line(core.platform().visuals(), l.world(), l.view(), l.end(), l.direction(), l.trail(), l.dots());
            return true;
        });
        flights.tick(world(), events);
        if (flights.flying() + flights.waiting() == 0) {
            bulletViews.clear(); // also of bullets that were taken away while they waited
        }
    }

    /**
     * Turns the views of players whose recoil is still moving: the steps of WeaponMechanics' 20 ms recoil clock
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
            for (GunHolder h : mainHand.hands()) { // both guns kick while dual wielding: one turn a tick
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

    /** Ends automatic fire and bursts: the gun may leave the hand now without the server seeing it at once. */
    void stop(Player p) {
        GunHolder h = core.holderIfAny(p.getUniqueId());
        if (h != null) {
            h.hands().forEach(GunFiring::stop);
        }
    }

    /** True for a player who can't do anything with a gun, whatever they began before. */
    static boolean out(Player p) {
        return p.isDead() || p.getGameMode() == org.bukkit.GameMode.SPECTATOR;
    }

    private static void stop(GunHolder h) {
        h.setFiring(false);
        h.setBurst(0, 0);
    }

    /** How long after the last right click of this player the key still counts as held. */
    public static int holdTicks(Player p) {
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
        if (stack == null || h.job() != null || core.hands().placeRefusal(p) != null) {
            return false; // no gun, its action is being worked after the last shot, or no guns where they stand now
        }
        boolean infinite = p.hasPermission(GunsCore.PERM_INFINITE);
        ShotKind kind = shotKind(type);
        if (!canFire(p, h, type, stack, kind, infinite, now)) {
            return false;
        }
        if (core.platform().callEvent(new tw.sunlittown.ironroost.api.event.GunShootEvent(p,
                core.view(type, stack, h.reloading()))).isCancelled()) {
            return false; // another plugin said no: nothing is fired, used up or worn
        }
        OptionalDouble heal = healing(p, type, kind.injection());
        if (heal.isEmpty()) {
            return false; // nothing is used up, no effect is given
        }
        double healBy = heal.getAsDouble();
        if (!useUp(p, h, type, stack, kind, infinite)) {
            return false;
        }
        FireSpec fire = type.shoot().fire();
        h.shot(now, delay(fire, stack.mode()));
        core.reloading().afterShot(p, h, type, now); // a pump or bolt is worked, a slide locks open on the last round
        tw.sunlittown.ironroost.gun.shoot.RecoilSpec kick = type.part(tw.sunlittown.ironroost.gun.shoot.RecoilSpec.class);
        if (kick != null && !kick.none()) {
            float[] rolled = tw.sunlittown.ironroost.gun.shoot.RecoilController.roll(kick, random);
            if (!companionRecoil.accept(p, rolled[0], rolled[1], kick.smoothing())) {
                h.recoil.add(rolled[0], rolled[1], kick.smoothing()); // the view is turned over the next ticks
            }
        }
        Location eye = core.port().eye(p);
        if (eye == null || eye.getWorld() == null) {
            if (kind.injection().enabled()) {
                inject(p, kind.injection(), healBy); // the item is already used up: it still heals, only without sound
            }
            return true;
        }
        List<Muzzle.View> views = show(p, h, type, stack, kind, eye);
        if (kind.injection().enabled()) {
            inject(p, kind.injection(), healBy); // the item was used up above; nothing is fired
            return true;
        }
        Shot shot = new Shot(p.getUniqueId(), type.id(), damage(type), eye.getWorld(), eye.toVector());
        if (kind.melee().enabled()) {
            stab(p, shot, eye, kind.melee());
        } else {
            sendBullets(p, h, type, kind, shot, eye, views, now);
        }
        core.scoping().afterShot(p, h, type); // scope.unscope-after-shot, after the scoped spread was used
        return true;
    }

    /** What one shot of a gun is: bullets, an explosive, a thrown item, a stab or an injection. */
    private record ShotKind(boolean thrown, MeleeSpec melee, InjectionSpec injection,
                            tw.sunlittown.ironroost.gun.explode.ExplosionSpec blast, boolean explosive, boolean wears) {

        /** A knife and an item that is used up itself need no rounds. */
        boolean usesRounds() {
            return !thrown && !melee.enabled();
        }

        /** True for a real gun, with a muzzle. */
        boolean gun() {
            return usesRounds() && !injection.enabled();
        }
    }

    private ShotKind shotKind(GunType type) {
        boolean thrown = GunExplosions.flight(type).consumeItem();
        tw.sunlittown.ironroost.gun.explode.ExplosionSpec blast = GunExplosions.explosion(type);
        boolean explosive = blast.enabled() && !type.shoot().fire().projectile().hitscan();
        return new ShotKind(thrown, MeleeSpec.of(type), InjectionSpec.of(type), blast, explosive,
                core.maxDurability(type) > 0 && !thrown);
    }

    /** False if nothing can be fired now: a server limit, a worn-out gun, an empty magazine or nothing to heal. */
    private boolean canFire(Player p, GunHolder h, GunType type, GunStack stack, ShotKind kind, boolean infinite, long now) {
        if (kind.explosive() && core.explosions().flyingCount() + flights.flying() >= settings.maxProjectiles()) {
            return false; // the server's projectile limit: nothing is fired or used up
        }
        if (kind.wears() && stack.durability() <= 0) {
            broken(p, h, type, now); // worn out: it can't fire until it is repaired
            return false;
        }
        if (kind.usesRounds() && stack.magazine() <= 0 && !infinite) {
            empty(p, h, type, now);
            return false;
        }
        InjectionSpec injection = kind.injection();
        if (injection.enabled() && injection.onlyWhenHurt() && core.port().fullHealth(p)) {
            return false; // nothing to heal: nothing is used up
        }
        // the flying bullets may be at the server's limit with as many waiting; the shot would send nothing,
        // so nothing is fired, used up or worn. This covers a thrown item that doesn't explode: it
        // flies as a bullet too, and would otherwise be used up for nothing
        return kind.explosive() || kind.melee().enabled() || injection.enabled()
                || type.shoot().fire().projectile().hitscan() || flights.hasRoom();
    }

    /**
     * How much an injection heals, 0 for anything else; empty if another plugin blocks the healing. Asked before the
     * item is used up, so a plugin that blocks healing (in combat) can say no and the player keeps it; the amount it
     * sets is the amount healed.
     */
    private OptionalDouble healing(Player p, GunType type, InjectionSpec injection) {
        double healBy = injection.enabled() ? injection.heal() : 0;
        if (!(healBy > 0)) {
            return OptionalDouble.of(healBy);
        }
        org.bukkit.event.entity.EntityRegainHealthEvent regain = core.platform().callEvent(
                new org.bukkit.event.entity.EntityRegainHealthEvent(p, healBy,
                        org.bukkit.event.entity.EntityRegainHealthEvent.RegainReason.CUSTOM));
        if (regain.isCancelled()) {
            p.sendActionBar(core.lang().message("gun.heal-blocked", "gun", core.name(type)));
            return OptionalDouble.empty();
        }
        double left = regain.getAmount();
        return OptionalDouble.of(left > 0 && !Double.isNaN(left) ? left : 0); // a NaN from another plugin heals nothing
    }

    /** Takes the round and the wear of one shot, or the thrown item itself. False if that item wasn't there to take. */
    private boolean useUp(Player p, GunHolder h, GunType type, GunStack stack, ShotKind kind, boolean infinite) {
        if (kind.thrown()) {
            // a grenade: the item itself is used up, first; the magazine isn't used
            return infinite || core.port().takeOne(p, h.slot(), stack.gunId());
        }
        GunStack after = infinite || !kind.usesRounds() ? stack : stack.withMagazine(stack.magazine() - 1);
        if (kind.wears()) {
            // every shot wears the gun by one point, with infinite ammo too, as drones wear by the rounds they
            // would have used
            after = after.withDurability(stack.durability() - 1);
        }
        if (after != stack) {
            h.remember(after, true); // memory only; written back later
        }
        if (kind.wears() && after.durability() <= 0) {
            p.sendActionBar(core.lang().message("gun.broke", "gun", core.name(type)));
        }
        return true;
    }

    /** The sound, muzzle flash, casing and light of one shot. Returns where each group of viewers sees the muzzle. */
    private List<Muzzle.View> show(Player p, GunHolder h, GunType type, GunStack stack, ShotKind kind, Location eye) {
        FireSpec fire = type.shoot().fire();
        ShotEffects fx = effects(type);
        core.sounds().sound(type, "shoot", eye, fx.shoot());
        if (!kind.gun()) {
            for (ShotEffects.Particle s : fx.shootParticles()) {
                core.platform().visuals().particle(eye.clone().add(eye.getDirection().multiply(0.6)), s.name(), s.count(),
                        s.spread());
            }
            return List.of();
        }
        List<Muzzle.View> views = views(p, h, type, eye, fx, fire.projectile());
        for (Muzzle.View v : views) {
            GunVisualEffects.muzzleAndEjection(GunVisualEffects.emitter(core.platform().visuals(), v.viewers()),
                    eye.getWorld(), v, type, fx, kind.explosive());
        }
        if (fx.light() > 0) {
            core.platform().visuals().light(p.getUniqueId(), views.isEmpty()
                    ? eye.clone().add(eye.getDirection().multiply(0.6)) : views.getFirst().start().toLocation(eye.getWorld()),
                    fx.light(), pause(fire, stack.mode()));
        }
        return views;
    }

    /** Sends every pellet of one shot: as an explosive, a bullet that hits at once, or one that flies. */
    private void sendBullets(Player p, GunHolder h, GunType type, ShotKind kind, Shot shot, Location eye,
                             List<Muzzle.View> views, long now) {
        FireSpec fire = type.shoot().fire();
        ProjectileSpec spec = fire.projectile();
        double spread = fire.spread().spreadFor(h.situations(p, h.current()));
        Vector origin = eye.toVector();
        int pellets = fire.projectilesPerShot();
        activeShotImpactCount = pellets > 1 ? GunVisualEffects.PELLET_BLOCK_IMPACT_COUNT
                : GunVisualEffects.SINGLE_BLOCK_IMPACT_COUNT;
        activeShotImpactRemaining = pellets > 1 ? GunVisualEffects.MAX_PELLET_IMPACTS_PER_SHOT
                : Math.min(3, 1 + spec.ricochet());
        try {
            for (int i = 0; i < pellets; i++) {
                Vector dir = Spread.direction(eye.getYaw(), eye.getPitch(), spread, random);
                if (kind.explosive()) {
                    core.explosions().launch(p, type, kind.blast(), shot, eye, dir, offset(besides(views, origin)),
                            settings.maxProjectiles(), flights.flying(),
                            GuidedSpec.of(type) == null ? null : core.locks().take(p, type, h.current().mode()));
                } else if (spec.hitscan()) {
                    hitscan(shot, eye.getWorld(), origin, dir, spec, kind.blast(), views, now);
                } else {
                    Bullet<Shot> bullet = new Bullet<>(flights.nextId(), eye.getWorld(), p.getUniqueId(), origin, dir, spec, shot);
                    bulletViews.put(bullet.id(), besides(views, origin));
                    if (!flights.launch(bullet, events)) {
                        bulletViews.remove(bullet.id());
                    }
                }
            }
        } finally {
            activeShotImpactCount = 0;
            activeShotImpactRemaining = 0;
        }
    }

    /**
     * A bullet that hits at once: the first thing on its line. A piercing bullet goes on through the entities it may pass
     * (each further one hurt by less) and a ricochet turns it off a block, while the range lasts; an explosive
     * shot goes off at the first thing it hits.
     */
    private void hitscan(Shot shot, World world, Vector origin, Vector direction, ProjectileSpec spec,
                         tw.sunlittown.ironroost.gun.explode.ExplosionSpec blast, List<Muzzle.View> views,
                         long tick) {
        Vector from = origin.clone();
        Vector dir = direction.clone();
        double left = spec.range();
        double flown = 0;
        int pierced = 0;
        int ricochets = 0;
        List<Muzzle.View> starts = views; // where the line being flown is seen to start
        long due = tick;
        Shot now = shot;
        java.util.Set<UUID> passed = new java.util.HashSet<>();
        for (int guard = 0; left > 0 && guard < 64; guard++) {
            BulletHit hit = world().trace(world, from, dir, left, spec.size(), shot.shooter(), passed);
            double distance = hit == null ? world().reach(world, from, dir, left) : Math.max(0, Math.min(left, hit.along()));
            Vector segmentEnd = from.clone().add(dir.clone().multiply(distance));
            boolean through = hit != null && hit.isEntity() && !blast.enabled() && pierced < spec.pierce() && left > distance;
            if (!through && GunVisualEffects.trailEnabled(spec.trail())) { // one line through all it pierces
                due += lines(world, starts, segmentEnd, dir, spec.trail(), due, tick);
            }
            if (hit == null) {
                return;
            }
            flown += distance;
            left -= distance;
            if (hit.isEntity()) {
                land(now, hit, flown, dir);
                if (blast.enabled()) {
                    core.explosions().impact(now, hit); // a gun whose explosive shots hit at once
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
            land(now, hit, flown, dir); // a turret block takes the hit
            if (hit.face() == null || ricochets >= spec.ricochet()) {
                return;
            }
            ricochets++;
            dir = Bullet.reflect(dir, hit.face());
            from = hit.point().clone().add(hit.face().clone().multiply(0.01));
            left *= spec.ricochetSpeed();
            Vector turned = from;
            starts = starts.stream().map(v -> v.from(turned)).toList();
        }
    }

    /**
     * A melee weapon's use key: the first living thing within reach in front of the eyes is hit as by a bullet
     * (protection, hit zone, damage in the player's name), harder from behind with {@code melee.backstab-multiplier}.
     */
    private void stab(Player p, Shot shot, Location eye, MeleeSpec melee) {
        Vector dir = eye.getDirection();
        BulletHit hit = world().trace(eye.getWorld(), shot.origin(), dir, melee.range(), 0.2, p.getUniqueId());
        if (hit == null) {
            return; // a swing at the air
        }
        if (!hit.isEntity()) {
            // a wall: a turret block there takes the blow as from the player's own hand (with its cooldown)
            core.turrets().struckAt(GunsCore.blockHit(eye.getWorld(), hit, dir), p);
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
     * An injection: heals the player by {@code healBy} (the amount the {@code EntityRegainHealthEvent} left)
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

    /** A worn-out gun's shoot key: one click and a line per press, as for an empty magazine. */
    private void broken(Player p, GunHolder h, GunType type, long now) {
        stop(h);
        if (h.lastShotTick() != Long.MIN_VALUE && now - h.lastShotTick() < HOLD_TICKS) {
            return;
        }
        h.setLastShotTick(now);
        core.sounds().sound(type, "empty", p.getLocation(), effects(type).empty());
        p.sendActionBar(core.lang().message("gun.broken", "gun", core.name(type)));
    }

    private void empty(Player p, GunHolder h, GunType type, long now) {
        stop(h);
        if (h.lastShotTick() != Long.MIN_VALUE && now - h.lastShotTick() < HOLD_TICKS) {
            return; // one click per press, not one per repeat of a held key
        }
        h.setLastShotTick(now);
        Location at = p.getLocation();
        core.sounds().sound(type, "empty", at, effects(type).empty());
        p.sendActionBar(core.lang().message("gun.empty", "gun", core.name(type)));
    }

    // ------------------------------------------------------------------ hits

    /** A bullet of {@code shot} reached {@code hit} after flying {@code distance} blocks along {@code direction}. */
    void land(Shot shot, BulletHit hit, double distance, Vector direction) {
        if (!hit.isEntity()) {
            hitBlock(shot, hit, distance, direction);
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
            // a drone body: it counts as a hit on the drone, never as damage to the stand
            GunType type = core.registry().get(shot.gunType());
            boolean blow = type != null && MeleeSpec.of(type).enabled();
            boolean bullet = !blow && !GunExplosions.explosion(type).enabled();
            double amount = shot.damage().base() * shot.scale() * (bullet ? core.droneHits().bulletShare() : 1);
            String no = droneHit(shooter, shot.gunType(), amount, drone, target, from, at, false, !blow);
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
        double scale = core.damageScale(shot.gunType(), target);
        double amount = GunDamage.of(shot.damage(), settings.damage(), zone, distance,
                core.port().targetSituations(target)) * shot.scale() * scale;
        var event = core.platform().callEvent(new tw.sunlittown.ironroost.api.event.GunHitEvent(shooter, shot.gunType(), target,
                amount, zone.configName(), false));
        if (event.isCancelled()) {
            report(new HitReport(target, zone, 0, distance, "cancelled", DamageResult.CANCELLED));
            return; // another plugin said no
        }
        amount = event.damage();
        if (scale == 0 && !(amount > 0)) { // switched off for this target: the server isn't asked to hurt it at all
            report(new HitReport(target, zone, 0, distance, null, DamageResult.NONE));
            return;
        }
        GunPort port = core.port();
        port.clearHurtCooldown(target);
        double dealt = amount;
        DamageResult result = ShotDamage.run(new ShotDamage.Source(shot.shooter(), shot.gunType()),
                () -> core.platform().damager().damageBy(target, dealt, shooter, from, shot.damage().type()));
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
     * Why the shooter's bullet may not hurt this target here, or null: the protection plugins' no-PvP areas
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
     * A bullet hit a block: a turret there takes it in the shooter's name (turret health's {@code from-guns},
     * who-can-damage, the peacekeeping record), less from afar. A shooter who left deals nothing.
     */
    private void hitBlock(Shot shot, BulletHit hit, double distance, Vector direction) {
        Player shooter = core.platform().player(shot.shooter());
        if (shooter == null || !shooter.isValid()) {
            return;
        }
        double amount = (shot.damage().base() + shot.damage().dropoffAt(distance)) * shot.scale();
        if (amount > 0) {
            core.turrets().shotAt(GunsCore.blockHit(shot.world(), hit, direction), shooter, amount);
        }
        GunType type = core.registry().get(shot.gunType());
        if (GunVisualEffects.blockImpactEnabled(type)) {
            int count = claimBlockImpactCount(type);
            if (count > 0) {
                GunVisualEffects.blockImpact(visualEmitter(), shot.world(), hit, direction, count);
            }
        }
    }

    /** A rocket hit a block: a turret there takes the direct hit in full, before the blast. */
    void hitTurret(Shot shot, BulletHit hit, Vector direction) {
        Player shooter = core.platform().player(shot.shooter());
        if (shooter != null && shooter.isValid()) {
            core.turrets().blownAt(GunsCore.blockHit(shot.world(), hit, direction), shooter, shot.damage().base() * shot.scale());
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
     * A gun's bullet or blast reached one of Ironroost-Arsenal's drone bodies:
     * where the shooter may hurt the drone's owner it counts as one hit on the drone, through the drones' own hit
     * counting (its hit cooldown, the world's and protection plugins' PvP rules where the
     * drone is). Not the shooter's own drone; with friendly fire off, not a drone of a friend, a town mate or an ally.
     * A bullet or blast that does no damage (a flashbang) doesn't count. Other plugins can cancel it with
     * {@code GunHitEvent} (zone {@code drone}). Returns why it didn't count, or null.
     */
    String droneHit(Player shooter, String gunType, double amount, tw.sunlittown.ironroost.drone.DroneBodies.Tag drone,
                    LivingEntity body, Location from, Location at, boolean explosion, boolean shot) {
        if (drone.owner() == null || drone.owner().equals(shooter.getUniqueId())) {
            return "own-drone";
        }
        if (!(amount > 0)) {
            return "no-damage"; // a blast that hurts nobody (a flashbang) knocks no drone down either
        }
        String no = droneRefusal(shooter, drone, body, from, at);
        if (no != null) {
            return no;
        }
        if (!core.droneHits().wouldCount(drone, shooter, shot)) {
            return "not-counted"; // in the drone's hit cooldown, or it is going away: no GunHitEvent for it
        }
        if (core.platform().callEvent(new tw.sunlittown.ironroost.api.event.GunHitEvent(shooter, gunType, body,
                amount, "drone", explosion)).isCancelled()) {
            return "cancelled";
        }
        return core.droneHits().hit(drone, shooter, amount, shot) ? null : "not-counted";
    }

    /** Why this player's pulse leaves a turret alone, or null: as for a drone, and whoever its owner trusts with it counts as a friend. */
    String turretRefusal(Player shooter, tw.sunlittown.turrets.model.Turret t, Location from, Location at, Location turret) {
        UUID me = shooter.getUniqueId();
        UUID owner = t.owner();
        if (owner.equals(me)) {
            return "own-turret";
        }
        ProtectionHooks protection = core.turrets().protection();
        String no = protection == null ? null : protection.pvpRefusal(me, from, at, turret);
        if (no != null || settings.friendlyFire()) {
            return no;
        }
        if (friends.test(me, owner) || friends.test(owner, me)) {
            return "friend";
        }
        return protection == null ? null : protection.relationRefusal(me, owner);
    }

    /** Why this player may do nothing to a drone, or null if they may. */
    String droneRefusal(Player shooter, tw.sunlittown.ironroost.drone.DroneBodies.Tag drone, LivingEntity body, Location from,
                        Location at) {
        UUID me = shooter.getUniqueId();
        UUID owner = drone.owner();
        if (owner == null || owner.equals(me)) {
            return "own-drone";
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
        return null;
    }

    /** The animals the protection plugins' claims protect: the drones' animal group (animals, water mobs, bats). */
    static boolean claimable(LivingEntity target) {
        return target instanceof Animals || target instanceof WaterMob || target instanceof Ambient;
    }

    // ------------------------------------------------------------------ helpers

    private BulletWorld world() {
        return core.bulletWorld();
    }

    /** Who sees this shot, and where they see the muzzle; nobody when the gun shows nothing. */
    private List<Muzzle.View> views(Player p, GunHolder h, GunType type, Location eye, ShotEffects fx, ProjectileSpec spec) {
        if (!GunVisualEffects.trailEnabled(spec.trail()) && spec.look() != ProjectileSpec.Look.ITEM
                && !GunVisualEffects.hasActiveParticles(fx.shootParticles())) {
            return List.of();
        }
        boolean lefty = p.getMainHand() == org.bukkit.inventory.MainHand.LEFT;
        boolean pose = core.settings().aimPose();
        Muzzle.Hold hold = new Muzzle.Hold((h.hand() == Hand.OFF) == lefty ? 1 : -1, Math.max(1, h.shownZoom()),
                h.zooming() && !pose && core.settings().stateModels(), h.zooming() && pose);
        List<Player> others = Tracer.near(core.platform().onlinePlayers(), eye, eye.getDirection(), spec.range());
        others.removeIf(o -> o.getUniqueId().equals(p.getUniqueId()));
        return Muzzle.views(eye, fx.muzzle(), hold, p, others, world());
    }

    /**
     * Shows one straight line of a bullet that hits at once to everyone who sees it, at tick {@code due}. Returns the
     * ticks its tracer flies.
     */
    private int lines(World world, List<Muzzle.View> views, Vector end, Vector dir, String trail, long due, long tick) {
        int dots = activeShotImpactCount == GunVisualEffects.PELLET_BLOCK_IMPACT_COUNT ? 1 : Tracer.DOTS;
        int ticks = 0;
        for (Muzzle.View v : views) {
            if (due > tick && Tracer.color(trail) >= 0) {
                later.add(new Later(due, world, v, end, dir.clone(), trail, dots));
                ticks = Math.max(ticks, Tracer.ticks(end.distance(v.start())));
            } else {
                ticks = Math.max(ticks, GunVisualEffects.line(core.platform().visuals(), world, v, end, dir, trail, dots));
            }
        }
        return ticks;
    }

    /** The views with their start as a way from {@code origin}, for something that flies. */
    private static List<Muzzle.View> besides(List<Muzzle.View> views, Vector origin) {
        return views.stream().map(v -> v.from(v.start().clone().subtract(origin))).toList();
    }

    /** What flies as an entity is one thing for everyone: it starts midway between the places the views have. */
    private static Vector offset(List<Muzzle.View> besides) {
        Vector sum = new Vector();
        besides.forEach(v -> sum.add(v.start()));
        return besides.isEmpty() ? sum : sum.multiply(1.0 / besides.size());
    }

    private Vector offset(long bullet) {
        return offset(bulletViews.getOrDefault(bullet, List.of()));
    }

    /** Where something that flew {@code flown} blocks and started {@code offset} beside its path is drawn. */
    static Vector beside(Vector real, Vector offset, double flown) {
        return real.clone().add(offset.clone().multiply(Math.max(0, 1 - flown / JOINS_PATH)));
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
    /** A world is unloaded: its bullets vanish. */
    void worldUnloading(org.bukkit.World world) {
        flights.removeWorld(world, events);
        later.removeIf(l -> world.equals(l.world()));
    }

    void removeShooter(UUID shooter) {
        flights.removeShooter(shooter, events);
    }

    /** Ends what the players' guns were doing and removes every bullet (the plugin stops). */
    void stopAll() {
        bulletViews.clear();
        later.clear();
        flyingImpactsThisTick = 0;
        flights.clear(events);
        recent.clear();
    }
}
