package tw.sunlittown.turrets;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.config.Languages;
import tw.sunlittown.turrets.config.Settings;
import tw.sunlittown.turrets.model.Facing;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.rule.AccessRule;
import tw.sunlittown.turrets.rule.PlacementRule;
import tw.sunlittown.turrets.store.TurretRegistry;
import tw.sunlittown.turrets.type.TurretType;
import tw.sunlittown.turrets.type.TypeRegistry;

import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** Placing, removing and looking up turrets, and who may manage them. */
public final class TurretService {

    public static final String PERM_ADMIN = "ironroost.arsenal.admin";
    public static final String PERM_USE = "ironroost.arsenal.turret.use";
    public static final String PERM_PLACE = "ironroost.arsenal.turret.place";
    /** With the type's id: the permission of a type whose file names none. */
    public static final String PERM_PLACE_TYPE = "ironroost.arsenal.turret.place.";
    public static final String PERM_PLACE_ALL = "ironroost.arsenal.turret.place.all";

    private final Platform platform;
    private final TurretRegistry turrets;
    private final TypeRegistry types;
    private final Runnable requestSave;
    private Settings settings;

    public final List<PlacementRule> placementRules = new CopyOnWriteArrayList<>();
    public final List<AccessRule> accessRules = new CopyOnWriteArrayList<>();
    /** Told about every newly placed turret (starting ammo…). */
    private boolean placingUsedItem;
    public final List<Consumer<Turret>> placeListeners = new CopyOnWriteArrayList<>();
    /** Told whenever a turret leaves the list, for any reason (floating text…). */
    public final List<Consumer<Turret>> forgetListeners = new CopyOnWriteArrayList<>();
    /** Told when a turret is taken down in a way that gives things back (ammo…). */
    public final List<RemovalHook> removalHooks = new CopyOnWriteArrayList<>();
    /** Seconds until a turret that a pulse shut down has power again; 0 for any other. */
    public java.util.function.ToIntFunction<Turret> secondsWithoutPower = t -> 0;
    /** Builds the description lore for a turret item at a given level (wired by {@link TurretsCore}). */
    public java.util.function.BiFunction<TurretType, Integer, List<Component>> itemLore;

    /**
     * Saved data key: the turret's block disappeared while remove-when-block-missing was false. Such a turret never
     * fires again and hands out nothing (its item and ammo may already have been handed out, if the database lost
     * its removal in a crash); an admin removes it.
     */
    public static final String BLOCK_GONE_KEY = "block-gone";

    /** True when the turret's block was found missing once (see {@link #BLOCK_GONE_KEY}). */
    public static boolean blockWasGone(Turret t) {
        return t.data().containsKey(BLOCK_GONE_KEY);
    }

    /**
     * True if the turret's block is no longer there: found missing before ({@link #BLOCK_GONE_KEY}) or missing now
     * (a switched-off turret is never looked at by the turret loop). Marks the turret, so nothing is handed out for
     * it. Call this before taking a turret down, while its block has not been cleared yet. A block in a chunk that
     * isn't loaded can't be looked at and counts as there.
     */
    public boolean checkBlockGone(Turret t) {
        if (blockWasGone(t)) {
            return true;
        }
        TurretType type = types.get(t.typeId());
        if (type == null || !platform.worlds().isLoaded(t.pos()) || platform.worlds().isBlock(t.pos(), type.block())) {
            return false;
        }
        t.data().put(BLOCK_GONE_KEY, Long.toString(platform.nowMillis()));
        return true;
    }

    /**
     * True while a turret waits for the database's newer version of itself: what is changed on it now is thrown
     * away, so nothing may be bought for it.
     */
    public java.util.function.Predicate<java.util.UUID> waitingForDatabase = id -> false;

    /** How a turret was taken down. */
    public enum Removal {
        /** With the menu's remove button: things go to the player. */
        PICKED_UP,
        /** The owner (or someone allowed) broke the block: things drop at the block. */
        BROKEN,
        /** Blown up: things drop at the block if the server allows it. */
        DESTROYED,
        /** An admin's command: what was put in drops at the block, as when it is broken. */
        ADMIN,
        /** Another plugin through the API: nothing is given back. */
        API,
        /** Its block was found missing: nothing is given back. */
        BLOCK_GONE
    }

    @FunctionalInterface
    public interface RemovalHook {
        /** {@code by} is null when no player did it. */
        void removed(Turret t, Removal how, Player by);
    }

    private Languages languages;

    public TurretService(Platform platform, TurretRegistry turrets, TypeRegistry types, Runnable requestSave) {
        this.platform = platform;
        this.turrets = turrets;
        this.types = types;
        this.requestSave = requestSave;
        placementRules.add(new PlacementRule() {
            public String id() { return "permission"; }
            public Denial check(Player p, TurretType type, BlockPos pos) {
                return mayPlaceType(p, type) ? null : new Denial("place.no-permission", "type", Lang.typeLabel(type));
            }
        });
    }

    public void setSettings(Settings settings) {
        this.settings = settings;
    }

    public Settings settings() {
        return settings;
    }

    public TurretRegistry turrets() {
        return turrets;
    }

    public TypeRegistry types() {
        return types;
    }

    /**
     * True if the player may place this type. A permission named in the type's file must really be held; the type's
     * usual one follows place.all unless it is set for the player.
     */
    public static boolean mayPlaceType(Player p, TurretType type) {
        if (!p.hasPermission(PERM_PLACE)) {
            return false;
        }
        boolean named = !type.permission().equals(PERM_PLACE_TYPE + type.id());
        if (named || p.isPermissionSet(type.permission())) {
            return p.hasPermission(type.permission());
        }
        return p.hasPermission(PERM_PLACE_ALL);
    }

    /** The first rule that refuses, or null if the player may place this turret here. */
    public PlacementRule.Denial checkPlace(Player p, TurretType type, BlockPos pos) {
        if (turrets.at(pos) != null) {
            return new PlacementRule.Denial("place.occupied");
        }
        for (PlacementRule r : placementRules) {
            PlacementRule.Denial d = r.check(p, type, pos);
            if (d != null) {
                return d;
            }
        }
        return null;
    }

    public Turret place(Player p, TurretType type, BlockPos pos) {
        return place(p, type, pos, 1);
    }

    /** Places a turret at a level (an upgraded turret item keeps its level when that is allowed). */
    public Turret place(Player p, TurretType type, BlockPos pos, int level) {
        return place(p, type, pos, level, false);
    }

    /**
     * Places a turret. {@code fromUsedItem} is true when the item came from a turret that was taken down;
     * place listeners can ask {@link #placingUsedItem()} (starting ammo isn't given again then).
     */
    public Turret place(Player p, TurretType type, BlockPos pos, int level, boolean fromUsedItem) {
        placingUsedItem = fromUsedItem;
        try {
            return placeNow(p, type, pos, level);
        } finally {
            placingUsedItem = false;
        }
    }

    /** True while a turret is being placed from an item of a turret that was taken down. */
    public boolean placingUsedItem() {
        return placingUsedItem;
    }

    private Turret placeNow(Player p, TurretType type, BlockPos pos, int level) {
        Turret t = new Turret(UUID.randomUUID(), type.id(), p.getUniqueId(), p.getName(), pos,
                System.currentTimeMillis(), Math.max(1, Math.min(level, type.maxLevel())), 0, type.defaults().copy());
        Facing.set(t, p.getLocation());
        turrets.add(t);
        for (Consumer<Turret> l : placeListeners) {
            l.accept(t);
        }
        requestSave.run();
        return t;
    }

    /** Takes the turret out of the list. Doesn't touch the block. */
    public void forget(Turret t) {
        if (turrets.remove(t) != null) {
            for (Consumer<Turret> l : forgetListeners) {
                try {
                    l.accept(t);
                } catch (RuntimeException e) {
                    platform.logger().warning("Error while removing turret " + t.shortId() + ": " + e);
                }
            }
            requestSave.run();
        }
    }

    /** Gives back what a removed turret held (ammo…). Call before or after {@link #forget}. */
    public void removed(Turret t, Removal how, Player by) {
        for (RemovalHook h : removalHooks) {
            try {
                h.removed(t, how, by);
            } catch (RuntimeException e) {
                platform.logger().warning("Error while taking down turret " + t.shortId() + ": " + e);
            }
        }
    }

    /** The language turret items are written in. */
    public void setLanguages(Languages languages) {
        this.languages = languages;
    }

    /** The item for a turret of this type and level, in the default language. */
    public ItemStack turretItem(TurretType type, int level) {
        return turretItem(type, 1, level, null);
    }

    /**
     * Turret items of this type and level, with their name and description from the language file. The level
     * is kept on the item when the server allows.
     */
    public ItemStack turretItem(TurretType type, int amount, int level, Player reader) {
        return makeItem(type, amount, level > 1 && settings.keepLevelOnPickUp() ? level : 1, reader);
    }

    /** New turret items (for /ars turret give): the level is always kept on them. */
    public ItemStack newTurretItem(TurretType type, int amount, int level, Player reader) {
        return makeItem(type, amount, level, reader);
    }

    private ItemStack makeItem(TurretType type, int amount, int level, Player reader) {
        Lang lang = languages == null ? null : languages.lang();
        boolean keepLevel = level > 1;
        int effectiveLevel = keepLevel ? level : 1;
        Component name = lang == null ? Component.text(type.id()) : lang.typeName(type);
        List<Component> lore = new java.util.ArrayList<>(itemLore != null
                ? itemLore.apply(type, effectiveLevel)
                : (lang == null ? List.of() : lang.typeLore(type)));
        if (keepLevel && lang != null) {
            lore.add(lang.item("item.level-line", "level", level));
        }
        return platform.items().create(type, amount, effectiveLevel, name, lore);
    }

    /** The item of a turret that was destroyed: {@code health.on-destroy.keep-level} already decided on its level. */
    public ItemStack destroyedItem(TurretType type, int level, Player reader) {
        return platform.items().markUsed(makeItem(type, 1, level, reader));
    }

    /** The item a turret that was taken down gives back (marked, so it gets no starting ammo again). */
    public ItemStack takenDownItem(TurretType type, int level, Player reader) {
        return platform.items().markUsed(turretItem(type, 1, level, reader));
    }

    /** The level a turret item carries (1 if none), within the type's levels. */
    public int levelOf(ItemStack item, TurretType type) {
        return Math.max(1, Math.min(platform.items().levelOf(item), type.maxLevel()));
    }

    /**
     * Removes the turret, clears its block and gives its item to the player (or drops it if their
     * inventory is full, when allowed). Returns false if the turret was already gone.
     */
    public boolean pickUp(Player p, Turret t) {
        if (turrets.byId(t.id()) == null) {
            return false;
        }
        boolean gone = checkBlockGone(t);
        forget(t);
        platform.worlds().setAir(t.pos());
        TurretType type = types.get(t.typeId());
        if (type != null && settings.giveItemOnMenuRemove() && !gone) {
            ItemStack item = takenDownItem(type, t.level(), p);
            give(p, item, settings.dropIfInventoryFull(), t.pos());
        }
        removed(t, Removal.PICKED_UP, p);
        return true;
    }

    /**
     * Removes a turret and its block and gives nothing back (for the API). Loads its chunk if needed. Returns false if
     * the turret was already gone.
     */
    public boolean discard(Turret t) {
        if (turrets.byId(t.id()) == null) {
            return false;
        }
        platform.worlds().load(t.pos());
        boolean gone = checkBlockGone(t);
        forget(t);
        if (!gone && platform.worlds().isLoaded(t.pos())) {
            platform.worlds().setAir(t.pos());
        }
        removed(t, Removal.API, null);
        return true;
    }

    /** Puts an item in the player's inventory; leftovers are dropped at the given block, or lost if not allowed. */
    public void give(Player p, ItemStack item, boolean dropLeftovers, BlockPos dropAt) {
        HashMap<Integer, ItemStack> left = p.getInventory().addItem(item);
        if (dropLeftovers) {
            for (ItemStack rest : left.values()) {
                if (dropAt != null) {
                    platform.worlds().drop(dropAt, rest);
                } else {
                    p.getWorld().dropItem(p.getLocation(), rest);
                }
            }
        }
    }

    public boolean isAdmin(Player p) {
        return p.hasPermission(PERM_ADMIN);
    }

    /** May this player open and change this turret's menu? */
    public boolean mayManage(Player p, Turret t) {
        if (isAdmin(p) && settings.adminsOpenAnyMenu()) {
            return true;
        }
        if (!p.hasPermission(PERM_USE)) {
            return false;
        }
        if (t.owner().equals(p.getUniqueId())) {
            return true;
        }
        for (AccessRule r : accessRules) {
            if (r.mayManage(p, t)) {
                return true;
            }
        }
        return false;
    }

    /** Keeps the saved owner name up to date when an owner logs in under a new name. */
    public void refreshOwnerName(UUID owner, String name) {
        boolean changed = false;
        for (Turret t : turrets.ownedBy(owner)) {
            if (!name.equals(t.ownerName())) {
                t.setOwnerName(name);
                changed = true;
            }
        }
        if (changed) {
            turrets.markDirty();
        }
    }
}
