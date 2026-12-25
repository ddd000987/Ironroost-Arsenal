package tw.sunlittown.ironroost.gun.explode;

import org.bukkit.entity.LivingEntity;
import tw.sunlittown.ironroost.gun.GunReader;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * An electromagnetic pulse ({@code explosion.pulse}; the EMP grenade): what else a blast does to everything within its
 * shape, walls or not.
 *
 * @param enabled    false = no pulse (the section is missing)
 * @param turrets    what it does to enemy turrets
 * @param drones     what it does to enemy drones
 * @param own        true = the thrower's own turrets and drones are no safer than an enemy's
 * @param kills      mobs (entity type names) it kills, unless they have a name tag
 * @param shriekers  true = sculk shriekers never summon a warden again
 * @param sparkTicks how long such a shrieker sparks
 */
public record PulseSpec(boolean enabled, Outage turrets, Outage drones, boolean own, Set<String> kills, boolean shriekers,
                        int sparkTicks) {

    /** @param restartTicks when the machine comes back on by itself (0 = only when its owner turns it on) */
    public record Outage(boolean hits, int restartTicks) {
        static final Outage NONE = new Outage(false, 0);

        static Outage read(GunReader in, String path) {
            return new Outage(in.bool(path + ".shut-down", true),
                    (int) Math.round(in.number(path + ".restart-seconds", 15, 0, 3600) * 20));
        }
    }

    public static final PulseSpec NONE = new PulseSpec(false, Outage.NONE, Outage.NONE, false, Set.of(), false, 0);
    private static final List<String> SPIRITS = List.of("vex", "allay");

    public PulseSpec {
        kills = Set.copyOf(kills);
    }

    public boolean kills(LivingEntity e) {
        return !kills.isEmpty() && kills.contains(e.getType().name()) && e.customName() == null;
    }

    static PulseSpec read(GunReader in, String path) {
        if (!in.has(path)) {
            return NONE;
        }
        Set<String> kills = new HashSet<>();
        for (String line : in.has(path + ".kills") ? in.strings(path + ".kills") : SPIRITS) {
            String name = line.trim().toUpperCase(Locale.ROOT).replace("MINECRAFT:", "");
            try {
                org.bukkit.entity.EntityType type = org.bukkit.entity.EntityType.valueOf(name);
                if (type == org.bukkit.entity.EntityType.PLAYER) {
                    throw new IllegalArgumentException("players are no mobs");
                }
                kills.add(type.name());
            } catch (IllegalArgumentException e) {
                in.warn(path + ".kills", line, "is not a mob; skipped");
            }
        }
        return new PulseSpec(true, Outage.read(in, path + ".turrets"), Outage.read(in, path + ".drones"),
                in.bool(path + ".own-units", false), kills, in.bool(path + ".shriekers.disable", true),
                (int) Math.round(in.number(path + ".shriekers.spark-seconds", 5, 0, 60) * 20));
    }
}
