package tw.sunlittown.turrets.ammo;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.ironroost.ammo.AmmoAccount;
import tw.sunlittown.ironroost.ammo.AmmoCatalog;
import tw.sunlittown.ironroost.ammo.AmmoItem;
import tw.sunlittown.ironroost.ammo.AmmoLedger;
import tw.sunlittown.ironroost.ammo.AmmoRules;
import tw.sunlittown.turrets.TurretService;
import tw.sunlittown.turrets.combat.CombatHooks;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.config.LocalText;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.platform.PlayerItems;
import tw.sunlittown.turrets.type.TurretType;
import tw.sunlittown.turrets.type.TypeRegistry;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Ammo on turrets: which turrets need it, putting it in and taking it out from a player's inventory, paying for
 * shots, and giving it back when a turret is taken down. Every change of rounds goes through the shared
 * {@link AmmoLedger}, and items are recognised by the shared rule of {@code AmmoMatcher}, so drones use the
 * same rules through {@link #depositInto} and {@link #withdrawFrom}. Turrets whose type doesn't need ammo (or when
 * ammo is switched off in config.yml) fire as before.
 */
public final class AmmoService {

    public static final String PERM_INFINITE = "ironroost.arsenal.turret.ammo.infinite";
    public static final String PERM_TOGGLE_INFINITE = "ironroost.arsenal.turret.ammo.infinite.toggle";
    /** Turret data: "true" when an admin switched this turret to infinite ammo. */
    public static final String INFINITE_KEY = "ammo-infinite";
    /** Turret data: whether the owner had the infinite-ammo permission when last seen online. */
    public static final String OWNER_INFINITE_KEY = "owner-infinite";

    /**
     * Writes a unit's state to storage before items leave it (write barrier): rounds taken out of a
     * unit are saved as gone before the items are handed over, so a crash can't leave both.
     */
    public interface SaveBarrier {
        /** True when the database isn't taking this unit's writes right now; taking ammo out waits until it does. */
        boolean failing(UUID unitId);

        /**
         * Saves the unit as it is now, then runs {@code then} on the main thread once that is in the database (a
         * failing write is tried again until it is). Runs {@code refused} instead when the database refused the write
         * because it has a newer version of the unit: the server then takes that version, which still holds what
         * was taken out, so nothing may be handed over.
         *
         * @param receiver the player the items go to (they wait while that player is offline), or null
         */
        void saveThen(UUID unitId, UUID receiver, Runnable then, Runnable refused);

        /** True while the database's newer version of this unit is on its way to replace the one here. */
        default boolean rereading(UUID unitId) { return false; }

        /** True if the database refused a write of this removed unit since its removal was queued. */
        default boolean refusedSinceRemoval(UUID unitId) { return false; }

        /**
         * Rounds by kind the database had when it last refused a write of this unit, or null if it never did.
         */
        default Map<String, Long> roundsSeen(UUID unitId) { return null; }

        SaveBarrier NONE = new SaveBarrier() {
            public boolean failing(UUID unitId) { return false; }
            public void saveThen(UUID unitId, UUID receiver, Runnable then, Runnable refused) { then.run(); }
        };
    }

    /** What a deposit or a withdrawal on any unit did. */
    public record Exchange(AmmoLedger.Outcome outcome, long items, long rounds) {
        static Exchange of(AmmoLedger.Outcome o) {
            return new Exchange(o, 0, 0);
        }
    }

    private final Platform platform;
    private final TypeRegistry types;
    private final TurretService service;
    private final Supplier<Lang> lang;
    private final AmmoBagItems bags;
    private final Map<UUID, Long> lastNotice = new HashMap<>();
    /** Turrets whose owner was told they ran dry; told again only after they could fire again. */
    private final Set<UUID> toldEmpty = new HashSet<>();
    /** In a turret's data while it ran dry and its owner hasn't been told (kept across restarts). */
    private static final String EMPTY_UNTOLD_KEY = "ammo-empty-untold";
    private SaveBarrier barrier = SaveBarrier.NONE;
    private AmmoConfig config;
    private AmmoCatalog catalog = AmmoCatalog.EMPTY;
    private Map<String, AmmoRules> typeRules = Map.of();
    private long actions;

    public AmmoService(Platform platform, TypeRegistry types, TurretService service, Supplier<Lang> lang) {
        this.platform = platform;
        this.types = types;
        this.service = service;
        this.lang = lang;
        this.bags = new AmmoBagItems(this, platform::inventories, lang);
    }

    /** The bags players carry ammo in for their guns. */
    public AmmoBagItems bags() { return bags; }

    public AmmoConfig config() { return config; }

    /** The ammo kinds of ammo.yml in use. */
    public AmmoCatalog catalog() { return catalog; }

    public void setBarrier(SaveBarrier barrier) {
        this.barrier = barrier == null ? SaveBarrier.NONE : barrier;
    }

    /** Puts settings read (and checked) by the file reader in use. */
    public void load(AmmoConfig config, AmmoCatalog catalog, Map<String, AmmoRules> typeRules) {
        this.config = config;
        this.catalog = catalog;
        this.typeRules = Map.copyOf(typeRules);
    }

    /**
     * Reads each turret type's ammo rules against the catalog, and checks capacities. Problems that would make a type
     * take more ammo than its file says are errors (see {@link AmmoCatalog#rules}).
     */
    public static Map<String, AmmoRules> readRules(AmmoCatalog catalog, Iterable<TurretType> all, long defaultCapacity,
                                                   List<String> problems) {
        Map<String, AmmoRules> m = new HashMap<>();
        for (TurretType t : all) {
            var s = t.section() == null ? null : t.section().getConfigurationSection("ammo");
            m.put(t.id(), catalog.rules(s, "turrets/" + t.id(), problems));
            for (int level = 1; level <= t.maxLevel(); level++) {
                double cap = t.stats(level).extra("max-ammo", defaultCapacity);
                if (cap < 0 || cap > AmmoConfig.MAX_CAPACITY) {
                    tw.sunlittown.ironroost.config.ConfigProblems.error(problems, tw.sunlittown.ironroost.config.ConfigProblems.format(
                            "turrets/" + t.id(), "levels." + level + ".max-ammo", (long) cap,
                            "must be from 0 to " + AmmoConfig.MAX_CAPACITY));
                }
            }
        }
        return m;
    }

    /** Plugs ammo into firing, placing and removing. */
    public void register(CombatHooks hooks) {
        hooks.gates.add(new CombatHooks.FireGate() {
            public String id() { return "ammo"; }
            public boolean canFire(Turret t, TurretType type) {
                return !usesAmmo(t, type) || AmmoLedger.affordableShots(t.ammoAccount(), rules(type), catalog) > 0;
            }
        });
        hooks.chargers.add(new CombatHooks.Charger() {
            public String id() { return "ammo"; }
            public CombatHooks.Charge begin(Turret t, TurretType type, int planned) {
                return charge(t, type, planned);
            }
        });
        service.placeListeners.add(this::fillStartingAmmo);
        service.removalHooks.add(this::giveBack);
    }

    // ------------------------------------------------------------------ rules

    public AmmoRules rules(TurretType type) {
        return type == null ? AmmoRules.NONE : typeRules.getOrDefault(type.id(), AmmoRules.NONE);
    }

    /** True if this type of turret needs ammo on this server. */
    public boolean needsAmmo(TurretType type) {
        return config != null && config.enabled() && rules(type).required();
    }

    /** True if this turret needs ammo now and uses it up (it isn't on infinite ammo). */
    public boolean usesAmmo(Turret t, TurretType type) {
        return needsAmmo(type) && !isInfinite(t);
    }

    public long capacity(Turret t, TurretType type) {
        if (type == null) {
            return config.defaultCapacity();
        }
        return Math.max(0, (long) type.stats(t.level()).extra("max-ammo", config.defaultCapacity()));
    }

    /** Rounds this turret can fire now (rounds of kinds it doesn't take are kept but not counted). */
    public long usable(Turret t, TurretType type) {
        return AmmoLedger.usable(t.ammoAccount(), rules(type), catalog);
    }

    /** The ammo kinds this type takes, in the order they are used up. */
    public List<AmmoItem> accepted(TurretType type) {
        return rules(type).accepted(catalog);
    }

    public boolean isInfinite(Turret t) {
        return "true".equals(t.data().get(INFINITE_KEY)) || ownerHasInfinite(t) || t.ammoAccount().hasBox();
    }

    /** True if an admin switched this turret to infinite ammo. */
    public boolean isSetInfinite(Turret t) {
        return "true".equals(t.data().get(INFINITE_KEY));
    }

    public void setInfinite(Turret t, boolean on) {
        if (on) {
            t.data().put(INFINITE_KEY, "true");
        } else {
            t.data().remove(INFINITE_KEY);
        }
        service.turrets().markDirty();
    }

    /** The owner's infinite-ammo permission; remembered from when they were last online. */
    private boolean ownerHasInfinite(Turret t) {
        if (config == null || !config.infinitePermission()) {
            return false;
        }
        Player owner = platform.player(t.owner());
        if (owner != null) {
            boolean has = owner.hasPermission(PERM_INFINITE);
            boolean remembered = "true".equals(t.data().get(OWNER_INFINITE_KEY));
            if (has != remembered) {
                if (has) {
                    t.data().put(OWNER_INFINITE_KEY, "true");
                } else {
                    t.data().remove(OWNER_INFINITE_KEY);
                }
                service.turrets().markDirty();
            }
            return has;
        }
        return config.rememberOfflinePermission() && "true".equals(t.data().get(OWNER_INFINITE_KEY));
    }

    // ------------------------------------------------------------------ firing

    /**
     * Sets aside what up to {@code planned} shots cost (cut to what the turret can pay), and pays for the shots
     * really fired when the volley ends. Null when this turret doesn't pay for shots.
     */
    CombatHooks.Charge charge(Turret t, TurretType type, int planned) {
        if (planned <= 0 || !usesAmmo(t, type)) {
            return null;
        }
        AmmoRules r = rules(type);
        AmmoAccount acc = t.ammoAccount();
        long perShot = r.roundsPerShot();
        int allowed = (int) Math.min(planned, AmmoLedger.affordableShots(acc, r, catalog));
        AmmoLedger.Reservation res = allowed <= 0 ? null
                : AmmoLedger.reserve(acc, t.id() + ":" + (++actions), allowed * perShot, r, catalog);
        if (res == null) {
            return new CombatHooks.Charge(0, fired -> { });
        }
        return new CombatHooks.Charge(allowed, fired -> {
            AmmoLedger.Settled s = AmmoLedger.commit(acc, res, Math.min(Math.max(0, fired), allowed) * perShot);
            if (s.used() > 0) {
                service.turrets().markDirty();
            }
            if (AmmoLedger.affordableShots(acc, r, catalog) <= 0) {
                notifyEmpty(t);
            }
        });
    }

    private void notifyEmpty(Turret t) {
        if (!config.notifyOwnerWhenEmpty() || toldEmpty.contains(t.id())) {
            return;
        }
        if (!tellEmpty(t) && t.data().put(EMPTY_UNTOLD_KEY, "true") == null) {
            service.turrets().markDirty();
        }
    }

    /** Tells the owner their turret is empty; false when it can't be said yet (offline, or said a moment ago). */
    private boolean tellEmpty(Turret t) {
        Player owner = platform.player(t.owner());
        if (owner == null) {
            return false;
        }
        long now = platform.nowMillis();
        Long last = lastNotice.get(t.id());
        if (last != null && now - last < config.notifyCooldownSeconds() * 1000L) {
            return false;
        }
        lastNotice.put(t.id(), now);
        toldEmpty.add(t.id());
        lang.get().send(owner, "ammo.empty-notice", "id", t.shortId(), "world", t.pos().world(),
                "x", t.pos().x(), "y", t.pos().y(), "z", t.pos().z());
        return true;
    }

    /**
     * Once a second: the notices that had to wait, for turrets that are still empty. (An empty turret never fires
     * again, so nothing else would bring them up.)
     */
    public void tellWaitingOwners(Collection<Turret> turrets) {
        for (Turret t : turrets) {
            if (!t.data().containsKey(EMPTY_UNTOLD_KEY)) {
                continue;
            }
            TurretType type = types.get(t.typeId());
            if (type == null) {
                continue;
            }
            if (!config.notifyOwnerWhenEmpty() || !usesAmmo(t, type)
                    || AmmoLedger.affordableShots(t.ammoAccount(), rules(type), catalog) > 0 || tellEmpty(t)) {
                t.data().remove(EMPTY_UNTOLD_KEY);
                service.turrets().markDirty();
            }
        }
    }

    /** After rounds were added: the turret can fire again, so running dry again is news again. */
    private void refilled(Turret t, TurretType type) {
        if (t.ammoAccount().hasBox() || AmmoLedger.affordableShots(t.ammoAccount(), rules(type), catalog) > 0) {
            toldEmpty.remove(t.id());
            if (t.data().remove(EMPTY_UNTOLD_KEY) != null) {
                service.turrets().markDirty();
            }
        }
    }

    private void fillStartingAmmo(Turret t) {
        TurretType type = types.get(t.typeId());
        if (!needsAmmo(type) || (config.startingAmmoOnlyNewItems() && service.placingUsedItem())) {
            return;
        }
        long start = Math.min(rules(type).startingAmmo(), capacity(t, type));
        AmmoLedger.grantFree(t.ammoAccount(), start);
    }

    // ------------------------------------------------------------------ who may do what

    public boolean mayDeposit(Player p, Turret t) {
        return t.owner().equals(p.getUniqueId()) || service.isAdmin(p) || config.trustedCanDeposit();
    }

    /** Whether a player may take ammo (with {@code ammo.take-out} on) and the infinite ammo box out of this turret. */
    public boolean mayWithdraw(Player p, Turret t) {
        return t.owner().equals(p.getUniqueId()) || service.isAdmin(p) || config.trustedCanWithdraw();
    }

    // ------------------------------------------------------------------ any unit (turret or drone)

    /**
     * Puts up to {@code maxItems} items of one kind from the player's inventory into a unit: as many as the player
     * has, as asked, and as fit whole under the capacity, never part of an item. If {@code slot} is 0 or more (or
     * {@link PlayerItems#CURSOR}), only that slot (or the cursor) is used, and only if it really holds that kind. The
     * items are taken first, then exactly their rounds are added.
     */
    public Exchange depositInto(Player p, AmmoAccount acc, long capacity, AmmoRules r, AmmoItem a, long maxItems, int slot) {
        AmmoLedger.Outcome can = AmmoLedger.canDeposit(acc, a, capacity, r, catalog);
        if (can != AmmoLedger.Outcome.DONE) {
            return Exchange.of(can);
        }
        PlayerItems inv = platform.inventories();
        PlayerItems.ItemMatch match = PlayerItems.ItemMatch.of(a);
        boolean oneSlot = slot >= 0 || slot == PlayerItems.CURSOR;
        int have;
        if (oneSlot) {
            PlayerItems.Stack s = inv.slot(p, slot);
            have = match.matches(s) ? s.amount() : 0;
        } else {
            have = inv.count(p, match);
        }
        if (have <= 0) {
            return Exchange.of(AmmoLedger.Outcome.NONE);
        }
        int want = (int) Math.min(Math.min(have, Math.max(0, maxItems)), AmmoLedger.room(acc, a, capacity));
        if (want <= 0) {
            return Exchange.of(AmmoLedger.Outcome.FULL);
        }
        int taken = oneSlot ? inv.takeSlot(p, slot, want) : inv.take(p, match, want);
        if (taken <= 0) {
            return Exchange.of(AmmoLedger.Outcome.NONE);
        }
        long rounds = AmmoLedger.credit(acc, a, taken);
        return new Exchange(AmmoLedger.Outcome.DONE, taken, rounds);
    }

    /**
     * Takes up to {@code maxItems} whole items of one kind out of a unit, no more than fit in the player's inventory
     * (the rest stays in the unit). Returns what was taken out; the caller hands it over with {@link #handOver}.
     */
    public Exchange withdrawFrom(Player p, AmmoAccount acc, AmmoItem a, long maxItems) {
        return withdrawFrom(p, acc, a, maxItems, new Room(p));
    }

    /**
     * The room left in a player's inventory while several kinds are taken out at once: each kind fits on its own
     * stacks and in the empty slots, and the empty slots one kind fills are gone for the next.
     */
    public final class Room {
        private final Player player;
        private long emptySlots;

        Room(Player player) {
            this.player = player;
            this.emptySlots = platform.inventories().emptySlots(player);
        }

        /** Uses one empty slot for an item that doesn't stack (the infinite ammo box); false if there is none. */
        boolean takeSlot() {
            if (emptySlots <= 0) {
                return false;
            }
            emptySlots--;
            return true;
        }

        /** How many items of this kind still fit. */
        public long fits(AmmoItem a) {
            long max = Math.max(1, platform.inventories().maxStack(a.material()));
            long all = platform.inventories().room(player, make(a, 1, player));
            long onStacks = Math.max(0, all - platform.inventories().emptySlots(player) * max);
            return Math.max(0, Math.min(all, onStacks + emptySlots * max));
        }

        /** {@code items} of this kind are going in: they fill its own stacks first, then empty slots. */
        void take(AmmoItem a, long items) {
            long max = Math.max(1, platform.inventories().maxStack(a.material()));
            long all = platform.inventories().room(player, make(a, 1, player));
            long onStacks = Math.max(0, all - platform.inventories().emptySlots(player) * max);
            long rest = Math.max(0, items - onStacks);
            emptySlots = Math.max(0, emptySlots - (rest + max - 1) / max);
        }
    }

    /** The room in a player's inventory, shared by several kinds taken out at once (see {@link Room}). */
    public Room room(Player p) {
        return new Room(p);
    }

    /** {@link #withdrawFrom(Player, AmmoAccount, AmmoItem, long)} with the room shared with other kinds taken out now. */
    public Exchange withdrawFrom(Player p, AmmoAccount acc, AmmoItem a, long maxItems, Room room) {
        if (acc.closed()) {
            return Exchange.of(AmmoLedger.Outcome.CLOSED);
        }
        if (acc.busy()) {
            return Exchange.of(AmmoLedger.Outcome.BUSY);
        }
        long can = AmmoLedger.withdrawable(acc, a);
        if (can <= 0) {
            return Exchange.of(AmmoLedger.Outcome.NONE);
        }
        long fits = room.fits(a);
        long items = Math.min(Math.min(Math.max(0, maxItems), can), fits);
        if (items <= 0) {
            return Exchange.of(AmmoLedger.Outcome.FULL);
        }
        long taken = AmmoLedger.withdraw(acc, a, items);
        room.take(a, taken);
        return new Exchange(AmmoLedger.Outcome.DONE, taken, Math.multiplyExact(taken, a.rounds()));
    }

    /**
     * Gives items to a player (if they are still online), dropping what doesn't fit at {@code dropAt}. For a player
     * who left or is dead everything is dropped there.
     */
    public void handOver(UUID playerId, AmmoItem a, long items, BlockPos dropAt) {
        Player p = platform.player(playerId);
        if (p == null || p.isDead() && dropAt != null) {
            if (dropAt != null) {
                dropItems(dropAt, a, items, null);
            }
            return;
        }
        giveItems(p, a, items, dropAt);
    }

    // ------------------------------------------------------------------ the infinite ammo box (any unit)

    /** True if this slot (or {@link PlayerItems#CURSOR}) holds an infinite ammo box: recognised by its mark only. */
    public boolean holdsBox(Player p, int slot) {
        return isBox(platform.inventories().slot(p, slot));
    }

    private static boolean isBox(PlayerItems.Stack s) {
        return s != null && s.amount() > 0 && !s.badMark() && AmmoCatalog.BOX_ID.equals(s.ammoId());
    }

    /** True if the player carries an infinite ammo box (main inventory or off hand): their guns need no ammo items. */
    public boolean carriesBox(Player p) {
        for (int slot = 0; slot <= 35; slot++) {
            if (holdsBox(p, slot)) {
                return true;
            }
        }
        return holdsBox(p, PlayerItems.OFF_HAND);
    }

    /**
     * Puts the box from one slot (or the cursor) into a unit: the item is taken, then the unit has it.
     * {@link AmmoLedger.Outcome#FULL} means there is one in already (nothing is taken).
     */
    public Exchange depositBox(Player p, AmmoAccount acc, int slot) {
        if (!holdsBox(p, slot)) {
            return Exchange.of(AmmoLedger.Outcome.NONE);
        }
        if (acc.closed()) {
            return Exchange.of(AmmoLedger.Outcome.CLOSED);
        }
        if (acc.hasBox()) {
            return Exchange.of(AmmoLedger.Outcome.FULL);
        }
        if (acc.busy()) {
            return Exchange.of(AmmoLedger.Outcome.BUSY);
        }
        if (platform.inventories().takeSlot(p, slot, 1) <= 0) {
            return Exchange.of(AmmoLedger.Outcome.NONE);
        }
        AmmoLedger.putBox(acc);
        return new Exchange(AmmoLedger.Outcome.DONE, 1, 0);
    }

    /** Takes the box out of a unit if the player has a slot for it; the caller hands it over with {@link #handOver}. */
    public Exchange withdrawBox(AmmoAccount acc, Room room) {
        if (acc.closed()) {
            return Exchange.of(AmmoLedger.Outcome.CLOSED);
        }
        if (acc.busy()) {
            return Exchange.of(AmmoLedger.Outcome.BUSY);
        }
        if (!acc.hasBox()) {
            return Exchange.of(AmmoLedger.Outcome.NONE);
        }
        if (!room.takeSlot()) {
            return Exchange.of(AmmoLedger.Outcome.FULL);
        }
        AmmoLedger.takeBox(acc);
        return new Exchange(AmmoLedger.Outcome.DONE, 1, 0);
    }

    // ------------------------------------------------------------------ putting in and taking out of turrets

    /** The ammo kind an inventory slot holds, if this turret takes it; else null. */
    public AmmoItem kindIn(Player p, int slot, TurretType type) {
        PlayerItems.Stack s = platform.inventories().slot(p, slot);
        if (s == null) {
            return null;
        }
        if (isBox(s)) {
            return catalog.box();
        }
        for (AmmoItem a : accepted(type)) {
            if (PlayerItems.ItemMatch.of(a).matches(s)) {
                return a;
            }
        }
        return null;
    }

    /** How many items of a kind still fit. */
    public long room(Turret t, TurretType type, AmmoItem a) {
        return AmmoLedger.room(t.ammoAccount(), a, capacity(t, type));
    }

    /**
     * Puts up to {@code maxItems} of one kind from the player's inventory into the turret. If {@code slot}
     * is 0 or more (or {@link PlayerItems#CURSOR}), only that slot is used. Tells the player what happened. Returns the
     * items put in.
     */
    public int deposit(Player p, Turret t, AmmoItem a, int maxItems, int slot) {
        TurretType type = types.get(t.typeId());
        boolean box = a != null && AmmoCatalog.BOX_ID.equals(a.id());
        if (!needsAmmo(type) || a == null || !box && !rules(type).accepts(a.id(), catalog)) {
            lang.get().send(p, "ammo.not-accepted");
            return 0;
        }
        if (!mayDeposit(p, t)) {
            lang.get().send(p, "ammo.no-deposit");
            return 0;
        }
        if (barrier.rereading(t.id())) {
            lang.get().send(p, "ammo.busy"); // what goes in now would be dropped with the database's version
            return 0;
        }
        if (box) {
            Exchange in = depositBox(p, t.ammoAccount(), slot);
            switch (in.outcome()) {
                case DONE -> {
                    service.turrets().markDirty();
                    refilled(t, type);
                    lang.get().send(p, "ammo.box-deposited", "ammo", name(a));
                }
                case FULL -> lang.get().send(p, "ammo.box-already");
                case NONE -> lang.get().send(p, "ammo.none-carried", "ammo", name(a));
                default -> lang.get().send(p, "ammo.busy");
            }
            return (int) in.items();
        }
        long cap = capacity(t, type);
        Exchange e = depositInto(p, t.ammoAccount(), cap, rules(type), a, maxItems, slot);
        switch (e.outcome()) {
            case DONE -> {
                service.turrets().markDirty();
                refilled(t, type);
                lang.get().send(p, "ammo.deposited", "amount", e.items(), "ammo", name(a), "rounds", e.rounds(),
                        "total", t.ammo(), "max", cap);
            }
            case NONE -> lang.get().send(p, "ammo.none-carried", "ammo", name(a));
            case FULL -> lang.get().send(p, "ammo.full", "max", cap);
            case BUSY, CLOSED -> lang.get().send(p, "ammo.busy");
            default -> lang.get().send(p, "ammo.not-accepted");
        }
        return (int) e.items();
    }

    /** Puts every kind of ammo the player carries into the turret, as much as fits. Returns the items put in. */
    public int depositAll(Player p, Turret t) {
        TurretType type = types.get(t.typeId());
        if (!needsAmmo(type)) {
            lang.get().send(p, "ammo.not-accepted");
            return 0;
        }
        if (!mayDeposit(p, t)) {
            lang.get().send(p, "ammo.no-deposit");
            return 0;
        }
        if (barrier.rereading(t.id())) {
            lang.get().send(p, "ammo.busy");
            return 0;
        }
        long cap = capacity(t, type);
        int total = 0;
        boolean full = false;
        for (AmmoItem a : accepted(type)) {
            // each kind is worked out again after the one before went in
            Exchange e = depositInto(p, t.ammoAccount(), cap, rules(type), a, Integer.MAX_VALUE, -1);
            if (e.outcome() == AmmoLedger.Outcome.BUSY || e.outcome() == AmmoLedger.Outcome.CLOSED) {
                lang.get().send(p, "ammo.busy");
                return total;
            }
            if (e.outcome() == AmmoLedger.Outcome.FULL
                    || (e.outcome() == AmmoLedger.Outcome.DONE && platform.inventories().count(p, PlayerItems.ItemMatch.of(a)) > 0)) {
                full = true;
            }
            total += (int) e.items();
        }
        if (total > 0) {
            service.turrets().markDirty();
            refilled(t, type);
            lang.get().send(p, "ammo.deposited-all", "amount", total, "total", t.ammo(), "max", cap);
        } else {
            lang.get().send(p, full ? "ammo.full" : "ammo.none-carried-any", "max", cap);
        }
        return total;
    }

    /** Why taking ammo out of this turret has to wait (it is firing, or the database isn't saving), or null. */
    private String waitReason(Turret t) {
        if (t.ammoAccount().busy() || t.ammoAccount().closed() || barrier.rereading(t.id())) {
            return "ammo.busy";
        }
        return barrier.failing(t.id()) ? "ammo.storage-busy" : null;
    }

    /**
     * Takes up to {@code maxItems} of one kind out of the turret into the player's inventory (no more than fit; the
     * rest stays in). The turret is saved without them before they are handed over. With {@code ammo.take-out} off only
     * the infinite ammo box comes out.
     */
    public int withdraw(Player p, Turret t, AmmoItem a, int maxItems) {
        if (!mayWithdraw(p, t)) {
            lang.get().send(p, "ammo.no-withdraw");
            return 0;
        }
        if (!config.takeOut() && !AmmoCatalog.BOX_ID.equals(a.id())) {
            lang.get().send(p, "ammo.stays-in");
            return 0;
        }
        String wait = waitReason(t);
        if (wait != null) {
            lang.get().send(p, wait);
            return 0;
        }
        Exchange e = AmmoCatalog.BOX_ID.equals(a.id()) ? withdrawBox(t.ammoAccount(), room(p))
                : withdrawFrom(p, t.ammoAccount(), a, maxItems);
        if (e.outcome() == AmmoLedger.Outcome.FULL) {
            lang.get().send(p, "ammo.inventory-full");
            return 0;
        }
        if (e.items() <= 0) {
            lang.get().send(p, "ammo.nothing-to-withdraw", "ammo", name(a));
            return 0;
        }
        service.turrets().markDirty();
        UUID who = p.getUniqueId();
        long items = e.items();
        long left = t.ammo();
        barrier.saveThen(t.id(), who, () -> {
            handOver(who, a, items, t.pos());
            Player now = platform.player(who);
            if (now != null) {
                lang.get().send(now, "ammo.withdrawn", "amount", items, "ammo", name(a), "total", left);
            }
        }, () -> changedElsewhere(who));
        return (int) items;
    }

    /** Takes everything that may come out (as much as fits in the inventory). Returns the items taken out. */
    public int withdrawAll(Player p, Turret t) {
        if (!mayWithdraw(p, t)) {
            lang.get().send(p, "ammo.no-withdraw");
            return 0;
        }
        String wait = waitReason(t);
        if (wait != null) {
            lang.get().send(p, wait);
            return 0;
        }
        Map<AmmoItem, Long> out = new java.util.LinkedHashMap<>();
        boolean full = false;
        Room room = new Room(p); // one inventory for every kind: an empty slot is counted once
        for (AmmoItem a : config.takeOut() ? catalog.items().values() : List.<AmmoItem>of()) {
            Exchange e = withdrawFrom(p, t.ammoAccount(), a, Long.MAX_VALUE, room);
            if (e.outcome() == AmmoLedger.Outcome.FULL) {
                full = true;
            } else if (e.items() > 0) {
                out.put(a, e.items());
            }
        }
        Exchange box = withdrawBox(t.ammoAccount(), room);
        if (box.outcome() == AmmoLedger.Outcome.FULL) {
            full = true;
        } else if (box.items() > 0) {
            out.put(catalog.box(), box.items());
        }
        if (out.isEmpty()) {
            lang.get().send(p, full ? "ammo.inventory-full" : config.takeOut() ? "ammo.nothing-to-withdraw-any" : "ammo.stays-in");
            return 0;
        }
        service.turrets().markDirty();
        UUID who = p.getUniqueId();
        long total = out.values().stream().mapToLong(Long::longValue).sum();
        long left = t.ammo();
        barrier.saveThen(t.id(), who, () -> {
            out.forEach((a, n) -> handOver(who, a, n, t.pos()));
            Player now = platform.player(who);
            if (now != null) {
                lang.get().send(now, "ammo.withdrawn-all", "amount", total, "total", left);
            }
        }, () -> changedElsewhere(who));
        return (int) Math.min(Integer.MAX_VALUE, total);
    }

    private void changedElsewhere(UUID who) {
        Player now = platform.player(who);
        if (now != null) {
            lang.get().send(now, "ammo.changed-elsewhere");
        }
    }


    /**
     * Sets the turret's ammo by command: more is free ammo (can't be taken out); less is used up as if fired. Returns
     * false while the turret is firing.
     */
    public boolean setByCommand(Turret t, long rounds) {
        if (barrier.rereading(t.id())) {
            return false; // it would be dropped with the database's version
        }
        TurretType type = types.get(t.typeId());
        boolean done = AmmoLedger.setTotal(t.ammoAccount(), rounds, rules(type), catalog);
        if (done) {
            service.turrets().markDirty();
            refilled(t, type);
        }
        return done;
    }

    /**
     * What a removed turret gives back: the whole items put in (free rounds and part of an item are lost). The turret
     * is saved empty before anything is handed over. If the database has a newer version than this server's, only
     * what that version holds too is handed out.
     */
    private void giveBack(Turret t, TurretService.Removal how, Player by) {
        boolean give = !TurretService.blockWasGone(t) && switch (how) {
            case PICKED_UP -> config.returnOnPickUp();
            case BROKEN, ADMIN -> config.returnOnBreak();
            case DESTROYED -> config.dropOnDestroy();
            case API, BLOCK_GONE -> false;
        };
        List<AmmoAccount.Entry> held = AmmoLedger.close(t.ammoAccount());
        lastNotice.remove(t.id());
        toldEmpty.remove(t.id());
        service.turrets().markDirty();
        Map<AmmoItem, Long> items = new java.util.LinkedHashMap<>();
        if (give) {
            for (AmmoAccount.Entry e : held) {
                AmmoItem a = catalog.sellable(e.source()); // the box too, by the same rules
                if (a != null && e.rounds() / a.rounds() > 0) {
                    items.put(a, e.rounds() / a.rounds());
                }
            }
        }
        if (items.isEmpty()) {
            return;
        }
        UUID to = how == TurretService.Removal.PICKED_UP && by != null ? by.getUniqueId() : null;
        BlockPos at = t.pos();
        // taken down before the database's version replaced this one: what is here can't be trusted
        boolean stale = barrier.rereading(t.id());
        Consumer<Boolean> out = check -> {
            Map<String, Long> there = check ? barrier.roundsSeen(t.id()) : null;
            items.forEach((a, ours) -> {
                long n = there == null ? ours : Math.min(ours, there.getOrDefault(a.id(), 0L) / a.rounds());
                if (n <= 0) {
                    return;
                }
                if (to != null) {
                    handOver(to, a, n, at);
                } else {
                    dropItems(at, a, n, platform.player(t.owner()));
                }
            });
        };
        UUID id = t.id();
        barrier.saveThen(id, to, () -> out.accept(stale || barrier.refusedSinceRemoval(id)),
                () -> onceRemoved(id, to, () -> out.accept(true)));
    }

    /**
     * The database had a newer version of a turret that is being removed: that one is removed next, and only then is
     * anything handed out, or a crash in between would leave it both here and there.
     */
    private void onceRemoved(UUID id, UUID to, Runnable give) {
        barrier.saveThen(id, to, give, () -> onceRemoved(id, to, give));
    }

    /** Items in one stack of this: the infinite ammo box never stacks. */
    public int stackSize(AmmoItem a) {
        return AmmoCatalog.BOX_ID.equals(a.id()) || catalog.bags().get(a.id()) != null ? 1 : Math.max(1, platform.inventories().maxStack(a.material()));
    }

    private void giveItems(Player p, AmmoItem a, long items, BlockPos dropAt) {
        int max = stackSize(a);
        long left = items;
        while (left > 0) {
            int n = (int) Math.min(left, max);
            service.give(p, make(a, n, p), true, dropAt);
            left -= n;
        }
    }

    private void dropItems(BlockPos at, AmmoItem a, long items, Player reader) {
        int max = stackSize(a);
        long left = items;
        while (left > 0) {
            int n = (int) Math.min(left, max);
            platform.worlds().drop(at, make(a, n, reader));
            left -= n;
        }
    }

    /** A stack of an ammo kind; a custom item gets its name and lore from the language file. */
    public ItemStack make(AmmoItem a, int amount, Player reader) {
        if (!a.custom()) {
            return platform.inventories().plain(a.material(), amount);
        }
        tw.sunlittown.ironroost.ammo.AmmoBag bag = catalog.bags().get(a.id());
        if (bag != null) {
            return bags.make(bag);
        }
        Lang l = lang.get();
        String key = "ammo-items." + a.id();
        boolean ownName = !a.displayName().isBlank();
        net.kyori.adventure.text.Component name = ownName ? Lang.parse(a.displayName())
                : l.has(key + ".name") ? l.get(key + ".name") : null;
        return platform.inventories().ammo(a, amount, name, lore(a, l));
    }

    /** The description on an ammo item. */
    List<net.kyori.adventure.text.Component> lore(AmmoItem a, Lang l) {
        return a.lore() != null ? a.lore().stream().map(Lang::parse).toList() : l.itemList("ammo-items." + a.id() + ".lore");
    }

    /** The name players see for an ammo kind. */
    public LocalText name(AmmoItem a) {
        return l -> name(a, l);
    }

    /** The name of an ammo kind in one language. */
    public net.kyori.adventure.text.Component name(AmmoItem a, Lang l) {
        if (!a.displayName().isBlank()) {
            return Lang.parse(a.displayName());
        }
        String key = "ammo-items." + a.id() + ".name";
        if (l.has(key)) {
            return l.get(key);
        }
        return platform.inventories().materialName(a.material());
    }

    /** For tests and the per-turret listing: the turret's rounds of one source. */
    public static long stored(Turret t, String source) {
        return t.ammoAccount().get(source);
    }
}
