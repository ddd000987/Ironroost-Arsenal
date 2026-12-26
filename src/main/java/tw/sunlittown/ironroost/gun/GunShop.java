package tw.sunlittown.ironroost.gun;

import net.kyori.adventure.text.Component;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.ironroost.ammo.AmmoItem;
import tw.sunlittown.ironroost.api.event.ShopPurchaseEvent;
import tw.sunlittown.ironroost.shop.ShopAccess;
import tw.sunlittown.ironroost.shop.ShopMenus;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.upgrade.Cost;
import tw.sunlittown.turrets.upgrade.CostKind;
import tw.sunlittown.turrets.upgrade.Payments;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The gun and ammo shop: a gun file's {@code shop:} and an ammo kind's {@code shop:} in ammo.yml say what a
 * purchase gives and costs. Prices are the same parts drones and turret levels use ({@code items}, {@code money}),
 * paid the same way ({@link Payments}): every part is asked first, then taken (money last), and given back if one part
 * fails; money goes to {@code money.income-account} once the items were handed over. Money needs Vault and an economy
 * plugin: without them a price with money can't be paid, never becomes free, while a price in items alone still works.
 * A price with a part that couldn't be read can't be paid at all. Main thread only.
 */
public final class GunShop {

    public static final String PERM_SHOP_TYPE = "ironroost.arsenal.gun.shop.";
    public static final String PERM_SHOP_ALL = "ironroost.arsenal.gun.shop.all";
    /** The most items one purchase may give. */
    public static final int MAX_AMOUNT = 64;

    /** What one purchase gives and costs. {@code amount} items of the gun or ammo kind for {@code cost}. */
    public record Offer(int amount, List<Cost> cost) {
        public Offer {
            cost = List.copyOf(cost);
        }
    }

    /** The answer to a purchase: a language key under {@code gun.shop.} and its placeholders. */
    public record Answer(boolean ok, String key, Object[] placeholders) {
        static Answer no(String key, Object... ph) {
            return new Answer(false, key, ph);
        }

        static Answer yes(String key, Object... ph) {
            return new Answer(true, key, ph);
        }
    }

    /** The shop sections as read from the files, turned into prices once the reload is accepted. */
    record Raw(Map<String, ConfigurationSection> guns, Map<String, ConfigurationSection> ammo) {
    }

    private final GunsCore core;
    private Map<String, Offer> guns = Map.of();
    private Map<String, Offer> ammo = Map.of();

    GunShop(GunsCore core) {
        this.core = core;
    }

    // ------------------------------------------------------------------ reading

    /** The {@code shop:} sections of the gun files and of ammo.yml's kinds (nothing is read into prices yet). */
    static Raw raw(Map<String, GunType> types, YamlConfiguration ammoFile) {
        Map<String, ConfigurationSection> g = new LinkedHashMap<>();
        for (GunType t : types.values()) {
            ConfigurationSection s = t.settings().getConfigurationSection("shop");
            if (s != null) {
                g.put(t.id(), s);
            }
        }
        Map<String, ConfigurationSection> a = new LinkedHashMap<>();
        ConfigurationSection items = ammoFile == null ? null : ammoFile.getConfigurationSection("items");
        if (items != null) {
            for (String id : items.getKeys(false)) {
                ConfigurationSection s = items.getConfigurationSection(id + ".shop");
                if (s != null) {
                    a.put(id.toLowerCase(java.util.Locale.ROOT), s);
                }
            }
        }
        // the infinite ammo box is sold only once the owner gives it a shop: section
        ConfigurationSection box = ammoFile == null ? null
                : ammoFile.getConfigurationSection(tw.sunlittown.ironroost.ammo.AmmoCatalog.BOX_ID + ".shop");
        if (box != null) {
            a.put(tw.sunlittown.ironroost.ammo.AmmoCatalog.BOX_ID, box);
        }
        ConfigurationSection bags = ammoFile == null ? null
                : ammoFile.getConfigurationSection(tw.sunlittown.ironroost.ammo.AmmoBags.SECTION + ".types");
        for (String id : bags == null ? List.<String>of() : List.copyOf(bags.getKeys(false))) {
            ConfigurationSection s = bags.getConfigurationSection(id + ".shop");
            if (s != null) {
                a.putIfAbsent(id.toLowerCase(java.util.Locale.ROOT), s);
            }
        }
        return new Raw(g, a);
    }

    /**
     * Turns the shop sections into prices (after the reload was accepted: an {@code ammo:} part of a price needs the
     * new ammo kinds). Problems go to {@code problems}; a gun or kind whose shop section is switched off isn't sold.
     */
    void load(Raw raw, Map<String, CostKind> kinds, tw.sunlittown.ironroost.ammo.AmmoCatalog catalog, List<String> problems) {
        Map<String, Offer> g = new LinkedHashMap<>();
        for (Map.Entry<String, ConfigurationSection> e : raw.guns().entrySet()) {
            Offer o = offer(e.getValue(), kinds, problems, "guns/" + e.getKey() + ".yml shop");
            if (o != null) {
                g.put(e.getKey(), o);
            }
        }
        Map<String, Offer> a = new LinkedHashMap<>();
        for (Map.Entry<String, ConfigurationSection> e : raw.ammo().entrySet()) {
            if (catalog.sellable(e.getKey()) == null) {
                continue; // a kind the catalog refused is reported there
            }
            Offer o = offer(e.getValue(), kinds, problems, "ammo.yml " + e.getValue().getCurrentPath());
            if (o != null) {
                a.put(e.getKey(), o);
            }
        }
        guns = java.util.Collections.unmodifiableMap(g); // in file order (the menu shows them so)
        ammo = java.util.Collections.unmodifiableMap(a);
    }

    private static Offer offer(ConfigurationSection s, Map<String, CostKind> kinds, List<String> problems, String where) {
        if (!s.getBoolean("enabled", true)) {
            return null;
        }
        int amount = s.getInt("amount", 1);
        if (amount < 1 || amount > MAX_AMOUNT) {
            problems.add(where + ".amount: " + s.get("amount") + " must be from 1 to " + MAX_AMOUNT + "; using 1");
            amount = 1;
        }
        return new Offer(amount, Payments.read(s, "cost", kinds, problems, where + ".cost"));
    }

    /** The guns for sale, by type id, in file order. */
    public Map<String, Offer> guns() {
        return guns;
    }

    /** The ammo kinds for sale, by code, in ammo.yml order. */
    public Map<String, Offer> ammo() {
        return ammo;
    }

    /** True if some price needs money (to warn when there's no economy). */
    boolean usesMoney() {
        return guns.values().stream().anyMatch(o -> Payments.usesMoney(o.cost()))
                || ammo.values().stream().anyMatch(o -> Payments.usesMoney(o.cost()));
    }

    /** What an offer costs this player (their discount taken off). */
    List<Cost> price(Player p, Offer o) {
        return core.turrets().shopAccess().price(p, o.cost());
    }

    /** The money part of buying one gun of this type in the shop (0 if not sold or no money cost). */
    public double moneyPricePerGun(String typeId) {
        Offer o = guns.get(typeId);
        if (o == null || o.amount() <= 0) {
            return 0;
        }
        double sum = 0;
        for (Cost c : o.cost()) {
            if (c instanceof tw.sunlittown.turrets.upgrade.MoneyCost mc) {
                sum += mc.amount();
            }
        }
        return sum / o.amount();
    }

    // ------------------------------------------------------------------ permissions

    /** True if this player may buy this gun type (explicitly denying the type wins over shop.all). */
    public static boolean mayBuy(Player p, String typeId) {
        String own = PERM_SHOP_TYPE + typeId;
        if (p.isPermissionSet(own)) {
            return p.hasPermission(own);
        }
        return p.hasPermission(PERM_SHOP_ALL);
    }

    // ------------------------------------------------------------------ buying

    /** Why this player can't buy this gun now (in {@code store}, or null outside one), or null. */
    public Answer gunDenial(Player p, GunType type, String store) {
        if (!core.settings().enabled()) {
            return Answer.no("disabled");
        }
        Offer o = type == null ? null : guns.get(type.id());
        if (o == null) {
            return Answer.no("not-sold", "item", type == null ? "?" : core.name(type));
        }
        String shut = core.turrets().shopAccess().refusal(p, ShopMenus.Tab.GUNS, store);
        if (shut != null) {
            return Answer.no(shut, "item", core.name(type));
        }
        if (!mayBuy(p, type.id())) {
            return Answer.no("no-permission", "item", core.name(type));
        }
        List<Cost> price = price(p, o);
        String why = Payments.denial(p, price);
        if (why != null) {
            return Answer.no(why, "item", core.name(type), "price", line(p, price));
        }
        return null;
    }

    /** {@link #buyGun(Player, String, String)} outside a store. */
    public Answer buyGun(Player p, String typeId) {
        return buyGun(p, typeId, null);
    }

    /**
     * Buys a gun: the price is taken, then {@code amount} new guns (each with its own id and a full magazine; grenades
     * as one stack) go into the inventory, what doesn't fit is dropped at the player's feet. If the guns can't be made,
     * the price goes back.
     */
    public Answer buyGun(Player p, String typeId, String store) {
        GunType type = core.registry().get(typeId);
        if (type == null) {
            return Answer.no("unknown", "item", String.valueOf(typeId));
        }
        Answer no = gunDenial(p, type, store);
        if (no != null) {
            return no;
        }
        Offer o = guns.get(type.id());
        List<Cost> price = price(p, o);
        if (cancelled(p, ShopPurchaseEvent.Kind.GUN, type.id(), o.amount(), price, store)) {
            return Answer.no("cancelled", "item", core.name(type));
        }
        if (!Payments.pay(p, price)) {
            return Answer.no("cant-afford", "item", core.name(type), "price", line(p, price));
        }
        List<ItemStack> made = new ArrayList<>();
        for (int i = 0; i < o.amount(); i++) {
            ItemStack item = core.newItem(type);
            if (item == null) {
                Payments.refund(p, price);
                return Answer.no("failed", "item", core.name(type));
            }
            made.add(item);
        }
        for (ItemStack item : made) {
            core.port().give(p, item);
        }
        core.turrets().tradeLog().bought(p, "gun", type.id(), o.amount(), 0, Payments.settle(p, price), store);
        core.turrets().menus().sounds().purchase(p);
        return Answer.yes("bought", "amount", o.amount(), "item", core.name(type), "price", line(p, price));
    }

    /** Why this player can't buy this ammo kind now (in {@code store}, or null outside one), or null. */
    public Answer ammoDenial(Player p, String kindId, String store) {
        // not switched off with the guns: turrets and drones use the ammo too
        AmmoItem kind = core.turrets().ammo().catalog().sellable(kindId);
        Offer o = kind == null ? null : ammo.get(kind.id());
        if (o == null) {
            return Answer.no("not-sold", "item", kind == null ? String.valueOf(kindId) : ammoName(kind));
        }
        ShopAccess access = core.turrets().shopAccess();
        String shut = access.refusal(p, ShopMenus.Tab.AMMO, store);
        if (shut != null) {
            return Answer.no(shut, "item", ammoName(kind));
        }
        if (!access.mayBuyAmmo(p, kind.id())) {
            return Answer.no("no-permission", "item", ammoName(kind));
        }
        List<Cost> price = price(p, o);
        String why = Payments.denial(p, price);
        if (why != null) {
            return Answer.no(why, "item", ammoName(kind), "price", line(p, price));
        }
        return null;
    }

    /** {@link #buyAmmo(Player, String, String)} outside a store. */
    public Answer buyAmmo(Player p, String kindId) {
        return buyAmmo(p, kindId, null);
    }

    /** Buys {@code amount} items of an ammo kind (the shared ammo items turrets and drones take too). */
    public Answer buyAmmo(Player p, String kindId, String store) {
        Answer no = ammoDenial(p, kindId, store);
        if (no != null) {
            return no;
        }
        AmmoItem kind = core.turrets().ammo().catalog().sellable(kindId);
        Offer o = ammo.get(kind.id());
        List<Cost> price = price(p, o);
        if (cancelled(p, ShopPurchaseEvent.Kind.AMMO, kind.id(), o.amount(), price, store)) {
            return Answer.no("cancelled", "item", ammoName(kind));
        }
        if (!Payments.pay(p, price)) {
            return Answer.no("cant-afford", "item", ammoName(kind), "price", line(p, price));
        }
        core.reloading().pouch().give(p, kind, o.amount());
        core.turrets().tradeLog().bought(p, "ammo", kind.id(), o.amount(), 0, Payments.settle(p, price), store);
        core.turrets().menus().sounds().purchase(p);
        return Answer.yes("bought", "amount", o.amount(), "item", ammoName(kind), "price", line(p, price));
    }

    /** Asks other plugins about a purchase; true if one stopped it. */
    private boolean cancelled(Player p, ShopPurchaseEvent.Kind kind, String item, int amount, List<Cost> price, String store) {
        return core.platform().callEvent(new ShopPurchaseEvent(p, kind, item, amount, Payments.money(price), store)).isCancelled();
    }

    // ------------------------------------------------------------------ texts

    /** The name players see for an ammo kind. */
    public Component ammoName(AmmoItem kind) {
        return core.turrets().ammo().name(kind, core.lang());
    }

    /** The lines of a price for a menu (each part says whether the player has enough). */
    public List<Component> describe(Player p, List<Cost> parts) {
        List<Component> out = new ArrayList<>();
        if (parts.isEmpty()) {
            out.add(Lang.noItalic(core.lang().get("gun.shop.free")));
            return out;
        }
        for (Cost c : parts) {
            out.addAll(c.describe(p, core.lang()));
        }
        return out;
    }

    /** A price in one line for chat ("100 coins; 4 x Iron Ingot"), or "free". */
    public Component line(Player p, List<Cost> parts) {
        if (parts.isEmpty()) {
            return core.lang().get("gun.shop.free");
        }
        Component out = Component.empty();
        boolean first = true;
        for (Cost c : parts) {
            for (Component line : c.describe(p, core.lang())) {
                if (!first) {
                    out = out.append(Component.text("; "));
                }
                out = out.append(line);
                first = false;
            }
        }
        return out;
    }

    /** Tells the player what a purchase came to. */
    public void tell(Player p, Answer a) {
        core.turrets().menus().sounds().answered(a.ok());
        core.lang().send(p, "gun.shop." + a.key(), a.placeholders());
    }
}
