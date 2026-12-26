package tw.sunlittown.ironroost.combat;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.config.ConfigProblems;
import tw.sunlittown.ironroost.drone.DroneSeats;

import java.util.List;

/**
 * {@code damage-scale}: what the damage of turrets, drones or guns is multiplied by, to players and to every other
 * living entity. config.yml sets it for each of the three; a type's file can set its own. Healing, shields and damage to
 * turrets and drones are left as they are.
 */
public record DamageScale(double players, double mobs) {

    public static final DamageScale NONE = new DamageScale(1, 1);

    private static final double MOST = 100;

    /**
     * The section at {@code path} of {@code holder}, where what it leaves out follows {@code fallback}; a value that
     * isn't a number from 0 to 100 is reported and counts as 1.
     */
    public static DamageScale read(ConfigurationSection holder, String path, DamageScale fallback, String file,
                                   List<String> problems) {
        Object section = holder.get(path);
        if (section == null) {
            return fallback;
        }
        if (!(section instanceof ConfigurationSection s)) {
            problems.add(ConfigProblems.format(file, path, section, "must be {players: <number>, mobs: <number>}; using 1"));
            return NONE;
        }
        return new DamageScale(value(s, "players", fallback.players, file, path, problems),
                value(s, "mobs", fallback.mobs, file, path, problems));
    }

    private static double value(ConfigurationSection s, String key, double fallback, String file, String path,
                                List<String> problems) {
        Object v = s.get(key);
        if (v == null) {
            return fallback;
        }
        if (v instanceof Number n && n.doubleValue() >= 0 && n.doubleValue() <= MOST) {
            return n.doubleValue();
        }
        problems.add(ConfigProblems.format(file, path + "." + key, v, "must be a number from 0 to " + (int) MOST + "; using 1"));
        return 1;
    }

    /** The multiplier for a hit on {@code target}; the body a drone's pilot left behind counts as a player. */
    public double of(LivingEntity target, DroneSeats seats) {
        if (players == mobs) {
            return players;
        }
        return target instanceof Player || seats.standsFor(target) != null ? players : mobs;
    }
}
