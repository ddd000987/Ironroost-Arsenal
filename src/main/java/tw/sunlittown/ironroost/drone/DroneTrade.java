package tw.sunlittown.ironroost.drone;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.api.event.DroneBuyEvent;
import tw.sunlittown.ironroost.api.event.RepairEvent;
import tw.sunlittown.ironroost.api.event.ShopPurchaseEvent;
import tw.sunlittown.ironroost.api.event.UnitUpgradeEvent;
import tw.sunlittown.ironroost.shop.ShopMenus;
import tw.sunlittown.ironroost.weapon.UpgradeTrack;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.money.MoneyConfig;
import tw.sunlittown.turrets.money.Purse;
import tw.sunlittown.turrets.money.RepairRules;
import tw.sunlittown.turrets.money.RepairService;
import tw.sunlittown.turrets.upgrade.Cost;
import tw.sunlittown.turrets.upgrade.Payments;
import tw.sunlittown.turrets.upgrade.Receipt;

import java.util.ArrayList;
import java.util.List;

/**
 * Everything players pay for with drones: buying a type, upgrading, repairing, and the actions a type may
 * charge for (park, pursue, swap). Prices are the turrets' own {@link Cost} parts, paid the same way: every part is
 * asked first, then taken one by one (money last); if one fails, the parts already taken go back. A player with the
 * matching {@code .free} permission pays nothing. Money needs Vault and an economy plugin; without them a price with
 * money can't be paid, and nothing becomes free. Main thread only.
 */
final class DroneTrade {

    static final String PERM_SHOP = "ironroost.arsenal.drone.shop.";
    static final String PERM_SHOP_ALL = "ironroost.arsenal.drone.shop.all";
    static final String PERM_UPGRADE = "ironroost.arsenal.drone.upgrade";
    static final String PERM_UPGRADE_FREE = "ironroost.arsenal.drone.upgrade.free";
    static final String PERM_REPAIR = "ironroost.arsenal.drone.repair";
    static final String PERM_REPAIR_FREE = "ironroost.arsenal.drone.repair.free";
    static final String PERM_ACTIONS_FREE = "ironroost.arsenal.drone.costs.free";

    private final DronesCore core;

    DroneTrade(DronesCore core) {
        this.core = core;
    }

    // ------------------------------------------------------------------ paying

    /** Why a price can't be paid now (a language key under {@code drone.}), or null if it can. */
    static String denial(Player p, List<Cost> parts) {
        return Payments.denial(p, parts);
    }

    /** Takes every part (money last); gives back what was taken if one part fails. */
    static boolean pay(Player p, List<Cost> parts) {
        return Payments.pay(p, parts);
    }

    /** Settles paid parts once the thing paid for really happened (money goes to the income account). */
    static Receipt settle(Player p, List<Cost> parts) {
        return Payments.settle(p, parts);
    }

    /** Gives back paid parts when the thing paid for didn't happen after all. */
    static void refund(Player p, List<Cost> parts) {
        Payments.refund(p, parts);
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

    /** What buying this type costs this player (their discount taken off). */
    List<Cost> buyPrice(Player p, DroneType type) {
        return core.turrets().shopAccess().price(p, core.prices(type).shop());
    }

    /** Why the player can't buy this type now (in {@code store}, or null outside one), or null. */
    DronesCore.Answer buyDenial(Player p, PlayerDrones s, DroneType type, String store) {
        DronePrices prices = core.prices(type);
        if (!prices.shopEnabled()) {
            return DronesCore.Answer.no("shop.not-sold", "type", core.typeName(type));
        }
        if (!p.hasPermission(DronesCore.PERM_USE) || !mayBuy(p, type)) {
            return DronesCore.Answer.no("shop.no-permission", "type", core.typeName(type));
        }
        String shut = core.turrets().shopAccess().refusal(p, ShopMenus.Tab.DRONES, store);
        if (shut != null) {
            return DronesCore.Answer.no("shop." + shut, "type", core.typeName(type));
        }
        if (LooseDrones.has(s, type) && core.platform().inventories().emptySlots(p) == 0) { // it would be an item
            return DronesCore.Answer.no("inventory-full");
        }
        List<Cost> price = buyPrice(p, type);
        String why = denial(p, price);
        if (why != null) {
            return DronesCore.Answer.no("shop." + why, "type", core.typeName(type), "price", line(p, price));
        }
        return null;
    }

    DronesCore.Answer buy(Player p, String typeId, String store) {
        PlayerDrones s = core.player(p.getUniqueId());
        if (s == null || !s.ready()) {
            return DronesCore.Answer.no("syncing");
        }
        DroneType type = core.type(typeId);
        if (type == null) {
            return DronesCore.Answer.no("unknown-type", "type", String.valueOf(typeId));
        }
        DronesCore.Answer no = buyDenial(p, s, type, store);
        if (no != null) {
            return no;
        }
        if (core.loose().busy(p)) {
            return DronesCore.Answer.no("loose.wait");
        }
        if (core.platform().callEvent(new DroneBuyEvent(p, type.id())).isCancelled()) {
            return DronesCore.Answer.no("shop.cancelled", "type", core.typeName(type));
        }
        List<Cost> price = buyPrice(p, type);
        if (core.platform().callEvent(new ShopPurchaseEvent(p, ShopPurchaseEvent.Kind.DRONE, type.id(), 1,
                Payments.money(price), store)).isCancelled()) {
            return DronesCore.Answer.no("shop.cancelled", "type", core.typeName(type));
        }
        if (!pay(p, price)) {
            return DronesCore.Answer.no("shop.cant-afford", "type", core.typeName(type), "price", line(p, price));
        }
        if (!LooseDrones.has(s, type)) {
            core.turrets().tradeLog().bought(p, "drone", type.id(), 1, 0, settle(p, price), store);
            core.turrets().menus().sounds().purchase(p);
            core.grant(s, p.getUniqueId(), p.getName(), type);
            return DronesCore.Answer.ok("shop.bought", "type", core.typeName(type));
        }
        core.loose().make(p, type, 1, made -> {
            if (made) {
                core.turrets().tradeLog().bought(p, "drone", type.id(), 1, 0, settle(p, price), store);
                core.turrets().menus().sounds().purchase(p);
            } else {
                refund(p, price);
            }
            core.tell(p, made ? DronesCore.Answer.ok("shop.bought-item", "type", core.typeName(type)) : DronesCore.Answer.no("storage-busy"));
        });
        return DronesCore.Answer.ok("none");
    }

    // ------------------------------------------------------------------ upgrading

    /** What an upgrade is called. */
    net.kyori.adventure.text.Component upgradeName(UpgradeTrack track) {
        return core.lang().get("drone.upgrade-names." + track.id());
    }

    /** Why this upgrade of the drone can't go up a level now, or null. */
    DronesCore.Answer upgradeDenial(Player p, PlayerDrones s, Drone d, UpgradeTrack track) {
        DroneType type = core.type(d.typeId());
        if (type == null) {
            return DronesCore.Answer.no("unknown-type", "type", d.typeId());
        }
        if (!d.unlocked()) {
            return DronesCore.Answer.no("locked", "type", core.typeName(type));
        }
        int level = core.level(s, d, track), max = type.def().upgrades(s.group()).max(track);
        if (level >= max) {
            return DronesCore.Answer.no("upgrade.max-level", "type", core.typeName(type), "what", upgradeName(track), "level", level);
        }
        if (!p.hasPermission(PERM_UPGRADE)) {
            return DronesCore.Answer.no("upgrade.no-permission", "type", core.typeName(type));
        }
        DronePrices.LevelPrice next = core.prices(type).level(s.group(), track, level + 1);
        if (!next.permission().isEmpty() && !p.hasPermission(next.permission())) {
            return DronesCore.Answer.no("upgrade.level-permission", "type", core.typeName(type), "what", upgradeName(track),
                    "level", level + 1);
        }
        if (!p.hasPermission(PERM_UPGRADE_FREE)) {
            String why = denial(p, next.cost());
            if (why != null) {
                return DronesCore.Answer.no("upgrade." + why, "type", core.typeName(type), "what", upgradeName(track), "level", level + 1,
                        "price", line(p, next.cost()));
            }
        }
        return null;
    }

    /** {@code track} null: the only thing the type can upgrade; it has to be named if there are more. */
    DronesCore.Answer upgrade(Player p, String typeId, UpgradeTrack track) {
        PlayerDrones s = core.player(p.getUniqueId());
        if (s == null || !s.ready()) {
            return DronesCore.Answer.no("syncing");
        }
        Drone d = core.chosen(s, typeId);
        if (d == null) {
            return DronesCore.Answer.no("locked", "type", String.valueOf(typeId == null ? s.lastType() : typeId));
        }
        DroneType type = core.type(d.typeId());
        if (type != null) {
            var tracks = type.def().upgrades(s.group()).tracks();
            if (track == null && tracks.size() == 1) {
                track = tracks.iterator().next();
            }
            if (track == null || !tracks.contains(track)) {
                return DronesCore.Answer.no("upgrade.which", "type", core.typeName(type), "list",
                        String.join(", ", tracks.stream().map(UpgradeTrack::id).toList()));
            }
        }
        DronesCore.Answer no = upgradeDenial(p, s, d, track);
        if (no != null) {
            return no;
        }
        int to = core.level(s, d, track) + 1;
        if (core.platform().callEvent(new UnitUpgradeEvent(p, core.view(s, d), to, track.id())).isCancelled()) {
            return DronesCore.Answer.no("upgrade.cancelled", "type", core.typeName(type));
        }
        List<Cost> price = p.hasPermission(PERM_UPGRADE_FREE) ? List.of() : core.prices(type).level(s.group(), track, to).cost();
        if (!pay(p, price)) {
            return DronesCore.Answer.no("upgrade.cant-afford", "type", core.typeName(type), "what", upgradeName(track), "level", to,
                    "price", line(p, price));
        }
        Receipt paid = settle(p, price);
        core.setLevel(s, d, track, to);
        core.turrets().tradeLog().bought(p, "drone-upgrade",
                track == UpgradeTrack.LEVEL ? d.typeId() : d.typeId() + ":" + track.id(), 1, to, paid, null);
        var sound = core.turrets().upgrades().config();
        core.platform().effects().sound(DronesCore.pos(p.getLocation()), sound.sound(), sound.volume(), sound.pitch());
        core.turrets().menus().sounds().own();
        return DronesCore.Answer.ok("upgrade.done", "type", core.typeName(type), "what", upgradeName(track), "level", to,
                "max", type.def().upgrades(s.group()).max(track));
    }

    // ------------------------------------------------------------------ repairing

    RepairRules repairRules(DroneType type) {
        return core.prices(type).repair();
    }

    private Purse purse() {
        return core.turrets().purse();
    }

    private MoneyConfig money() {
        return core.turrets().money();
    }

    /** What repairing the drone now gives and costs this player. */
    RepairService.Quote quote(Player p, PlayerDrones s, Drone d) {
        DroneType type = core.type(d.typeId());
        RepairRules r = repairRules(type);
        double missing = Math.min(d.damageTaken(), core.maxHealth(s, d));
        return RepairService.price(purse(), money(), r, missing, p, p.hasPermission(PERM_REPAIR_FREE));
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
            if (!purse().active()) {
                return DronesCore.Answer.no("repair.payment-unavailable");
            }
            if (!purse().has(p, q.price())) {
                return DronesCore.Answer.no("repair.cant-afford", "price", purse().price(p, q.price()));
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
        if (core.platform().callEvent(new RepairEvent(p, RepairEvent.Kind.DRONE, d.typeId(), q.price())).isCancelled()) {
            return DronesCore.Answer.no("repair.cancelled");
        }
        Purse.Paid paid = Purse.Paid.NOTHING;
        if (!q.free() && q.price() > 0) {
            paid = purse().take(p, q.price());
            if (!paid.ok()) {
                return DronesCore.Answer.no("repair.cant-afford", "price", purse().price(p, q.price()));
            }
            purse().collect(paid);
        }
        d.setDamageTaken(d.damageTaken() - q.health());
        core.capture(s);
        if (paid.any()) {
            core.turrets().tradeLog().bought(p, "drone-repair", d.typeId(), 1, 0, Receipt.of(paid), null);
        }
        RepairRules rules = repairRules(type);
        if (s.active() != null && s.active().drone() == d) {
            core.platform().effects().sound(DronesCore.pos(s.active().body().location()), rules.sound(), rules.volume(), rules.pitch());
        }
        double max = core.maxHealth(s, d);
        Object amount = paid.any() ? purse().text(paid) : core.lang().get("drone.price-free");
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
