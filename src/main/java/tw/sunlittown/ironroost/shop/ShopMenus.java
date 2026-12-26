package tw.sunlittown.ironroost.shop;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.ironroost.drone.DroneMenus;
import tw.sunlittown.ironroost.drone.DronesCore;
import tw.sunlittown.ironroost.gun.GunMenus;
import tw.sunlittown.ironroost.gun.GunsCore;
import tw.sunlittown.turrets.TurretsCore;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.menu.Button;
import tw.sunlittown.turrets.menu.ButtonSpec;
import tw.sunlittown.turrets.menu.MenuClick;
import tw.sunlittown.turrets.menu.MenuSession;
import tw.sunlittown.turrets.menu.Menus;
import tw.sunlittown.turrets.menu.Nav;
import tw.sunlittown.turrets.type.TurretType;
import tw.sunlittown.turrets.upgrade.Cost;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The one shop: four tabs (guns, turrets, drones, ammo), each a page of its own with the same tab buttons. This class
 * owns the tab buttons, the turret page and the home page's shop button; the other pages' contents are built by
 * {@link GunMenus} and {@link DroneMenus}. Which tabs a player gets is {@link ShopAccess}'s answer. A shop page's
 * context is the store it was opened for, or null for the whole shop.
 */
public final class ShopMenus {

    /** The turret page. */
    public static final String TURRETS = "turret-shop";

    public enum Tab {
        GUNS(GunMenus.GUNS),
        TURRETS(ShopMenus.TURRETS),
        DRONES(DroneMenus.SHOP),
        AMMO(GunMenus.AMMO);

        private final String page;

        Tab(String page) {
            this.page = page;
        }

        public String page() {
            return page;
        }

        /** The word {@code /ars shop} takes for it, also the end of its button id. */
        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }

        /** The tab named by a command argument, or null. */
        public static Tab parse(String word) {
            for (Tab t : values()) {
                if (t.key().equalsIgnoreCase(word)) {
                    return t;
                }
            }
            return null;
        }
    }

    private final TurretsCore turrets;
    private final ShopAccess access;
    private final TurretShop turretShop;
    private boolean registered;

    public ShopMenus(TurretsCore turrets, DronesCore drones, GunsCore guns, TurretShop turretShop) {
        this.turrets = turrets;
        this.access = turrets.shopAccess();
        this.turretShop = turretShop;
        access.feature(Tab.GUNS, () -> guns.settings().enabled());
        access.feature(Tab.DRONES, () -> drones.settings().enabled());
    }

    /** Puts the shop's buttons into the menu system (once). */
    public void register() {
        if (registered) {
            return;
        }
        registered = true;
        Menus m = turrets.menus();
        for (Tab page : Tab.values()) {
            for (Tab tab : Tab.values()) {
                m.register(page.page(), "tab-" + tab.key(), (s, spec) -> tabButton(s, spec, tab));
            }
        }
        m.registerList(TURRETS, "entries", this::turretEntries);
        registerNav(m, TURRETS);
        m.register(DroneMenus.HOME, "shop", this::homeButton);
    }

    /** A tab's back, home and page arrows. There is no way out of a store: no back and no home there. */
    public static void registerNav(Menus m, String page) {
        Nav.register(m, page, Menus.HOME);
        m.register(page, "back", (s, spec) -> s.context() == null ? Nav.back(s, spec, Menus.HOME) : null);
        m.register(page, "home", (s, spec) -> s.context() == null ? Nav.home(s, spec) : null);
    }

    /** A button to a tab, hidden from whoever may not open it from here; in a store it stays in the store. */
    public static Button link(ShopAccess access, MenuSession s, ButtonSpec spec, Tab tab, String store) {
        if (!access.mayShop(s.viewer(), tab, store)) {
            return null;
        }
        return Button.of(s.icon(spec, null), c -> {
            if (access.mayShop(c.player(), tab, store)) {
                s.open(tab.page(), store);
            } else {
                s.redraw();
            }
        });
    }

    /** {@code /ars shop}: on {@code tab}, or on the first tab the player may open when it is null or not theirs. */
    public void open(Player p, Tab tab) {
        register();
        List<Tab> mine = Arrays.stream(Tab.values()).filter(t -> access.visible(p, t, null)).toList();
        if (mine.isEmpty()) {
            turrets.lang().send(p, "shop.closed");
            return;
        }
        Tab shown = mine.contains(tab) ? tab : mine.getFirst();
        if (access.admits(p, shown)) {
            turrets.menus().open(p, null, shown.page(), 0, null);
        }
    }

    /** Opens the store's first tab for the player; false if they may use none of it. */
    public boolean openStore(Player p, String store) {
        register();
        List<Tab> mine = access.tabs(p, store);
        if (mine.isEmpty()) {
            return false;
        }
        turrets.menus().open(p, null, mine.getFirst().page(), 0, store);
        return true;
    }

    private Button homeButton(MenuSession s, ButtonSpec spec) {
        if (access.tabs(s.viewer(), null).isEmpty()) {
            return null;
        }
        ItemStack icon = s.icon(spec, "all");
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                List<Tab> mine = access.tabs(c.player(), null);
                if (mine.isEmpty()) {
                    s.redraw();
                } else {
                    s.open(mine.getFirst().page(), (String) null);
                }
            }
        };
    }

    private Button tabButton(MenuSession s, ButtonSpec spec, Tab tab) {
        String store = s.context();
        // a store that sells on one tab only needs no tab buttons
        if (!access.mayShop(s.viewer(), tab, store) || store != null && access.tabs(s.viewer(), store).size() < 2) {
            return null;
        }
        String state = spec.page().equals(tab.page()) ? "on" : null;
        String key = "menu.shop-tabs." + tab.key();
        ItemStack icon = s.menus().icon(spec, state, spec.material(state), s.lang().item(key + ".name"),
                s.lang().itemList(key + ".lore"));
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                if (access.mayShop(c.player(), tab, store)) {
                    s.replace(tab.page(), store);
                } else {
                    s.redraw();
                }
            }
        };
    }

    private List<Button> turretEntries(MenuSession s, ButtonSpec spec) {
        List<Button> out = new ArrayList<>();
        Player viewer = s.viewer();
        String store = s.context();
        Map<String, List<Cost>> offers = access.visible(viewer, Tab.TURRETS, store) ? turretShop.offers() : Map.of();
        for (Map.Entry<String, List<Cost>> e : offers.entrySet()) {
            TurretType type = turrets.types().get(e.getKey());
            if (type == null || !TurretShop.mayBuy(viewer, type.id())) {
                continue;
            }
            TurretShop.Answer denied = turretShop.denial(viewer, type, store);
            String state = denied == null ? null : "denied";
            List<Component> extra = new ArrayList<>(turretShop.describe(viewer, turretShop.price(viewer, type.id())));
            if (denied != null) {
                extra.add(Lang.noItalic(turrets.lang().get("turret-shop." + denied.key(), denied.placeholders())));
            }
            ItemStack icon = turretIcon(s, spec, state, type, extra);
            String id = type.id();
            out.add(new Button() {
                public ItemStack icon() { return icon; }
                public void click(MenuClick c) {
                    turretShop.tell(c.player(), turretShop.buy(c.player(), id, store));
                    s.open(TURRETS, s.pageIndex());
                }
            });
        }
        if (out.isEmpty()) {
            out.add(Button.display(s.icon(spec, "none")));
        }
        return out;
    }

    private ItemStack turretIcon(MenuSession s, ButtonSpec spec, String state, TurretType type, List<Component> extra) {
        Lang l = turrets.lang();
        Object[] ph = {"type", Lang.typeLabel(type), "max_level", type.maxLevel()};
        String key = spec.langKey() + (state == null ? "" : "." + state);
        String nameKey = l.has(key + ".name") ? key + ".name" : spec.langKey() + ".name";
        String loreKey = l.has(key + ".lore") ? key + ".lore" : spec.langKey() + ".lore";
        List<Component> lore = new ArrayList<>(turrets.turretDescription(type, 1));
        List<Component> buttonLore = l.itemList(loreKey, ph);
        if (!lore.isEmpty() && (!buttonLore.isEmpty() || !extra.isEmpty())) {
            lore.add(Component.empty());
        }
        lore.addAll(buttonLore);
        lore.addAll(extra);
        String configured = spec.material(state);
        String material = "<item>".equalsIgnoreCase(configured) ? type.block() : configured;
        var icons = s.menus().icons();
        ItemStack icon = icons.icon(material, l.item(nameKey, ph), lore, spec.glow(state));
        return "<item>".equalsIgnoreCase(configured) ? icons.gear(icon, "turret/" + type.id(), type.itemModel()) : icon;
    }
}
