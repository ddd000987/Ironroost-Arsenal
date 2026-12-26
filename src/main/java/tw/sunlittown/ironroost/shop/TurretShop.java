package tw.sunlittown.ironroost.shop;

import net.kyori.adventure.text.Component;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.ironroost.api.event.ShopPurchaseEvent;
import tw.sunlittown.turrets.TurretsCore;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.type.TurretType;
import tw.sunlittown.turrets.upgrade.Cost;
import tw.sunlittown.turrets.upgrade.Payments;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

/**
 * The turret shop: a turret type's {@code shop:} says whether it is sold and at what price; one purchase gives one
 * level 1 turret item. Prices are the parts drones, guns and turret levels use and are paid the same way
 * ({@link Payments}): a price with money can't be paid without Vault and an economy plugin, one that couldn't be read
 * can't be paid at all, and nothing becomes free. Main thread only.
 */
public final class TurretShop {

    public static final String PERM_SHOP_TYPE = "ironroost.arsenal.turret.shop.";
    public static final String PERM_SHOP_ALL = "ironroost.arsenal.turret.shop.all";

    /** The answer to a purchase: a language key under {@code turret-shop.} and its placeholders. */
    public record Answer(boolean ok, String key, Object[] placeholders) {
        static Answer no(String key, Object... ph) {
            return new Answer(false, key, ph);
        }

        static Answer yes(String key, Object... ph) {
            return new Answer(true, key, ph);
        }
    }

    private final TurretsCore core;
    private Map<String, List<Cost>> offers = Map.of();

    public TurretShop(TurretsCore core) {
        this.core = core;
        core.loadListeners.add((config, problems) -> load(problems));
    }

    /** Reads the prices of the types now in use (after every start or accepted reload). */
    private void load(List<String> problems) {
        Map<String, List<Cost>> out = new LinkedHashMap<>();
        for (TurretType t : core.types().all()) {
            ConfigurationSection s = t.section().getConfigurationSection("shop");
            if (s == null || !s.getBoolean("enabled", true)) {
                continue;
            }
            String where = "turrets: " + t.id() + " shop.cost";
            out.put(t.id(), Payments.read(s, "cost", core.upgrades().costKinds(), problems, where));
        }
        offers = Collections.unmodifiableMap(out);
        if (offers.values().stream().anyMatch(Payments::usesMoney)) {
            String problem = core.purse().problem();
            if (problem != null) {
                problems.add(problem + ": turret prices in money (shop) can't be paid for now; prices in items still work");
            }
        }
    }

    /** The turret types for sale and their prices, by type id. */
    public Map<String, List<Cost>> offers() {
        return offers;
    }

    /** What a type for sale costs this player (their discount taken off). */
    public List<Cost> price(Player p, String typeId) {
        return core.shopAccess().price(p, offers.get(typeId));
    }

    /** True if this player may buy this type (explicitly denying the type wins over shop.all). */
    public static boolean mayBuy(Player p, String typeId) {
        String own = PERM_SHOP_TYPE + typeId;
        if (p.isPermissionSet(own)) {
            return p.hasPermission(own);
        }
        return p.hasPermission(PERM_SHOP_ALL);
    }

    /** Why this player can't buy this type now (in {@code store}, or null outside one), or null. */
    public Answer denial(Player p, TurretType type, String store) {
        if (type == null || !offers.containsKey(type.id())) {
            return Answer.no("not-sold", "item", type == null ? "?" : Lang.typeLabel(type));
        }
        String shut = core.shopAccess().refusal(p, ShopMenus.Tab.TURRETS, store);
        if (shut != null) {
            return Answer.no(shut, "item", Lang.typeLabel(type));
        }
        if (!mayBuy(p, type.id())) {
            return Answer.no("no-permission", "item", Lang.typeLabel(type));
        }
        List<Cost> price = price(p, type.id());
        String why = Payments.denial(p, price);
        if (why != null) {
            return Answer.no(why, "item", Lang.typeLabel(type), "price", line(p, price));
        }
        return null;
    }

    /** {@link #buy(Player, String, String)} outside a store. */
    public Answer buy(Player p, String typeId) {
        return buy(p, typeId, null);
    }

    /**
     * Buys one level 1 turret: the price is taken, then the item goes into the inventory, or is dropped at the player
     * if it doesn't fit. If the item can't be made, the price goes back.
     */
    public Answer buy(Player p, String typeId, String store) {
        TurretType type = core.types().get(typeId);
        if (type == null) {
            return Answer.no("unknown", "item", String.valueOf(typeId));
        }
        Answer no = denial(p, type, store);
        if (no != null) {
            return no;
        }
        List<Cost> price = price(p, type.id());
        if (core.platform().callEvent(new ShopPurchaseEvent(p, ShopPurchaseEvent.Kind.TURRET, type.id(), 1,
                Payments.money(price), store)).isCancelled()) {
            return Answer.no("cancelled", "item", Lang.typeLabel(type));
        }
        if (!Payments.pay(p, price)) {
            return Answer.no("cant-afford", "item", Lang.typeLabel(type), "price", line(p, price));
        }
        ItemStack item = null;
        try {
            item = core.service().newTurretItem(type, 1, 1, p);
        } catch (RuntimeException e) {
            core.platform().logger().log(Level.WARNING, "Could not make the turret item of " + type.id(), e);
        }
        if (item == null) {
            Payments.refund(p, price);
            return Answer.no("failed", "item", Lang.typeLabel(type));
        }
        core.service().give(p, item, true, null);
        core.tradeLog().bought(p, "turret", type.id(), 1, 0, Payments.settle(p, price), store);
        core.menus().sounds().purchase(p);
        return Answer.yes("bought", "item", Lang.typeLabel(type), "price", line(p, price));
    }

    /** The lines of a price for a menu (each part says whether the player has enough). */
    public List<Component> describe(Player p, List<Cost> parts) {
        List<Component> out = new ArrayList<>();
        if (parts.isEmpty()) {
            out.add(Lang.noItalic(core.lang().get("turret-shop.free")));
            return out;
        }
        for (Cost c : parts) {
            out.addAll(c.describe(p, core.lang()));
        }
        return out;
    }

    /** A price in one line for chat, or "free". */
    public Component line(Player p, List<Cost> parts) {
        if (parts.isEmpty()) {
            return core.lang().get("turret-shop.free");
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
        core.menus().sounds().answered(a.ok());
        core.lang().send(p, "turret-shop." + a.key(), a.placeholders());
    }
}
