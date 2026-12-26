package tw.sunlittown.ironroost.gun;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * One online player's gun state (WeaponMechanics' {@code PlayerWrapper}, {@code HandData}, {@code ZoomData} and
 * {@code MoveTask}, MIT, see NOTICE, folded into one place): which gun is in hand, whether it is being reloaded or
 * scoped or firing, the recoil built up, how the player moves, and the magazines kept in memory until they are written
 * back to the items.
 * <p>
 * Owned by {@link GunsCore}, main thread only. Later phases keep their own per-player state here ({@link #recoil},
 * {@link #reloadEndsAt} …) rather than in maps of their own, so everything about a player goes away with them.
 */
public final class GunHolder {

    private final UUID player;
    /** The main hand's holder for the off hand's twin (dual wielding); null for the main hand itself. */
    private final GunHolder main;
    /** The off hand's twin, made when the player first dual wields. */
    private GunHolder off;

    // the gun in hand
    private UUID gunId;
    private String typeId;
    private int slot = -1;
    private long equippedAt;

    // what the gun is doing (set by the phases that do it)
    private int zoomStep;            // 0 = not scoped, 1 = first zoom level …
    private long lastScopeTick = Long.MIN_VALUE; // when the gun was last zoomed in from not zoomed
    private double shownZoom;        // the zoom level the player's view shows now (0 = none)
    private boolean shownNight;      // the scope's night vision is shown now
    private boolean shownPose;       // the two-handed aiming pose is shown now
    private long usesBlockAt = Long.MIN_VALUE; // a companion client announced a right click on a block
    private boolean reloading;
    private long reloadStartedAt;
    private long reloadEndsAt;
    private tw.sunlittown.ironroost.gun.reload.ReloadJob job; // the reload or action work under way
    private int actionShots;         // shots since the pump or lever was last worked
    /** Guns whose action is open (a slide locked back, a reload stopped half way); memory only. Shared by both hands. */
    private final Set<UUID> actionOpen;
    /** The tick from which each gun may fire again, in either hand: shared, so moving a gun can't skip its delay. */
    private final Map<UUID, Long> readyOf;
    /** This hand's shots that may still hold up another gun: the gun's delay in ticks → the last tick it was fired. */
    private final Map<Integer, Long> shotsWithDelay = new java.util.HashMap<>();
    private String shownState;       // the state model shown on the gun in hand, "" = none, null = not known
    private int shownBarDamage = -1; // durability bar damage last synced on the gun in hand (-1 = not known)
    private long lastBarUpdateTick = Long.MIN_VALUE;
    private boolean firing;          // the shoot key is held on an automatic gun
    private long lastShotTick = Long.MIN_VALUE;
    private long lastShootPress = Long.MIN_VALUE; // the shoot key's last press, for "held down"
    private int autoTick;                         // the tick of the second an automatic gun is at
    private int burstLeft;                        // shots of the burst still to come
    private long nextBurstShot;                   // the tick of the next shot of the burst
    /** Recoil still to be turned. */
    public final tw.sunlittown.ironroost.gun.shoot.RecoilController recoil = new tw.sunlittown.ironroost.gun.shoot.RecoilController();

    // movement (MoveTask)
    private Motion lastMotion;
    private int sameSpot;
    private boolean standing;
    private boolean walking;
    private boolean swimming;
    private boolean airborne;

    // input
    private final Map<GunTrigger.Key, Long> lastInput = new EnumMap<>(GunTrigger.Key.class);
    private final Map<GunTrigger.Key, Boolean> lastAnswer = new EnumMap<>(GunTrigger.Key.class);
    private long lastInventoryClick = Long.MIN_VALUE;
    private long lastGunDrop = Long.MIN_VALUE;
    private long lastDeniedMessage = Long.MIN_VALUE;

    // magazines in memory, by gun id, and the ones that differ from their item; one memory for both hands
    private final Map<UUID, GunStack> cache;
    private final Set<UUID> dirty;

    public GunHolder(UUID player) {
        this.player = player;
        this.main = null;
        this.cache = new LinkedHashMap<>();
        this.dirty = new java.util.LinkedHashSet<>();
        this.actionOpen = new java.util.HashSet<>();
        this.readyOf = new java.util.HashMap<>();
    }

    /**
     * The off hand's twin: what the gun in that hand is doing is its own, but the magazines in memory, the guns
     * not yet written back and the open actions are the main hand's very same collections. Each gun has one memory
     * whichever hand holds it, so the "memory may only have fewer rounds than the item" rule ({@link GunsCore}'s
     * newest) holds for both hands at once.
     */
    private GunHolder(GunHolder main) {
        this.player = main.player;
        this.main = main;
        this.cache = main.cache;
        this.dirty = main.dirty;
        this.actionOpen = main.actionOpen;
        this.readyOf = main.readyOf;
    }

    public UUID player() {
        return player;
    }

    /** The hand this holder is for. */
    public Hand hand() {
        return main == null ? Hand.MAIN : Hand.OFF;
    }

    /** The off hand's twin, made on first use. Only on the main hand's holder. */
    public GunHolder offHand() {
        if (main != null) {
            throw new IllegalStateException("the off hand has no off hand");
        }
        if (off == null) {
            off = new GunHolder(this);
        }
        return off;
    }

    /** The off hand's twin if it was made, else null (null on the twin itself). */
    public GunHolder offHandIfAny() {
        return off;
    }

    /** This holder, then the off hand's twin if it holds a gun: every hand with a gun in it to tick. */
    public List<GunHolder> hands() {
        return off != null && off.holding() ? List.of(this, off) : List.of(this);
    }

    // ------------------------------------------------------------------ the gun in hand

    /** The id of the gun in hand, or null. */
    public UUID gunId() {
        return gunId;
    }

    public String typeId() {
        return typeId;
    }

    /** The slot of the gun in hand, or -1. */
    public int slot() {
        return slot;
    }

    /** The tick the gun in hand was taken in hand. */
    public long equippedAt() {
        return equippedAt;
    }

    public boolean holding() {
        return gunId != null;
    }

    /**
     * The player took this gun in hand (in {@code slot}, at {@code tick}): what the last gun was doing ends. With
     * {@code unwritten}, {@code stack} still differs from its item (memory had fewer rounds).
     */
    void equip(GunStack stack, int slot, long tick, boolean unwritten) {
        this.gunId = stack.gunId();
        this.typeId = stack.typeId();
        this.slot = slot;
        this.equippedAt = tick;
        resetActivity();
        shownState = null;    // not known: the item may carry a state model from before
        resetBar();
        remember(stack, unwritten);
    }

    /** The player no longer holds a gun. */
    void unequip() {
        gunId = null;
        typeId = null;
        slot = -1;
        resetActivity();
        shownState = null;
        resetBar();
    }

    /** Ends everything this hand's gun was doing; the gun stays in hand (guns switched off). */
    void rest() {
        resetActivity();
    }

    private void resetActivity() {
        zoomStep = 0;
        reloading = false;
        reloadEndsAt = 0;
        job = null;       // a reload ends with the gun leaving the hand; only finished load steps counted
        actionShots = 0;
        firing = false;
        autoTick = 0;
        burstLeft = 0;
        nextBurstShot = 0;
        recoil.reset();   // another gun starts from zero (WeaponMechanics' hardReset); the view is not turned back
    }

    // ------------------------------------------------------------------ magazines in memory

    /** The gun as kept in memory, or null. */
    public GunStack cached(UUID id) {
        return cache.get(id);
    }

    /** The gun in hand as kept in memory, or null. */
    public GunStack current() {
        return gunId == null ? null : cache.get(gunId);
    }

    /**
     * Keeps {@code stack} in memory. With {@code changed}, it differs from its item and is written back at the next
     * write-back point ({@link GunHands#writeBack}); without, it is what its item says (just written or just read).
     */
    public void remember(GunStack stack, boolean changed) {
        cache.put(stack.gunId(), stack);
        if (changed) {
            dirty.add(stack.gunId());
        } else {
            dirty.remove(stack.gunId()); // the same as its item now
        }
    }

    /** True if memory holds rounds of this gun not yet written to its item. */
    public boolean unwritten(UUID id) {
        return dirty.contains(id);
    }

    /** True if some gun in memory differs from its item. */
    public boolean hasUnwritten() {
        return !dirty.isEmpty();
    }

    /** The guns that differ from their items; they count as written from now on. */
    List<GunStack> takeUnwritten() {
        List<GunStack> out = new java.util.ArrayList<>();
        for (UUID id : dirty) {
            GunStack s = cache.get(id);
            if (s != null) {
                out.add(s);
            }
        }
        dirty.clear();
        return out;
    }

    /** Forgets a gun kept in memory (it was dropped or written into another item). */
    void forget(UUID id) {
        cache.remove(id);
        dirty.remove(id);
        actionOpen.remove(id);
    }

    /** Forgets every gun kept in memory except the one in hand (after they were written back). */
    void trim() {
        GunHolder mainHand = main == null ? this : main;
        UUID other = mainHand.off == null ? null : mainHand.off.gunId;
        cache.keySet().removeIf(id -> !id.equals(mainHand.gunId) && !id.equals(other) && !dirty.contains(id));
    }

    // ------------------------------------------------------------------ activity

    public int zoomStep() { return zoomStep; }
    public void setZoomStep(int step) { this.zoomStep = Math.max(0, step); }
    public boolean zooming() { return zoomStep > 0; }
    public long lastScopeTick() { return lastScopeTick; }
    public void setLastScopeTick(long tick) { this.lastScopeTick = tick; }
    /** The zoom level the player's view shows now (0 = none); kept by {@link GunScoping#sync}. */
    public double shownZoom() { return shownZoom; }
    /** True while the scope's night vision is shown. */
    public boolean shownNight() { return shownNight; }
    /** True while the player is shown holding the gun out in front with both hands ({@code guns.aim-pose}). */
    public boolean shownPose() { return shownPose; }
    void shown(double zoom, boolean night, boolean pose) {
        this.shownZoom = zoom;
        this.shownNight = night;
        this.shownPose = pose;
    }

    public boolean reloading() { return reloading; }
    public long reloadStartedAt() { return reloadStartedAt; }
    public long reloadEndsAt() { return reloadEndsAt; }
    public void setReloading(boolean on, long endsAt) {
        setReloading(on, 0, endsAt);
    }
    public void setReloading(boolean on, long startedAt, long endsAt) {
        this.reloading = on;
        this.reloadStartedAt = on ? startedAt : 0;
        this.reloadEndsAt = on ? endsAt : 0;
    }

    /** The reload or the working of the action under way, or null. */
    public tw.sunlittown.ironroost.gun.reload.ReloadJob job() { return job; }
    public void setJob(tw.sunlittown.ironroost.gun.reload.ReloadJob job) { this.job = job; }
    /** Counts a shot towards working a pump or lever every {@code frequency} shots; returns the count so far. */
    public int countActionShot() { return ++actionShots; }
    public void resetActionShots() { actionShots = 0; }
    /** True if this gun's action is open. */
    public boolean actionOpen(UUID gun) { return gun != null && actionOpen.contains(gun); }
    public void setActionOpen(UUID gun, boolean open) {
        if (open) {
            actionOpen.add(gun);
        } else {
            actionOpen.remove(gun);
        }
    }

    public boolean firing() { return firing; }
    public void setFiring(boolean on) { this.firing = on; }
    public long lastShotTick() { return lastShotTick; }
    public void setLastShotTick(long tick) { this.lastShotTick = tick; }

    /** The gun in hand was fired: {@code delay} is the ticks it takes before it fires again. */
    void shot(long tick, int delay) {
        this.lastShotTick = tick;
        if (delay <= 0) {
            return;
        }
        shotsWithDelay.entrySet().removeIf(e -> e.getValue() + e.getKey() <= tick);
        shotsWithDelay.put(delay, tick);
        if (gunId != null) {
            readyOf.merge(gunId, tick + delay, Math::max);
            if (readyOf.size() > 32) {
                readyOf.values().removeIf(t -> t <= tick);
            }
        }
    }

    /**
     * Whether the gun in hand, which takes {@code delay} ticks between its own shots, may fire: its own delay is over,
     * and every other shot of this hand is at least the shorter of the two delays ago. So changing guns neither skips a
     * slow gun's delay nor puts it on a quick one.
     */
    boolean ready(int delay, long now) {
        Long own = gunId == null ? null : readyOf.get(gunId);
        if (own != null && now < own) {
            return false;
        }
        for (Map.Entry<Integer, Long> e : shotsWithDelay.entrySet()) {
            if (now - e.getValue() < Math.min(e.getKey(), delay)) {
                return false;
            }
        }
        return true;
    }
    public long lastShootPress() { return lastShootPress; }
    public void setLastShootPress(long tick) { this.lastShootPress = tick; }
    /** The tick of the second an automatic gun is at (0 to 19), counted from its first shot. */
    public int autoTick() { return autoTick; }
    public void setAutoTick(int t) { this.autoTick = t; }
    public int burstLeft() { return burstLeft; }
    public long nextBurstShot() { return nextBurstShot; }
    public void setBurst(int left, long nextShot) {
        this.burstLeft = Math.max(0, left);
        this.nextBurstShot = nextShot;
    }

    // ------------------------------------------------------------------ state models and live ammo bar

    /** The state model shown on the gun in hand ("" = none), or null when not known yet. */
    String shownState() { return shownState; }
    void shownState(String state) { this.shownState = state; }

    /** The ammo bar damage last synced on the gun in hand (0 = hidden, -1 = not known yet). */
    int shownBarDamage() { return shownBarDamage; }
    long lastBarUpdateTick() { return lastBarUpdateTick; }
    void shownBarDamage(int damage, long tick, boolean sent) {
        this.shownBarDamage = damage;
        if (sent) {
            this.lastBarUpdateTick = tick;
        }
    }
    void resetBar() {
        this.shownBarDamage = -1;
        this.lastBarUpdateTick = Long.MIN_VALUE;
    }

    // ------------------------------------------------------------------ movement

    /**
     * One tick of movement (WeaponMechanics' MoveTask): swimming wins over everything; standing is not having moved for
     * more than 3 ticks; walking is moving with something below.
     */
    void moved(Motion now) {
        Motion before = lastMotion;
        lastMotion = now;
        swimming = now.swimming();
        if (swimming) {
            standing = walking = airborne = false;
            return;
        }
        boolean same = before != null && before.x() == now.x() && before.y() == now.y() && before.z() == now.z();
        sameSpot = same ? sameSpot + 1 : 0;
        airborne = now.airborne();
        standing = sameSpot > 3;
        walking = !standing && !airborne && before != null;
    }

    /** What the player is doing now, for an action's deny-when and only-when lists. */
    public Set<GunSituation> situations(org.bukkit.entity.Player p, GunStack stack) {
        Set<GunSituation> s = EnumSet.noneOf(GunSituation.class);
        if (reloading) s.add(GunSituation.RELOADING);
        if (zooming()) s.add(GunSituation.ZOOMING);
        if (p.isSneaking()) s.add(GunSituation.SNEAKING);
        if (standing) s.add(GunSituation.STANDING);
        if (walking) s.add(GunSituation.WALKING);
        if (p.isInsideVehicle()) s.add(GunSituation.RIDING);
        if (p.isSprinting()) s.add(GunSituation.SPRINTING);
        if (swimming || p.isSwimming()) s.add(GunSituation.SWIMMING);
        if (airborne && !swimming) s.add(GunSituation.IN_MIDAIR);
        if (p.isGliding()) s.add(GunSituation.GLIDING);
        if (stack != null && stack.magazine() == 0) s.add(GunSituation.AMMO_EMPTY);
        return s;
    }

    // ------------------------------------------------------------------ input bookkeeping

    /** The answer given to this key earlier in this same tick, or null (the server can report one press twice). */
    Boolean answeredThisTick(GunTrigger.Key key, long tick) {
        Long at = lastInput.get(key);
        return at != null && at == tick ? lastAnswer.get(key) : null;
    }

    void answered(GunTrigger.Key key, long tick, boolean handled) {
        lastInput.put(key, tick);
        lastAnswer.put(key, handled);
    }

    void usesBlock(long tick) { usesBlockAt = tick; }
    /** True for the right click that was announced as using a block (once, and only just after it was). */
    boolean takeBlockUse(long tick) {
        boolean now = usesBlockAt != Long.MIN_VALUE && tick - usesBlockAt <= 3;
        usesBlockAt = Long.MIN_VALUE;
        return now;
    }

    void inventoryClicked(long tick) { lastInventoryClick = tick; }
    /** True if an inventory click came this tick or the one before (a drop then comes from the inventory screen). */
    boolean clickedInventoryRecently(long tick) { return lastInventoryClick != Long.MIN_VALUE && tick - lastInventoryClick <= 1; }

    void droppedGun(long tick) { lastGunDrop = tick; }
    /** True right after the drop key was used on a gun: the client then also sends a left click, which is not one. */
    boolean justDroppedGun(long tick) { return lastGunDrop != Long.MIN_VALUE && tick - lastGunDrop <= 1; }

    /** True at most once a second: for "you may not use this gun (here)", which every click would repeat. */
    boolean mayTellDenied(long tick) {
        if (lastDeniedMessage != Long.MIN_VALUE && tick - lastDeniedMessage < 20) {
            return false;
        }
        lastDeniedMessage = tick;
        return true;
    }
}
