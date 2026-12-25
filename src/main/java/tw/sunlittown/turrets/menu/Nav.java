package tw.sunlittown.turrets.menu;

import org.bukkit.inventory.ItemStack;

/** The buttons every page moves around with: back, the first page, a link, the pages of a list, close. */
public final class Nav {

    private Nav() {
    }

    /**
     * Registers a page's {@code back} (to where the player came from, or {@code parent} when the page was opened
     * directly), {@code home}, {@code prev} and {@code next}.
     */
    public static void register(Menus menus, String page, String parent) {
        menus.register(page, "back", (s, spec) -> back(s, spec, parent));
        menus.register(page, "home", Nav::home);
        menus.register(page, "prev", (s, spec) -> page(s, spec, -1));
        menus.register(page, "next", (s, spec) -> page(s, spec, 1));
    }

    /** Opens another page, about nothing in particular. */
    public static Button link(MenuSession s, ButtonSpec spec, String page) {
        return Button.of(s.icon(spec, null), c -> s.open(page, (String) null));
    }

    /** Back to where the player came from, or {@code parent}; without a parent, null (hidden) when that is nowhere. */
    public static Button back(MenuSession s, ButtonSpec spec, String parent) {
        if (parent == null && !s.cameFromAPage()) {
            return null;
        }
        return Button.back(s.icon(spec, null), c -> s.back(parent));
    }

    /** The first page; the way back starts over there. */
    public static Button home(MenuSession s, ButtonSpec spec) {
        return Button.back(s.icon(spec, null), c -> s.menus().open(c.player(), null, Menus.HOME, 0, null));
    }

    public static Button close(MenuSession s, ButtonSpec spec) {
        return Button.back(s.icon(spec, null), c -> s.menus().platformClose(c.player()));
    }

    /** The previous ({@code -1}) or next page of this page's list; null (hidden) when there is none. */
    public static Button page(MenuSession s, ButtonSpec spec, int dir) {
        int to = s.pageIndex() + dir;
        if (to < 0 || to >= s.pages()) {
            return null;
        }
        ItemStack icon = s.icon(spec, null, "page", to + 1, "pages", s.pages());
        return Button.of(icon, c -> s.open(spec.page(), to));
    }
}
