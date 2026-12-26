package tw.sunlittown.ironroost.shop;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.shop.ShopMenus.Tab;
import tw.sunlittown.turrets.config.Lang;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Who may use which part of the shop, and from where: config.yml's {@code shop:} section and the shop permissions.
 * Menus, commands and purchases all ask here. A store is a named set of tabs that {@code /ars shop open} opens for a
 * player (from an NPC, say); wherever a method takes a {@code store}, null means not in a store. Main thread only.
 */
public final class ShopAccess {

    public static final String PERM_USE = "ironroost.arsenal.shop.use";
    public static final String PERM_TAB = "ironroost.arsenal.shop.tab.";
    public static final String PERM_STORE = "ironroost.arsenal.shop.store.";
    public static final String PERM_STORE_ALL = "ironroost.arsenal.shop.store.all";
    public static final String PERM_ANYWHERE = "ironroost.arsenal.shop.anywhere";
    public static final String PERM_OPEN = "ironroost.arsenal.command.shop.open";
    public static final String PERM_AMMO = "ironroost.arsenal.ammo.shop.";
    public static final String PERM_AMMO_ALL = "ironroost.arsenal.ammo.shop.all";

    private final Supplier<Lang> lang;
    private final Map<Tab, BooleanSupplier> features = new EnumMap<>(Tab.class);
    private Set<Tab> tabs = EnumSet.allOf(Tab.class);
    private Map<String, Set<Tab>> stores = Map.of();
    private boolean openAnywhere = true;

    public ShopAccess(Supplier<Lang> lang) {
        this.lang = lang;
    }

    /** A tab whose feature can be switched off: it is gone while {@code on} says no. */
    void feature(Tab tab, BooleanSupplier on) {
        features.put(tab, on);
    }

    /** Reads config.yml's {@code shop:} (after every start or accepted reload). */
    public void load(ConfigurationSection config, List<String> problems) {
        ConfigurationSection shop = config.getConfigurationSection("shop");
        Set<Tab> on = EnumSet.allOf(Tab.class);
        ConfigurationSection switches = shop == null ? null : shop.getConfigurationSection("tabs");
        if (switches != null) {
            for (String word : switches.getKeys(false)) {
                Tab tab = tab(word, "config.yml shop.tabs." + word, problems);
                if (tab != null && !switches.getBoolean(word, true)) {
                    on.remove(tab);
                }
            }
        }
        Map<String, Set<Tab>> found = new LinkedHashMap<>();
        ConfigurationSection list = shop == null ? null : shop.getConfigurationSection("stores");
        if (list != null) {
            for (String id : list.getKeys(false)) {
                String where = "config.yml shop.stores." + id;
                if (!id.matches("[a-z0-9_-]+") || id.equals("all")) {
                    problems.add(where + ": a store id is made of lowercase letters, digits, _ and -, and isn't 'all'; skipped");
                    continue;
                }
                Set<Tab> sold = EnumSet.noneOf(Tab.class);
                for (String word : list.getStringList(id + ".tabs")) {
                    Tab tab = tab(word, where + ".tabs", problems);
                    if (tab != null) {
                        sold.add(tab);
                    }
                }
                if (sold.isEmpty()) {
                    problems.add(where + ".tabs: no tab is listed, for example [guns, ammo]; skipped");
                } else {
                    found.put(id, sold);
                }
            }
        }
        tabs = on;
        stores = Collections.unmodifiableMap(found);
        openAnywhere = shop == null || shop.getBoolean("open-anywhere", true);
        if (!openAnywhere && stores.isEmpty()) {
            problems.add("config.yml shop.open-anywhere: false, but shop.stores has no store, so there is nowhere to shop");
        }
    }

    private static Tab tab(String word, String where, List<String> problems) {
        Tab tab = Tab.parse(word);
        if (tab == null) {
            problems.add(where + ": '" + word + "' is no tab; the tabs are "
                    + String.join(", ", Arrays.stream(Tab.values()).map(Tab::key).toList()));
        }
        return tab;
    }

    /** The store ids, in the file's order. */
    public Set<String> stores() {
        return stores.keySet();
    }

    /** True if the player may open the shop outside a store. */
    public boolean anywhere(Player p) {
        return openAnywhere || p.hasPermission(PERM_ANYWHERE);
    }

    private boolean offered(Tab tab) {
        BooleanSupplier feature = features.get(tab);
        return tabs.contains(tab) && (feature == null || feature.getAsBoolean());
    }

    /** True if the tab is there for this player, in the store or in the whole shop. */
    public boolean visible(Player p, Tab tab, String store) {
        if (!offered(tab) || !p.hasPermission(PERM_USE) || !p.hasPermission(PERM_TAB + tab.key())) {
            return false;
        }
        if (store == null) {
            return true;
        }
        Set<Tab> sold = stores.get(store);
        return sold != null && sold.contains(tab) && allowed(p, PERM_STORE, store, PERM_STORE_ALL);
    }

    /**
     * Why the player can't buy on this tab from here ({@code not-sold}, {@code no-permission} or {@code store-only},
     * the end of a language key), or null if they can.
     */
    public String refusal(Player p, Tab tab, String store) {
        if (!offered(tab)) {
            return "not-sold";
        }
        if (!visible(p, tab, store)) {
            return "no-permission";
        }
        return store == null && !anywhere(p) ? "store-only" : null;
    }

    /** True if the player may open this tab and buy on it from here. */
    public boolean mayShop(Player p, Tab tab, String store) {
        return refusal(p, tab, store) == null;
    }

    /** The tabs the player may open from here, in the order of their buttons. */
    public List<Tab> tabs(Player p, String store) {
        return Arrays.stream(Tab.values()).filter(t -> mayShop(p, t, store)).toList();
    }

    /** True if the player may open the shop on this tab outside a store; else they are told why. */
    public boolean admits(Player p, Tab tab) {
        String why = refusal(p, tab, null);
        if (why != null) {
            lang.get().send(p, why.equals("store-only") ? "shop.store-only" : "shop.closed");
        }
        return why == null;
    }

    /** True if this player may buy this ammo kind or bag (explicitly denying it wins over shop.all). */
    public boolean mayBuyAmmo(Player p, String kindId) {
        return allowed(p, PERM_AMMO, kindId, PERM_AMMO_ALL);
    }

    private static boolean allowed(Player p, String prefix, String id, String all) {
        String own = prefix + id;
        return p.hasPermission(p.isPermissionSet(own) ? own : all);
    }
}
