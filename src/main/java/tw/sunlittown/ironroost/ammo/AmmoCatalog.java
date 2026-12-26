package tw.sunlittown.ironroost.ammo;

import org.bukkit.configuration.ConfigurationSection;
import tw.sunlittown.ironroost.config.ConfigProblems;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * The ammo kinds of {@code ammo.yml}, shared by every turret and drone, and the reading of a unit's {@code ammo:}
 * section against them ({@link #rules}). Everything that would make a unit take more than its file says (an unknown
 * code, an empty list where ammo is needed, both a list and {@code accept-all}) is an error, so a reload with it is
 * refused; and the rules kept are always the narrower reading, never "take everything".
 */
public final class AmmoCatalog {

    /** The file the kinds are read from. */
    public static final String FILE = "ammo.yml";

    /** The source of rounds nobody put in as items (starting ammo, ammo set by command): fired, never given back. */
    public static final String FREE = "_free";

    /**
     * The infinite ammo box: the mark on its item, and the source it is stored under in a unit's ammo (there it is no
     * rounds, see {@link AmmoAccount#hasBox}). Its section of ammo.yml has the same name; no kind may use this code.
     */
    public static final String BOX_ID = "infinite-box";

    /**
     * The arsenal voucher ({@link tw.sunlittown.turrets.money.Purse}): marked like the items here, but no ammo and in no
     * list of kinds. No kind may use its code. Its material never changes: vouchers that are out must stay good.
     */
    public static final AmmoItem VOUCHER = new AmmoItem("voucher", "PAPER", true, "", null, null, false, 1);

    private static final String BOX_MATERIAL = "ENDER_CHEST";

    /**
     * Longest ammo code. The database keeps a unit's ammo by code in a column of 64 characters
     * ({@code ammo_balances.source_id}); codes are kept well inside that.
     */
    public static final int MAX_ID_LENGTH = 32;

    /** Most rounds one item may be worth. */
    public static final long MAX_ROUNDS_PER_ITEM = 1_000_000L;

    /** Most rounds one shot may use, and most starting rounds. */
    public static final long MAX_ROUNDS_PER_SHOT = 1_000_000L;
    public static final long MAX_STARTING_ROUNDS = 1_000_000_000L;

    static final Pattern ID = Pattern.compile("[a-z0-9][a-z0-9_\\-]{0," + (MAX_ID_LENGTH - 1) + "}");

    public static final AmmoCatalog EMPTY = new AmmoCatalog(Map.of());

    private final Map<String, AmmoItem> items;
    private final AmmoItem box;
    private final AmmoBags bags;

    public AmmoCatalog(Map<String, AmmoItem> items) {
        this(items, defaultBox(), AmmoBags.NONE);
    }

    private AmmoCatalog(Map<String, AmmoItem> items, AmmoItem box, AmmoBags bags) {
        this.items = Collections.unmodifiableMap(new LinkedHashMap<>(items));
        this.box = box;
        this.bags = bags;
    }

    private static AmmoItem defaultBox() {
        return new AmmoItem(BOX_ID, BOX_MATERIAL, true, "", null, null, true, 1);
    }

    /** What the infinite ammo box looks like (always there, so a box that is out can never get lost). */
    public AmmoItem box() {
        return box;
    }

    /** The bags players carry ammo in. */
    public AmmoBags bags() {
        return bags;
    }

    /** A kind, the infinite ammo box or a bag: what can be given and sold as an item. Null for any other code. */
    public AmmoItem sellable(String id) {
        AmmoBag bag = bags.get(id);
        return BOX_ID.equals(id) ? box : bag != null ? bag.item() : get(id);
    }

    /** The codes {@link #sellable} knows. */
    public List<String> sellableCodes() {
        List<String> out = new ArrayList<>(items.keySet());
        out.add(BOX_ID);
        out.addAll(bags.types().keySet());
        return out;
    }

    /** Every kind, in file order. */
    public Map<String, AmmoItem> items() {
        return items;
    }

    public AmmoItem get(String id) {
        return id == null ? null : items.get(id);
    }

    public boolean has(String id) {
        return id != null && items.containsKey(id);
    }

    /** True for a code an ammo kind may have (lowercase letters, digits, _ and -, at most 32, not starting with _ or -). */
    public static boolean validId(String id) {
        return id != null && ID.matcher(id).matches();
    }

    /**
     * Reads the kinds under {@code items:} of {@code ammo.yml}. A broken entry is an error and is left out.
     *
     * @param isItem whether a material name is a real item
     */
    public static AmmoCatalog read(ConfigurationSection root, Predicate<String> isItem, List<String> problems) {
        Map<String, AmmoItem> items = new LinkedHashMap<>();
        ConfigurationSection is = root == null ? null : root.getConfigurationSection("items");
        if (is == null) {
            ConfigProblems.error(problems, ConfigProblems.format(FILE, "items", null,
                    "is missing; list the ammo kinds there (or delete ammo.yml to get the bundled one back)"));
            return new AmmoCatalog(items, readBox(root, isItem, problems), AmmoBags.read(root, items, isItem, problems));
        }
        for (String rawId : is.getKeys(false)) {
            String id = rawId.toLowerCase(Locale.ROOT);
            String where = "items." + rawId;
            ConfigurationSection s = is.getConfigurationSection(rawId);
            if (s == null) {
                ConfigProblems.error(problems, ConfigProblems.format(FILE, where, null,
                        "must be a section (material, rounds…); this kind is left out"));
                continue;
            }
            if (!validId(id) || BOX_ID.equals(id) || VOUCHER.id().equals(id)) {
                ConfigProblems.error(problems, ConfigProblems.format(FILE, where, null,
                        "the code may only use lowercase letters, digits, _ and - (1 to " + MAX_ID_LENGTH
                                + " characters, starting with a letter or digit); this kind is left out"));
                continue;
            }
            if (items.containsKey(id)) {
                ConfigProblems.error(problems, ConfigProblems.format(FILE, where, null,
                        "is listed twice (codes don't depend on upper or lower case); this one is left out"));
                continue;
            }
            String material = s.getString("material", "").trim().toUpperCase(Locale.ROOT);
            if (!isItem.test(material)) {
                ConfigProblems.error(problems, ConfigProblems.format(FILE, where + ".material", material,
                        "is not an item; use an item name such as ARROW. This kind is left out"));
                continue;
            }
            Object rawRounds = s.get("rounds", 1);
            long rounds = rawRounds instanceof Number n && n.doubleValue() == Math.rint(n.doubleValue())
                    ? n.longValue() : -1;
            if (rounds < 1 || rounds > MAX_ROUNDS_PER_ITEM) {
                ConfigProblems.error(problems, ConfigProblems.format(FILE, where + ".rounds", rawRounds,
                        "must be a whole number from 1 to " + MAX_ROUNDS_PER_ITEM + "; this kind is left out"));
                continue;
            }
            String model = s.getString("item-model", "");
            items.put(id, new AmmoItem(id, material, s.getBoolean("custom", false), blankIfUnset(s.getString("display-name", "")),
                    s.isList("lore") ? List.copyOf(s.getStringList("lore")) : null,
                    model == null || model.isBlank() ? null : model.trim(), s.getBoolean("glow", false), rounds));
        }
        Map<String, String> plain = new LinkedHashMap<>();
        for (AmmoItem i : new ArrayList<>(items.values())) {
            if (i.custom()) {
                continue;
            }
            String first = plain.putIfAbsent(i.material(), i.id());
            if (first != null) {
                ConfigProblems.error(problems, ConfigProblems.format(FILE, "items." + i.id() + ".material", i.material(),
                        "is already the ordinary item of '" + first + "'; one ordinary item can only be one kind of ammo"
                                + " (make one of them custom: true). '" + i.id() + "' is left out"));
                items.remove(i.id());
            }
        }
        return new AmmoCatalog(items, readBox(root, isItem, problems), AmmoBags.read(root, items, isItem, problems));
    }

    /** The {@code infinite-box:} section; anything wrong or unset keeps the built-in look. */
    private static AmmoItem readBox(ConfigurationSection root, Predicate<String> isItem, List<String> problems) {
        ConfigurationSection s = root == null ? null : root.getConfigurationSection(BOX_ID);
        if (s == null) {
            return defaultBox();
        }
        String material = s.getString("material", BOX_MATERIAL).trim().toUpperCase(Locale.ROOT);
        if (!isItem.test(material)) {
            ConfigProblems.error(problems, ConfigProblems.format(FILE, BOX_ID + ".material", material,
                    "is not an item; use an item name such as " + BOX_MATERIAL));
            material = BOX_MATERIAL;
        }
        String model = s.getString("item-model", "");
        return new AmmoItem(BOX_ID, material, true, blankIfUnset(s.getString("display-name", "")),
                s.isList("lore") ? List.copyOf(s.getStringList("lore")) : null,
                model == null || model.isBlank() ? null : model.trim(), s.getBoolean("glow", true), 1);
    }

    /**
     * Reads a unit's {@code ammo:} section (the weapon's with the unit file laid over it).
     *
     * <ul>
     *   <li>{@code required: false} (or no section): it fires without ammo; any {@code items} must still be known.</li>
     *   <li>{@code items: [a, b]}: it takes exactly these, used up in this order.</li>
     *   <li>{@code accept-all: true} and no {@code items}: it takes every kind of ammo.yml.</li>
     *   <li>needing ammo with no list and no {@code accept-all}, an empty list, an unknown code, both a list and
     *       {@code accept-all}: errors. The rules kept then take only the known codes listed (possibly none).</li>
     * </ul>
     */
    public AmmoRules rules(ConfigurationSection s, String where, List<String> problems) {
        if (s == null) {
            return AmmoRules.NONE;
        }
        boolean required = s.getBoolean("required", false);
        boolean acceptAll = s.getBoolean("accept-all", false);
        boolean listed = s.isList("items");
        if (s.contains("items") && !listed) {
            ConfigProblems.error(problems, ConfigProblems.format(where, "ammo.items", s.get("items"),
                    "must be a list of ammo codes from ammo.yml, for example [arrow, shell]"));
        }
        List<String> order = new ArrayList<>();
        for (String raw : listed ? s.getStringList("items") : List.<String>of()) {
            String id = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
            if (!items.containsKey(id)) {
                ConfigProblems.error(problems, ConfigProblems.format(where, "ammo.items", raw,
                        "is not an ammo kind in ammo.yml; fix the code or add the kind there (it is not accepted meanwhile)"));
            } else if (!order.contains(id)) {
                order.add(id);
            }
        }
        if (acceptAll && listed && !s.getStringList("items").isEmpty()) {
            ConfigProblems.error(problems, ConfigProblems.format(where, "ammo.accept-all", true,
                    "can't go with a list in ammo.items; remove one of them (only the listed kinds are accepted meanwhile)"));
            acceptAll = false;
        }
        if (required && !acceptAll && order.isEmpty() && (!listed || s.getStringList("items").isEmpty())) {
            ConfigProblems.error(problems, ConfigProblems.format(where, "ammo.items", listed ? "[]" : null,
                    "is empty, but ammo.required is true; list the ammo it takes, set accept-all: true to take every kind,"
                            + " or set required: false (it takes no ammo meanwhile)"));
        }
        long perShot = wholeNumber(s, "rounds-per-shot", 1, 1, MAX_ROUNDS_PER_SHOT, where, problems);
        long starting = wholeNumber(s, "starting-ammo", 0, 0, MAX_STARTING_ROUNDS, where, problems);
        return new AmmoRules(required, List.copyOf(order), acceptAll, perShot, starting);
    }

    private static long wholeNumber(ConfigurationSection s, String key, long fallback, long min, long max, String where,
                                    List<String> problems) {
        if (!s.contains(key)) {
            return fallback;
        }
        Object raw = s.get(key);
        if (raw instanceof Number n && n.doubleValue() == Math.rint(n.doubleValue()) && n.doubleValue() >= min
                && n.doubleValue() <= max) {
            return n.longValue();
        }
        ConfigProblems.error(problems, ConfigProblems.format(where, "ammo." + key, raw,
                "must be a whole number from " + min + " to " + max + " (using " + fallback + ")"));
        return fallback;
    }

    /** The name from the file, or "" (then the language files name it) when it is missing or blank. */
    static String blankIfUnset(String name) {
        return name == null || name.isBlank() ? "" : name;
    }
}
