package tw.sunlittown.ironroost.gun;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Optional;

/**
 * Everything the guns need from the server (plan 3.2). {@link BukkitGunPort} is the real one; the tests use a stand-in,
 * so the whole gun flow runs without a Minecraft server. Every method is called on the main thread.
 * <p>
 * Slots are the player's inventory slots as the server numbers them: 0-8 the hotbar, 9-35 the rest, 40 the off hand.
 */
public interface GunPort {

    /** The off hand's slot number. */
    int OFF_HAND_SLOT = 40;

    /** The gun in a hand, if that hand holds one. */
    Optional<GunStack> held(Player p, Hand hand);

    /** The slot of a hand (the selected hotbar slot, or {@link #OFF_HAND_SLOT}). */
    int slot(Player p, Hand hand);

    /** The gun in a slot, if that slot holds one. */
    Optional<GunStack> at(Player p, int slot);

    /** Writes {@code stack} onto the gun item in {@code slot} (its look stays). False if there's no gun there. */
    boolean write(Player p, int slot, GunStack stack);

    /**
     * Writes the magazine kept in memory back onto the item (plan 6.5): finds the item with {@code stack.gunId()} in the
     * player's inventory, hands first. False if the player no longer has it.
     */
    boolean writeBack(Player p, GunStack stack);

    /** Turns the view by a relative amount, yaw to the right and pitch upwards, in degrees (R1, {@link ViewRotation}). */
    void rotateView(Player p, float yaw, float pitchUp);

    /** Zooms the view (R2), level 1 to 10; 0 ends the zoom, with the method {@link #selectZoom} chose (G04). */
    void setZoom(Player p, double level);

    /**
     * Chooses how scopes zoom from now on (plan 6.4) and returns the method really used: {@code auto} and
     * {@code packetevents} need PacketEvents installed and enabled, otherwise the attribute way is used and
     * {@code notes} gets a line saying why. Every zoom must have ended before this is called.
     */
    default tw.sunlittown.ironroost.gun.scope.ZoomMethod selectZoom(tw.sunlittown.ironroost.gun.scope.ZoomMethod wanted,
                                                                   java.util.List<String> notes) {
        return tw.sunlittown.ironroost.gun.scope.ZoomMethod.resolve(wanted, false);
    }

    /**
     * PacketEvents is being switched off ({@code true}; Paper's disable event comes while it still counts as enabled)
     * or was switched on ({@code false}). The next {@link #selectZoom} must not pick it while it is leaving.
     */
    default void packetEventsLeaving(boolean leaving) {
    }

    /** Gives a zoomed player the scope's night vision, or takes it away again (G04). */
    default void nightVision(Player p, boolean on) {
    }

    /** Once a second for every zoomed player: keeps what the zoom needs (night vision) from running out. */
    default void keepZoom(Player p) {
    }

    /** The player joined: undoes what a zoom left on them when the server stopped without ending it. */
    default void restoreView(Player p) {
    }

    /** A new gun item. */
    ItemStack create(GunStack stack, GunLook look);

    /** The gun an item is (null or empty for anything else). */
    Optional<GunItemData.Read> read(ItemStack item);

    /** Writes {@code stack} onto {@code item} itself (for an item not in an inventory slot, like the creative cursor). */
    void rewrite(ItemStack item, GunStack stack);

    /** Puts items in the player's inventory; what doesn't fit is dropped at their feet. */
    void give(Player p, ItemStack item);

    /** How the player moves this tick. */
    Motion motion(Player p);

    // ------------------------------------------------------------------ shooting (G02); defaults do nothing

    /** Where a player's shots start: their eye position, with their yaw and pitch. */
    default org.bukkit.Location eye(Player p) {
        return p.getEyeLocation();
    }

    /** Traces bullets through the world (blocks and living entities). */
    default tw.sunlittown.ironroost.gun.projectile.BulletWorld bulletWorld() {
        return tw.sunlittown.ironroost.gun.projectile.BulletWorld.EMPTY;
    }

    /**
     * What a target is doing, for the damage rules' moving-target additions ({@code sneaking}, {@code walking},
     * {@code swimming}, {@code sprinting}, {@code in-midair}).
     */
    default java.util.Set<GunSituation> targetSituations(org.bukkit.entity.LivingEntity target) {
        return java.util.Set.of();
    }

    /**
     * Lets the target be hurt again at once: the server ignores a hit that comes within half a second of the last one
     * unless it is stronger, which would swallow most bullets of an automatic gun (WeaponMechanics resets it after each
     * hit too).
     */
    default void clearHurtCooldown(org.bukkit.entity.LivingEntity target) {
    }

    /**
     * Wears the target's armour piece in {@code slot} (HEAD, CHEST, LEGS, FEET) by {@code amount} durability, with the
     * vanilla unbreaking chance; a piece that breaks is removed. {@code roll} is a random number from 0 to 1.
     */
    default void wearArmor(org.bukkit.entity.LivingEntity target, String slot, int amount, double roll) {
    }

    /** Shows a flying bullet as an item ({@code shoot.projectile.look: item}). */
    default void showBullet(long id, org.bukkit.World world, org.bukkit.util.Vector at, String item) {
    }

    /** Moves the item showing a bullet. */
    default void moveBullet(long id, org.bukkit.util.Vector to) {
    }

    /** Removes the item showing a bullet. */
    default void hideBullet(long id) {
    }

    /** For a platform without guns: nobody holds one and nothing is made. */
    GunPort NONE = new GunPort() {
        public Optional<GunStack> held(Player p, Hand hand) { return Optional.empty(); }
        public int slot(Player p, Hand hand) { return hand == Hand.OFF ? OFF_HAND_SLOT : 0; }
        public Optional<GunStack> at(Player p, int slot) { return Optional.empty(); }
        public boolean write(Player p, int slot, GunStack stack) { return false; }
        public boolean writeBack(Player p, GunStack stack) { return false; }
        public void rotateView(Player p, float yaw, float pitchUp) { }
        public void setZoom(Player p, double level) { }
        public ItemStack create(GunStack stack, GunLook look) { return null; }
        public Optional<GunItemData.Read> read(ItemStack item) { return Optional.empty(); }
        public void rewrite(ItemStack item, GunStack stack) { }
        public void give(Player p, ItemStack item) { }
        public Motion motion(Player p) { return new Motion(0, 0, 0, false, false); }
    };
}
