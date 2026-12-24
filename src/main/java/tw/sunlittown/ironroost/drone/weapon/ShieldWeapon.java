package tw.sunlittown.ironroost.drone.weapon;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.drone.Worlds;
import tw.sunlittown.ironroost.target.Aim;
import tw.sunlittown.ironroost.target.Friends;
import tw.sunlittown.ironroost.target.Purpose;

import java.util.ArrayList;
import java.util.List;

/**
 * The shield drone ({@code shield}): gives everyone it protects around it absorption hearts and Resistance for a while.
 * When, and where it flies for that, is up to {@code ShieldDuty}, which works from the server's damage events.
 */
public final class ShieldWeapon implements DroneWeapon {

    public static final String ID = "shield";
    private static final String ABSORPTION = "ABSORPTION";
    private static final String RESISTANCE = "RESISTANCE";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public Purpose purpose() {
        return Purpose.SHIELD;
    }

    @Override
    public Aiming aiming() {
        return Aiming.PASSIVE;
    }

    /** How far a shield reaches from the drone (blocks). */
    public static double radius(DroneShot shot) {
        return clamp(shot.number(ID, "shield-radius", 4), 0.5, 32);
    }

    /** How long a shield lasts (ticks). */
    public static int ticks(DroneShot shot) {
        return (int) Math.round(clamp(shot.number(ID, "shield-seconds", 5), 0.5, 600) * 20);
    }

    /** The level of the Resistance a shield gives; 0 = none. */
    public static int resistance(DroneShot shot) {
        return (int) clamp(shot.number(ID, "resistance-level", 1), 0, 4);
    }

    private static double clamp(double v, double min, double max) {
        return Double.isNaN(v) ? min : Math.max(min, Math.min(max, v));
    }

    /** True for a player a shield does nothing for. */
    public static boolean needsNone(LivingEntity e) {
        return e instanceof Player p && (p.getGameMode() == GameMode.SPECTATOR || p.getGameMode() == GameMode.CREATIVE);
    }

    /** Everyone in reach whom this drone protects, and whom its owner sent it to. */
    @Override
    public List<LivingEntity> choose(DroneShot shot, int max) {
        Friends.Who who = ShieldRules.read(shot.section(ID)).whom().who(shot.choices());
        Location middle = shot.muzzle();
        double radius = radius(shot);
        List<LivingEntity> out = new ArrayList<>();
        for (LivingEntity e : shot.nearby(middle, radius)) {
            Location at = Aim.point(e);
            if (out.size() < max && Worlds.same(at, middle) && at.distanceSquared(middle) <= radius * radius
                    && !needsNone(e) && (e.equals(shot.chosen()) || shot.friend(e, who))) {
                out.add(e);
            }
        }
        return out;
    }

    /** One shield for all of its targets: paid for once. A stronger effect someone has already stays. */
    @Override
    public int fire(DroneShot shot) {
        if (shot.targets().isEmpty()) {
            return 0;
        }
        int ticks = ticks(shot);
        int hearts = (int) clamp(shot.number(ID, "absorption-level", 1), 0, 20), resistance = resistance(shot);
        shot.fired();
        shot.shootEffect();
        for (LivingEntity e : shot.targets()) {
            if (hearts > 0) {
                shot.actions().potion(e, ABSORPTION, ticks, hearts - 1, false, true);
            }
            if (resistance > 0) {
                shot.actions().potion(e, RESISTANCE, ticks, resistance - 1, false, true);
            }
        }
        return shot.targets().size();
    }
}
