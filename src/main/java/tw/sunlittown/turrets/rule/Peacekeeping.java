package tw.sunlittown.turrets.rule;

import org.bukkit.configuration.ConfigurationSection;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * How peacekeeping mode decides which players a turret shoots. Read from config.yml {@code peacekeeping};
 * a turret type may override any key in its own {@code peacekeeping} section.
 */
public record Peacekeeping(
        boolean enabled,
        boolean defaultOn,
        boolean playerCanToggle,
        int aggressionSeconds,
        boolean retaliationCounts,
        boolean onlyInRange,
        double rangeMargin,
        boolean countPlayers,
        boolean countPets,
        boolean countVillagers,
        boolean countTurrets,
        boolean dangerousItems,
        boolean checkMainHand,
        boolean checkOffHand,
        Set<String> items,
        boolean spareAnimals,
        boolean spareOthers) {

    public static final Peacekeeping DEFAULTS = new Peacekeeping(true, false, true, 30, false, true, 0,
            true, false, false, true, true, true, true,
            Set.of("FLINT_AND_STEEL", "TNT", "LAVA_BUCKET", "FIRE_CHARGE", "END_CRYSTAL", "RESPAWN_ANCHOR"),
            false, false);

    public static Peacekeeping read(ConfigurationSection s, Peacekeeping base, List<String> problems, String where) {
        if (s == null) {
            return base;
        }
        ConfigurationSection count = s.getConfigurationSection("count-attacks-on");
        ConfigurationSection items = s.getConfigurationSection("dangerous-items");
        Set<String> list = base.items;
        if (items != null && items.isList("items")) {
            list = new LinkedHashSet<>();
            for (String i : items.getStringList("items")) {
                list.add(i.trim().toUpperCase(Locale.ROOT));
            }
        }
        int seconds = s.getInt("aggression-seconds", base.aggressionSeconds);
        if (seconds < 1 || seconds > 86400) {
            int fixed = Math.max(1, Math.min(86400, seconds));
            problems.add(where + " peacekeeping.aggression-seconds: " + seconds + " must be between 1 and 86400, using " + fixed);
            seconds = fixed;
        }
        double margin = s.getDouble("range-margin", base.rangeMargin);
        if (margin < 0 || margin > 256) {
            problems.add(where + " peacekeeping.range-margin: " + margin + " must be between 0 and 256, using 0");
            margin = 0;
        }
        return new Peacekeeping(
                s.getBoolean("enabled", base.enabled),
                s.getBoolean("default-on", base.defaultOn),
                s.getBoolean("player-can-toggle", base.playerCanToggle),
                seconds,
                s.getBoolean("retaliation-counts", base.retaliationCounts),
                s.getBoolean("only-in-range", base.onlyInRange),
                margin,
                count == null ? base.countPlayers : count.getBoolean("players", base.countPlayers),
                count == null ? base.countPets : count.getBoolean("tamed-pets", base.countPets),
                count == null ? base.countVillagers : count.getBoolean("villagers", base.countVillagers),
                count == null ? base.countTurrets : count.getBoolean("turrets", base.countTurrets),
                items == null ? base.dangerousItems : items.getBoolean("enabled", base.dangerousItems),
                items == null ? base.checkMainHand : items.getBoolean("main-hand", base.checkMainHand),
                items == null ? base.checkOffHand : items.getBoolean("off-hand", base.checkOffHand),
                Set.copyOf(list),
                s.getBoolean("spare-animals", base.spareAnimals),
                s.getBoolean("spare-others", base.spareOthers));
    }

    /** Does an attack on this kind of victim count as starting a fight? */
    public boolean counts(AggressionTracker.Victim v) {
        return switch (v) {
            case PLAYER -> countPlayers;
            case PET -> countPets;
            case VILLAGER -> countVillagers;
            case TURRET -> countTurrets;
        };
    }
}
