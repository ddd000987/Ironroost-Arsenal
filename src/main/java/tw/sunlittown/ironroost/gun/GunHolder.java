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
 * back to the items (plan 6.5).
 * <p>
 * Owned by {@link GunsCore}, main thread only. Later phases keep their own per-player state here ({@link #recoil},
 * {@link #reloadEndsAt} …) rather than in maps of their own, so everything about a player goes away with them.
 */
public final class GunHolder {

    private final UUID player;

    // the gun in hand
    private UUID gunId;
    private String typeId;
    private int slot = -1;
    private long equippedAt;

    // what the gun is doing (set by the phases that do it)
    private int zoomStep;            // 0 = not scoped, 1 = first zoom level … (G04)
    private long lastScopeTick = Long.MIN_VALUE; // (G04) when the gun was last zoomed in from not zoomed
    private double shownZoom;        // (G04) the zoom level the player's view shows now (0 = none)
    private boolean shownNight;      // (G04) the scope's night vision is shown now
    private boolean reloading;       // (G03)
    private long reloadEndsAt;       // (G03)
    private tw.sunlittown.ironroost.gun.reload.ReloadJob job; // (G03) the reload or action work under way
    private int actionShots;         // (G03) shots since the pump or lever was last worked
    /** (G03) Guns whose action is open (a slide locked back, a reload stopped half way); memory only. */
    private final Set<UUID> actionOpen = new java.util.HashSet<>();
    private boolean firing;          // the shoot key is held on an automatic gun (G02)
    private long lastShotTick = Long.MIN_VALUE;
    private long lastShootPress = Long.MIN_VALUE; // (G02) the shoot key's last press, for "held down"
    private int autoTick;                         // (G02) the tick of the second an automatic gun is at
    private int burstLeft;                        // (G02) shots of the burst still to come
    private long nextBurstShot;                   // (G02) the tick of the next shot of the burst
    /** Recoil still to be turned and built up, WeaponMechanics' RecoilController state (G04). */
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

    // magazines in memory, by gun id, and the ones that differ from their item
    private final Map<UUID, GunStack> cache = new LinkedHashMap<>();
    private final Set<UUID> dirty = new java.util.LinkedHashSet<>();

    public GunHolder(UUID player) {
        this.player = player;
    }

    public UUID player() {
        return player;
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
        remember(stack, unwritten);
    }

    /** The player no longer holds a gun. */
    void unequip() {
        gunId = null;
        typeId = null;
        slot = -1;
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

    // ------------------------------------------------------------------ magazines in memory (plan 6.5)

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
     * write-back point ({@link GunsCore#writeBack}); without, it is what its item says (just written or just read).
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
        cache.keySet().removeIf(id -> !id.equals(gunId) && !dirty.contains(id));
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
    void shown(double zoom, boolean night) {
        this.shownZoom = zoom;
        this.shownNight = night;
    }

    public boolean reloading() { return reloading; }
    public long reloadEndsAt() { return reloadEndsAt; }
    public void setReloading(boolean on, long endsAt) {
        this.reloading = on;
        this.reloadEndsAt = on ? endsAt : 0;
    }

    /** The reload or the working of the action under way, or null (G03). */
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

    void inventoryClicked(long tick) { lastInventoryClick = tick; }
    /** True if an inventory click came this tick or the one before (a drop then comes from the inventory screen). */
    boolean clickedInventoryRecently(long tick) { return lastInventoryClick != Long.MIN_VALUE && tick - lastInventoryClick <= 1; }

    void droppedGun(long tick) { lastGunDrop = tick; }
    /** True right after the drop key was used on a gun: the client then also sends a left click, which is not one. */
    boolean justDroppedGun(long tick) { return lastGunDrop != Long.MIN_VALUE && tick - lastGunDrop <= 1; }

    /** True at most once a second: for "you may not use this gun", which every click would repeat. */
    boolean mayTellDenied(long tick) {
        if (lastDeniedMessage != Long.MIN_VALUE && tick - lastDeniedMessage < 20) {
            return false;
        }
        lastDeniedMessage = tick;
        return true;
    }
}
