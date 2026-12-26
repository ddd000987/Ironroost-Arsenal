package tw.sunlittown.ironroost.gun;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.combat.DamageResult;
import tw.sunlittown.ironroost.target.AirThreat;
import tw.sunlittown.ironroost.gun.damage.ShotDamage;
import tw.sunlittown.ironroost.gun.explode.BlockInfo;
import tw.sunlittown.ironroost.gun.explode.BlockSpot;
import tw.sunlittown.ironroost.gun.explode.ExplosionSpec;
import tw.sunlittown.ironroost.gun.explode.ExplosionWorld;
import tw.sunlittown.ironroost.gun.explode.Explosive;
import tw.sunlittown.ironroost.gun.explode.Guidance;
import tw.sunlittown.ironroost.gun.explode.ThrowSpec;
import tw.sunlittown.ironroost.gun.explode.Tumble;
import tw.sunlittown.ironroost.gun.projectile.BulletHit;
import tw.sunlittown.ironroost.gun.projectile.ProjectileSpec;
import tw.sunlittown.ironroost.hooks.ProtectionHooks;
import tw.sunlittown.turrets.platform.Motor;
import tw.sunlittown.turrets.platform.ProjectileLook;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * Explosions, thrown grenades and rockets: projectiles that carry an explosion fly here instead of with
 * the bullets; an explosion hurts the entities its shape reaches by their exposure, through the same protection rules
 * and damage path as bullets, in the name of the player who fired it; and, only when config.yml
 * {@code guns.block-damage} is true, it breaks the blocks every protection plugin lets that player build on (and that
 * the server's explode event leaves in), putting them back later if the gun says so. Rewritten from WeaponMechanics'
 * {@code Explosion}, {@code DamageHandler#tryUseExplosion} and {@code BlockDamage} (MIT, see NOTICE); no file was copied
 * whole. Main thread only.
 */
public final class GunExplosions {

    /** What a flying explosive knows; it is drawn {@code offset} beside its path at first ({@link Muzzle}). */
    record Throw(GunFiring.Shot shot, ExplosionSpec explosion, Vector offset) {

        Throw(GunFiring.Shot shot, ExplosionSpec explosion) {
            this(shot, explosion, new Vector());
        }
    }

    /** What one entity got from an explosion (tests, and the API events). */
    public record Hurt(LivingEntity target, double exposure, double damage, String refusal, DamageResult result) {
    }

    /** What one explosion came to. */
    public record Report(String gunType, Location at, List<Hurt> hurt, int blocksBroken, String blocksRefusal) {
    }

    private record Broken(long due, long order, World world, Object snapshot) {
    }

    /** An explosive whose fuse ran out, waiting for its turn when more than {@link #BLASTS_PER_TICK} go off at once. */
    private record Blast(Explosive<Throw> explosive, Vector at) {
    }

    /**
     * At most this many explosions in one tick: an airstrike wave or a burst of explosive pellets would otherwise
     * do all their entity searches, exposure rays and block breaking in the same tick; the rest go off in the next ticks.
     */
    static final int BLASTS_PER_TICK = 8;

    /** A broken block whose chunk isn't loaded when it is due is tried again this many ticks later. */
    static final long REGENERATE_RETRY_TICKS = 100;

    /** Ticks a blast lights up what is around it, about ({@code muzzle-light} STEADY). */
    private static final int LIGHT_TICKS = 3;

    /**
     * At most this many blocks of one explosion's shape are looked at, the ones nearest its centre; a shape the
     * gun file makes bigger than that loses its outer edge.
     */
    static final int MAX_BLOCKS = 20_000;

    /** A wave of airstrike bombs still to drop. */
    private record Wave(long due, GunFiring.Shot shot, ExplosionSpec marker, World world, Vector center) {
    }

    private final GunsCore core;
    private final RandomGenerator random;
    private final List<Explosive<Throw>> flying = new ArrayList<>();
    private final PriorityQueue<Broken> regenerate = new PriorityQueue<>(
            Comparator.comparingLong(Broken::due).thenComparingLong(Broken::order));
    /** How the thrown weapons in the air or lying about are turned, by the id of their explosive. */
    private final Map<Long, Tumble> tumbles = new HashMap<>();
    private final List<Report> recent = new ArrayList<>();
    private final List<Wave> waves = new ArrayList<>();
    private final java.util.ArrayDeque<Blast> blasts = new java.util.ArrayDeque<>();
    private boolean blockDamage;
    private long order;
    private long now;

    GunExplosions(GunsCore core, RandomGenerator random) {
        this.core = core;
        this.random = random;
    }

    /** config.yml {@code guns.block-damage} (user decision D5: off by default). */
    void apply(boolean blockDamage) {
        this.blockDamage = blockDamage;
    }

    public boolean blockDamage() {
        return blockDamage;
    }

    /** Grenades and rockets in the air or lying about. */
    public List<Explosive<?>> flying() {
        return List.copyOf(flying);
    }

    /** Those that fly (not the ones lying about), for guns that shoot them down. */
    public void each(java.util.function.Consumer<AirThreat> to) {
        for (Explosive<Throw> e : flying) {
            if (!e.resting() && !e.rolling()) {
                to.accept(new Threat(e));
            }
        }
    }

    private final class Threat implements AirThreat {
        private final Explosive<Throw> e;

        Threat(Explosive<Throw> e) {
            this.e = e;
        }

        public Kind kind() {
            return e.shot().explosion().pulse().enabled() ? Kind.EMP : e.guidance() != null ? Kind.MISSILE : Kind.ROCKET;
        }


        public Object key() { return e; }
        public UUID owner() { return e.shooter(); }
        public Location at() { return e.position().toLocation(e.world()); }

        public boolean comesNear(Location place, double radius) {
            return e.guidance() != null && e.guidance().aim().distance(place.toVector()) <= radius
                    || AirThreat.passes(at(), e.motion(), e.gravityPerTick(), 1, place, radius);
        }

        public void shotDown() {
            if (flying.remove(e)) {
                hide(e);
            }
        }
    }

    /** How many grenades and rockets are in the air or lying about (without copying them; checked on every shot). */
    public int flyingCount() {
        return flying.size();
    }

    /** Explosions whose fuse ran out, waiting for their turn. */
    int blastsWaiting() {
        return blasts.size();
    }

    /** Broken blocks waiting to come back. */
    public int waitingToRegenerate() {
        return regenerate.size();
    }

    /** The explosions of the last ticks, newest last (kept for 16). */
    public List<Report> recent() {
        return List.copyOf(recent);
    }

    // ------------------------------------------------------------------ launching

    /**
     * Sends off a grenade or rocket of {@code type} from {@code eye} along {@code dir}. A fuse set to start on the throw
     * is lit at once; {@code guidance} steers a missile (null = none). False if the server's projectile limit is reached (nothing is fired then).
     */
    boolean launch(Player p, GunType type, ExplosionSpec explosion, GunFiring.Shot shot, Location eye, Vector dir,
                   Vector offset, int limit, int bulletsFlying, Guidance guidance) {
        if (flying.size() + bulletsFlying >= limit) {
            return false;
        }
        ProjectileSpec spec = type.shoot().fire().projectile();
        ThrowSpec flight = flight(type);
        Explosive<Throw> e = new Explosive<>(core.firing().flights().nextId(), eye.getWorld(), p.getUniqueId(),
                eye.toVector(), dir, spec, flight, new Throw(shot, explosion, offset));
        if (explosion.detonation().on(ExplosionSpec.Trigger.SPAWN)) {
            e.light(explosion.detonation().delayTicks());
        }
        e.guide(guidance);
        add(e, spec, type, guidance == null ? ProjectileLook.ROCKET : ProjectileLook.GUIDED);
        return true;
    }

    /**
     * Puts an explosive in the air and shows it as its projectile says: as the {@code type} itself, or as an item with
     * the pack's {@code look} if it is still that look's own item.
     */
    private void add(Explosive<Throw> e, ProjectileSpec spec, GunType type, ProjectileLook look) {
        flying.add(e);
        switch (spec.look()) {
            case GUN -> {
                Tumble t = new Tumble(e.id(), e.motion(), Tumble.radius(type.id()), !flight(type).sticky());
                tumbles.put(e.id(), t);
                core.port().showBulletItem(e.id(), e.world(), e.position(), core.newItem(type), t.turn(), t.radius());
            }
            case ITEM -> {
                core.port().showBullet(e.id(), e.world(),
                        GunFiring.beside(e.position(), e.shot().offset(), 0), e.motion(), spec.lookItem(),
                        look.unlessChanged(spec.lookItem(), null));
                if (Motor.is(spec.trail())) {
                    core.port().burnBullet(e.id());
                }
            }
            case NONE -> { }
        }
    }

    private void hide(Explosive<Throw> e) {
        tumbles.remove(e.id());
        core.port().hideBullet(e.id());
    }

    /** Airstrike waves still to come. */
    public int wavesWaiting() {
        return waves.size();
    }

    static ThrowSpec flight(GunType type) {
        ThrowSpec t = type == null ? null : type.part(ThrowSpec.class); // null: its file was removed while it flew
        return t == null ? ThrowSpec.NONE : t;
    }

    static ExplosionSpec explosion(GunType type) {
        ExplosionSpec e = type == null ? null : type.part(ExplosionSpec.class);
        return e == null ? ExplosionSpec.NONE : e;
    }

    // ------------------------------------------------------------------ the clock

    /** One tick: explosives move, fuses burn, and broken blocks whose time has come are put back. */
    void tick(long now) {
        this.now = now;
        // a copy: a direct hit may get its shooter kicked, which takes their explosives off the list while it is walked
        for (Explosive<Throw> e : List.copyOf(flying)) {
            if (!flying.contains(e)) {
                continue; // removed meanwhile
            }
            boolean lay = e.resting() && e.stuckTo() == null;
            Guidance guided = e.guidance();
            boolean lit = guided != null && guided.lit();
            Vector from = e.position();
            Vector before = e.motion();
            Explosive.Event event;
            try {
                event = e.tick(core.bulletWorld());
            } catch (RuntimeException ex) {
                event = Explosive.Event.GONE;
            }
            if (guided != null) {
                if (event == Explosive.Event.GONE) {
                    event = Explosive.Event.BLAST; // out of fuel
                }
                burn(e, from, before, !lit && guided.lit());
            } else if (event == Explosive.Event.NONE && Motor.is(trail(e))) {
                Motor.smoke(core.platform().visuals(), GunFiring.beside(e.position(), e.shot().offset(), e.travelled())
                        .toLocation(e.world()), e.position().subtract(from), before, e.travelled());
            }
            ExplosionSpec.Detonation d = e.shot().explosion().detonation();
            switch (event) {
                case NONE -> { }
                case BLOCK -> {
                    if (d.on(ExplosionSpec.Trigger.BLOCK)) {
                        GunFiring.Shot shot = e.shot().shot();
                        if (!flight(core.registry().get(shot.gunType())).consumeItem()) { // a rocket, nothing thrown or dropped
                            core.firing().hitTurret(shot, e.lastHit(), e.motion());
                        }
                        e.stop();
                        e.light(d.delayTicks());
                    }
                }
                case ENTITY -> {
                    BulletHit hit = e.lastHit();
                    // a direct hit hurts as a bullet would (the rocket's damage.base), then the fuse is lit; a gun with
                    // no direct damage (a sticky grenade sticks to them) hurts only with its blast
                    if (e.shot().shot().damage().base() > 0) {
                        core.firing().land(e.shot().shot(), hit, e.travelled(), e.motion().lengthSquared() > 0
                                ? e.motion() : hit.point().clone().subtract(e.shot().shot().origin()));
                    }
                    if (!flying.contains(e)) {
                        continue; // the hit removed it: it vanishes without going off
                    }
                    if (d.on(ExplosionSpec.Trigger.ENTITY)) {
                        e.light(d.delayTicks());
                    }
                }
                case BLAST -> {
                    flying.remove(e);
                    hide(e);
                    blasts.add(new Blast(e, e.position()));
                    continue;
                }
                case GONE, LOST -> {
                    flying.remove(e);
                    hide(e);
                    continue;
                }
            }
            Tumble tumble = tumbles.get(e.id());
            if (tumble != null && tumble.step(e.motion(), event == Explosive.Event.BLOCK, e.rolling(), e.resting())) {
                core.port().turnBullet(e.id(), tumble.turn());
            }
            if (lay) {
                continue; // it is shown there already
            }
            core.port().moveBullet(e.id(), event == Explosive.Event.NONE && !e.resting()
                    ? GunFiring.beside(e.position(), e.shot().offset(), e.travelled()) : e.position());
        }
        for (int n = 0; n < BLASTS_PER_TICK && !blasts.isEmpty(); n++) {
            Blast b = blasts.poll();
            goOff(b.explosive(), b.at());
        }
        dropWaves(now);
        while (!regenerate.isEmpty() && regenerate.peek().due() <= now) {
            Broken b = regenerate.poll();
            if (!loaded(b)) {
                // its chunk was unloaded meanwhile: putting it back now would load the chunk from disk
                regenerate.add(new Broken(now + REGENERATE_RETRY_TICKS, b.order(), b.world(), b.snapshot()));
                continue;
            }
            restore(b);
        }
    }

    private String trail(Explosive<Throw> e) {
        GunType type = core.registry().get(e.shot().shot().gunType());
        return type == null ? "" : type.shoot().fire().projectile().trail();
    }

    /** What is seen and heard of a guided missile's motor on this tick: nothing but a wisp of smoke until it lights. */
    private void burn(Explosive<Throw> e, Vector from, Vector before, boolean lights) {
        var visuals = core.platform().visuals();
        Location at = GunFiring.beside(e.position(), e.shot().offset(), e.travelled()).toLocation(e.world());
        if (!e.guidance().lit()) {
            visuals.farParticle(at, "WHITE_SMOKE", 1, 0.02);
            return;
        }
        if (lights) {
            GunType type = core.registry().get(e.shot().shot().gunType());
            GuidedSpec spec = type == null ? null : GuidedSpec.of(type);
            if (spec != null) {
                core.sounds().sound(type, "ignite", at, spec.sounds().get("ignite"));
            }
            core.port().burnBullet(e.id());
            visuals.farParticle(at, "LARGE_SMOKE", 8, 0.15);
            visuals.light(UUID.randomUUID(), at, 14, LIGHT_TICKS);
        }
        Motor.smoke(visuals, at, e.position().subtract(from), before, e.travelled());
    }

    private boolean loaded(Broken b) {
        try {
            return core.port().blockLoaded(b.snapshot());
        } catch (RuntimeException e) {
            return true; // putting it back says what is wrong
        }
    }

    // ------------------------------------------------------------------ bomblets and airstrikes

    /**
     * An explosive's fuse ran out: an airstrike marker calls in its bombs instead of exploding; anything else explodes,
     * and a cluster grenade then throws out its bomblets.
     */
    private void goOff(Explosive<Throw> e, Vector at) {
        GunFiring.Shot shot = e.shot().shot();
        ExplosionSpec ex = e.shot().explosion();
        if (ex.airstrike().enabled()) {
            callAirstrike(shot, ex, e.world(), at);
            return;
        }
        Report r = explode(shot, ex, e.world(), at);
        if (ex.cluster().enabled() && !"no-shooter".equals(r.blocksRefusal())) {
            throwBomblets(shot, ex, e.world(), at);
        }
    }

    /**
     * The bomblets of a cluster grenade (WeaponMechanics' {@code ClusterBomb}): they fly off upwards, spread
     * evenly all around, each with its own fuse. A thrown weapon's look like the small charges in it. They count
     * against the server's projectile limit like anything else in the air: the ones there's no room for are never
     * thrown (fewer, never more).
     */
    private void throwBomblets(GunFiring.Shot shot, ExplosionSpec ex, World world, Vector at) {
        GunType type = core.registry().get(shot.gunType());
        if (type == null) {
            return;
        }
        ExplosionSpec.Cluster c = ex.cluster();
        ExplosionSpec child = ex.bomblet();
        ProjectileSpec spec = type.shoot().fire().projectile().withSpeed(c.speed());
        boolean thrown = spec.look() == ProjectileSpec.Look.GUN;
        if (thrown) {
            spec = spec.shownAs(ProjectileLook.BOMBLET.item());
        }
        ThrowSpec flight = flight(type);
        ThrowSpec childFlight = new ThrowSpec(false, 1, false, flight.bounce(), false);
        int limit = core.firing().settings().maxProjectiles();
        Vector start = at.clone().add(new Vector(0, 0.2, 0));
        double turn = random.nextDouble();
        for (int i = 0; i < c.count(); i++) {
            if (flying.size() + core.firing().flights().flying() >= limit) {
                return;
            }
            // each in its own share of the circle, up to a quarter of a share off its middle, and never straight up
            double angle = (turn + i + (random.nextDouble() - 0.5) * 0.5) * Math.PI * 2 / c.count();
            double up = 0.4 + random.nextDouble() * 0.45;
            double side = Math.sqrt(1 - up * up);
            Vector dir = new Vector(Math.cos(angle) * side, up, Math.sin(angle) * side);
            Explosive<Throw> b = new Explosive<>(core.firing().flights().nextId(), world, shot.shooter(), start, dir, spec,
                    childFlight, new Throw(shot, child));
            b.light(child.detonation().delayTicks());
            add(b, spec, type, thrown ? ProjectileLook.BOMBLET : ProjectileLook.ROCKET);
        }
    }

    /** An airstrike marker went off: the planes are called in, their waves drop later ({@link #dropWaves}). */
    private void callAirstrike(GunFiring.Shot shot, ExplosionSpec ex, World world, Vector at) {
        ExplosionSpec.Airstrike a = ex.airstrike();
        Location where = at.toLocation(world);
        for (ShotEffects.Particle p : a.particles()) {
            core.platform().visuals().farParticle(where, p.name(), p.count(), p.spread());
        }
        GunType type = core.registry().get(shot.gunType());
        if (type != null) {
            AirstrikeEffects fx = type.part(AirstrikeEffects.class);
            core.sounds().sound(type, "airstrike", where, fx == null ? List.of() : fx.sounds());
        }
        for (int layer = 0; layer < a.layers(); layer++) {
            waves.add(new Wave(now + a.delayTicks() + (long) layer * a.ticksBetweenLayers(), shot, ex, world, at.clone()));
        }
    }

    /**
     * Drops the airstrike waves whose time has come: bombs start {@code height} blocks above the marker, spread around
     * it, fall straight down and go off where they land. A shooter who left by then has no airstrike any more (their
     * waves are dropped in {@link #removeShooter}). The server's projectile limit holds here too.
     */
    private void dropWaves(long now) {
        if (waves.isEmpty()) {
            return;
        }
        List<Wave> due = new ArrayList<>();
        waves.removeIf(w -> w.due() <= now && due.add(w));
        int limit = core.firing().settings().maxProjectiles();
        for (Wave w : due) {
            ExplosionSpec.Airstrike a = w.marker().airstrike();
            ExplosionSpec bomb = w.marker().bomb();
            ProjectileSpec spec = new ProjectileSpec(a.fallSpeed(), 9.8, 1.0, 0.3, a.height() + 64, 20 * 30, "",
                    ProjectileSpec.Look.ITEM, ProjectileLook.AIRSTRIKE.item());
            for (int i = 0; i < a.bombs(); i++) {
                if (flying.size() + core.firing().flights().flying() >= limit) {
                    break;
                }
                double angle = random.nextDouble() * Math.PI * 2;
                double r = a.radius() * Math.sqrt(random.nextDouble());
                Vector start = w.center().clone().add(new Vector(Math.cos(angle) * r, a.height(), Math.sin(angle) * r));
                Explosive<Throw> b = new Explosive<>(core.firing().flights().nextId(), w.world(), w.shot().shooter(), start,
                        new Vector(0, -1, 0), spec, ThrowSpec.NONE, new Throw(w.shot(), bomb));
                add(b, spec, null, ProjectileLook.AIRSTRIKE);
            }
        }
    }

    /** Puts one block back; a block that can't be put back (its world is gone) never stops the others. */
    private void restore(Broken b) {
        try {
            core.port().restoreBlock(b.snapshot());
        } catch (RuntimeException e) {
            core.platform().logger().warning("A block broken by a gun explosion could not be put back: " + e);
        }
    }

    /**
     * A bullet of a gun with an explosion hit something ({@code hit}, already dealt as a bullet hit): it goes off now or
     * after its delay, as its detonation says. Used for guns whose shots hit at once.
     */
    void impact(GunFiring.Shot shot, BulletHit hit) {
        GunType type = core.registry().get(shot.gunType());
        ExplosionSpec ex = explosion(type);
        if (!ex.enabled()) {
            return;
        }
        ExplosionSpec.Trigger t = hit.isEntity() ? ExplosionSpec.Trigger.ENTITY : ExplosionSpec.Trigger.BLOCK;
        if (!ex.detonation().on(t)) {
            return;
        }
        if (flying.size() + core.firing().flights().flying() >= core.firing().settings().maxProjectiles()) {
            return; // the server's projectile limit holds for explosive shots that hit at once too
        }
        // waits in place like a stopped projectile, so the delay is counted on the same clock
        Explosive<Throw> e = new Explosive<>(core.firing().flights().nextId(), shot.world(), shot.shooter(),
                hit.point(), new Vector(0, 1, 0), type.shoot().fire().projectile(), ThrowSpec.NONE, new Throw(shot, ex));
        e.stop();
        e.light(ex.detonation().delayTicks());
        flying.add(e);
    }

    /** Removes the explosives a player sent off (they left): they vanish without going off. */
    void removeShooter(UUID shooter) {
        waves.removeIf(w -> w.shot().shooter().equals(shooter));
        blasts.removeIf(b -> b.explosive().shooter().equals(shooter));
        flying.removeIf(e -> {
            if (e.shooter().equals(shooter)) {
                hide(e);
                return true;
            }
            return false;
        });
    }

    /**
     * The plugin stops or guns are switched off: explosives vanish without going off, and every broken block waiting to
     * come back is put back now (so a restart never leaves a crater that was meant to regenerate).
     */
    void stopAll() {
        for (Explosive<Throw> e : flying) {
            hide(e);
        }
        flying.clear();
        waves.clear();
        blasts.clear();
        restoreAll();
        recent.clear();
    }

    /** Puts every waiting block back now. */
    public void restoreAll() {
        while (!regenerate.isEmpty()) {
            restore(regenerate.poll());
        }
    }

    /**
     * A world is unloaded: its blocks waiting to come back are put back now (while it can still be written), and the
     * grenades and rockets in it vanish without going off.
     */
    public void worldUnloading(World world) {
        if (world == null) {
            return;
        }
        List<Broken> mine = new ArrayList<>();
        regenerate.removeIf(b -> world.equals(b.world()) && mine.add(b));
        mine.sort(Comparator.comparingLong(Broken::due).thenComparingLong(Broken::order));
        mine.forEach(this::restore);
        waves.removeIf(w -> world.equals(w.world()));
        blasts.removeIf(b -> world.equals(b.explosive().world()));
        flying.removeIf(e -> {
            if (world.equals(e.world())) {
                hide(e);
                return true;
            }
            return false;
        });
    }

    // ------------------------------------------------------------------ the explosion

    /**
     * An explosion of {@code shot}'s gun at {@code at}: the look and sound, then the entities its shape reaches are hurt
     * by their exposure, then (if allowed) the blocks. A shooter who left or died deals nothing: without them the
     * protection plugins and the server's own PvP rules could not see whose it was.
     */
    public Report explode(GunFiring.Shot shot, ExplosionSpec ex, World world, Vector at) {
        Location where = at.toLocation(world);
        GunType type = core.registry().get(shot.gunType());
        for (ShotEffects.Particle p : ex.particles()) {
            core.platform().visuals().farParticle(where, p.name(), p.count(), p.spread());
        }
        if (ex.light() > 0) {
            core.platform().visuals().light(java.util.UUID.randomUUID(), where, ex.light(), LIGHT_TICKS);
        }
        if (ex.pulse().enabled()) {
            core.platform().visuals().wave(where.clone().add(0, 0.3, 0), ex.shape().maxDistance());
        }
        double accentDamage = ex.damage() > 0 ? ex.damage() : shot.damage().base();
        GunVisualEffects.explosionAccent(GunVisualEffects.emitter(core.platform().visuals()), where, ex, accentDamage);
        if (type != null) {
            core.sounds().sound(type, "explode", where, ex.explodeSounds());
        } else {
            for (ShotEffects.Sound s : ex.explodeSounds()) {
                core.platform().visuals().sound(where, s.name(), s.volume(), s.pitch());
            }
        }
        Player shooter = core.platform().player(shot.shooter());
        if (shooter == null || !shooter.isValid()) {
            return report(new Report(shot.gunType(), where, List.of(), 0, "no-shooter"));
        }
        ExplosionWorld in = core.port().explosionWorld();
        List<LivingEntity> reached = ex.shape().entities(world, at, in);
        Map<LivingEntity, Double> exposures = ex.exposure().map(world, at, ex.shape(), reached, in);
        double base = ex.damage() > 0 ? ex.damage() : shot.damage().base();
        List<Hurt> hurt = new ArrayList<>();
        // where it was fired from counts for the no-PvP areas too, as for a bullet: a grenade thrown out of a safe area
        // hurts nobody, wherever it lands
        Location from = shot.origin() == null ? where : shot.origin().toLocation(world);
        for (Map.Entry<LivingEntity, Double> en : exposures.entrySet()) {
            hurt.add(hurt(shooter, shot.gunType(), ex, from, where, en.getKey(), en.getValue(), base));
        }
        if (ex.pulse().enabled()) {
            core.pulses().goOff(shooter, ex, from, where);
        }
        if (ex.sight().enabled()) {
            dazzle(shooter, ex, from, where, in);
        }
        if (base > 0) {
            core.turretBlast(shooter, where, ex.turretDamage()); // turrets nearby lose health as in any explosion, in the shooter's name
        }
        int broken = 0;
        String refusal = null;
        if (!blockDamage) {
            refusal = "block-damage-off";
        } else if (!ex.blocks().enabled()) {
            refusal = "gun-breaks-no-blocks";
        } else {
            broken = breakBlocks(shooter, ex, world, at, in);
        }
        return report(new Report(shot.gunType(), where, List.copyOf(hurt), broken, refusal));
    }

    private Hurt hurt(Player shooter, String gunType, ExplosionSpec ex, Location from, Location where, LivingEntity target,
                      double exposure, double base) {
        tw.sunlittown.ironroost.gun.GunFiring firing = core.firing();
        tw.sunlittown.ironroost.drone.DroneBodies.Tag drone = core.droneTag(target);
        if (drone != null) {
            // a drone body in the blast: one hit on the drone if the blast reaches it at all
            if (exposure <= 0) {
                return new Hurt(target, exposure, 0, "not-exposed", DamageResult.NONE);
            }
            int dazed = (int) Math.round(ex.daze().drones() * Math.min(1, exposure));
            if (dazed > 0 && firing.droneRefusal(shooter, drone, target, from, where) == null) {
                core.droneHits().daze(drone, dazed);
            }
            core.pulses().reach(shooter, ex.pulse(), drone, target, from, where);
            String no = firing.droneHit(shooter, gunType, base * exposure, drone, target, from, where, true, false);
            return new Hurt(target, exposure, no == null ? base * exposure : 0, no, DamageResult.NONE);
        }
        boolean self = target.getUniqueId().equals(shooter.getUniqueId());
        if (self && ex.ownerImmune()) {
            return new Hurt(target, exposure, 0, "owner-immune", DamageResult.NONE);
        }
        // the shooter's own blast may hurt them (unless owner-immune); everyone else goes through the protection rules:
        // no-PvP areas where the blast is and where they stand, friendly fire, claimed animals
        String refusal = self ? null : core.firing().refusal(shooter, target, from, where);
        boolean kills = !self && ex.pulse().kills(target);
        if (kills && refusal == null && !(target instanceof org.bukkit.entity.Enemy) && core.turrets().protection() != null) {
            refusal = core.turrets().protection().animalRefusal(shooter.getUniqueId(), target); // an allay is no "animal" to refusal()
        }
        if (refusal != null) {
            return new Hurt(target, exposure, 0, refusal, DamageResult.NONE);
        }
        double scale = core.damageScale(gunType, target);
        if (base <= 0 && !kills || scale == 0) {
            // a blast that does no damage at all (a flashbang, or damage-scale 0): only its effects, where the protection
            // rules let this player hurt this target, by how much of the blast reached them
            if (exposure > 0) {
                giveEffects(ex, target, exposure);
            }
            return new Hurt(target, exposure, 0, null, DamageResult.NONE);
        }
        double amount = (kills ? Pulses.DEADLY : base * exposure) * scale;
        if (amount > 0) {
            var event = core.platform().callEvent(new tw.sunlittown.ironroost.api.event.GunHitEvent(shooter, gunType, target,
                    amount, "explosion", true));
            if (event.isCancelled()) {
                return new Hurt(target, exposure, 0, "cancelled", DamageResult.CANCELLED); // another plugin said no
            }
            amount = event.damage();
        }
        GunPort port = core.port();
        port.clearHurtCooldown(target);
        double dealt = amount;
        DamageResult r = ShotDamage.run(new ShotDamage.Source(shooter.getUniqueId(), gunType),
                () -> core.platform().damager().damageBy(target, dealt, shooter, where, ex.damageType()));
        if (r.outcome() == tw.sunlittown.ironroost.combat.DamageOutcome.KILLED) {
            core.platform().callEvent(new tw.sunlittown.ironroost.api.event.GunKillEvent(shooter, gunType, target, true));
        }
        if (r.landed()) {
            port.clearHurtCooldown(target);
            if (ex.knockback() > 0) {
                Vector away = target.getLocation().toVector().subtract(where.toVector());
                if (away.lengthSquared() > 1e-9) {
                    port.push(target, away.normalize().multiply(exposure * ex.knockback()));
                }
            }
            if (ex.fireTicks() > 0) {
                port.setFire(target, ex.fireTicks());
            }
            if (exposure > 0) {
                giveEffects(ex, target, exposure);
            }
        }
        return new Hurt(target, exposure, amount, null, r);
    }

    /** The blast's effects and its daze, each for the share of its time that the target's exposure is. */
    private void giveEffects(ExplosionSpec ex, LivingEntity target, double exposure) {
        if (ex.daze().spares(target)) {
            return;
        }
        core.daze().daze(target, (int) Math.round(ex.daze().ticks() * Math.min(1, exposure)));
        for (tw.sunlittown.ironroost.gun.EffectSpec fx : ex.effects()) {
            (ex.fade() ? fx.scaled(exposure) : fx).give(core.port(), target);
        }
    }

    /** The effects of having seen it, by the rules for whom the shooter may hurt; their own flash counts too. */
    private void dazzle(Player shooter, ExplosionSpec ex, Location from, Location where, ExplosionWorld in) {
        Vector at = where.toVector();
        for (LivingEntity e : in.nearby(where.getWorld(), at, ex.sight().range() + 2)) {
            if (!(e instanceof Player p) || p.isDead()) {
                continue;
            }
            boolean self = p.getUniqueId().equals(shooter.getUniqueId());
            Location eye = self && ex.ownerImmune() ? null : core.port().eye(p);
            if (eye != null && ex.sight().seen(eye, at, in)
                    && (self || core.firing().refusal(shooter, p, from, where) == null)) {
                ex.sight().effects().forEach(fx -> fx.give(core.port(), p));
            }
        }
    }

    /**
     * Breaks the blocks of the shape that the gun may break, that every protection plugin lets the shooter build on and
     * that the server's explode event leaves in: thin blocks first, then solid ones; with regeneration, solid blocks come
     * back first (lowest layer first, the outside of each layer first) and the thin ones after them, as WeaponMechanics
     * does. Containers and unbreakable blocks are never touched.
     */
    private int breakBlocks(Player shooter, ExplosionSpec ex, World world, Vector at, ExplosionWorld in) {
        ExplosionSpec.BlockDamage rules = ex.blocks();
        ProtectionHooks protection = core.turrets().protection();
        List<BlockSpot> wanted = new ArrayList<>();
        Map<BlockSpot, BlockInfo> infos = new java.util.HashMap<>();
        for (BlockSpot b : nearest(ex.shape().blocks(world, at, in, random), at, MAX_BLOCKS)) {
            BlockInfo info = in.block(world, b.x(), b.y(), b.z());
            if (info.empty() || info.liquid() || info.kept() || !rules.breaks(info.material())) {
                continue;
            }
            if (protection != null && protection.buildRefusal(shooter.getUniqueId(),
                    new Location(world, b.x() + 0.5, b.y() + 0.5, b.z() + 0.5)) != null) {
                continue;
            }
            wanted.add(b);
            infos.put(b, info);
        }
        if (wanted.isEmpty()) {
            return 0;
        }
        List<BlockSpot> allowed = core.port().explodeEvent(shooter, world, at, wanted);
        if (allowed == null || allowed.isEmpty()) {
            return 0;
        }
        List<BlockSpot> thin = new ArrayList<>(), solid = new ArrayList<>();
        for (BlockSpot b : allowed) {
            BlockInfo info = infos.get(b);
            if (info == null) {
                continue; // another plugin added a block: only the ones checked above are broken
            }
            (info.solid() ? solid : thin).add(b);
        }
        int ox = (int) Math.floor(at.getX()), oy = (int) Math.floor(at.getY()), oz = (int) Math.floor(at.getZ());
        solid.sort(Comparator.comparingInt(BlockSpot::y).thenComparing(
                Comparator.comparingInt((BlockSpot b) -> sq(b.x() - ox) + sq(b.y() - oy) + sq(b.z() - oz)).reversed()));
        boolean regen = rules.regenerates();
        int broken = 0;
        long start = now + rules.regenerateAfter();
        long thinAt = start + (long) Math.ceil((double) solid.size() / rules.blocksPerStep()) * rules.ticksPerStep();
        for (BlockSpot b : thin) {
            if (breakOne(world, b, regen, rules, thinAt)) {
                broken++;
            }
        }
        for (int i = 0; i < solid.size(); i++) {
            long due = start + (long) (i / rules.blocksPerStep()) * rules.ticksPerStep();
            if (breakOne(world, solid.get(i), regen, rules, due)) {
                broken++;
            }
        }
        return broken;
    }

    private boolean breakOne(World world, BlockSpot b, boolean regen, ExplosionSpec.BlockDamage rules, long due) {
        boolean drop = !regen && rules.dropChance() > 0 && random.nextDouble() < rules.dropChance();
        Object snapshot = core.port().breakBlock(world, b, regen, drop);
        if (snapshot == null) {
            return false;
        }
        if (regen) {
            regenerate.add(new Broken(due, order++, world, snapshot));
        }
        return true;
    }

    /** The {@code max} blocks nearest {@code at}, or all of them when there are no more than that. */
    static List<BlockSpot> nearest(List<BlockSpot> blocks, Vector at, int max) {
        if (blocks.size() <= max) {
            return blocks;
        }
        double ox = at.getX() - 0.5, oy = at.getY() - 0.5, oz = at.getZ() - 0.5;
        List<BlockSpot> sorted = new ArrayList<>(blocks);
        sorted.sort(Comparator.comparingDouble((BlockSpot b) ->
                (b.x() - ox) * (b.x() - ox) + (b.y() - oy) * (b.y() - oy) + (b.z() - oz) * (b.z() - oz)));
        return sorted.subList(0, max);
    }

    private static int sq(int a) {
        return a * a;
    }

    private Report report(Report r) {
        recent.add(r);
        if (recent.size() > 16) {
            recent.removeFirst();
        }
        return r;
    }
}
