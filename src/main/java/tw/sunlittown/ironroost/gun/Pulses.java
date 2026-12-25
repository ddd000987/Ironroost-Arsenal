package tw.sunlittown.ironroost.gun;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.drone.DroneBodies;
import tw.sunlittown.ironroost.gun.explode.ExplosionSpec;
import tw.sunlittown.ironroost.gun.explode.PulseSpec;
import tw.sunlittown.ironroost.gun.pack.PackSoundRouter;
import tw.sunlittown.ironroost.hooks.ProtectionHooks;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What the electromagnetic pulse of a blast ({@link PulseSpec}) does besides killing a few mobs: it shuts down enemy
 * turrets and drones, and sculk shriekers never summon a warden again. Main thread only.
 */
public final class Pulses {

    /** Damage that kills any mob the pulse kills. */
    static final double DEADLY = 10_000;
    /** At most this many machines are heard going off or on in one tick. */
    private static final int MOST_SOUNDS = 4;
    private static final PackSoundRouter.Cue OFF = new PackSoundRouter.Cue("minecraft:block.beacon.deactivate", 0.8f, 1.5f),
            ON = new PackSoundRouter.Cue("minecraft:block.beacon.activate", 0.7f, 1.6f);

    /** A shrieker that sparks. */
    private record Sparks(Location at, long since, int ticks) {
    }

    private final GunsCore core;
    private final List<Sparks> sparks = new ArrayList<>();
    private long soundTick = Long.MIN_VALUE;
    private int sounds;

    Pulses(GunsCore core) {
        this.core = core;
    }

    /** The pulse goes off at {@code where}, thrown from {@code from}. Drones are told one by one ({@link #reach}). */
    void goOff(Player shooter, ExplosionSpec ex, Location from, Location where) {
        PulseSpec pulse = ex.pulse();
        if (pulse.turrets().hits()) {
            shutDown(shooter, ex, from, where);
        }
        if (pulse.shriekers()) {
            UUID me = shooter.getUniqueId();
            ProtectionHooks protection = core.turrets().protection();
            long now = core.clock().now();
            for (Location at : core.port().silenceShriekers(where, ex.shape().maxDistance(),
                    at -> protection == null || protection.buildRefusal(me, at) == null)) {
                sparks.add(new Sparks(at, now, pulse.sparkTicks()));
            }
        }
    }

    private void shutDown(Player shooter, ExplosionSpec ex, Location from, Location where) {
        PulseSpec pulse = ex.pulse();
        Map<UUID, Integer> owners = new HashMap<>();
        BlockPos middle = new BlockPos(where.getWorld().getName(), where.getBlockX(), where.getBlockY(), where.getBlockZ());
        for (Turret t : core.turrets().turrets().near(middle, ex.shape().maxDistance() + 1)) {
            Location at = new Location(where.getWorld(), t.pos().x() + 0.5, t.pos().y() + 0.5, t.pos().z() + 0.5);
            if (!ex.shape().contains(where.toVector(), at.toVector())
                    || !(pulse.own() && t.owner().equals(shooter.getUniqueId()))
                    && core.firing().turretRefusal(shooter, t, from, where, at) != null) {
                continue;
            }
            core.turrets().rules().recordTurretAttack(shooter, t);
            if (core.turrets().outages().shutDown(t, pulse.turrets().restartTicks())) {
                owners.merge(t.owner(), 1, Integer::sum);
            }
        }
        int restart = pulse.turrets().restartTicks();
        owners.forEach((owner, count) -> {
            Player p = core.platform().player(owner);
            if (p != null) {
                core.lang().send(p, restart > 0 ? "outage.turrets" : "outage.turrets-manual", "count", count,
                        "seconds", (restart + 19) / 20);
            }
        });
    }

    /** The pulse reached a drone's body. */
    void reach(Player shooter, PulseSpec pulse, DroneBodies.Tag drone, LivingEntity body, Location from, Location where) {
        if (!pulse.enabled() || !pulse.drones().hits()
                || !(pulse.own() && shooter.getUniqueId().equals(drone.owner()))
                && core.firing().droneRefusal(shooter, drone, body, from, where) != null) {
            return;
        }
        core.droneHits().shutDown(drone, shooter, pulse.drones().restartTicks());
    }

    /** A turret or drone loses its power, or gets it back. */
    public void power(Location at, boolean on) {
        long now = core.clock().now();
        if (now != soundTick) {
            soundTick = now;
            sounds = 0;
        }
        core.platform().visuals().particle(at, "ELECTRIC_SPARK", on ? 6 : 14, 0.35);
        if (sounds++ < MOST_SOUNDS) {
            PackSoundRouter.Cue plain = on ? ON : OFF;
            core.soundRouter().play(at, plain, new PackSoundRouter.Cue(on ? "ironroost:unit.restart" : "ironroost:unit.shutdown",
                    0.8f, 1f));
        }
    }

    /** Shriekers spark, thickly at first and ever less, and end in a puff of smoke. */
    void tick(long now) {
        if (sparks.isEmpty()) {
            return;
        }
        sparks.removeIf(s -> {
            long age = now - s.since();
            if (!core.port().isShrieker(s.at())) {
                return true;
            }
            Location top = s.at().clone().add(0.5, 0.65, 0.5);
            if (age >= s.ticks()) {
                core.platform().visuals().particle(top, "SMOKE", 8, 0.15);
                return true;
            }
            int left = (int) (10 * (s.ticks() - age) / Math.max(1, s.ticks()));
            if (age % 4 == 0) {
                core.platform().visuals().particle(top, "ELECTRIC_SPARK", 1 + left, 0.3);
            }
            return false;
        });
    }

    void clear() {
        sparks.clear();
    }
}
