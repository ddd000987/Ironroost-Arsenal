package tw.sunlittown.turrets.platform;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.EulerAngle;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import tw.sunlittown.ironroost.drone.DroneBodies;
import tw.sunlittown.ironroost.drone.Flight;
import tw.sunlittown.ironroost.target.Gunsight;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.logging.Logger;

/**
 * Drone bodies on a real server: an armour stand the server aims at and moves. For bundled
 * {@code PLAYER_HEAD} custom-model-data drones, the visual head is rendered with a single non-persistent
 * {@link ItemDisplay} (bypassing client {@code CustomHeadLayer} skull rendering) while the stand keeps targeting and
 * hitboxes; custom/non-bundled drones keep wearing their head directly. The name is always on the entity that shows the
 * head: clients move a stand and a display at different paces, so a name on the other one would trail behind. Neither entity is saved
 * with its chunk, so a crash leaves nothing behind, and both carry the plugin's mark (unit id, generation, owner) so
 * only entities the plugin can prove it made are removed.
 */
public final class BukkitDroneBodies implements DroneBodies {

    /** Keys of the mark, in the {@code ironroost} namespace; every drone key starts with {@code drone_}. */
    public static final String UNIT_KEY = "drone_unit";
    public static final String GENERATION_KEY = "drone_generation";
    public static final String OWNER_KEY = "drone_owner";

    /** Bundled {@code PLAYER_HEAD} custom model data keys rendered via {@link ItemDisplay}. */
    static final Set<String> BUNDLED_CUSTOM_MODEL_DATA = Set.of(
            "ironroost:drone/faf_missile",
            "ironroost:drone/healing",
            "ironroost:drone/laser",
            "ironroost:drone/machine_gun",
            "ironroost:drone/mortar",
            "ironroost:drone/rivet",
            "ironroost:drone/shield_generator");

    /**
     * The display is set up for the vanilla player head, which is what players without the resource pack see: with the
     * {@code FIXED} item transform it faces forward and turns about its middle, and this scale and offset give it the
     * size and height it has as a small armour stand's helmet. The bundled models make up for the scale in their own
     * {@code fixed} transform (build-support/gun-assets/units.py), so the server needn't know who has the pack.
     */
    static final ItemDisplay.ItemDisplayTransform DISPLAY_TRANSFORM = ItemDisplay.ItemDisplayTransform.FIXED;
    static final float DISPLAY_SCALE = 0.89f;
    /** From the stand's eyes down to the middle of the helmet it would wear, in blocks. */
    static final float DISPLAY_OFFSET_Y = -0.327f;
    /**
     * Where the shots of a drone are seen to start: this far in front of and below the middle of its display, in blocks.
     * The ends of the guns of the modern style's models (build-support/gun-assets/editions.py).
     */
    enum Front {
        /** Beams and whatever else has no fire at the muzzle. */
        PLAIN(0.35f, 0f),
        /** The end of the turning barrels; their middle is as low in every style. */
        GUN(0.275f, 0.109375f),
        MISSILE(0.23f, 0.04f),
        MORTAR(0.16f, 0.15f);

        final float ahead;
        final float down;

        Front(float ahead, float down) {
            this.ahead = ahead;
            this.down = down;
        }

        static Front of(String customModelData) {
            return switch (customModelData.trim()) {
                case MACHINE_GUN, "ironroost:drone/rivet" -> GUN;
                case "ironroost:drone/faf_missile" -> MISSILE;
                case "ironroost:drone/mortar" -> MORTAR;
                default -> PLAIN;
            };
        }
    }

    /**
     * The drone whose gun throws out empty cases, and where: to the right of the middle of its gun and in front of the middle of the display,
     * in blocks. Inside the gun, so that none is seen resting where it appears.
     */
    private static final String MACHINE_GUN = "ironroost:drone/machine_gun";
    /** In the world that drone is shown in two parts, the body and the barrels that turn; as an item it is one model. */
    static final String GUN_BODY = MACHINE_GUN + "_body";
    static final String GUN_ROTOR = MACHINE_GUN + "_rotor";
    /** Ends the name of the model of a drone without power: its rotors stand still (build-support/gun-assets/no_power.py). */
    static final String NO_POWER = "_off";
    /** How fast the barrels turn while it fires, how fast they get there, and how they run down (degrees a tick). */
    static final double SPIN_SPEED = 48;
    static final double SPIN_UP = 6;
    static final double SPIN_KEEP = 0.9;
    static final double SPIN_STOP = 1.5;
    /** Ticks after a shot in which it still counts as firing. */
    static final int SPIN_FIRING_TICKS = 6;
    static final float BREECH_SIDE = 0.015f;
    static final float BREECH_AHEAD = 0.105f;
    /** How far below the drone's stand the taller one for mobs is, so that arrows arrive about where the drone is seen. */
    static final double PREY_DOWN = 0.5;
    /** From the feet of the drone's small stand up to the middle of what players see of it (blocks). */
    private static final double MIDDLE = 0.56;
    static final int DISPLAY_TELEPORT_DURATION = 1;
    static final int DISPLAY_INTERPOLATION_DURATION = 1;

    /** Every slot of an armour stand: players can't take anything from a drone or put anything on it. */
    private static final EquipmentSlot[] LOCKED_SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
            EquipmentSlot.FEET, EquipmentSlot.HAND, EquipmentSlot.OFF_HAND};

    private final NamespacedKey unitKey;
    private final NamespacedKey generationKey;
    private final NamespacedKey ownerKey;
    private final Logger logger;

    public BukkitDroneBodies(JavaPlugin plugin) {
        this.unitKey = new NamespacedKey(plugin, UNIT_KEY);
        this.generationKey = new NamespacedKey(plugin, GENERATION_KEY);
        this.ownerKey = new NamespacedKey(plugin, OWNER_KEY);
        this.logger = plugin.getLogger();
    }

    @Override
    public Body spawn(Tag tag, Location at, Look look) {
        World w = at.getWorld();
        if (w == null || !w.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
            return null;
        }
        ItemStack head = head(look);
        if (!usesItemDisplay(look, head)) {
            return spawnWithHead(tag, at, look, head);
        }
        boolean gun = MACHINE_GUN.equals(look.customModelData().trim());
        ItemStack shown = gun ? model(look, GUN_BODY) : head;
        Body body = spawnWithHead(tag, at, look, head, shown, gun ? rotor() : null);
        if (body instanceof StandBody made) {
            made.withoutPower(shown, model(look, (gun ? GUN_BODY : look.customModelData().trim()) + NO_POWER));
        }
        return body;
    }

    private ItemStack model(Look look, String customModelData) {
        return head(new Look(look.headTexture(), look.material(), look.name(), customModelData));
    }

    /** The turning barrels: an item that looks like nothing without the resource pack. */
    private static ItemStack rotor() {
        ItemStack item = ItemStack.of(Material.matchMaterial(BukkitVisuals.BASE_ITEM));
        item.editMeta(meta -> {
            meta.setItemModel(NamespacedKey.fromString(BukkitVisuals.NO_LOOK));
            CustomModelDataComponent cmd = meta.getCustomModelDataComponent();
            cmd.setStrings(List.of(GUN_ROTOR));
            meta.setCustomModelDataComponent(cmd);
        });
        return item;
    }

    Body spawnWithHead(Tag tag, Location at, Look look, ItemStack headItem) {
        return spawnWithHead(tag, at, look, headItem, headItem, null);
    }

    /**
     * {@code bodyItem}: what its display shows, where {@code headItem} is what the stand wears without one.
     * {@code rotorItem}: the part of it that turns, or null.
     */
    Body spawnWithHead(Tag tag, Location at, Look look, ItemStack headItem, ItemStack bodyItem, ItemStack rotorItem) {
        World w = at.getWorld();
        if (w == null || !w.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
            return null;
        }
        boolean useDisplay = usesItemDisplay(look, headItem);
        ArmorStand stand = spawnStand(w, at, tag, useDisplay ? null : look.name(), useDisplay ? null : headItem, false);
        ArmorStand prey = spawnPrey(w, at, tag);
        if (!useDisplay) {
            return new StandBody(stand).withPrey(prey);
        }
        ItemDisplay display = spawnDisplay(w, stand, at, tag, look.name(), bodyItem, false);
        if (display == null) {
            showName(stand, look.name());
            equipHelmet(stand, headItem);
            return new StandBody(stand).withPrey(prey);
        }
        ItemDisplay rotor = rotorItem == null ? null : spawnDisplay(w, stand, at, tag, null, rotorItem, true);
        return new StandBody(stand, display, Front.of(look.customModelData()), rotor).withPrey(prey);
    }

    /**
     * The armour stand that is the drone for the server: marked with {@code tag} ({@link #mark}), and showing {@code name}
     * and wearing {@code headItem} when they aren't null. All of it is set before the stand is in the world, so nobody
     * ever sees, saves or touches a plain one. It isn't a marker: players must be able to hit it.
     */
    private ArmorStand spawnStand(World world, Location at, Tag tag, Component name, ItemStack headItem, boolean lies) {
        return world.spawn(at, ArmorStand.class, stand -> {
            mark(stand, tag);
            stand.setPersistent(false);
            stand.setSmall(true); // the display constants are measured from a small stand's eyes
            stand.setInvisible(true);
            stand.setBasePlate(false);
            stand.setArms(false);
            stand.setGravity(false);
            stand.setCanMove(false); // no pistons or water either; teleports still work
            // left collidable: nothing pushes a stand anyway, and the server lets no projectile hit one that isn't
            stand.setInvulnerable(lies); // so that hits come with their damage; every damage event is cancelled
            stand.setVisualFire(net.kyori.adventure.util.TriState.FALSE); // nothing burns, whatever it flies through
            stand.setSilent(true);
            stand.setCanPickupItems(false);
            stand.setDisabledSlots(LOCKED_SLOTS);
            showName(stand, name);
            if (headItem != null) {
                equipHelmet(stand, headItem);
            }
        });
    }

    /**
     * What mobs go for. The server drops any target that is invisible, as the drone's own stand is, so this one, in the
     * same place, isn't; players are never sent it and so neither see nor hit it. It is as tall as a player: skeletons aim
     * high, and over a small stand every arrow flies past.
     */
    private ArmorStand spawnPrey(World world, Location at, Tag tag) {
        return world.spawn(at.clone().subtract(0, PREY_DOWN, 0), ArmorStand.class, prey -> {
            mark(prey, tag);
            prey.setVisibleByDefault(false);
            prey.setPersistent(false);
            prey.setGravity(false);
            prey.setCanMove(false);
            prey.setVisualFire(net.kyori.adventure.util.TriState.FALSE);
            prey.setSilent(true);
            prey.setCanPickupItems(false);
            prey.setDisabledSlots(LOCKED_SLOTS);
        });
    }

    private static void showName(Entity entity, Component name) {
        entity.customName(name);
        entity.setCustomNameVisible(name != null);
    }

    /** How far away a drone is seen, in steps of 64 blocks: its pilot flies it twice as far as the game shows a display. */
    static final float SEEN = 4;

    /**
     * The head, with the name over it: a display is as high as the stand's eyes, so the name is where the stand's was.
     * {@code rotor}: it is the part that turns.
     */
    private ItemDisplay spawnDisplay(World world, ArmorStand stand, Location fallbackAt, Tag tag, Component name,
                                     ItemStack headItem, boolean rotor) {
        Location displayAt = displayLocation(stand);
        if (displayAt == null || displayAt.getWorld() == null) {
            return null;
        }
        Location standLoc = stand.getLocation();
        float initialYaw = standLoc != null ? standLoc.getYaw() : fallbackAt.getYaw();
        ItemDisplay display = null;
        try {
            display = world.spawn(displayAt, ItemDisplay.class, d -> {
                d.setPersistent(false);
                d.setItemStack(headItem);
                d.setItemDisplayTransform(DISPLAY_TRANSFORM);
                d.setViewRange(SEEN);
                d.setBillboard(Display.Billboard.FIXED);
                d.setTeleportDuration(DISPLAY_TELEPORT_DURATION);
                d.setInterpolationDelay(0);
                d.setInterpolationDuration(DISPLAY_INTERPOLATION_DURATION);
                d.setTransformation(rotor ? StandBody.rotorTransformation(initialYaw, 0.0, 0.0, 0.0)
                        : StandBody.displayTransformation(initialYaw, 0.0, 0.0));
                showName(d, name);
                mark(d, tag);
            });
        } catch (RuntimeException e) {
            logger.warning("Drone ItemDisplay failed to spawn (" + e.getMessage() + "); falling back to helmet.");
            return null;
        }
        if (display == null || !display.isValid()) {
            if (display != null) {
                try {
                    display.remove();
                } catch (RuntimeException ignored) {
                    // best effort cleanup of invalid spawn result
                }
            }
            logger.warning("Drone ItemDisplay was invalid after spawn; falling back to helmet.");
            return null;
        }
        return display;
    }

    /** Puts the head on the stand itself, for drones shown without a display. */
    private static void equipHelmet(ArmorStand stand, ItemStack headItem) {
        EntityEquipment equipment = stand.getEquipment();
        if (equipment != null) {
            equipment.setHelmet(headItem);
        }
    }

    private void mark(Entity entity, Tag tag) {
        PersistentDataContainer pdc = entity.getPersistentDataContainer();
        pdc.set(unitKey, PersistentDataType.STRING, tag.unitId().toString());
        pdc.set(generationKey, PersistentDataType.LONG, tag.generation());
        pdc.set(ownerKey, PersistentDataType.STRING, tag.owner().toString());
    }

    static boolean usesItemDisplay(Look look, ItemStack headItem) {
        if (look == null || headItem == null || headItem.getType() != Material.PLAYER_HEAD) {
            return false;
        }
        return isBundledCustomModelData(look.customModelData());
    }

    static boolean isBundledCustomModelData(String customModelData) {
        return customModelData != null && BUNDLED_CUSTOM_MODEL_DATA.contains(customModelData.trim());
    }

    static Location displayLocation(ArmorStand stand) {
        Location eye = stand.getEyeLocation();
        Location base = eye != null ? eye : stand.getLocation();
        if (base == null) {
            return null;
        }
        return new Location(base.getWorld(), base.getX(), base.getY(), base.getZ(), 0f, 0f);
    }

    private ItemStack head(Look look) {
        if (look.headTexture() != null && !look.headTexture().isBlank()) {
            ItemStack item = ItemStack.of(Material.PLAYER_HEAD);
            try {
                SkullMeta meta = (SkullMeta) item.getItemMeta();
                org.bukkit.profile.PlayerProfile profile = Bukkit.createPlayerProfile(UUID.nameUUIDFromBytes(
                        look.headTexture().getBytes(java.nio.charset.StandardCharsets.UTF_8)), "ironroost_drone");
                org.bukkit.profile.PlayerTextures textures = profile.getTextures();
                textures.setSkin(URI.create(look.headTexture().trim()).toURL());
                profile.setTextures(textures);
                meta.setOwnerProfile(profile);
                applyCustomModelData(Material.PLAYER_HEAD, meta, look.customModelData());
                item.setItemMeta(meta);
                return item;
            } catch (Exception e) {
                logger.warning("Drone head texture '" + look.headTexture() + "' can't be used (" + e.getMessage()
                        + "); the drone wears a plain head.");
            }
        }
        Material m = Material.matchMaterial(look.material() == null ? "" : look.material().toUpperCase(Locale.ROOT));
        Material resolved = m == null || !m.isItem() ? Material.PLAYER_HEAD : m;
        ItemStack item = ItemStack.of(resolved);
        if (resolved == Material.PLAYER_HEAD && look.customModelData() != null && !look.customModelData().isBlank()) {
            ItemMeta meta = item.getItemMeta();
            if (applyCustomModelData(resolved, meta, look.customModelData())) {
                item.setItemMeta(meta);
            }
        }
        return item;
    }

    /** Sets {@code custom_model_data} strings on a {@code PLAYER_HEAD} helmet without stripping its skin profile. */
    static boolean applyCustomModelData(Material material, ItemMeta meta, String customModelData) {
        if (material != Material.PLAYER_HEAD || meta == null || customModelData == null || customModelData.isBlank()) {
            return false;
        }
        CustomModelDataComponent cmd = meta.getCustomModelDataComponent();
        cmd.setStrings(List.of(customModelData.trim()));
        meta.setCustomModelDataComponent(cmd);
        return true;
    }

    @Override
    public boolean clearPath(Location from, Location to) {
        return clear(from, to, false);
    }

    @Override
    public boolean room(Location from, Location to) {
        return clear(from, to, true);
    }

    /** Half as wide and high as a drone is for walls, and the most it goes between two looks (blocks). */
    private static final double HALF = 0.3, LOOK = 0.25;

    @Override
    public Location glide(Location from, Vector step) {
        World w = from.getWorld();
        Location at = from.clone();
        int parts = (int) Math.ceil(step.length() / LOOK);
        boolean stuck = w != null && !fits(w, at); // one that already touches something only mustn't fly through blocks
        double x = step.getX() / Math.max(1, parts), y = step.getY() / Math.max(1, parts), z = step.getZ() / Math.max(1, parts);
        for (int i = 0; w != null && i < parts; i++) {
            x = go(w, at, x, 0, 0, stuck) ? x : 0;
            y = go(w, at, 0, y, 0, stuck) ? y : 0;
            z = go(w, at, 0, 0, z, stuck) ? z : 0;
        }
        return at;
    }

    private boolean go(World w, Location at, double x, double y, double z, boolean stuck) {
        if (x == 0 && y == 0 && z == 0) {
            return false;
        }
        Location to = at.clone().add(x, y, z);
        if (!w.isChunkLoaded(to.getBlockX() >> 4, to.getBlockZ() >> 4) || !w.getWorldBorder().isInside(to)
                || to.getY() < w.getMinHeight() || !(fits(w, to) || stuck && room(middle(at), middle(to)))) {
            return false;
        }
        at.add(x, y, z);
        return true;
    }

    /** Where players see the drone whose stand is here. */
    private static Location middle(Location stand) {
        return stand.clone().add(0, MIDDLE, 0);
    }

    private static boolean fits(World w, Location stand) {
        Location m = middle(stand);
        return !w.hasCollisionsIn(new org.bukkit.util.BoundingBox(m.getX() - HALF, m.getY() - HALF, m.getZ() - HALF,
                m.getX() + HALF, m.getY() + HALF, m.getZ() + HALF));
    }

    private static boolean clear(Location from, Location to, boolean ignorePassable) {
        World w = from.getWorld();
        if (w == null || to.getWorld() == null || !w.equals(to.getWorld())) {
            return false;
        }
        Vector d = to.toVector().subtract(from.toVector());
        double len = d.length();
        if (len < 1e-6) {
            return true;
        }
        RayTraceResult r = w.rayTraceBlocks(from, d.multiply(1 / len), len, FluidCollisionMode.NEVER, ignorePassable);
        return r == null || r.getHitBlock() == null;
    }

    @Override
    public Tag tagOf(Entity entity) {
        if (!(entity instanceof ArmorStand)) {
            return null;
        }
        return readTag(entity);
    }

    private Tag readTag(Entity entity) {
        PersistentDataContainer pdc = entity.getPersistentDataContainer();
        String unit = pdc.get(unitKey, PersistentDataType.STRING);
        Long gen = pdc.get(generationKey, PersistentDataType.LONG);
        String owner = pdc.get(ownerKey, PersistentDataType.STRING);
        if (unit == null || gen == null || owner == null) {
            return null;
        }
        try {
            return new Tag(UUID.fromString(unit), gen, UUID.fromString(owner));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    @Override
    public int removeStray(BiPredicate<UUID, Long> alive) {
        int removed = 0;
        for (World w : Bukkit.getWorlds()) {
            removed += removeStrayInWorld(w, alive);
        }
        return removed;
    }

    int removeStrayInWorld(World w, BiPredicate<UUID, Long> alive) {
        int removed = 0;
        for (ArmorStand as : w.getEntitiesByClass(ArmorStand.class)) {
            Tag t = tagOf(as);
            if (t != null && !alive.test(t.unitId(), t.generation())) {
                as.remove();
                removed++;
            }
        }
        for (ItemDisplay display : w.getEntitiesByClass(ItemDisplay.class)) {
            Tag t = readTag(display);
            if (t != null && !alive.test(t.unitId(), t.generation())) {
                display.remove();
                removed++;
            }
        }
        return removed;
    }

    /** How far a broken drone is tipped to its side and nose, in radians. */
    static final double WRECK_ROLL = Math.toRadians(18), WRECK_PITCH = Math.toRadians(8);
    /** From the ground up to the middle of a drone that stands on it, and of one that is tipped over (blocks). */
    static final float LIES_WHOLE = 0.22f, LIES_BROKEN = 0.23f;
    private static final double FLOOR_STEP = 4;
    /** How high over the ground the display itself is, and with it the name. */
    static final double LIES_NAME = 0.35;

    @Override
    public Body lay(Tag tag, Location at, Look look, boolean broken) {
        World w = at.getWorld();
        if (w == null || !w.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
            return null;
        }
        ItemStack head = head(look);
        ArmorStand stand = spawnStand(w, at, tag, null, null, true);
        ItemDisplay display = w.spawn(shown(at), ItemDisplay.class, d -> {
            d.setPersistent(false);
            d.setItemStack(head);
            d.setItemDisplayTransform(DISPLAY_TRANSFORM);
            d.setViewRange(SEEN);
            d.setTeleportDuration(DISPLAY_TELEPORT_DURATION);
            d.setTransformation(new Transformation(
                    new Vector3f(0f, (broken ? LIES_BROKEN : LIES_WHOLE) - (float) LIES_NAME, 0f),
                    StandBody.displayRotation(at.getYaw(), broken ? WRECK_PITCH : 0, broken ? WRECK_ROLL : 0),
                    new Vector3f(DISPLAY_SCALE), new Quaternionf()));
            showName(d, look.name());
            mark(d, tag);
        });
        return new LyingBody(stand, display);
    }

    private static Location shown(Location ground) {
        return new Location(ground.getWorld(), ground.getX(), ground.getY() + LIES_NAME, ground.getZ(), 0f, 0f);
    }

    @Override
    public Location floor(Location from) {
        World w = from.getWorld();
        if (w == null) {
            return null;
        }
        // in short steps: a ray that starts on a block reports a point a thousandth of its length inside it
        for (double y = from.getY(); y > w.getMinHeight(); y -= FLOOR_STEP) {
            RayTraceResult r = w.rayTraceBlocks(new Location(w, from.getX(), y, from.getZ()), new Vector(0, -1, 0), FLOOR_STEP,
                    FluidCollisionMode.NEVER, true);
            if (r != null) {
                Location at = r.getHitPosition().toLocation(w, from.getYaw(), 0);
                return at.clone().add(0, 0.05, 0).getBlock().getType() == Material.LAVA ? null : at;
            }
        }
        return null;
    }

    /** A drone on the ground: a stand to click, and what is seen of it. */
    private record LyingBody(ArmorStand stand, ItemDisplay display) implements Body {
        public Location location() { return stand.getLocation(); }
        public Location eye() { return stand.getLocation().add(0, LIES_NAME, 0); }
        public boolean valid() {
            if (stand.isValid() && display.isValid()) {
                return true;
            }
            remove();
            return false;
        }
        public void move(Location to) {
            stand.teleport(to);
            display.teleport(shown(to));
        }
        public void lookAt(Location target) { }
        public void remove() {
            stand.remove();
            display.remove();
        }
        public UUID entityId() { return stand.getUniqueId(); }
    }

    static final class StandBody implements Body {
        static final double MAX_TURN_BANK_RAD = Math.toRadians(12.0);
        static final double MAX_IDLE_BANK_RAD = Math.toRadians(3.5);
        static final double MAX_IDLE_PITCH_RAD = Math.toRadians(2.0);
        static final double MAX_TOTAL_BANK_RAD = Math.toRadians(14.0);
        /** The share of the way to where it looks that its head turns up or down in a tick. */
        private static final double AIM_BLEND = 0.5;
        private static final double TURN_BANK_FACTOR = 0.6;
        private static final double TURN_BANK_BLEND = 0.35;
        private static final double TURN_BANK_DECAY = 0.8;
        private static final double IDLE_PHASE_STEP = 2.0 * Math.PI / 60.0;
        /** Ticks between two moves of a display that does nothing but sway; the game fills in what is between them. */
        static final int IDLE_TICKS = 3;

        private final ArmorStand stand;
        private final ItemDisplay display;
        private final Front front;
        /** The barrels that turn while it fires, or null. */
        private final ItemDisplay rotor;
        /** What mobs go for ({@link #spawnPrey}), or null. */
        private ArmorStand prey;
        /** What its display shows with and without power, or null. */
        private ItemStack running;
        private ItemStack off;
        private int firing;
        private double spin;
        private double turned;
        private float lastYaw;
        private boolean hasYaw;
        private double aimPitch;
        /** How the display is tilted now. */
        private double shownPitch;
        private double shownRoll;
        private float shownYaw;
        private double bankRoll;
        private boolean tracking;
        private long idleStep;

        StandBody(ArmorStand stand) {
            this(stand, null);
        }

        StandBody(ArmorStand stand, ItemDisplay display) {
            this(stand, display, Front.PLAIN, null);
        }

        StandBody(ArmorStand stand, ItemDisplay display, Front front, ItemDisplay rotor) {
            this.front = front;
            this.rotor = rotor;
            this.stand = stand;
            this.display = display;
            Location loc = stand.getLocation();
            if (loc != null) {
                this.lastYaw = shownYaw = loc.getYaw();
                this.hasYaw = true;
            }
        }

        StandBody withPrey(ArmorStand prey) {
            this.prey = prey;
            return this;
        }

        void withoutPower(ItemStack running, ItemStack off) {
            this.running = running;
            this.off = off;
        }

        @Override
        public void power(boolean on) {
            if (display != null && display.isValid() && off != null) {
                display.setItemStack(on ? running : off);
            }
        }

        /** It levels out, without the sway of one that flies. */
        @Override
        public void still() {
            tracking = false;
            idleStep = 0;
            firing = 0;
            spin();
            aimPitch *= 1 - AIM_BLEND;
            bankRoll *= TURN_BANK_DECAY;
            if (Math.abs(aimPitch) > 1e-3 || Math.abs(bankRoll) > 1e-3 || spin > 0 || shownPitch != 0 || shownRoll != 0) {
                if (Math.abs(aimPitch) <= 1e-3 && Math.abs(bankRoll) <= 1e-3) {
                    aimPitch = bankRoll = 0;
                }
                applyPose();
            }
        }

        public Location location() { return stand.getLocation(); }
        public Location eye() { return stand.getEyeLocation(); }

        @Override
        public Location middle() {
            return seen(0f, 0f);
        }

        @Override
        public Location front() {
            return seen(front.ahead, front.down);
        }

        /** Inside its gun, looking to the right. */
        @Override
        public Location breech() {
            Location at = front == Front.GUN ? middle() : null;
            if (at == null || display == null) {
                return null;
            }
            Quaternionf turn = displayRotation(lastYaw, shownPitch, shownRoll);
            Vector3f d = turn.transform(new Vector3f(-BREECH_SIDE, -front.down, BREECH_AHEAD));
            Vector3f out = turn.transform(new Vector3f(-1f, 0f, 0f));
            return at.add(d.x(), d.y(), d.z()).setDirection(new Vector(out.x(), out.y(), out.z()));
        }

        /**
         * A point on the display, this far in front of and below its middle, looking ahead. A drone wearing a helmet has
         * only its eyes.
         */
        private Location seen(float ahead, float down) {
            Location at = eye();
            if (display == null || at == null) {
                return at;
            }
            Quaternionf turn = displayRotation(lastYaw, shownPitch, shownRoll);
            Vector3f d = turn.transform(new Vector3f(0f, -down, ahead));
            Vector3f way = turn.transform(new Vector3f(0f, 0f, 1f));
            return at.add(d.x(), d.y() + DISPLAY_OFFSET_Y, d.z()).setDirection(new Vector(way.x(), way.y(), way.z()));
        }

        @Override
        public java.util.Collection<Entity> parts() {
            return java.util.stream.Stream.of(stand, display, rotor).filter(java.util.Objects::nonNull).map(Entity.class::cast).toList();
        }

        public UUID entityId() { return stand.getUniqueId(); }
        public org.bukkit.entity.LivingEntity entity() { return prey != null && prey.isValid() ? prey : null; }

        public boolean valid() {
            if (!stand.isValid()) {
                removeDisplay();
                return false;
            }
            if (display != null && !display.isValid() || rotor != null && !rotor.isValid()) {
                remove();
                return false;
            }
            return true;
        }

        @Override
        public void fired() {
            firing = SPIN_FIRING_TICKS;
        }

        /** One tick of the barrels: up to speed while it fires, and slowly down again. */
        private void spin() {
            if (rotor == null) {
                return;
            }
            spin = firing > 0 ? Math.min(SPIN_SPEED, spin + SPIN_UP) : spin * SPIN_KEEP;
            firing = Math.max(0, firing - 1);
            if (spin < SPIN_STOP) {
                spin = 0;
            }
            turned = (turned + spin) % 360;
        }

        public void move(Location to) {
            if (display != null && (!stand.isValid() || !display.isValid())) {
                remove();
                return;
            }
            boolean standMoved = stand.teleport(to);
            if (prey != null) {
                prey.teleport(to.clone().subtract(0, PREY_DOWN, 0));
            }
            if (display != null && !stand.isValid()) {
                removeDisplay();
                return;
            }
            float activeYaw = to.getYaw();
            if (display != null && !standMoved) {
                Location current = stand.getLocation();
                if (current != null) {
                    activeYaw = current.getYaw();
                }
            }
            if (hasYaw) {
                double deltaYaw = wrapDegrees(activeYaw - lastYaw);
                double targetBank = clamp(Math.toRadians(deltaYaw) * TURN_BANK_FACTOR, -MAX_TURN_BANK_RAD, MAX_TURN_BANK_RAD);
                bankRoll += (targetBank - bankRoll) * TURN_BANK_BLEND;
            }
            lastYaw = activeYaw;
            hasYaw = true;
            if (display != null && !syncDisplayPosition()) {
                return;
            }
            applyPose();
        }

        /** Called every tick. */
        public void lookAt(Location target) {
            if (display != null && (!stand.isValid() || !display.isValid())) {
                remove();
                return;
            }
            spin();
            bankRoll *= TURN_BANK_DECAY;
            if (Math.abs(bankRoll) < 1e-4) {
                bankRoll = 0.0;
            }
            if (target == null) {
                tracking = false;
                aimPitch *= 1 - AIM_BLEND; // back to level as gently as it looked up
                idleStep++;
                applyPose();
                return;
            }
            Vector d = target.toVector().subtract(stand.getEyeLocation().toVector());
            double flat = Math.sqrt(d.getX() * d.getX() + d.getZ() * d.getZ());
            if (flat < 1e-6 && Math.abs(d.getY()) < 1e-6) {
                return;
            }
            tracking = true;
            aimPitch += (-Math.atan2(d.getY(), flat) - aimPitch) * AIM_BLEND;
            applyPose();
        }

        /** Its head turns up and down more slowly than the stand it is on. */
        @Override
        public double off(Location target) {
            Location wanted = Flight.facing(eye(), target);
            return Gunsight.apart(lastYaw, Math.toDegrees(aimPitch), wanted.getYaw(), wanted.getPitch());
        }

        private boolean syncDisplayPosition() {
            if (display == null) {
                return true;
            }
            if (!stand.isValid() || !display.isValid()) {
                remove();
                return false;
            }
            Location target = displayLocation(stand);
            if (target == null || target.getWorld() == null) {
                remove();
                return false;
            }
            try {
                if (!display.teleport(target)) {
                    remove();
                    return false;
                }
            } catch (RuntimeException e) {
                remove();
                return false;
            }
            if (!display.isValid()) {
                remove();
                return false;
            }
            if (rotor != null) {
                rotor.teleport(target);
            }
            return true;
        }

        /** True while its display only sways: it looks at nothing and neither turns nor levels out, and its barrels stand still. */
        private boolean onlySways() {
            return display != null && !tracking && idleStep > 0 && Math.abs(aimPitch) <= 1e-3 && bankRoll == 0 && spin == 0
                    && lastYaw == shownYaw;
        }

        private void applyPose() {
            int over = onlySways() ? IDLE_TICKS : DISPLAY_INTERPOLATION_DURATION;
            if (idleStep % over != 0) {
                return;
            }
            long step = idleStep + over - 1; // where the sway is when this move ends
            double pitch = tracking ? aimPitch : aimPitch + Math.sin(step * IDLE_PHASE_STEP * 0.5) * MAX_IDLE_PITCH_RAD;
            double idleRoll = tracking ? 0.0 : Math.sin(step * IDLE_PHASE_STEP) * MAX_IDLE_BANK_RAD;
            double roll = clamp(bankRoll + idleRoll, -MAX_TOTAL_BANK_RAD, MAX_TOTAL_BANK_RAD);
            shownPitch = pitch;
            shownRoll = roll;
            shownYaw = lastYaw;
            if (display == null) {
                stand.setHeadPose(new EulerAngle(pitch, 0.0, roll)); // under a display nobody sees it
            } else {
                if (!display.isValid()) {
                    remove();
                    return;
                }
                display.setInterpolationDelay(0);
                display.setInterpolationDuration(over);
                display.setTransformation(displayTransformation(lastYaw, pitch, roll));
            }
            if (rotor != null) {
                rotor.setInterpolationDelay(0);
                rotor.setInterpolationDuration(over);
                rotor.setTransformation(rotorTransformation(lastYaw, pitch, roll, turned));
            }
        }

        static Transformation displayTransformation(float yawDegrees, double pitchRadians, double rollRadians) {
            return new Transformation(new Vector3f(0f, DISPLAY_OFFSET_Y, 0f), displayRotation(yawDegrees, pitchRadians, rollRadians),
                    new Vector3f(DISPLAY_SCALE), new Quaternionf());
        }

        /** Its place and turn with the body, and {@code turned} degrees about its own middle. */
        static Transformation rotorTransformation(float yawDegrees, double pitchRadians, double rollRadians, double turned) {
            Quaternionf turn = displayRotation(yawDegrees, pitchRadians, rollRadians);
            Vector3f place = turn.transform(new Vector3f(0f, -Front.GUN.down, 0f)).add(0f, DISPLAY_OFFSET_Y, 0f);
            return new Transformation(place, turn.rotateZ((float) Math.toRadians(turned)), new Vector3f(DISPLAY_SCALE),
                    new Quaternionf());
        }

        private static Quaternionf displayRotation(float yawDegrees, double pitchRadians, double rollRadians) {
            return new Quaternionf()
                    .rotateY((float) Math.toRadians(-yawDegrees))
                    .rotateX((float) pitchRadians)
                    .rotateZ((float) rollRadians);
        }

        private static double wrapDegrees(double degrees) {
            return ((degrees % 360.0) + 540.0) % 360.0 - 180.0;
        }

        private static double clamp(double value, double min, double max) {
            return Math.max(min, Math.min(max, value));
        }

        public void remove() {
            try {
                removeDisplay();
            } finally {
                if (stand.isValid()) {
                    stand.remove();
                }
            }
        }

        /** Everything but the stand itself. */
        private void removeDisplay() {
            if (display != null && display.isValid()) {
                display.remove();
            }
            if (rotor != null && rotor.isValid()) {
                rotor.remove();
            }
            if (prey != null && prey.isValid()) {
                prey.remove();
            }
        }
    }
}
