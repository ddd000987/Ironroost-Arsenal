package tw.sunlittown.ironroost.gun;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.combat.DamageResult;
import tw.sunlittown.ironroost.gun.explode.BlockInfo;
import tw.sunlittown.ironroost.gun.explode.BlockSpot;
import tw.sunlittown.ironroost.gun.explode.ExplosionSpec;
import tw.sunlittown.ironroost.gun.explode.ExplosionWorld;
import tw.sunlittown.ironroost.gun.explode.Explosive;
import tw.sunlittown.ironroost.gun.explode.ThrowSpec;
import tw.sunlittown.ironroost.gun.projectile.BulletHit;
import tw.sunlittown.ironroost.gun.projectile.ProjectileSpec;
import tw.sunlittown.ironroost.hooks.ProtectionHooks;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * Explosions, thrown grenades and rockets (G05, plan 5.3): projectiles that carry an explosion fly here instead of with
 * the bullets; an explosion hurts the entities its shape reaches by their exposure, through the same protection rules
 * and damage path as bullets, in the name of the player who fired it; and, only when config.yml
 * {@code guns.block-damage} is true, it breaks the blocks every protection plugin lets that player build on (and that
 * the server's explode event leaves in), putting them back later if the gun says so. Rewritten from WeaponMechanics'
 * {@code Explosion}, {@code DamageHandler#tryUseExplosion} and {@code BlockDamage} (MIT, see NOTICE); no file was copied
 * whole. Main thread only.
 */
public final class GunExplosions {

    /** What a flying explosive knows. */
    record Throw(GunFiring.Shot shot, ExplosionSpec explosion) {
    }

    /** What one entity got from an explosion (tests, and the API events of G06). */
    public record Hurt(LivingEntity target, double exposure, double damage, String refusal, DamageResult result) {
    }

    /** What one explosion came to. */
    public record Report(String gunType, Location at, List<Hurt> hurt, int blocksBroken, String blocksRefusal) {
    }

    private record Broken(long due, long order, World world, Object snapshot) {
    }

    private final GunsCore core;
    private final RandomGenerator random;
    private final List<Explosive<Throw>> flying = new ArrayList<>();
    private final PriorityQueue<Broken> regenerate = new PriorityQueue<>(
            Comparator.comparingLong(Broken::due).thenComparingLong(Broken::order));
    private final List<Report> recent = new ArrayList<>();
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
     * is lit at once. False if the server's projectile limit is reached (nothing is fired then).
     */
    boolean launch(Player p, GunType type, ExplosionSpec explosion, GunFiring.Shot shot, Location eye, Vector dir,
                   int limit, int bulletsFlying) {
        if (flying.size() + bulletsFlying >= limit) {
            return false;
        }
        ProjectileSpec spec = type.shoot().fire().projectile();
        ThrowSpec flight = flight(type);
        Explosive<Throw> e = new Explosive<>(core.firing().flights().nextId(), eye.getWorld(), p.getUniqueId(),
                eye.toVector(), dir, spec, flight, new Throw(shot, explosion));
        if (explosion.detonation().on(ExplosionSpec.Trigger.SPAWN)) {
            e.light(explosion.detonation().delayTicks());
        }
        flying.add(e);
        switch (spec.look()) {
            case GUN -> core.port().showBulletItem(e.id(), e.world(), e.position(), core.newItem(type));
            case ITEM -> core.port().showBullet(e.id(), e.world(), e.position(), spec.lookItem());
            case NONE -> { }
        }
        return true;
    }

    static ThrowSpec flight(GunType type) {
        ThrowSpec t = type.part(ThrowSpec.class);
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
        Iterator<Explosive<Throw>> it = flying.iterator();
        List<Runnable> after = new ArrayList<>();
        while (it.hasNext()) {
            Explosive<Throw> e = it.next();
            Explosive.Event event;
            try {
                event = e.tick(core.port().bulletWorld());
            } catch (RuntimeException ex) {
                event = Explosive.Event.GONE;
            }
            ExplosionSpec.Detonation d = e.shot().explosion().detonation();
            switch (event) {
                case NONE -> { }
                case BLOCK -> {
                    if (d.on(ExplosionSpec.Trigger.BLOCK)) {
                        e.stop();
                        e.light(d.delayTicks());
                    }
                }
                case ENTITY -> {
                    BulletHit hit = e.lastHit();
                    // a direct hit hurts as a bullet would (the rocket's damage.base), then the fuse is lit
                    core.firing().land(e.shot().shot(), hit, e.travelled(), e.motion().lengthSquared() > 0
                            ? e.motion() : hit.point().clone().subtract(e.shot().shot().origin()));
                    if (d.on(ExplosionSpec.Trigger.ENTITY)) {
                        e.light(d.delayTicks());
                    }
                }
                case BLAST -> {
                    it.remove();
                    core.port().hideBullet(e.id());
                    Vector at = e.position();
                    after.add(() -> explode(e.shot().shot(), e.shot().explosion(), e.world(), at));
                    continue;
                }
                case GONE -> {
                    it.remove();
                    core.port().hideBullet(e.id());
                    continue;
                }
            }
            core.port().moveBullet(e.id(), e.position());
        }
        after.forEach(Runnable::run);
        while (!regenerate.isEmpty() && regenerate.peek().due() <= now) {
            restore(regenerate.poll());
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
        // waits in place like a stopped projectile, so the delay is counted on the same clock
        Explosive<Throw> e = new Explosive<>(core.firing().flights().nextId(), shot.world(), shot.shooter(),
                hit.point(), new Vector(0, 1, 0), type.shoot().fire().projectile(), ThrowSpec.NONE, new Throw(shot, ex));
        e.stop();
        e.light(ex.detonation().delayTicks());
        flying.add(e);
    }

    /** Removes the explosives a player sent off (they left): they vanish without going off. */
    void removeShooter(UUID shooter) {
        flying.removeIf(e -> {
            if (e.shooter().equals(shooter)) {
                core.port().hideBullet(e.id());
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
            core.port().hideBullet(e.id());
        }
        flying.clear();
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
        flying.removeIf(e -> {
            if (world.equals(e.world())) {
                core.port().hideBullet(e.id());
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
            core.platform().visuals().particle(where, p.name(), p.count(), p.spread());
        }
        if (type != null) {
            core.sound(type, "explode", where, ex.explodeSounds());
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
        for (Map.Entry<LivingEntity, Double> en : exposures.entrySet()) {
            hurt.add(hurt(shooter, shot.gunType(), ex, where, en.getKey(), en.getValue(), base));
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

    private Hurt hurt(Player shooter, String gunType, ExplosionSpec ex, Location where, LivingEntity target, double exposure,
                      double base) {
        boolean self = target.getUniqueId().equals(shooter.getUniqueId());
        if (self && ex.ownerImmune()) {
            return new Hurt(target, exposure, 0, "owner-immune", DamageResult.NONE);
        }
        // the shooter's own blast may hurt them (unless owner-immune); everyone else goes through the protection rules:
        // no-PvP areas where the blast is and where they stand, friendly fire, claimed animals (plan 5.2)
        String refusal = self ? null : core.firing().refusal(shooter, target, where, where);
        if (refusal != null) {
            return new Hurt(target, exposure, 0, refusal, DamageResult.NONE);
        }
        double amount = base * exposure;
        if (amount > 0) {
            var event = core.platform().callEvent(new tw.sunlittown.ironroost.api.event.GunHitEvent(shooter, gunType, target,
                    amount, "explosion", true));
            if (event.isCancelled()) {
                return new Hurt(target, exposure, 0, "cancelled", DamageResult.CANCELLED); // another plugin said no (G06)
            }
            amount = event.damage();
        }
        GunPort port = core.port();
        port.clearHurtCooldown(target);
        DamageResult r = core.platform().damager().damageBy(target, amount, shooter, where, ex.damageType());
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
        }
        return new Hurt(target, exposure, amount, null, r);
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
        for (BlockSpot b : ex.shape().blocks(world, at, in, random)) {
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
