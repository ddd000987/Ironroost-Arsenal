package tw.sunlittown.ironroost.target;

import org.bukkit.configuration.ConfigurationSection;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Whom healing units heal: the server's defaults from a weapon's {@code healing:} section, and what a unit's owner chose
 * in its menu, which is kept with the unit ({@link Option#setting}). An option the owner may not change always follows
 * the file. A shield drone's choice of whom to protect is the same thing (without {@link Option#OWNER_FIRST}).
 */
public record HealTargets(Friends.Who who, boolean ownerFirst, Set<Option> locked) {

    /** What the owner can switch in the menu of a healing unit. */
    public enum Option {
        OWNER, TRUSTED,
        /** The owner's town, nation and allies together. */
        TOWN,
        PETS, EVERYONE,
        /** Not a group: a hurt owner goes before anyone hurt more. */
        OWNER_FIRST;

        /** Its name under {@code healing.player-can-change}; its menu button is {@code heal-<key>}. */
        public String key() {
            return name().toLowerCase(Locale.ROOT).replace('_', '-');
        }

        /** The name the owner's choice is saved under. */
        public String setting() {
            return "heal-" + key();
        }
    }

    public static final HealTargets DEFAULT = new HealTargets(Friends.Who.DEFAULT, false, Set.of());

    /** Reads a {@code healing:} section (null = every default). */
    public static HealTargets read(ConfigurationSection healing) {
        return read(healing, "heal");
    }

    /** The same with the groups under another name than {@code heal:}. */
    public static HealTargets read(ConfigurationSection healing, String groups) {
        if (healing == null) {
            return DEFAULT;
        }
        Set<Option> locked = EnumSet.noneOf(Option.class);
        for (Option o : Option.values()) {
            if (!healing.getBoolean("player-can-change." + o.key(), true)) {
                locked.add(o);
            }
        }
        return new HealTargets(Friends.Who.read(healing.getConfigurationSection(groups), Friends.Who.DEFAULT),
                healing.getBoolean("owner-first", false), Collections.unmodifiableSet(locked));
    }

    /** True if a saved value is one of these choices. */
    public static boolean owns(String setting) {
        for (Option o : Option.values()) {
            if (o.setting().equalsIgnoreCase(setting)) {
                return true;
            }
        }
        return false;
    }

    public boolean mayChange(Option o) {
        return !locked.contains(o);
    }

    /** Whether an option is on for a unit with these saved choices. */
    public boolean on(Option o, Map<String, String> choices) {
        String own = locked.contains(o) ? null : choices.get(o.setting());
        return own == null ? byDefault(o) : Boolean.parseBoolean(own);
    }

    private boolean byDefault(Option o) {
        return switch (o) {
            case OWNER -> who.owner();
            case TRUSTED -> who.trusted();
            case TOWN -> anyTown();
            case PETS -> who.ownerPets();
            case EVERYONE -> who.allPlayers();
            case OWNER_FIRST -> ownerFirst;
        };
    }

    private boolean anyTown() {
        return who.sameTown() || who.sameNation() || who.allies();
    }

    /** Switches an option in a unit's saved choices. */
    public void flip(Option o, Map<String, String> choices) {
        choices.put(o.setting(), Boolean.toString(!on(o, choices)));
    }

    /** Whom a unit with these choices heals. Of town, nation and allies, those the file has on (all of them if none). */
    public Friends.Who who(Map<String, String> choices) {
        boolean town = on(Option.TOWN, choices);
        boolean all = town && !anyTown();
        return new Friends.Who(on(Option.OWNER, choices), on(Option.TRUSTED, choices),
                all || town && who.sameTown(), all || town && who.sameNation(), all || town && who.allies(),
                on(Option.PETS, choices), on(Option.EVERYONE, choices));
    }

    /** True if every group is off. {@code towns}: whether a town plugin is there at all. */
    public boolean nobody(Map<String, String> choices, boolean towns) {
        for (Option o : Option.values()) {
            if (o != Option.OWNER_FIRST && (o != Option.TOWN || towns) && on(o, choices)) {
                return false;
            }
        }
        return true;
    }
}
