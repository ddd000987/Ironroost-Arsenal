package tw.sunlittown.ironroost.shop;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.shop.ShopMenus.Tab;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.upgrade.Cost;
import tw.sunlittown.turrets.upgrade.MoneyCost;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Who may use which part of the shop, from where and at what discount: config.yml's {@code shop:} section and the shop
 * permissions. Menus, commands and purchases all ask here. A store is a named set of tabs that {@code /ars shop open} opens for a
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
    public static final String PERM_DISCOUNT = "ironroost.arsenal.shop.discount.";

    private final Platform platform;
    private final Supplier<Lang> lang;
    private final Map<Tab, BooleanSupplier> features = new EnumMap<>(Tab.class);
    private Set<Tab> tabs = EnumSet.allOf(Tab.class);
    private Map<String, Set<Tab>> stores = Map.of();
    private boolean openAnywhere = true;
    /** The percent off by discount name. */
    private Map<String, Double> discounts = Map.of();

    public ShopAccess(Platform platform, Supplier<Lang> lang) {
        this.platform = platform;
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
        discounts = readDiscounts(shop, problems);
        // names made up in the file: nobody's unless given, not every operator's
        discounts.keySet().forEach(n -> platform.declarePermission(PERM_DISCOUNT + n, "Shop discount " + n));
        tabs = on;
        stores = Collections.unmodifiableMap(found);
        openAnywhere = shop == null || shop.getBoolean("open-anywhere", true);
        if (!openAnywhere && stores.isEmpty()) {
            problems.add("config.yml shop.open-anywhere: false, but shop.stores has no store, so there is nowhere to shop");
        }
    }

    private static Map<String, Double> readDiscounts(ConfigurationSection shop, List<String> problems) {
        Map<String, Double> out = new LinkedHashMap<>();
        ConfigurationSection list = shop == null ? null : shop.getConfigurationSection("discounts");
        if (list == null) {
            if (shop != null && shop.contains("discounts")) {
                problems.add("config.yml shop.discounts: write a name and a percent on each line, for example vip: 10");
            }
            return out;
        }
        for (String name : list.getKeys(false)) {
            String where = "config.yml shop.discounts." + name;
            if (!name.matches("[a-zA-Z0-9_-]+")) {
                problems.add(where + ": names may only use letters, digits, _ and -; skipped");
                continue;
            }
            if (!(list.get(name) instanceof Number n) || !(n.doubleValue() >= 0 && n.doubleValue() <= 100)) {
                problems.add(where + ": '" + list.get(name) + "' must be a percent from 0 to 100; skipped");
                continue;
            }
            out.put(name.toLowerCase(Locale.ROOT), n.doubleValue());
        }
        return out;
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

    /** The percent off this player's shop prices: the highest of their discounts, 0 without one. */
    public double discount(Player p) {
        double best = 0;
        for (Map.Entry<String, Double> e : discounts.entrySet()) {
            if (e.getValue() > best && p.hasPermission(PERM_DISCOUNT + e.getKey())) {
                best = e.getValue();
            }
        }
        return best;
    }

    /**
     * A shop price as this player pays it: the money less their discount, items as listed. Pay, settle and refund
     * with the same list.
     */
    public List<Cost> price(Player p, List<Cost> listed) {
        double off = discount(p);
        if (off <= 0) {
            return listed;
        }
        return listed.stream().map(c -> c instanceof MoneyCost m ? m.discounted(off) : c)
                .filter(c -> !(c instanceof MoneyCost m && m.amount() <= 0)).toList();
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
