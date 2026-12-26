package tw.sunlittown.ironroost.ammo;

import org.bukkit.configuration.ConfigurationSection;
import tw.sunlittown.ironroost.config.ConfigProblems;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/**
 * The {@code ammo-bags:} section of {@code ammo.yml}: the kinds of bags and how much room an item of each ammo kind
 * takes up in them. What a bag holds is a number for each ammo kind, kept on the bag's item; it is counted in items,
 * not rounds.
 *
 * @param types bag code -> bag, in file order
 * @param space ammo code -> room one item takes up; a kind that isn't here doesn't go into a bag
 */
public record AmmoBags(Map<String, AmmoBag> types, Map<String, Integer> space) {

    public static final String SECTION = "ammo-bags";

    /** Most room a bag may have, and most an item may take up. */
    public static final int MAX = 1_000_000;

    public static final AmmoBags NONE = new AmmoBags(Map.of(), Map.of());

    public AmmoBags {
        types = Collections.unmodifiableMap(new LinkedHashMap<>(types));
        space = Collections.unmodifiableMap(new LinkedHashMap<>(space));
    }

    public AmmoBag get(String id) {
        return id == null ? null : types.get(id);
    }

    /** The room taken up in a bag. Ammo that no longer goes into bags takes 1 an item until it is out. */
    public long used(Map<String, Integer> holds) {
        long sum = 0;
        for (Map.Entry<String, Integer> e : holds.entrySet()) {
            sum += (long) e.getValue() * space.getOrDefault(e.getKey(), 1);
        }
        return sum;
    }

    /** How many more items of an ammo kind fit into a bag holding this. */
    public int fits(AmmoBag bag, Map<String, Integer> holds, String kind) {
        Integer each = space.get(kind);
        return bag == null || each == null ? 0 : (int) Math.max(0, (bag.capacity() - used(holds)) / each);
    }

    static AmmoBags read(ConfigurationSection root, Map<String, AmmoItem> kinds, Predicate<String> isItem,
                         List<String> problems) {
        ConfigurationSection s = root == null ? null : root.getConfigurationSection(SECTION);
        if (s == null) {
            return NONE;
        }
        Map<String, Integer> space = new LinkedHashMap<>();
        ConfigurationSection sizes = s.getConfigurationSection("space");
        for (String raw : sizes == null ? List.<String>of() : List.copyOf(sizes.getKeys(false))) {
            String kind = raw.toLowerCase(Locale.ROOT);
            int n = whole(sizes, raw, 0, 0, SECTION + ".space", problems);
            if (n > 0 && kinds.containsKey(kind)) {
                space.put(kind, n);
            }
        }
        Map<String, AmmoBag> types = new LinkedHashMap<>();
        ConfigurationSection list = s.getConfigurationSection("types");
        for (String raw : list == null ? List.<String>of() : List.copyOf(list.getKeys(false))) {
            String id = raw.toLowerCase(Locale.ROOT);
            String where = SECTION + ".types." + raw;
            ConfigurationSection t = list.getConfigurationSection(raw);
            if (t == null || !AmmoCatalog.validId(id) || AmmoCatalog.BOX_ID.equals(id) || AmmoCatalog.VOUCHER.id().equals(id) || kinds.containsKey(id)
                    || types.containsKey(id)) {
                ConfigProblems.error(problems, ConfigProblems.format(AmmoCatalog.FILE, where, null,
                        "must be a section with a code of its own (lowercase letters, digits, _ and -, not an ammo kind's);"
                                + " this bag is left out"));
                continue;
            }
            String material = t.getString("material", "BUNDLE").trim().toUpperCase(Locale.ROOT);
            if (!material.endsWith("BUNDLE") || !isItem.test(material)) {
                ConfigProblems.error(problems, ConfigProblems.format(AmmoCatalog.FILE, where + ".material", material,
                        "must be a bundle, such as BUNDLE or GREEN_BUNDLE (using BUNDLE)"));
                material = "BUNDLE";
            }
            String model = t.getString("item-model", "");
            types.put(id, new AmmoBag(new AmmoItem(id, material, true,
                    AmmoCatalog.blankIfUnset(t.getString("display-name", "")),
                    t.isList("lore") ? List.copyOf(t.getStringList("lore")) : null,
                    model == null || model.isBlank() ? null : model.trim(), t.getBoolean("glow", false), 1),
                    whole(t, "capacity", 640, 1, where, problems)));
        }
        return new AmmoBags(types, space);
    }

    private static int whole(ConfigurationSection s, String key, int fallback, int min, String where, List<String> problems) {
        Object raw = s.get(key, fallback);
        if (raw instanceof Number n && n.doubleValue() == Math.rint(n.doubleValue()) && n.doubleValue() >= min
                && n.doubleValue() <= MAX) {
            return n.intValue();
        }
        ConfigProblems.error(problems, ConfigProblems.format(AmmoCatalog.FILE, where + "." + key, raw,
                "must be a whole number from " + min + " to " + MAX + " (using " + fallback + ")"));
        return fallback;
    }
}
