package tw.sunlittown.ironroost.gun;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Reads {@code guns/*.yml} into {@link GunType}s (plan 6.2). The id of a gun is its file name ({@code rifle.yml} →
 * {@code rifle}). A wrong value is a warning and a safe default is used; a file that can't be used as written (a bad
 * file name, an unknown ammo kind, two actions on one key) is an error, and errors refuse the whole start or reload,
 * which keeps the guns in use as they were (plan 9.2, G01).
 * <p>
 * Replaces WeaponMechanics' and MechanicsCore's reading framework (MIT, see NOTICE) with Ironroost-Arsenal's own reading and
 * problem reporting.
 */
public final class GunTypeLoader {

    /** What a gun id (its file name) may be: lower case letters, digits, {@code -} and {@code _}. */
    public static final String ID_PATTERN = "[a-z0-9][a-z0-9_-]{0,47}";

    private final Predicate<String> isItem;
    private final Predicate<String> ammoKnown;
    private final List<GunPart<?>> parts;

    /**
     * @param isItem whether a material name (upper case) is an item
     * @param ammoKnown whether an ammo code is in ammo.yml
     * @param parts the sections later phases add
     */
    public GunTypeLoader(Predicate<String> isItem, Predicate<String> ammoKnown, List<GunPart<?>> parts) {
        this.isItem = isItem;
        this.ammoKnown = ammoKnown;
        this.parts = List.copyOf(parts);
    }

    /** Reads every file (by file name, e.g. {@code rifle.yml}, in that order); problems go to {@code problems}. */
    public Map<String, GunType> load(Map<String, YamlConfiguration> files, List<String> problems) {
        Map<String, GunType> out = new LinkedHashMap<>();
        for (Map.Entry<String, YamlConfiguration> e : files.entrySet()) {
            GunType t = read(e.getKey(), e.getValue(), problems);
            if (t != null) {
                out.put(t.id(), t);
            }
        }
        return out;
    }

    /** One gun from the file {@code fileName} ({@code rifle.yml}), or null if the file is skipped. */
    public GunType read(String fileName, ConfigurationSection y, List<String> problems) {
        String file = "guns/" + fileName;
        String id = fileName.replaceFirst("(?i)\\.yml$", "");
        GunReader in = new GunReader(file, y, problems);
        if (!id.matches(ID_PATTERN)) {
            in.error(null, null, "skipped: a gun's file name is its id and may only use a-z, 0-9, - and _ (lower case,"
                    + " at most 48 characters); rename it, for example to " + id.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "-") + ".yml");
            return null;
        }
        if (y.contains("id") && !id.equals(String.valueOf(y.get("id")))) {
            in.warn("id", y.get("id"), "is ignored: a gun's id is its file name ('" + id + "')");
        }
        String name = in.string("display-name", "<white>" + id);
        GunItemSpec item = GunItemSpec.read(in, id, isItem);
        ShootSpec shoot = ShootSpec.read(in);
        ReloadSpec reload = ReloadSpec.read(in, ammoKnown);
        ScopeSpec scope = ScopeSpec.read(in);
        CancelSpec cancel = CancelSpec.read(in);
        int durability = in.integer("durability", 0, 0, 1_000_000);

        Map<GunAction, GunTrigger> bindings = new EnumMap<>(GunAction.class);
        bindings.put(GunAction.SHOOT, in.trigger("shoot.trigger", GunKeys.DEFAULTS.get(GunAction.SHOOT)));
        bindings.put(GunAction.SCOPE, scope.hasScope() ? in.trigger("scope.trigger", GunKeys.DEFAULTS.get(GunAction.SCOPE)) : GunTrigger.NONE);
        bindings.put(GunAction.RELOAD, in.trigger("reload.trigger", GunKeys.DEFAULTS.get(GunAction.RELOAD)));
        // a key that has nothing to switch between stays free, so the swap-hands key can still call a drone (R8)
        bindings.put(GunAction.SWITCH_MODE, shoot.modes().size() > 1
                ? in.trigger("shoot.mode-trigger", GunKeys.DEFAULTS.get(GunAction.SWITCH_MODE)) : GunTrigger.NONE);
        bindings.put(GunAction.SWITCH_AMMO, reload.ammo().stream().filter(ammoKnown).count() > 1
                ? in.trigger("reload.ammo-trigger", GunKeys.DEFAULTS.get(GunAction.SWITCH_AMMO)) : GunTrigger.NONE);
        GunKeys keys = new GunKeys(bindings);
        for (String clash : keys.conflicts()) {
            in.error(null, null, "two actions use the same key (" + clash + "); give each its own key in shoot.trigger,"
                    + " shoot.mode-trigger, scope.trigger, reload.trigger or reload.ammo-trigger (or none)");
        }

        Map<Class<?>, Object> read = new LinkedHashMap<>();
        for (GunPart<?> part : parts) {
            Object value = part.read(in);
            if (value == null) {
                throw new IllegalStateException(part.getClass().getName() + " read null for " + file);
            }
            read.put(part.type(), value);
        }
        return new GunType(id, file, name, item, shoot, reload, scope, cancel, durability, keys, y, read);
    }

    /** The ids of these types, for messages. */
    public static String ids(Map<String, GunType> types) {
        return types.isEmpty() ? "-" : String.join(", ", new ArrayList<>(types.keySet()));
    }
}
