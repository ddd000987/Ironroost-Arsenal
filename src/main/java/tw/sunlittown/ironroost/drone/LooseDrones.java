package tw.sunlittown.ironroost.drone;

import net.kyori.adventure.text.Component;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.ironroost.api.event.RepairEvent;
import tw.sunlittown.ironroost.shop.ShopMenus;
import tw.sunlittown.ironroost.store.StorageService;
import tw.sunlittown.ironroost.store.UnitRecord;
import tw.sunlittown.ironroost.store.WriteQueue;
import tw.sunlittown.ironroost.store.WriteResult;
import tw.sunlittown.ironroost.weapon.UpgradeTrack;
import tw.sunlittown.turrets.ammo.HeldHandOvers;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.platform.Visuals;
import tw.sunlittown.turrets.money.Purse;
import tw.sunlittown.turrets.upgrade.Payments;
import tw.sunlittown.turrets.upgrade.Receipt;
import tw.sunlittown.turrets.upgrade.Cost;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Drones that are in nobody's bay: items, and those lying or standing on the ground, whole or broken down. Each is one
 * stored unit ({@link UnitKind#LOOSE_DRONE}) that keeps its id for life; the item only names it. Every step (out of the
 * bay, onto the ground, picked up, repaired, into a bay) is one write that succeeds only on the version just read, so a
 * copied item works once and a drone can never be in two places. Main thread only, except the steps themselves.
 */
public final class LooseDrones {

    /** The generation in the mark of a body that lies on the ground; no drone that is out ever has it. */
    static final long GENERATION = -1;

    /** Key of the server a drone lies on, in its stored extras. */
    static final String SERVER = "loose.server";
    private static final String PREFIX = "loose.", BROKEN = "loose.broken", WORLD = "loose.world", AT = "loose.at",
            HOW = "loose.how", BY = "loose.by", BY_NAME = "loose.by-name", SINCE = "loose.since";

    private static final double FALL_SPEED = 0.08, FALL_MOST = 1.2;
    /** Ticks after which a drone thrown somewhere without ground settles where it is. */
    private static final int SETTLE_TICKS = 200;
    private static final long HIT_REST_MILLIS = 10_000;
    private static final double SMOKE_SEEN = 32;

    /** How a drone came to lie where it does. */
    enum How { WRECK, PLACED, DROPPED }

    /** Where one lies, how it got there and by whom. */
    record Spot(String world, double x, double y, double z, float yaw, How how, UUID by, String byName, long since) {
        static Spot of(Location at, How how, UUID by, String byName, long since) {
            return new Spot(at.getWorld().getName(), at.getX(), at.getY(), at.getZ(), at.getYaw(), how, by, byName, since);
        }

        Spot at(Location l) {
            return of(l, how, by, byName, since);
        }

        BlockPos block() {
            return new BlockPos(world, (int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
        }
    }

    /** One drone on the ground of this server. */
    static final class Lying {
        UnitRecord record;
        Spot spot;
        DroneBodies.Body body;
        /** Where it is falling from, or null once it lies. */
        Location falling;
        double speed;
        boolean busy;

        Lying(UnitRecord record, Spot spot) {
            this.record = record;
            this.spot = spot;
        }

        boolean broken() {
            return LooseDrones.broken(record);
        }
    }

    /** A step that turned out not to be allowed: the message for the player. */
    private static final class No extends RuntimeException {
        final transient DronesCore.Answer answer;

        No(DronesCore.Answer answer) {
            super(answer.key(), null, false, false);
            this.answer = answer;
        }
    }

    private interface Step {
        UnitRecord apply(UnitRecord now) throws SQLException;
    }

    /** What became of a step: the drone as it is stored now, or why not. {@code gone}: there is no such drone to do it with. */
    private record Done(UnitRecord record, DronesCore.Answer refused, boolean gone) {
        boolean ok() {
            return record != null;
        }
    }

    private final DronesCore core;
    private final HeldHandOvers handOvers;
    private final Map<UUID, Lying> ground = new LinkedHashMap<>();
    /** Dropped items that haven't come to rest. */
    private final List<Item> dropped = new ArrayList<>();
    /** Players with a step under way: one at a time each. */
    private final Set<UUID> busy = new HashSet<>();
    private boolean loaded;
    private long nextLoad;
    private boolean loading;

    LooseDrones(DronesCore core, HeldHandOvers handOvers) {
        this.core = core;
        this.handOvers = handOvers;
    }

    private DroneSettings.Loose settings() {
        return core.settings().loose();
    }

    private static DronesCore.Answer no(String key, Object... ph) {
        return DronesCore.Answer.no("loose." + key, ph);
    }

    private static DronesCore.Answer ok(String key, Object... ph) {
        return DronesCore.Answer.ok("loose." + key, ph);
    }

    // ------------------------------------------------------------------ the stored form

    static boolean broken(UnitRecord r) {
        return Boolean.parseBoolean(r.extras().get(BROKEN));
    }

    /** Where the stored drone lies, or null if it is an item. */
    static Spot spot(UnitRecord r) {
        Map<String, String> x = r.extras();
        if (!x.containsKey(SERVER)) {
            return null;
        }
        try {
            String[] at = x.get(AT).split(" ");
            return new Spot(x.get(WORLD), Double.parseDouble(at[0]), Double.parseDouble(at[1]), Double.parseDouble(at[2]),
                    Float.parseFloat(at[3]), How.valueOf(x.get(HOW)), UUID.fromString(x.get(BY)), x.getOrDefault(BY_NAME, "?"),
                    Long.parseLong(x.get(SINCE)));
        } catch (RuntimeException e) {
            return null; // written by something else: it stays stored as it is
        }
    }

    private static UnitRecord loose(UnitRecord r, boolean broken, Spot spot, String server) {
        Map<String, String> x = plain(r.extras());
        if (broken) {
            x.put(BROKEN, "true");
        }
        if (spot != null) {
            x.put(SERVER, server);
            x.put(WORLD, spot.world());
            x.put(AT, spot.x() + " " + spot.y() + " " + spot.z() + " " + spot.yaw());
            x.put(HOW, spot.how().name());
            x.put(BY, spot.by().toString());
            x.put(BY_NAME, spot.byName());
            x.put(SINCE, Long.toString(spot.since()));
        }
        return new UnitRecord(r.unitId(), UnitKind.LOOSE_DRONE, r.typeId(), r.owner(), r.ownerName(), r.level(), true,
                r.damageTaken(), 0, r.targetSettings(), r.ammo(), x, null, r.revision());
    }

    private static Map<String, String> plain(Map<String, String> extras) {
        Map<String, String> x = new LinkedHashMap<>(extras);
        x.keySet().removeIf(k -> k.startsWith(PREFIX));
        return x;
    }

    /** The drone as {@code to}'s own; whom it attacks or protects starts over when it was somebody else's. */
    private UnitRecord owned(UnitRecord r, UnitKind kind, UUID to, String name, double damage) {
        Map<String, String> choices = r.owner().equals(to) ? r.targetSettings() : Drone.fresh(to, name, r.typeId()).settings();
        return new UnitRecord(r.unitId(), kind, r.typeId(), to, name, r.level(), true, damage, 0, choices, r.ammo(),
                plain(r.extras()), null, r.revision());
    }

    // ------------------------------------------------------------------ steps

    private StorageService storage() {
        StorageService s = core.turrets().storage();
        return s == null || s.closed() ? null : s;
    }

    /**
     * Reads the drone, changes it with {@code step} (null: it can't be done with it as it is) and writes it, all off the main
     * thread; {@code then} hears of it on the main thread.
     */
    private void change(UUID unit, Step step, Consumer<Done> then) {
        StorageService storage = storage();
        if (storage == null) {
            then.accept(new Done(null, DronesCore.Answer.no("storage-busy"), false));
            return;
        }
        core.platform().async(() -> {
            Done done;
            try {
                storage.queue().drain(true); // what this server still has to write about it goes first
                done = storage.queue().unsaved(DroneStore.DRONE_PREFIX + unit)
                        ? new Done(null, DronesCore.Answer.no("storage-busy"), false) : write(storage, unit, step);
            } catch (No e) {
                done = new Done(null, e.answer, false);
            } catch (SQLException | RuntimeException e) {
                core.platform().logger().warning("Changing drone " + unit + " failed: " + e.getMessage());
                done = new Done(null, DronesCore.Answer.no("storage-busy"), false);
            }
            Done d = done;
            core.platform().sync(() -> then.accept(d));
        });
    }

    private Done write(StorageService storage, UUID unit, Step step) throws SQLException {
        UnitRecord now = storage.units().load(unit).orElse(null);
        UnitRecord next = now == null || now.kind() != UnitKind.LOOSE_DRONE ? null : step.apply(now);
        if (next == null) {
            return new Done(null, no("void"), true);
        }
        next = next.withRevision(now.revision() + 1);
        List<UnitRecord> unanswered = new ArrayList<>();
        WriteResult r;
        try {
            r = storage.units().save(next, now.revision(), storage.serverId(), unanswered);
        } catch (SQLException e) {
            if (WriteQueue.rejectedForContent(e)) {
                throw e;
            }
            r = storage.units().save(next, now.revision(), storage.serverId(), unanswered);
        }
        return r == WriteResult.DONE ? new Done(next, null, false) : new Done(null, no("void"), true);
    }

    /** A step with the drone in the player's hand: the item goes first and comes back if nothing came of it. */
    private void withItem(Player p, ItemStack item, UUID unit, Step step, Consumer<Done> then) {
        UUID who = p.getUniqueId();
        Location where = p.getLocation();
        busy.add(who);
        change(unit, step, done -> {
            busy.remove(who);
            if (!done.ok()) {
                if (!done.gone()) {
                    hand(who, item, where);
                }
                tell(who, done.refused());
                return;
            }
            then.accept(done);
        });
    }

    private void tell(UUID player, DronesCore.Answer a) {
        Player p = core.platform().player(player);
        if (p != null) {
            core.tell(p, a);
        }
    }

    /** Gives the item to the player, or leaves it where they were if they are gone; what doesn't fit falls at their feet. */
    private void hand(UUID player, ItemStack item, Location where) {
        Player p = core.platform().player(player);
        if (p == null || p.isDead()) {
            drop(where, item);
            return;
        }
        for (ItemStack left : p.getInventory().addItem(item).values()) {
            drop(p.getLocation(), left);
        }
    }

    private static void drop(Location at, ItemStack item) {
        if (at.getWorld() != null) {
            at.getWorld().dropItemNaturally(at, item);
        }
    }

    private boolean room(Player p) {
        return core.platform().inventories().emptySlots(p) > 0;
    }

    // ------------------------------------------------------------------ the item

    /** The mark on a drone item, or null if it is none. */
    public DroneItems.Mark mark(ItemStack item) {
        return core.platform().droneItems().drone(item);
    }

    /** The item for a stored drone. */
    ItemStack item(UnitRecord r) {
        DroneType type = core.type(r.typeId());
        Drone d = DroneRecords.fromRecord(r);
        boolean broken = broken(r);
        String key = "drone.item." + (broken ? "broken" : "whole");
        DroneType.Look look = type == null ? new DroneType.Look("", "PLAYER_HEAD", "") : type.look(null, d.level());
        double max = max(d);
        int[] had = upgrades(d);
        Object[] ph = {"type", type == null ? Component.text(r.typeId()) : core.typeName(type), "upgrades", had[0], "max_upgrades", had[1],
                "health", DronesCore.fmt(d.health(max)), "max", DronesCore.fmt(max), "ammo", core.ammo().ammoShown(d),
                "price", core.turrets().purse().price(null, price(d))};
        ItemStack shown = core.platform().icons().drone(r.typeId() + (broken ? "_broken" : ""), look.headTexture(), look.headMaterial(),
                core.lang().item(key + ".name", ph), core.lang().itemList(key + ".lore", ph), false);
        return core.platform().droneItems().drone(shown, new DroneItems.Mark(r.unitId(), r.typeId(), broken, levels(d)));
    }

    private double max(Drone d) {
        var stats = core.stats(null, d);
        return stats == null ? 1 : Math.max(1, stats.health(40));
    }

    private int[] upgrades(Drone d) {
        DroneType type = core.type(d.typeId());
        int[] out = new int[2];
        if (type != null) {
            var up = type.def().upgrades(null);
            for (UpgradeTrack t : up.tracks()) {
                out[0] += up.clamp(t, d.level(t)) - 1;
                out[1] += up.max(t) - 1;
            }
        }
        return out;
    }

    /** The upgrades in one word, so that an item says what its repair costs. */
    private String levels(Drone d) {
        Map<String, Integer> each = new TreeMap<>();
        DroneType type = core.type(d.typeId());
        if (type != null) {
            type.def().upgrades(null).tracks().forEach(t -> each.put(t.id(), d.level(t)));
        }
        return d.level() + each.toString();
    }

    /**
     * What repairing a broken drone costs: a share of all the money it took to get it where it is, its shop price and every
     * level of every upgrade, by the prices in the files now.
     */
    double price(Drone d) {
        DroneType type = core.type(d.typeId());
        if (type == null) {
            return 0;
        }
        DronePrices prices = core.prices(type);
        double sum = Payments.money(prices.shop());
        var up = type.def().upgrades(null);
        for (UpgradeTrack t : up.tracks()) {
            for (int level = 2; level <= up.clamp(t, d.level(t)); level++) {
                sum += Payments.money(prices.level(null, t, level).cost());
            }
        }
        return core.turrets().money().round(sum * settings().repairShare());
    }

    // ------------------------------------------------------------------ breaking down

    /** A drone's health is gone: it leaves its owner's bay and falls to the ground below, with everything in it. */
    void breakDown(PlayerDrones s, Drone d, DroneType type, Location from) {
        Player owner = core.platform().player(s.player());
        Location land = core.platform().droneBodies().floor(from);
        boolean falls = land != null;
        if (land == null && owner != null) { // the void or lava below: it is not lost, but lands beside its owner
            land = core.platform().droneBodies().floor(owner.getLocation());
            land = land == null ? owner.getLocation() : land;
        }
        if (land == null) {
            land = from.clone();
        }
        land.setYaw(from.getYaw());
        land.setPitch(0);
        s.remove(d);
        d.setDamageTaken(core.maxHealth(s, d));
        d.setUnlocked(true);
        Spot spot = Spot.of(land, How.WRECK, s.player(), s.name(), core.platform().nowMillis());
        DroneStore store = core.store();
        UnitRecord r = store.release(loose(DroneRecords.toRecord(d, 0), true, spot, store.storage().serverId()));
        Lying l = lay(r, spot);
        if (falls && from.getY() > land.getY() + 0.1) {
            l.falling = from.clone();
        }
        show(l);
        if (owner != null) {
            core.lang().send(owner, "drone.loose.broke-down", "type", type == null ? Component.text(d.typeId()) : core.typeName(type),
                    "world", spot.world(), "x", spot.block().x(), "y", spot.block().y(), "z", spot.block().z());
        }
    }

    // ------------------------------------------------------------------ on the ground

    private Lying lay(UnitRecord r, Spot spot) {
        Lying old = ground.get(r.unitId());
        if (old != null) {
            hide(old);
        }
        Lying l = new Lying(r, spot);
        ground.put(r.unitId(), l);
        return l;
    }

    private void hide(Lying l) {
        if (l.body != null) {
            l.body.remove();
            l.body = null;
        }
    }

    private void lift(UUID unit) {
        Lying l = ground.remove(unit);
        if (l != null) {
            hide(l);
        }
    }

    /** Puts the body in the world if its chunk is there. */
    private void show(Lying l) {
        World w = world(l.spot.world());
        if (w == null || !core.platform().worlds().isLoaded(l.spot.block())) {
            hide(l);
            return;
        }
        if (l.body != null && l.body.valid()) {
            return;
        }
        Location at = new Location(w, l.spot.x(), l.spot.y(), l.spot.z(), l.spot.yaw(), 0);
        if (l.falling != null) {
            at.setY(l.falling.getY());
        }
        DroneType type = core.type(l.record.typeId());
        if (type == null) {
            return;
        }
        DroneType.Look look = type.look(null, l.record.level());
        String model = DroneLooks.resolveCustomModelData(type, null, l.record.level(), look);
        if (l.broken() && DroneLooks.isBundledModel(model)) {
            model += "_broken";
        }
        Component name = core.lang().get("drone.loose." + (l.broken() ? "name-broken" : "name-whole"), "type", core.typeName(type));
        l.body = core.platform().droneBodies().lay(new DroneBodies.Tag(l.record.unitId(), GENERATION, l.spot.by()), at,
                new DroneBodies.Look(look.headTexture(), look.headMaterial(), name, model), l.broken());
    }

    private World world(String name) {
        return core.platform().worlds().world(name);
    }

    /** True if this is the mark of a drone that lies on the ground here. */
    boolean lies(UUID unit, long generation) {
        return generation == GENERATION && ground.containsKey(unit);
    }

    /** The broken drones of a player that lie on this server, and where. */
    List<Lying> wrecksOf(UUID player) {
        return ground.values().stream().filter(l -> l.spot.how() == How.WRECK && l.spot.by().equals(player)).toList();
    }

    Collection<Lying> all() {
        return ground.values();
    }

    /** Every tick: what falls, and dropped items that have come to rest. */
    void tick() {
        for (Lying l : ground.values()) {
            if (l.falling != null) {
                fall(l);
            }
        }
        if (!dropped.isEmpty() && core.clock().now() % 5 == 0) {
            for (Item i : new ArrayList<>(dropped)) {
                if (!i.isValid()) {
                    dropped.remove(i);
                } else if (i.isOnGround() || i.isInWater() || i.getTicksLived() > SETTLE_TICKS) {
                    dropped.remove(i);
                    settle(i);
                }
            }
        }
    }

    private void fall(Lying l) {
        if (l.body == null || !l.body.valid()) {
            l.falling = null;
            return;
        }
        l.speed = Math.min(FALL_MOST, l.speed + FALL_SPEED);
        Location at = l.falling;
        at.setY(Math.max(l.spot.y(), at.getY() - l.speed));
        if (at.getY() <= l.spot.y()) {
            l.falling = null;
        }
        l.body.move(new Location(at.getWorld(), l.spot.x(), at.getY(), l.spot.z(), l.spot.yaw(), 0));
    }

    /** Once a second: bodies come and go with their chunks, broken ones smoke, and old wrecks are cleared away. */
    void upkeep() {
        long now = core.platform().nowMillis();
        if (!loaded && !loading && now >= nextLoad) {
            load();
        }
        long keep = settings().wreckHours() * 3_600_000L;
        for (Lying l : new ArrayList<>(ground.values())) {
            show(l);
            if (keep > 0 && l.spot.how() == How.WRECK && !l.busy && now - l.spot.since() > keep) {
                expire(l);
            } else if (l.body != null && l.broken() && l.falling == null) {
                smoke(l);
            }
        }
    }

    private void smoke(Lying l) {
        Location at = l.body.middle();
        if (at == null) {
            return;
        }
        List<Player> near = new ArrayList<>();
        for (Player p : core.platform().onlinePlayers()) {
            if (Worlds.same(p.getLocation(), at) && p.getLocation().distanceSquared(at) < SMOKE_SEEN * SMOKE_SEEN) {
                near.add(p);
            }
        }
        if (!near.isEmpty()) {
            Visuals v = core.platform().visuals();
            v.particle(near, at, DroneUpkeep.LOW_HEALTH_SMOKE_PARTICLE, 1, 0.08);
        }
    }

    private void expire(Lying l) {
        StorageService storage = storage();
        if (storage == null) {
            return;
        }
        l.busy = true;
        UUID unit = l.record.unitId();
        core.platform().async(() -> {
            boolean gone;
            try {
                storage.queue().drain(true);
                long rev = storage.units().state(unit).revision();
                gone = storage.units().delete(unit, rev, rev + 1, storage.serverId()) != WriteResult.STALE;
            } catch (SQLException | RuntimeException e) {
                gone = false;
            }
            boolean ok = gone;
            core.platform().sync(() -> {
                if (ok) {
                    lift(unit);
                } else {
                    l.busy = false;
                }
            });
        });
    }

    // ------------------------------------------------------------------ life cycle

    void start() {
        core.store().onLooseRefused(this::lift);
        dropped.addAll(core.platform().droneItems().lying());
        load();
    }

    private void load() {
        StorageService storage = storage();
        if (storage == null) {
            return;
        }
        loading = true;
        core.platform().async(() -> {
            List<UnitRecord> found = null;
            try {
                storage.queue().drain(true);
                found = storage.units().loadStanding(storage.serverId(), SERVER);
            } catch (SQLException | RuntimeException e) {
                core.platform().logger().warning("Reading the drones that lie on the ground failed (" + e.getMessage() + "); trying again in 10 seconds.");
            }
            List<UnitRecord> records = found;
            core.platform().sync(() -> {
                loading = false;
                if (records == null) {
                    nextLoad = core.platform().nowMillis() + 10_000;
                    return;
                }
                loaded = true;
                for (UnitRecord r : records) {
                    Spot spot = spot(r);
                    if (spot != null && !ground.containsKey(r.unitId())) {
                        lay(r, spot);
                    }
                }
            });
        });
    }

    void stop() {
        ground.values().forEach(this::hide);
        ground.clear();
        dropped.clear();
        busy.clear();
        loaded = false;
    }

    // ------------------------------------------------------------------ picking up

    private DronesCore.Answer mayTake(Player p, Spot spot, boolean friend) {
        UUID who = p.getUniqueId();
        if (spot.how() == How.DROPPED || who.equals(spot.by()) || settings().pickUp() == DroneSettings.PickUp.EVERYONE
                || settings().pickUp() == DroneSettings.PickUp.TRUSTED && friend) {
            return null;
        }
        return no("not-yours", "player", spot.byName());
    }

    /** A right click on a drone that lies on the ground: the player takes it, if they may. */
    void pickUp(Player p, UUID unit) {
        Lying l = ground.get(unit);
        UUID who = p.getUniqueId();
        if (l == null || l.busy || l.falling != null || busy.contains(who)) {
            return;
        }
        PlayerDrones by = core.player(l.spot.by());
        boolean known = by != null && by.ready();
        boolean admin = p.hasPermission(DroneCommand.PERM_ADMIN);
        DronesCore.Answer no = admin ? null : mayTake(p, l.spot, core.turrets().rules().config().trusted().enabled()
                && (!known || core.turrets().trust().trusts(l.spot.by(), who)));
        if (no == null && !room(p)) {
            no = DronesCore.Answer.no("inventory-full");
        }
        if (no != null) {
            core.tell(p, no);
            return;
        }
        boolean ask = !admin && !known && mayTake(p, l.spot, false) != null;
        StorageService storage = storage();
        Location where = p.getLocation();
        l.busy = true;
        busy.add(who);
        change(unit, now -> {
            if (spot(now) == null) {
                return null;
            }
            if (ask && storage.units().loadProfile(l.spot.by()).stream().flatMap(f -> f.trusted().stream())
                    .noneMatch(f -> f.member().equals(who))) {
                throw new No(no("not-yours", "player", l.spot.byName()));
            }
            return loose(now, broken(now), null, null);
        }, done -> {
            busy.remove(who);
            l.busy = false;
            if (!done.ok()) {
                if (done.gone()) {
                    lift(unit);
                } else {
                    tell(who, done.refused());
                }
                return;
            }
            lift(unit);
            hand(who, item(done.record()), where);
            Component type = core.typeName(done.record().typeId());
            tell(who, ok(broken(done.record()) ? "picked-up-broken" : "picked-up", "type", type));
            if (!who.equals(l.spot.by()) && l.spot.how() != How.DROPPED) {
                tell(l.spot.by(), ok("taken", "type", type, "player", p.getName()));
            }
        });
    }

    // ------------------------------------------------------------------ putting down

    /** Stands the drone in the player's hand on the ground at or below {@code where}. */
    void place(Player p, boolean offHand, Location where) {
        ItemStack item = core.platform().droneItems().held(p, offHand);
        DroneItems.Mark mark = mark(item);
        UUID who = p.getUniqueId();
        if (mark == null || busy.contains(who)) {
            return;
        }
        long placed = ground.values().stream().filter(l -> l.spot.how() == How.PLACED && l.spot.by().equals(who)).count();
        Location at = core.platform().droneBodies().floor(where.clone().add(0, 0.1, 0));
        DronesCore.Answer no = at == null || p.getGameMode() == GameMode.ADVENTURE
                || core.turrets().protection().buildRefusal(who, at) != null ? no("cant-place-here")
                : placed >= settings().placedPerPlayer() && !p.hasPermission(DroneCommand.PERM_ADMIN)
                ? no("placed-most", "max", settings().placedPerPlayer()) : null;
        if (no != null) {
            core.tell(p, no);
            return;
        }
        ItemStack held = item.clone();
        core.platform().droneItems().clearHand(p, offHand);
        Spot spot = Spot.of(at, How.PLACED, who, p.getName(), core.platform().nowMillis());
        withItem(p, held, mark.unit(), onto(spot), done -> show(lay(done.record(), spot)));
    }

    private Step onto(Spot spot) {
        StorageService storage = storage();
        String server = storage == null ? "" : storage.serverId();
        return now -> spot(now) != null ? null : loose(now, broken(now), spot, server);
    }

    /** A drone item appeared in the world: it falls like any item, but never burns, vanishes or flies into a pocket. */
    void itemDropped(Item item) {
        if (mark(item.getItemStack()) == null) {
            return;
        }
        item.setInvulnerable(true);
        item.setUnlimitedLifetime(true);
        item.setCanMobPickup(false);
        item.setPickupDelay(Short.MAX_VALUE);
        if (!dropped.contains(item)) {
            dropped.add(item);
        }
    }

    /** A dropped item has come to rest: from now on the drone stands there. */
    private void settle(Item item) {
        ItemStack stack = item.getItemStack();
        DroneItems.Mark mark = mark(stack);
        if (mark == null || storage() == null) {
            return;
        }
        Location at = item.getLocation();
        Location floor = core.platform().droneBodies().floor(at);
        if (floor != null) {
            at = floor;
        }
        at.setPitch(0);
        UUID thrower = item.getThrower();
        Player by = thrower == null ? null : core.platform().player(thrower);
        Spot spot = Spot.of(at, How.DROPPED, thrower == null ? mark.unit() : thrower, by == null ? "?" : by.getName(),
                core.platform().nowMillis());
        item.remove();
        Location where = at;
        change(mark.unit(), onto(spot), done -> {
            if (done.ok()) {
                show(lay(done.record(), spot));
            } else if (!done.gone()) {
                drop(where, stack); // the database isn't saving: it falls again until it is
            }
        });
    }

    // ------------------------------------------------------------------ in and out of the bay

    /** Puts the drone in the player's hand into their bay. */
    void putIn(Player p, boolean offHand) {
        ItemStack item = core.platform().droneItems().held(p, offHand);
        DroneItems.Mark mark = mark(item);
        UUID who = p.getUniqueId();
        if (mark == null || busy.contains(who)) {
            return;
        }
        PlayerDrones s = core.player(who);
        DroneType type = core.type(mark.type());
        DronesCore.Answer no = !p.hasPermission(DronesCore.PERM_USE) ? DronesCore.Answer.no("no-permission", "type", mark.type())
                : s == null || !s.ready() ? DronesCore.Answer.no("syncing")
                : type == null ? DronesCore.Answer.no("unknown-type", "type", mark.type())
                : mark.broken() ? no("repair-first") : has(s, type) ? no("bay-taken", "type", core.typeName(type)) : null;
        if (no != null) {
            core.tell(p, no);
            return;
        }
        ItemStack held = item.clone();
        core.platform().droneItems().clearHand(p, offHand);
        String name = p.getName();
        withItem(p, held, mark.unit(),
                now -> spot(now) != null || broken(now) ? null : owned(now, UnitKind.DRONE, who, name, now.damageTaken()),
                done -> {
                    core.arrived(who, done.record());
                    tell(who, ok("put-in", "type", core.typeName(type)));
                });
    }

    static boolean has(PlayerDrones s, DroneType type) {
        Drone d = s.drone(type.id());
        return d != null && d.unlocked();
    }

    /** Takes a drone out of the player's bay as an item. It is handed over once the database has it. */
    DronesCore.Answer takeOut(Player p, String typeId) {
        UUID who = p.getUniqueId();
        PlayerDrones s = core.player(who);
        if (s == null || !s.ready()) {
            return DronesCore.Answer.no("syncing");
        }
        Drone d = s.drone(typeId);
        if (d == null || !d.unlocked()) {
            return DronesCore.Answer.no("locked", "type", String.valueOf(typeId));
        }
        if (s.active() != null && s.active().drone() == d) {
            return no("put-away-first");
        }
        long rest = d.lastHitMillis() <= 0 ? 0 : HIT_REST_MILLIS - (core.platform().nowMillis() - d.lastHitMillis());
        if (rest > 0) {
            return no("just-hit", "seconds", (rest + 999) / 1000);
        }
        if (busy.contains(who)) {
            return no("wait");
        }
        if (!room(p)) {
            return DronesCore.Answer.no("inventory-full");
        }
        StorageService storage = storage();
        if (storage == null || storage.queue().failing() || storage.queue().heldBack(DroneStore.DRONE_PREFIX + d.id())) {
            return DronesCore.Answer.no("storage-busy");
        }
        if (d.ammo().busy()) {
            return DronesCore.Answer.no("busy");
        }
        DroneStore store = core.store();
        long refusals = store.refusals(d.id());
        s.remove(d);
        UnitRecord r = store.release(loose(DroneRecords.toRecord(d, 0), false, null, null));
        ItemStack item = item(r);
        Location where = p.getLocation();
        Component type = core.typeName(d.typeId());
        handOvers.hold(storage.queue(), DroneStore.DRONE_PREFIX + d.id(), who, outcome -> {
            if (outcome != WriteQueue.Outcome.SAVED || store.refusals(d.id()) != refusals) {
                tell(who, DronesCore.Answer.no("unload-refused"));
                return;
            }
            hand(who, item, where);
            tell(who, ok("taken-out", "type", type));
        }, () -> tell(who, no("take-out-waiting")));
        return DronesCore.Answer.ok("none");
    }

    // ------------------------------------------------------------------ new ones and repairs

    /** Makes a new drone as an item for the player; {@code then} hears whether it worked. */
    void make(Player p, DroneType type, int level, Consumer<Boolean> then) {
        StorageService storage = storage();
        if (storage == null) {
            then.accept(false);
            return;
        }
        UUID who = p.getUniqueId();
        Drone d = Drone.fresh(who, p.getName(), type.id());
        DronesCore.apply(d, type.def().upgrades(null), t -> level);
        UnitRecord r = loose(DroneRecords.toRecord(d, 1), false, null, null);
        Location where = p.getLocation();
        busy.add(who);
        core.platform().async(() -> {
            boolean saved;
            try {
                saved = storage.units().save(r, 0, storage.serverId()) == WriteResult.DONE;
            } catch (SQLException | RuntimeException e) {
                core.platform().logger().warning("Saving a new drone failed: " + e.getMessage());
                saved = false;
            }
            boolean done = saved;
            core.platform().sync(() -> {
                busy.remove(who);
                if (done) {
                    hand(who, item(r), where);
                }
                then.accept(done);
            });
        });
    }

    boolean busy(Player p) {
        return busy.contains(p.getUniqueId());
    }

    /** Why the player can't have this broken drone repaired now (in {@code store}, or null outside one), or null. */
    DronesCore.Answer mendDenial(Player p, DroneItems.Mark mark, double price, String store) {
        if (!p.hasPermission(DroneTrade.PERM_REPAIR)) {
            return DronesCore.Answer.no("repair.no-permission");
        }
        if (core.type(mark.type()) == null) {
            return DronesCore.Answer.no("unknown-type", "type", mark.type());
        }
        // repairing a broken drone is part of the shop's drones tab
        String shut = core.turrets().shopAccess().refusal(p, ShopMenus.Tab.DRONES, store);
        if (shut != null) {
            return DronesCore.Answer.no(shut.equals("store-only") ? "repair.store-only" : "repair.no-permission");
        }
        if (price > 0) {
            Purse purse = core.turrets().purse();
            if (!purse.active()) {
                return DronesCore.Answer.no("repair.payment-unavailable");
            }
            if (!purse.has(p, price)) {
                return DronesCore.Answer.no("repair.cant-afford", "price", purse.price(p, price));
            }
        }
        return null;
    }

    /** What repairing the drone this mark is on costs the player. */
    double mendPrice(Player p, DroneItems.Mark mark) {
        if (p.hasPermission(DroneTrade.PERM_REPAIR_FREE)) {
            return 0;
        }
        Drone d = Drone.fresh(p.getUniqueId(), p.getName(), mark.type());
        DroneType type = core.type(mark.type());
        if (type == null) {
            return 0;
        }
        Map<String, Integer> each = parse(mark.levels());
        DronesCore.apply(d, type.def().upgrades(null), t -> each.getOrDefault(t.id(), 1));
        return price(d);
    }

    static Map<String, Integer> parse(String levels) {
        Map<String, Integer> out = new LinkedHashMap<>();
        var m = java.util.regex.Pattern.compile("([a-z-]+)=(\\d{1,4})").matcher(levels == null ? "" : levels);
        while (m.find()) {
            out.put(m.group(1), Integer.parseInt(m.group(2)));
        }
        return out;
    }

    /** Repairs the broken drone in an inventory slot for money. Whoever pays gets it back whole, as an item. */
    DronesCore.Answer mend(Player p, int slot, UUID unit, String store, Runnable after) {
        ItemStack item = core.platform().inventories().item(p, slot);
        DroneItems.Mark mark = mark(item);
        if (mark == null || !mark.broken() || !mark.unit().equals(unit)) {
            return no("no-broken");
        }
        if (busy(p)) {
            return no("wait");
        }
        double price = mendPrice(p, mark);
        DronesCore.Answer denied = mendDenial(p, mark, price, store);
        if (denied != null) {
            return denied;
        }
        if (core.platform().callEvent(new RepairEvent(p, RepairEvent.Kind.DRONE, mark.type(), price)).isCancelled()) {
            return DronesCore.Answer.no("repair.cancelled");
        }
        Purse purse = core.turrets().purse();
        Purse.Paid cost = price > 0 ? purse.take(p, price) : Purse.Paid.NOTHING;
        if (!cost.ok()) {
            return DronesCore.Answer.no("repair.cant-afford", "price", purse.price(p, price));
        }
        ItemStack held = item.clone();
        core.platform().inventories().setItem(p, slot, null);
        UUID who = p.getUniqueId();
        String name = p.getName();
        Location where = p.getLocation();
        busy.add(who);
        change(unit, now -> {
            if (spot(now) != null || !broken(now)) {
                return null;
            }
            if (!levels(DroneRecords.fromRecord(now)).equals(mark.levels())) {
                throw new No(no("no-broken")); // the item doesn't say what the drone is: its price would be wrong
            }
            return owned(now, UnitKind.LOOSE_DRONE, who, name, 0);
        }, done -> {
            busy.remove(who);
            if (!done.ok()) {
                purse.giveBack(p, cost, DronesCore.pos(where));
                if (!done.gone()) {
                    hand(who, held, where);
                }
                tell(who, done.refused());
            } else {
                purse.collect(cost);
                if (cost.any()) {
                    core.turrets().tradeLog().bought(p, "drone-repair", mark.type(), 1, 0, Receipt.of(cost), store);
                }
                hand(who, item(done.record()), where);
                var sound = core.trade().repairRules(core.type(mark.type()));
                core.platform().effects().sound(DronesCore.pos(where), sound.sound(), sound.volume(), sound.pitch());
                tell(who, ok("mended", "type", core.typeName(mark.type()), "price",
                        cost.any() ? purse.text(cost) : core.lang().get("drone.price-free")));
            }
            after.run();
        });
        return DronesCore.Answer.ok("none");
    }

    /** The broken drones the player carries: slot and mark. */
    Map<Integer, DroneItems.Mark> carried(Player p) {
        Map<Integer, DroneItems.Mark> out = new LinkedHashMap<>();
        for (int slot = 0; slot <= tw.sunlittown.turrets.platform.PlayerItems.OFF_HAND; slot++) {
            DroneItems.Mark m = slot >= 36 && slot < 40 ? null : mark(core.platform().inventories().item(p, slot));
            if (m != null && m.broken()) {
                out.put(slot, m);
            }
        }
        return out;
    }
}
