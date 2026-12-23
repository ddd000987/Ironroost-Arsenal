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
    private final String page;
    private final MenuStep before;

    MenuSession(Menus menus, Player viewer, Turret turret, String page, int pageIndex, String context, MenuStep before) {
        this.page = page;
        this.before = before;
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
        open(page, turret, otherContext);
    }

    /** Opens another page about another turret (or none). */
    public void open(String page, Turret otherTurret, String otherContext) {
        menus.open(viewer, otherTurret, page, 0, otherContext, stepsTo(page));
    }

    /** Opens a page in place of this one: back goes where it goes from here (the tabs of the shop). */
    public void replace(String page, String otherContext) {
        menus.open(viewer, turret, page, 0, otherContext, before);
    }

    /** Draws this page again. */
    public void redraw() {
        redraw(context);
    }

    /** Draws this page again, about something else or set differently. */
    public void redraw(String otherContext) {
        menus.open(viewer, turret, page, pageIndex, otherContext, before);
    }

    /** Back to the page the player came from, or {@code parent} (about nothing) when this one was opened directly. */
    public void back(String parent) {
        go(before, parent);
    }

    /** Back to the last visit of {@code wanted}, past the pages after it (they may be about something now gone). */
    public void backTo(String wanted) {
        MenuStep step = before;
        while (step != null && !step.page().equals(wanted)) {
            step = step.before();
        }
        go(step, wanted);
    }

    private void go(MenuStep step, String parent) {
        if (step == null) {
            menus.open(viewer, null, parent, 0, null);
        } else {
            menus.open(viewer, step.turret(), step.page(), step.pageIndex(), step.context(), step.before());
        }
    }

    /** The way back from {@code next}: through this page, unless it is this page drawn again. */
    private MenuStep stepsTo(String next) {
        return next.equals(page) ? before : MenuStep.of(page, turret, pageIndex, context, before);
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
        menus.open(viewer, turret, page, 0, context, stepsTo(page));
    }

    /** Opens a menu at one page of its list. */
    public void open(String page, int index) {
        menus.open(viewer, turret, page, index, context, stepsTo(page));
    }

    /**
     * The button's lang key; {@code menu.nav.<id>} for a button that means the same on every page (back, home, prev,
     * next) and has no text of its own there.
     */
    private String langKey(ButtonSpec spec) {
        String own = spec.langKey();
        String shared = "menu.nav." + spec.id();
        return !lang().has(own + ".name") && lang().has(shared + ".name") ? shared : own;
    }

    /** Makes an icon from the button's lang texts. */
    public ItemStack icon(ButtonSpec spec, String state, Object... placeholders) {
        String base = langKey(spec);
        String key = base + (state == null ? "" : "." + state);
        String nameKey = lang().has(key + ".name") ? key + ".name" : base + ".name";
        String loreKey = lang().has(key + ".lore") ? key + ".lore" : base + ".lore";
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
        ItemStack icon = menus.icons().stack(own ? item.material() : menus.material(configured, turret),
                own ? item.itemModel() : null, amount, lang().item(nameKey, placeholders),
                lang().itemList(loreKey, placeholders), own && item.glow() || spec.glow(state));
        return own && item.custom() ? menus.icons().gear(icon, "ammo/" + item.id(), item.itemModel()) : icon;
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
