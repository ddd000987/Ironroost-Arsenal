package tw.sunlittown.ironroost.drone.weapon;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import tw.sunlittown.ironroost.target.HealTargets;

import java.util.Locale;
import java.util.Map;

/**
 * The {@code shield:} section of a shield drone: whom it protects, who goes first, and how its shields look and sound.
 * Whom it protects works like whom a healing unit heals ({@link HealTargets}), down to the names the owner's choices are
 * saved under.
 *
 * @param priority       who goes first until the owner chooses otherwise in the menu
 * @param priorityLocked true if the owner may not change that
 * @param interrupt      with {@link Priority#OWNER}: a hurt owner the last shield didn't reach gets one without waiting
 *                       for the cooldown
 */
public record ShieldRules(HealTargets whom, Priority priority, boolean priorityLocked, boolean interrupt, Look look) {

    /** Who gets the shield when several are attacked. */
    public enum Priority {
        /** The owner; otherwise whoever was hit first. */
        OWNER,
        /** Whoever has the smallest share of their health left. */
        HURT,
        /** Whoever was hit first. */
        FIRST;

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }

        public Priority next(boolean backwards) {
            return values()[Math.floorMod(ordinal() + (backwards ? -1 : 1), values().length)];
        }

        static Priority of(String key, Priority fallback) {
            for (Priority p : values()) {
                if (p.key().equalsIgnoreCase(key)) {
                    return p;
                }
            }
            return fallback;
        }
    }

    /**
     * @param ring   the particle of the ring that spreads when a shield is given, and of the dots around those who get it
     * @param spark  the particle where a hit lands on a shield
     * @param sound  the sound of that hit
     */
    public record Look(String ring, String spark, String sound, float volume, float pitch) {
    }

    /** The name the owner's choice of {@link Priority} is saved under. */
    public static final String PRIORITY = "shield-priority";

    /** Reads a {@code shield:} section (null = every default). */
    public static ShieldRules read(ConfigurationSection section) {
        ConfigurationSection s = section == null ? new MemoryConfiguration() : section;
        return new ShieldRules(HealTargets.read(s, "protect"), Priority.of(s.getString("priority"), Priority.OWNER),
                !s.getBoolean("player-can-change.priority", true), s.getBoolean("owner-interrupts", true),
                new Look(s.getString("ring-particle", "GLOW"), s.getString("block-particle", "ELECTRIC_SPARK"),
                        s.getString("block-sound", "minecraft:block.amethyst_cluster.hit"),
                        (float) s.getDouble("block-volume", 1), (float) s.getDouble("block-pitch", 1.3)));
    }

    /** Who goes first for a drone with these saved choices. */
    public Priority priority(Map<String, String> choices) {
        return priorityLocked ? priority : Priority.of(choices.get(PRIORITY), priority);
    }
}
