package tw.sunlittown.ironroost.gun;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Optional;

/**
 * Everything the guns need from the server. {@link BukkitGunPort} is the real one; the tests use a stand-in,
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
     * Writes the magazine kept in memory back onto the item: finds the item with {@code stack.gunId()} in the
     * player's inventory, hands first. False if the player no longer has it.
     */
    boolean writeBack(Player p, GunStack stack);

    /** Turns the view by a relative amount, yaw to the right and pitch upwards, in degrees ({@link ViewRotation}). */
    void rotateView(Player p, float yaw, float pitchUp);

    /** Zooms the view, level 1 to 10; 0 ends the zoom, with the method {@link #selectZoom} chose. */
    void setZoom(Player p, double level);

    /**
     * Chooses how scopes zoom from now on and returns the method really used: {@code auto} and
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

    /** Gives a zoomed player the scope's night vision, or takes it away again. */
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

    // ------------------------------------------------------------------ shooting; defaults do nothing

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

    /**
     * Shows a flying bullet as an item ({@code shoot.projectile.look: item}). {@code look} is the bundled projectile it
     * is, which a resource pack may give a model; null for any other item.
     */
    default void showBullet(long id, org.bukkit.World world, org.bukkit.util.Vector at, org.bukkit.util.Vector motion,
                            String item, tw.sunlittown.turrets.platform.ProjectileLook look) {
    }

    /** Moves the item showing a bullet. */
    default void moveBullet(long id, org.bukkit.util.Vector to) {
    }

    /** Puts the flame of a motor behind the item showing a bullet. */
    default void burnBullet(long id) {
    }

    /** Removes the item showing a bullet. */
    default void hideBullet(long id) {
    }

    /**
     * Shows a thrown weapon as this item (the gun's own item, model included), turned as {@code turn} says around its
     * middle, which is shown so high that one of this {@code radius} lies on the ground.
     */
    default void showBulletItem(long id, org.bukkit.World world, org.bukkit.util.Vector at, ItemStack item,
                                org.joml.Quaternionf turn, double radius) {
    }

    /** Turns the item showing a thrown weapon. */
    default void turnBullet(long id, org.joml.Quaternionf turn) {
    }

    // ------------------------------------------------------------------ explosions and throwing; defaults do nothing

    /** What explosions read from the world. */
    default tw.sunlittown.ironroost.gun.explode.ExplosionWorld explosionWorld() {
        return tw.sunlittown.ironroost.gun.explode.ExplosionWorld.EMPTY;
    }

    /**
     * Asks the other plugins about the blocks an explosion of {@code cause} is about to break, through the server's
     * {@code EntityExplodeEvent} (protection plugins remove the blocks they guard, or cancel it): the blocks still to
     * break, or null when the explosion may break none.
     */
    default java.util.List<tw.sunlittown.ironroost.gun.explode.BlockSpot> explodeEvent(Player cause, org.bukkit.World world,
            org.bukkit.util.Vector origin, java.util.List<tw.sunlittown.ironroost.gun.explode.BlockSpot> blocks) {
        return blocks;
    }

    /**
     * Breaks a block for an explosion. With {@code regenerate} the block is only replaced by air (no drops, no updates
     * to its neighbours) and what it was is returned to be put back later; without, it breaks for good and, when
     * {@code drop} is true, drops its items. Returns null if nothing was broken.
     */
    default Object breakBlock(org.bukkit.World world, tw.sunlittown.ironroost.gun.explode.BlockSpot at, boolean regenerate,
                              boolean drop) {
        return null;
    }

    /** Puts back a block {@link #breakBlock} broke, if its spot is still empty. False if it couldn't be put back. */
    default boolean restoreBlock(Object broken) {
        return false;
    }

    /**
     * True if the spot of a block {@link #breakBlock} broke is loaded now, so putting it back doesn't make the server load
     * its chunk from disk. False defers it until the chunk is loaded again.
     */
    default boolean blockLoaded(Object broken) {
        return true;
    }

    /** Adds to an entity's speed (an explosion's knockback). */
    default void push(org.bukkit.entity.LivingEntity e, org.bukkit.util.Vector velocity) {
    }

    /** Sets an entity alight for at least {@code ticks}. */
    default void setFire(org.bukkit.entity.LivingEntity e, int ticks) {
    }

    /**
     * Takes one item away from the gun stack in {@code slot} (a thrown grenade), if it is still the gun with this id.
     * False if there was none to take.
     */
    default boolean takeOne(Player p, int slot, java.util.UUID gunId) {
        return false;
    }

    // ------------------------------------------------------------------ ammo bar and shop icons

    /**
     * The magazine size each gun type shows on the item's durability bar (0 = no bar, e.g. throwables, knife, stim,
     * or when {@code guns.ammo-bar.enabled} is false). Set again after every start and reload.
     */
    default void ammoBarSizes(java.util.function.ToIntFunction<String> magazineSize) {
    }

    /**
     * Updates only the durability bar of the gun item in {@code slot} to show {@code rounds} out of {@code magazine}
     * (0 = clear bar), if that item is still the gun with {@code gunId} and the bar actually changed. Touches nothing
     * else on the item (not its persistent data, name or model). Returns true if the item changed.
     */
    default boolean showAmmoBar(Player p, int slot, java.util.UUID gunId, int rounds, int magazine) {
        return false;
    }

    /** Rebuilds a gun item's lore when written back (idle write-back, reload end, repair). */
    default void loreOnWrite(java.util.function.Function<GunStack, java.util.List<net.kyori.adventure.text.Component>> lore) {
    }

    /**
     * A menu icon that looks like a gun of this look (its base item and model) with this name and description, carrying
     * no gun data (it is not a gun). Null when the platform can't make one: the menu then uses the base item alone.
     */
    default ItemStack icon(GunLook look, net.kyori.adventure.text.Component name,
                           java.util.List<net.kyori.adventure.text.Component> lore, boolean glow) {
        return null;
    }

    /** How many items the stack in {@code slot} holds (a stack of grenades); 0 for an empty slot. */
    default int amountAt(Player p, int slot) {
        return at(p, slot).isPresent() ? 1 : 0;
    }

    // ------------------------------------------------------------------ the other weapons; defaults do nothing

    /**
     * Lets bullets and explosions reach these entities too, although they'd be passed through otherwise: Ironroost-Arsenal's
     * own drone bodies (invisible armour stands), so guns can shoot drones down. Set when the guns start.
     */
    default void alsoHit(java.util.function.Predicate<org.bukkit.entity.Entity> alsoHit) {
    }

    /**
     * Lets a shooter's bullets pass through these entities (the shooter's own drone bodies, which fly beside them and
     * would otherwise take their own bullets): {@code passes} gets the entity and the shooter. Set when the
     * guns start.
     */
    default void passThrough(java.util.function.BiPredicate<org.bukkit.entity.Entity, java.util.UUID> passes) {
    }

    /**
     * Gives a potion effect (an injection's, a flashbang's): {@code effect} is its key ({@code minecraft:blindness} or
     * {@code blindness}), {@code amplifier} 0 = level I. A stronger or longer effect already there is kept. False if the
     * effect is unknown or the entity can't get it.
     */
    default boolean addEffect(org.bukkit.entity.LivingEntity e, String effect, int ticks, int amplifier) {
        return false;
    }

    /**
     * Makes the sculk shriekers around a point that could summon a warden ones that never do, where {@code allowed} lets
     * it. Returns the corners of the blocks that changed.
     */
    default java.util.List<org.bukkit.Location> silenceShriekers(org.bukkit.Location around, double radius,
                                                                 java.util.function.Predicate<org.bukkit.Location> allowed) {
        return java.util.List.of();
    }

    /** True if a sculk shrieker stands there. */
    default boolean isShrieker(org.bukkit.Location at) {
        return false;
    }

    /** Keeps a mob where it is, without a will of its own, until what is returned is run ({@link MobDaze}). */
    default Runnable holdStill(org.bukkit.entity.Mob mob) {
        return () -> { };
    }

    /**
     * True if the server knows an effect key ({@code minecraft:blindness}); used to warn about a misspelt effect when the
     * files are read. True when it can't be told.
     */
    default boolean knownEffect(String effect) {
        return true;
    }

    /** Heals a player by up to {@code amount} health points, never above their maximum. Returns what was healed. */
    default double heal(Player p, double amount) {
        return 0;
    }

    /** True if a player's health is at their maximum (an injection that only heals is then not used). */
    default boolean fullHealth(Player p) {
        return false;
    }

    // ------------------------------------------------------------------ state models; defaults do nothing

    /**
     * Sets the {@code custom_model_data} strings of the gun item in {@code slot} to {@code strings}, if that item is the
     * gun with this id and its strings differ (the first string picks the gun's model, the second its state).
     * Touches nothing else on the item: not the gun's data, its name or its wear. Returns true if the item changed.
     */
    default boolean modelStrings(Player p, int slot, java.util.UUID gunId, java.util.List<String> strings) {
        return false;
    }

    /** The same for an item not in an inventory slot (a dropped gun). */
    default boolean modelStrings(ItemStack item, java.util.List<String> strings) {
        return false;
    }

    /**
     * The {@code custom_model_data} strings of the gun item in {@code slot} if that item is the gun with this id (an empty
     * list when it has none), else null. Only read, to find a state model left on an item.
     */
    default java.util.List<String> modelStrings(Player p, int slot, java.util.UUID gunId) {
        return null;
    }

    // ------------------------------------------------------------------ holding guns ({@link AimPose}); defaults do nothing

    /** Shows the player holding the gun out in front with both hands ({@code guns.aim-pose}), or as usual again. */
    default void aimPose(Player p, boolean on) {
    }

    /**
     * Every tick while the pose is shown: sends it again, as the server shows the real off hand item whenever it sends
     * that slot. {@code others} also sends it to everyone who sees the player (some may have just come near).
     */
    default void keepAimPose(Player p, boolean others) {
    }

    /** True for the item clients are shown for the pose: it must never become a real one. */
    default boolean isAimPose(ItemStack item) {
        return false;
    }

    /** Clicking with the gun item in {@code slot} no longer swings the arm. Returns true if the item changed. */
    default boolean stillArm(Player p, int slot, java.util.UUID gunId) {
        return false;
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
