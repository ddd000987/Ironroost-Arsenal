package tw.sunlittown.ironroost.ammo;

/**
 * Which ammo kind an item is, the one rule turrets and drones share (plan section 4.1, point 6). Only what the item
 * really is counts: its material and this plugin's stored mark. Its name, lore, translation or glow never do.
 *
 * <ul>
 *   <li>An item with this plugin's ammo mark is the custom kind the mark names, and only if that kind is custom and
 *       has the item's material. A mark that is broken (stored as another type of data, or blank), names no kind,
 *       names an ordinary kind or sits on another material makes the item no ammo at all; it never falls back to
 *       counting as an ordinary item of its material.</li>
 *   <li>An item without the mark is the ordinary (non-custom) kind of its material, unless it is anything but an
 *       ordinary item (renamed, with lore, a custom model, enchantments, another plugin's stored data …).</li>
 * </ul>
 */
public final class AmmoMatcher {

    private AmmoMatcher() {
    }

    /**
     * @param material   the item's material
     * @param mark       the ammo code stored on it by this plugin, or null if it has none
     * @param markBroken true if it has this plugin's ammo mark but it can't be read as an ammo code
     * @param special    true if it isn't an ordinary item of its material (see above), mark or not
     * @return the kind, or null if the item is no ammo
     */
    public static AmmoItem kindOf(String material, String mark, boolean markBroken, boolean special, AmmoCatalog catalog) {
        if (material == null || markBroken) {
            return null;
        }
        if (mark != null) {
            AmmoItem kind = catalog.get(mark);
            if (kind == null || !kind.custom() || !kind.material().equals(material)) {
                return null;
            }
            return kind;
        }
        if (special) {
            return null;
        }
        for (AmmoItem kind : catalog.items().values()) {
            if (!kind.custom() && kind.material().equals(material)) {
                return kind;
            }
        }
        return null;
    }

    /** True if the item is this kind (see {@link #kindOf}). */
    public static boolean is(AmmoItem kind, String material, String mark, boolean markBroken, boolean special) {
        if (kind == null || material == null || markBroken || !kind.material().equals(material)) {
            return false;
        }
        if (kind.custom()) {
            return kind.id().equals(mark);
        }
        return mark == null && !special;
    }
}
