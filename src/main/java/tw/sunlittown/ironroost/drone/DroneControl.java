package tw.sunlittown.ironroost.drone;

import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.ironroost.drone.weapon.DroneWeapon;
import tw.sunlittown.ironroost.api.event.ShopPurchaseEvent;
import tw.sunlittown.ironroost.shop.ShopMenus;
import tw.sunlittown.ironroost.target.Purpose;
import tw.sunlittown.ironroost.target.TargetPolicy;
import tw.sunlittown.ironroost.weapon.ResolvedStats;
import tw.sunlittown.turrets.platform.OrderMark;
import tw.sunlittown.turrets.platform.Visuals;
import tw.sunlittown.turrets.upgrade.Cost;
import tw.sunlittown.turrets.upgrade.Payments;

import java.util.List;

/**
 * The drone controller: a right click opens the page of the drone that is out (or the list of the player's drones), a
 * left click on somebody locks the drone onto them, one on a block sends it there, and one into the air calls it back.
 * What it answers is shown above the hotbar, to its user only. Main thread only.
 */
public final class DroneControl {

    /** How high over a head (over the name there) and over a place a mark floats (blocks), and how long after the drone got there. */
    private static final double OVER_HEAD = 0.62, OVER_PLACE = 0.45, UNDER_CEILING = 1.3;
    private static final int THERE_TICKS = 40;
    /** Without the resource pack: ticks between two dots of the ring around a target, and how far the ring turns meanwhile (radians). */
    private static final int MARK_EVERY = 3;
    private static final double MARK_TURN = Math.toRadians(40);
    private static final String ENEMY_MARK = "SMALL_FLAME", FRIEND_MARK = "HAPPY_VILLAGER", PLACE_MARK = "END_ROD";

    private final DronesCore core;

    DroneControl(DronesCore core) {
        this.core = core;
    }

    private DroneSettings.Controller settings() {
        return core.settings().controller();
    }

    /** True if the player has a controller in this hand. */
    public boolean holds(Player p, boolean offHand) {
        DroneItems items = core.platform().droneItems();
        return items.isController(items.held(p, offHand));
    }

    // ------------------------------------------------------------------ clicks

    /**
     * A right click: the player flies the drone they have out. Sneaking, or if nobody may fly this one by hand, it opens
     * the drone's page, and without a drone out the list of theirs.
     */
    public void use(Player p) {
        ActiveDrone a = core.activeOf(p);
        if (a != null && !p.isSneaking() && core.pilots().offered(p, a)) {
            fly(p);
        } else {
            open(p);
        }
    }

    private void open(Player p) {
        if (!p.hasPermission(DronesCore.PERM_USE)) {
            tell(p, DronesCore.Answer.no("no-permission", "type", ""));
            return;
        }
        ActiveDrone a = core.activeOf(p);
        if (a != null) {
            core.menus().openDrone(p, a.drone().typeId());
        } else {
            core.menus().openMain(p);
        }
    }

    /** The player takes the controls of their drone, or is told why they can't. */
    public void fly(Player p) {
        tell(p, core.pilots().start(p));
    }

    /** Locks the player's drone onto somebody: it flies there and works for (or against) that one alone. */
    public DronesCore.Answer lock(Player p, LivingEntity target) {
        PlayerDrones s = core.player(p.getUniqueId());
        ActiveDrone a = s == null ? null : s.active();
        if (a == null) {
            return DronesCore.Answer.no("controller.no-drone");
        }
        DronesCore.Answer noPower = core.outages().refusal(a);
        if (noPower != null) {
            return noPower;
        }
        DroneType type = core.type(a.drone().typeId());
        ResolvedStats stats = core.stats(s, a.drone());
        DroneWeapon weapon = core.weapon(stats);
        if (type == null || weapon == null) {
            return DronesCore.Answer.no("controller.refused", "reason", why("unknown"));
        }
        TargetPolicy.Verdict v = core.ticker().mayLock(s, a, type, stats, target, weapon);
        if (!v.allowed()) {
            return DronesCore.Answer.no("controller.refused", "reason", why(v.reason()));
        }
        if (!target.equals(a.chosen())) {
            DronesCore.Answer unpaid = core.trade().charge(p, type, "pursue");
            if (unpaid != null) {
                return unpaid;
            }
            core.release(a);
            a.pursue(target);
            core.runtimes().get(a.drone().id(), core.clock().now()).lock().setManual(target, core.clock().now());
        }
        core.shields().locked(a);
        String kind = weapon.purpose() == Purpose.DAMAGE ? "locked" : weapon.purpose() == Purpose.HEAL ? "healing" : "shielding";
        return DronesCore.Answer.ok("controller." + kind, "target", target.getName() == null ? "?" : target.getName());
    }

    /** Sends the player's drone to a point on a block, where it stays. {@code face}: the way that side of it looks. */
    public DronesCore.Answer send(Player p, Location point, org.bukkit.util.Vector face) {
        ActiveDrone a = core.activeOf(p);
        if (a == null) {
            return DronesCore.Answer.no("controller.no-drone");
        }
        DronesCore.Answer noPower = core.outages().refusal(a);
        if (noPower != null) {
            return noPower;
        }
        DroneType type = core.type(a.drone().typeId());
        if (type == null || type.stationary()) {
            return DronesCore.Answer.no("controller.stationary");
        }
        if (!Worlds.same(point, a.body().location())) {
            return DronesCore.Answer.no("controller.refused", "reason", why("far"));
        }
        if (a.mode() != ActiveDrone.Mode.PARK) {
            DronesCore.Answer unpaid = core.trade().charge(p, type, "park");
            if (unpaid != null) {
                return unpaid;
            }
        }
        core.release(a);
        Location spot = point.clone().add(face.getX() * 0.4, face.getY() < 0 ? -UNDER_CEILING : OVER_PLACE, face.getZ() * 0.4);
        a.park(Flight.post(point, face, type.flight().height(), core.platform().droneBodies()::room), spot);
        boolean marked = settings().mark() && core.platform().visuals().orderMark(p, spot, OrderMark.HARM);
        for (int i = 0; i < 12 && !marked; i++) {
            double angle = 2 * Math.PI * i / 12;
            show(p, point.clone().add(Math.cos(angle) * 0.45 + face.getX() * 0.1, 0.1, Math.sin(angle) * 0.45 + face.getZ() * 0.1),
                    PLACE_MARK);
        }
        return DronesCore.Answer.ok("controller.sent");
    }

    /** Calls the player's drone back to their side. */
    public DronesCore.Answer recall(Player p) {
        ActiveDrone a = core.activeOf(p);
        if (a == null) {
            return DronesCore.Answer.no("controller.no-drone");
        }
        DronesCore.Answer noPower = core.outages().refusal(a);
        if (noPower != null) {
            return noPower;
        }
        DroneType type = core.type(a.drone().typeId());
        boolean away = a.mode() != ActiveDrone.Mode.FOLLOW;
        if (!away && type != null && type.stationary()) {
            return DronesCore.Answer.no("controller.stationary");
        }
        if (away) {
            core.release(a);
        }
        return DronesCore.Answer.ok("controller.recalled");
    }

    // ------------------------------------------------------------------ what the player sees and hears

    /** Tells the player above their hotbar, with the sound for it. */
    void tell(Player p, DronesCore.Answer a) {
        if ("none".equals(a.key())) {
            return;
        }
        p.sendActionBar(core.lang().message("drone." + a.key(), a.placeholders()));
        if (a.ok() && a.key().startsWith("pilot.")) {
            core.pilots().sound(p, a.key().startsWith("pilot.started") ? "start" : "stop");
            return;
        }
        switch (a.key()) {
            case "controller.locked", "controller.healing", "controller.shielding" -> sound(p, "lock", "controller.lock");
            case "controller.sent" -> sound(p, "send", "controller.mark");
            case "controller.came-back", "controller.lost" -> sound(p, "recall", "controller.return");
            default -> sound(p, a.ok() ? "recall" : "refused", a.ok() ? "controller.recall" : "controller.refused");
        }
    }

    /** Plays the user one of the controller's sounds; the pack's {@code packed} if they have it and the server chose none. */
    private void sound(Player p, String event, String packed) {
        DroneSettings.Sound sound = settings().sound(event);
        if (sound == null) {
            return;
        }
        if (sound.equals(DroneSettings.Controller.DEFAULTS.sound(event))) {
            core.pilots().play(p, sound, packed);
        } else {
            p.playSound(p.getLocation(), sound.name(), sound.volume(), sound.pitch());
        }
    }

    /** What a rule's id means, in the player's words. */
    Component why(String reason) {
        String key = "drone.controller.why." + reason;
        return core.lang().get(core.lang().has(key) ? key : "drone.controller.why.other");
    }

    /** Every tick of a drone that is out: the mark over the one it is locked onto, or over the place it was sent to. */
    void mark(ActiveDrone a, Player owner, DroneWeapon weapon, long now) {
        LivingEntity target = a.chosen();
        if (!settings().mark()) {
            return;
        }
        if (target == null) {
            Location spot = a.spot(now, THERE_TICKS);
            if (spot != null) {
                core.platform().visuals().orderMark(owner, spot, OrderMark.HARM);
            }
            return;
        }
        Purpose purpose = weapon == null ? Purpose.HEAL : weapon.purpose();
        OrderMark kind = purpose == Purpose.DAMAGE ? OrderMark.HARM : purpose == Purpose.HEAL ? OrderMark.HEAL : OrderMark.SHIELD;
        if (core.platform().visuals().orderMark(owner, over(target), kind) || now % MARK_EVERY != 0) {
            return;
        }
        double round = target.getWidth() / 2 + 0.4;
        String dot = kind == OrderMark.HARM ? ENEMY_MARK : FRIEND_MARK;
        for (int side = 0; side < 2; side++) {
            double angle = now / MARK_EVERY * MARK_TURN + side * Math.PI;
            show(owner, target.getLocation().clone().add(Math.cos(angle) * round, 0.15, Math.sin(angle) * round), dot);
        }
    }

    /** Over the head of a creature, or over what is seen of a drone, whose body is something else. */
    private Location over(LivingEntity target) {
        DroneBodies.Tag tag = core.platform().droneBodies().tagOf(target);
        ActiveDrone drone = tag == null ? null : core.active(tag.unitId());
        return drone != null ? drone.body().middle().clone().add(0, OVER_HEAD, 0)
                : target.getLocation().clone().add(0, target.getHeight() + OVER_HEAD, 0);
    }

    private void show(Player p, Location at, String particle) {
        Visuals visuals = core.platform().visuals();
        visuals.particle(List.of(p), at, particle, 1, 0);
    }

    // ------------------------------------------------------------------ the item

    /** A new controller for the player. */
    public ItemStack item() {
        return core.platform().droneItems().controller(settings().material(), core.lang().get("drone.controller-item.name"),
                core.lang().itemList("drone.controller-item.lore"), settings().reach());
    }

    /** Gives the player a new controller; what doesn't fit falls at their feet. False if there is none to give. */
    public boolean give(Player to) {
        ItemStack item = item();
        if (item == null) {
            return false;
        }
        for (ItemStack left : to.getInventory().addItem(item).values()) {
            to.getWorld().dropItemNaturally(to.getLocation(), left);
        }
        return true;
    }

    /** True if the shop sells controllers. */
    public boolean sold() {
        return settings().sold();
    }

    /** What a controller costs this player (their discount taken off). */
    List<Cost> price(Player p) {
        return core.turrets().shopAccess().price(p, core.controllerPrice());
    }

    /** Why the player can't buy a controller now (in {@code store}, or null outside one), or null. */
    DronesCore.Answer buyDenial(Player p, String store) {
        Component name = core.lang().get("drone.controller-item.name");
        if (!sold()) {
            return DronesCore.Answer.no("shop.not-sold", "type", name);
        }
        if (!p.hasPermission(DronesCore.PERM_USE)) {
            return DronesCore.Answer.no("shop.no-permission", "type", name);
        }
        String shut = core.turrets().shopAccess().refusal(p, ShopMenus.Tab.DRONES, store);
        if (shut != null) {
            return DronesCore.Answer.no("shop." + shut, "type", name);
        }
        List<Cost> price = price(p);
        String why = DroneTrade.denial(p, price);
        return why == null ? null : DronesCore.Answer.no("shop." + why, "type", name, "price", core.trade().line(p, price));
    }

    /** Sells the player a controller. */
    public DronesCore.Answer buy(Player p, String store) {
        DronesCore.Answer no = buyDenial(p, store);
        if (no != null) {
            return no;
        }
        Component name = core.lang().get("drone.controller-item.name");
        List<Cost> price = price(p);
        if (core.platform().callEvent(new ShopPurchaseEvent(p, ShopPurchaseEvent.Kind.CONTROLLER, "controller", 1,
                Payments.money(price), store)).isCancelled()) {
            return DronesCore.Answer.no("shop.cancelled", "type", name);
        }
        if (!DroneTrade.pay(p, price)) {
            return DronesCore.Answer.no("shop.cant-afford", "type", name, "price", core.trade().line(p, price));
        }
        if (!give(p)) {
            DroneTrade.refund(p, price);
            return DronesCore.Answer.no("shop.cancelled", "type", name);
        }
        core.turrets().tradeLog().bought(p, "controller", "controller", 1, 0, DroneTrade.settle(p, price), store);
        core.turrets().menus().sounds().purchase(p);
        return DronesCore.Answer.ok("shop.bought-controller", "type", name);
    }
}
