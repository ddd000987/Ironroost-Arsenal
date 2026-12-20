package tw.sunlittown.ironroost.drone;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.api.event.DroneBuyEvent;
import tw.sunlittown.ironroost.api.event.UnitUpgradeEvent;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.money.MoneyConfig;
import tw.sunlittown.turrets.money.RepairRules;
import tw.sunlittown.turrets.money.RepairService;
import tw.sunlittown.turrets.platform.Wallet;
import tw.sunlittown.turrets.upgrade.Cost;
import tw.sunlittown.turrets.upgrade.MoneyCost;

import java.util.ArrayList;
import java.util.List;

/**
 * Everything players pay for with drones (plan 7.2): buying a type, upgrading, repairing, and the actions a type may
 * charge for (park, pursue, swap). Prices are the turrets' own {@link Cost} parts, paid the same way: every part is
 * asked first, then taken one by one (money last); if one fails, the parts already taken go back. A player with the
 * matching {@code .free} permission pays nothing. Money needs Vault and an economy plugin; without them a price with
 * money can't be paid, and nothing becomes free. Main thread only.
 */
final class DroneTrade {

    static final String PERM_SHOP = "ironroost.drone.shop.";
    static final String PERM_SHOP_ALL = "ironroost.drone.shop.all";
    static final String PERM_UPGRADE = "ironroost.drone.upgrade";
    static final String PERM_UPGRADE_FREE = "ironroost.drone.upgrade.free";
    static final String PERM_REPAIR = "ironroost.drone.repair";
    static final String PERM_REPAIR_FREE = "ironroost.drone.repair.free";
    static final String PERM_ACTIONS_FREE = "ironroost.drone.costs.free";

    private final DronesCore core;

    DroneTrade(DronesCore core) {
        this.core = core;
    }

    // ------------------------------------------------------------------ paying

    /** Why a price can't be paid now (a language key under {@code drone.}), or null if it can. */
    static String denial(Player p, List<Cost> parts) {
        for (Cost c : parts) {
            if (!c.available()) {
                return "payment-unavailable";
            }
        }
        for (Cost c : parts) {
            if (!c.canPay(p)) {
                return "cant-afford";
            }
        }
        return null;
    }

    /** Takes every part (money last); gives back what was taken if one part fails. */
    static boolean pay(Player p, List<Cost> parts) {
        List<Cost> paid = new ArrayList<>();
        for (Cost c : parts) {
            if (!c.pay(p)) {
                for (Cost done : paid) {
                    done.refund(p);
                }
                return false;
            }
            paid.add(c);
        }
        return true;
    }

    /** Settles paid parts once the thing paid for really happened (money goes to the income account). */
    static void settle(Player p, List<Cost> parts) {
        for (Cost c : parts) {
            c.settled(p);
        }
    }

    /** Gives back paid parts when the thing paid for didn't happen after all. */
    static void refund(Player p, List<Cost> parts) {
        for (Cost c : parts) {
            c.refund(p);
        }
    }

    /** The lines of a price for a menu or a message (each part says whether the player has enough). */
    List<Component> describe(Player p, List<Cost> parts) {
        List<Component> out = new ArrayList<>();
        for (Cost c : parts) {
            out.addAll(c.describe(p, core.lang()));
        }
        return out;
    }

    /** A price in one line for chat ("100 coins, 4 x Iron Ingot"), or "free". */
    Component line(Player p, List<Cost> parts) {
        if (parts.isEmpty()) {
            return core.lang().get("drone.price-free");
        }
        Component out = Component.empty();
        boolean first = true;
        for (Component c : describe(p, parts)) {
            if (!first) {
                out = out.append(Component.text("; "));
            }
            out = out.append(c);
            first = false;
        }
        return out;
    }

    // ------------------------------------------------------------------ buying

    /** True if this player may buy this type (explicitly denying the type wins over shop.all). */
    static boolean mayBuy(Player p, DroneType type) {
        String own = PERM_SHOP + type.id();
        if (p.isPermissionSet(own)) {
            return p.hasPermission(own);
        }
        return p.hasPermission(PERM_SHOP_ALL);
    }

    /** Why the player can't buy this type now, or null. */
    DronesCore.Answer buyDenial(Player p, PlayerDrones s, DroneType type) {
        DronePrices prices = core.prices(type);
        if (!prices.shopEnabled()) {
            return DronesCore.Answer.no("shop.not-sold", "type", core.typeName(type));
        }
        if (!p.hasPermission(DronesCore.PERM_USE) || !mayBuy(p, type)) {
            return DronesCore.Answer.no("shop.no-permission", "type", core.typeName(type));
        }
        Drone d = s.drone(type.id());
        if (d != null && d.unlocked()) {
            return DronesCore.Answer.no("shop.owned", "type", core.typeName(type));
        }
        String why = denial(p, prices.shop());
        if (why != null) {
            return DronesCore.Answer.no("shop." + why, "type", core.typeName(type), "price", line(p, prices.shop()));
        }
        return null;
    }

    DronesCore.Answer buy(Player p, String typeId) {
        PlayerDrones s = core.player(p.getUniqueId());
        if (s == null || !s.ready()) {
            return DronesCore.Answer.no("syncing");
        }
        DroneType type = core.type(typeId);
        if (type == null) {
            return DronesCore.Answer.no("unknown-type", "type", String.valueOf(typeId));
        }
        DronesCore.Answer no = buyDenial(p, s, type);
        if (no != null) {
            return no;
        }
        if (core.platform().callEvent(new DroneBuyEvent(p, type.id())).isCancelled()) {
            return DronesCore.Answer.no("shop.cancelled", "type", core.typeName(type));
        }
        List<Cost> price = core.prices(type).shop();
        if (!pay(p, price)) {
            return DronesCore.Answer.no("shop.cant-afford", "type", core.typeName(type), "price", line(p, price));
        }
        settle(p, price);
        core.grant(s, p.getUniqueId(), p.getName(), type);
        return DronesCore.Answer.ok("shop.bought", "type", core.typeName(type));
    }

    // ------------------------------------------------------------------ upgrading

    /** The highest level of a type for this player's group. */
    int maxLevel(PlayerDrones s, DroneType type) {
        return type.def().maxLevel(s.group());
    }

    /** Why the drone can't go up a level now, or null. */
    DronesCore.Answer upgradeDenial(Player p, PlayerDrones s, Drone d) {
        DroneType type = core.type(d.typeId());
        if (type == null) {
            return DronesCore.Answer.no("unknown-type", "type", d.typeId());
        }
        if (!d.unlocked()) {
            return DronesCore.Answer.no("locked", "type", core.typeName(type));
        }
        int max = maxLevel(s, type);
        if (d.level() >= max) {
            return DronesCore.Answer.no("upgrade.max-level", "type", core.typeName(type), "level", d.level());
        }
        if (!p.hasPermission(PERM_UPGRADE)) {
            return DronesCore.Answer.no("upgrade.no-permission", "type", core.typeName(type));
        }
        DronePrices.LevelPrice next = core.prices(type).level(s.group(), d.level() + 1);
        if (!next.permission().isEmpty() && !p.hasPermission(next.permission())) {
            return DronesCore.Answer.no("upgrade.level-permission", "type", core.typeName(type), "level", d.level() + 1);
        }
        if (!p.hasPermission(PERM_UPGRADE_FREE)) {
            String why = denial(p, next.cost());
            if (why != null) {
                return DronesCore.Answer.no("upgrade." + why, "type", core.typeName(type), "level", d.level() + 1,
                        "price", line(p, next.cost()));
            }
        }
        return null;
    }

    DronesCore.Answer upgrade(Player p, String typeId) {
        PlayerDrones s = core.player(p.getUniqueId());
        if (s == null || !s.ready()) {
            return DronesCore.Answer.no("syncing");
        }
        Drone d = core.chosen(s, typeId);
        if (d == null) {
            return DronesCore.Answer.no("locked", "type", String.valueOf(typeId == null ? s.lastType() : typeId));
        }
        DronesCore.Answer no = upgradeDenial(p, s, d);
        if (no != null) {
            return no;
        }
        DroneType type = core.type(d.typeId());
        int to = d.level() + 1;
        if (core.platform().callEvent(new UnitUpgradeEvent(p, core.view(s, d), to)).isCancelled()) {
            return DronesCore.Answer.no("upgrade.cancelled", "type", core.typeName(type));
        }
        List<Cost> price = p.hasPermission(PERM_UPGRADE_FREE) ? List.of() : core.prices(type).level(s.group(), to).cost();
        if (!pay(p, price)) {
            return DronesCore.Answer.no("upgrade.cant-afford", "type", core.typeName(type), "level", to, "price", line(p, price));
        }
        settle(p, price);
        d.setLevel(to);
        core.levelChanged(s, d);
        return DronesCore.Answer.ok("upgrade.done", "type", core.typeName(type), "level", to, "max", maxLevel(s, type));
    }

    // ------------------------------------------------------------------ repairing

    RepairRules repairRules(DroneType type) {
        return core.prices(type).repair();
    }

    private Wallet wallet() {
        return core.platform().wallet();
    }

    private MoneyConfig money() {
        return core.turrets().money();
    }

    /** What repairing the drone now gives and costs this player. */
    RepairService.Quote quote(Player p, PlayerDrones s, Drone d) {
        DroneType type = core.type(d.typeId());
        RepairRules r = repairRules(type);
        double missing = Math.min(d.damageTaken(), core.maxHealth(s, d));
        return RepairService.price(wallet(), money(), r, missing, p, p.hasPermission(PERM_REPAIR_FREE));
    }

    DronesCore.Answer repairDenial(Player p, PlayerDrones s, Drone d) {
        DroneType type = core.type(d.typeId());
        if (type == null) {
            return DronesCore.Answer.no("unknown-type", "type", d.typeId());
        }
        RepairRules r = repairRules(type);
        if (!r.enabled()) {
            return DronesCore.Answer.no("repair.disabled");
        }
        if (d.damageTaken() <= 0.0001) {
            return DronesCore.Answer.no("repair.full", "type", core.typeName(type));
        }
        if (!p.hasPermission(PERM_REPAIR)) {
            return DronesCore.Answer.no("repair.no-permission");
        }
        long since = core.platform().nowMillis() - d.lastHitMillis();
        if (r.waitAfterDamageSeconds() > 0 && d.lastHitMillis() > 0 && since < r.waitAfterDamageSeconds() * 1000) {
            long left = Math.max(1, (long) Math.ceil(r.waitAfterDamageSeconds() - since / 1000.0));
            return DronesCore.Answer.no("repair.recently-hit", "seconds", left);
        }
        RepairService.Quote q = quote(p, s, d);
        if (!q.free() && q.price() > 0) {
            if (!money().enabled() || !wallet().active()) {
                return DronesCore.Answer.no("repair.payment-unavailable");
            }
            if (!wallet().has(p, q.price())) {
                return DronesCore.Answer.no("repair.cant-afford", "price", wallet().format(q.price()));
            }
        }
        return null;
    }

    DronesCore.Answer repair(Player p, String typeId) {
        PlayerDrones s = core.player(p.getUniqueId());
        if (s == null || !s.ready()) {
            return DronesCore.Answer.no("syncing");
        }
        Drone d = core.chosen(s, typeId);
        if (d == null) {
            return DronesCore.Answer.no("locked", "type", String.valueOf(typeId == null ? s.lastType() : typeId));
        }
        DronesCore.Answer no = repairDenial(p, s, d);
        if (no != null) {
            return no;
        }
        DroneType type = core.type(d.typeId());
        RepairService.Quote q = quote(p, s, d);
        double paid = 0;
        if (!q.free() && q.price() > 0) {
            Wallet.Result r = wallet().take(p, q.price());
            if (!r.ok()) {
                return DronesCore.Answer.no("repair.cant-afford", "price", wallet().format(q.price()));
            }
            paid = r.amount();
            MoneyCost.collect(core.platform(), money(), paid);
        }
        d.setDamageTaken(d.damageTaken() - q.health());
        core.capture(s);
        RepairRules rules = repairRules(type);
        if (s.active() != null && s.active().drone() == d) {
            core.platform().effects().sound(DronesCore.pos(s.active().body().location()), rules.sound(), rules.volume(), rules.pitch());
        }
        double max = core.maxHealth(s, d);
        Object amount = paid > 0 ? wallet().format(paid) : core.lang().get("drone.price-free");
        return DronesCore.Answer.ok(q.partial() ? "repair.done-partial" : "repair.done", "type", core.typeName(type),
                "health", DronesCore.fmt(d.health(max)), "max", DronesCore.fmt(max), "price", amount);
    }

    // ------------------------------------------------------------------ actions

    /**
     * Charges what the type's {@code costs:} asks for an action (park, pursue, swap). Returns null when it is free or
     * was paid, else why it wasn't (nothing taken then).
     */
    DronesCore.Answer charge(Player p, DroneType type, String action) {
        if (type == null || p.hasPermission(PERM_ACTIONS_FREE)) {
            return null;
        }
        List<Cost> price = core.prices(type).action(action);
        if (price.isEmpty()) {
            return null;
        }
        String why = denial(p, price);
        if (why != null || !pay(p, price)) {
            return DronesCore.Answer.no("cost." + (why == null ? "cant-afford" : why), "action",
                    core.lang().get("drone.cost.action." + action), "price", line(p, price));
        }
        settle(p, price);
        return null;
    }

    /** For messages: a price with nothing paid yet. */
    static Lang lang(DronesCore core) {
        return core.lang();
    }
}
