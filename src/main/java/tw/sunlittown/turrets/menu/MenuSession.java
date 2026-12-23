package tw.sunlittown.turrets.menu;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.turrets.model.Turret;

import java.util.List;

/** One player looking at one turret's menus. */
public final class MenuSession {

    private final Menus menus;
    private final Player viewer;
    private final Turret turret;
    private int pageIndex;
    private int pages = 1;
    private final String context;

    MenuSession(Menus menus, Player viewer, Turret turret, int pageIndex, String context) {
        this.menus = menus;
        this.viewer = viewer;
        this.turret = turret;
        this.pageIndex = Math.max(0, pageIndex);
        this.context = context;
    }

    /** What else the menu is about besides a turret (for drone pages: the drone type), or null. */
    public String context() { return context; }

    /** Opens another page about something else (another drone type, for example). */
    public void open(String page, String otherContext) {
        menus.open(viewer, turret, page, 0, otherContext);
    }

    /** Which page of a list this menu shows (0 = first). */
    public int pageIndex() { return pageIndex; }
    /** How many pages the list on this menu has (1 if none). */
    public int pages() { return pages; }
    void setPages(int pages) {
        this.pages = Math.max(1, pages);
        this.pageIndex = Math.min(pageIndex, this.pages - 1);
    }

    public Menus menus() { return menus; }
    public Player viewer() { return viewer; }
    public Turret turret() { return turret; }

    /** The language the viewer reads this menu in. */
    public tw.sunlittown.turrets.config.Lang lang() { return menus.lang(); }

    public void open(String page) {
        menus.open(viewer, turret, page, 0, context);
    }

    /** Opens a menu at one page of its list. */
    public void open(String page, int index) {
        menus.open(viewer, turret, page, index, context);
    }

    /** Makes an icon from the button's lang texts. */
    public ItemStack icon(ButtonSpec spec, String state, Object... placeholders) {
        String key = spec.langKey() + (state == null ? "" : "." + state);
        String nameKey = lang().has(key + ".name") ? key + ".name" : spec.langKey() + ".name";
        String loreKey = lang().has(key + ".lore") ? key + ".lore" : spec.langKey() + ".lore";
        Component name = lang().item(nameKey, placeholders);
        List<Component> lore = lang().itemList(loreKey, placeholders);
        return menus.icons().icon(menus.material(spec.material(state), turret), name, lore, spec.glow(state));
    }

    /**
     * Like {@link #icon}, with lines added under the lang lore and, if not null, another material
     * (menus.yml can still set the button's own material; {@code material} is used when it says "<item>").
     */
    public ItemStack icon(ButtonSpec spec, String state, String material, List<Component> extraLore, Object... placeholders) {
        String key = spec.langKey() + (state == null ? "" : "." + state);
        String nameKey = lang().has(key + ".name") ? key + ".name" : spec.langKey() + ".name";
        String loreKey = lang().has(key + ".lore") ? key + ".lore" : spec.langKey() + ".lore";
        Component name = lang().item(nameKey, placeholders);
        List<Component> lore = new java.util.ArrayList<>(lang().itemList(loreKey, placeholders));
        lore.addAll(extraLore);
        String configured = spec.material(state);
        String m = "<item>".equalsIgnoreCase(configured) && material != null ? material : menus.material(configured, turret);
        return menus.icons().icon(m, name, lore, spec.glow(state));
    }

    /**
     * A bay stack: {@code amount} of an item, looking like that item (unless menus.yml sets another material than
     * "<item>"), with the button's lang texts.
     */
    public ItemStack stack(ButtonSpec spec, String state, tw.sunlittown.ironroost.ammo.AmmoItem item, int amount,
                           Object... placeholders) {
        String key = spec.langKey() + (state == null ? "" : "." + state);
        String nameKey = lang().has(key + ".name") ? key + ".name" : spec.langKey() + ".name";
        String loreKey = lang().has(key + ".lore") ? key + ".lore" : spec.langKey() + ".lore";
        String configured = spec.material(state);
        boolean own = "<item>".equalsIgnoreCase(configured);
        return menus.icons().stack(own ? item.material() : menus.material(configured, turret),
                own ? item.itemModel() : null, amount, lang().item(nameKey, placeholders),
                lang().itemList(loreKey, placeholders), own && item.glow() || spec.glow(state));
    }

    /** Like {@link #icon} but a player's head when the button's material is {@code <head>}. */
    public ItemStack headIcon(ButtonSpec spec, java.util.UUID player, String playerName, String state, Object... placeholders) {
        if (!"<head>".equalsIgnoreCase(spec.material(state))) {
            return icon(spec, state, placeholders);
        }
        String key = spec.langKey() + (state == null ? "" : "." + state);
        String nameKey = lang().has(key + ".name") ? key + ".name" : spec.langKey() + ".name";
        String loreKey = lang().has(key + ".lore") ? key + ".lore" : spec.langKey() + ".lore";
        return menus.icons().head(player, playerName, lang().item(nameKey, placeholders),
                lang().itemList(loreKey, placeholders));
    }
}
