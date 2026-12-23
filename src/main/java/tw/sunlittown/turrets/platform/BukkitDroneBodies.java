package tw.sunlittown.turrets.platform;

import org.bukkit.Bukkit;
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

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.logging.Logger;

/**
 * Drone bodies on a real server: a small, invisible, invulnerable armour stand without gravity. For bundled
 * {@code PLAYER_HEAD} custom-model-data drones, the visual head is rendered with a single non-persistent
 * {@link ItemDisplay} (bypassing client {@code CustomHeadLayer} skull rendering) while the stand keeps targeting,
 * hitboxes and nameplates; custom/non-bundled drones keep wearing their helmet directly. Neither entity is saved
 * with its chunk ({@code setPersistent(false)}), so a crash leaves nothing behind, and both carry the plugin's mark
 * (unit id, generation, owner) so only entities the plugin can prove it made are removed.
 *
 * <p>The look (a small armour stand with a textured head) is adapted from BattleDrones by MathiasMC (GPL-3.0,
 * https://github.com/MathiasMC/BattleDrones); see NOTICE.
 */
public final class BukkitDroneBodies implements DroneBodies {

    /** Keys of the mark, in the {@code ironroost} namespace; every drone key starts with {@code drone_}. */
    public static final String UNIT_KEY = "drone_unit";
    public static final String GENERATION_KEY = "drone_generation";
    public static final String OWNER_KEY = "drone_owner";

    /** Bundled {@code PLAYER_HEAD} custom model data keys rendered via {@link ItemDisplay}. */
    static final Set<String> BUNDLED_CUSTOM_MODEL_DATA = Set.of(
            "ironroost:drone/faf_missile",
            "ironroost:drone/flamethrower",
            "ironroost:drone/healing",
            "ironroost:drone/laser",
            "ironroost:drone/lightning",
            "ironroost:drone/machine_gun",
            "ironroost:drone/mortar",
            "ironroost:drone/rocket",
            "ironroost:drone/shield_generator",
            "ironroost:drone/teleport");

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
    /** From the middle of the display to where its shots are seen to start, in blocks. */
    static final float DISPLAY_FRONT = 0.35f;
    static final int DISPLAY_TELEPORT_DURATION = 1;
    static final int DISPLAY_INTERPOLATION_DURATION = 1;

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
        return spawnWithHead(tag, at, look, head(look));
    }

    Body spawnWithHead(Tag tag, Location at, Look look, ItemStack headItem) {
        World w = at.getWorld();
        if (w == null || !w.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
            return null;
        }
        boolean useDisplay = usesItemDisplay(look, headItem);
        ArmorStand stand = w.spawn(at, ArmorStand.class, as -> {
            as.setSmall(true);
            as.setBasePlate(false);
            as.setVisible(false);
            as.setInvulnerable(true);
            as.setGravity(false);
            as.setCanPickupItems(false);
            as.setPersistent(false);
            as.setSilent(true);
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                try {
                    as.addEquipmentLock(slot, ArmorStand.LockType.REMOVING_OR_CHANGING);
                    as.addEquipmentLock(slot, ArmorStand.LockType.ADDING);
                } catch (IllegalArgumentException ignored) {
                    // slots an armour stand doesn't have (body, saddle …)
                }
            }
            mark(as, tag);
            if (look.name() != null) {
                as.customName(look.name());
                as.setCustomNameVisible(true);
            }
            if (!useDisplay) {
                equipHelmet(as, headItem);
            }
        });
        if (!useDisplay) {
            return new StandBody(stand);
        }
        ItemDisplay display = spawnDisplay(w, stand, at, tag, headItem);
        if (display == null) {
            equipHelmet(stand, headItem);
            return new StandBody(stand);
        }
        return new StandBody(stand, display);
    }

    private ItemDisplay spawnDisplay(World world, ArmorStand stand, Location fallbackAt, Tag tag, ItemStack headItem) {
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
                d.setBillboard(Display.Billboard.FIXED);
                d.setTeleportDuration(DISPLAY_TELEPORT_DURATION);
                d.setInterpolationDelay(0);
                d.setInterpolationDuration(DISPLAY_INTERPOLATION_DURATION);
                d.setTransformation(StandBody.displayTransformation(initialYaw, 0.0, 0.0));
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
    public boolean solid(Location at) {
        World w = at.getWorld();
        return w != null && w.getBlockAt(at.getBlockX(), at.getBlockY(), at.getBlockZ()).getType().isSolid();
    }

    @Override
    public boolean teleport(org.bukkit.entity.Player player, Location to) {
        if (to.getWorld() == null || !player.isOnline()) {
            return false;
        }
        // a plugin teleport, so protection plugins may refuse it; false when one did
        return player.teleport(to, org.bukkit.event.player.PlayerTeleportEvent.TeleportCause.PLUGIN);
    }

    @Override
    public boolean clearPath(Location from, Location to) {
        World w = from.getWorld();
        if (w == null || to.getWorld() == null || !w.equals(to.getWorld())) {
            return false;
        }
        Vector d = to.toVector().subtract(from.toVector());
        double len = d.length();
        if (len < 1e-6) {
            return true;
        }
        RayTraceResult r = w.rayTraceBlocks(from, d.multiply(1 / len), len);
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

    static final class StandBody implements Body {
        static final double MAX_TURN_BANK_RAD = Math.toRadians(12.0);
        static final double MAX_IDLE_BANK_RAD = Math.toRadians(3.5);
        static final double MAX_IDLE_PITCH_RAD = Math.toRadians(2.0);
        static final double MAX_TOTAL_BANK_RAD = Math.toRadians(14.0);
        private static final double TURN_BANK_FACTOR = 0.6;
        private static final double TURN_BANK_BLEND = 0.35;
        private static final double TURN_BANK_DECAY = 0.8;
        private static final double IDLE_PHASE_STEP = 2.0 * Math.PI / 60.0;

        private final ArmorStand stand;
        private final ItemDisplay display;
        private float lastYaw;
        private boolean hasYaw;
        private double aimPitch;
        private double bankRoll;
        private boolean tracking;
        private long idleStep;

        StandBody(ArmorStand stand) {
            this(stand, null);
        }

        StandBody(ArmorStand stand, ItemDisplay display) {
            this.stand = stand;
            this.display = display;
            Location loc = stand.getLocation();
            if (loc != null) {
                this.lastYaw = loc.getYaw();
                this.hasYaw = true;
            }
        }

        public Location location() { return stand.getLocation(); }
        public Location eye() { return stand.getEyeLocation(); }

        @Override
        public Location middle() {
            return seen(0f);
        }

        @Override
        public Location front() {
            return seen(DISPLAY_FRONT);
        }

        /** A point on the display, this far in front of its middle. A drone wearing a helmet has only its eyes. */
        private Location seen(float ahead) {
            Location at = eye();
            if (display == null || at == null) {
                return at;
            }
            Vector3f d = displayRotation(lastYaw, tracking ? aimPitch : 0.0, 0.0).transform(new Vector3f(0f, 0f, ahead));
            return at.add(d.x(), d.y() + DISPLAY_OFFSET_Y, d.z());
        }

        public UUID entityId() { return stand.getUniqueId(); }

        public boolean valid() {
            if (!stand.isValid()) {
                removeDisplay();
                return false;
            }
            if (display != null && !display.isValid()) {
                remove();
                return false;
            }
            return true;
        }

        public void move(Location to) {
            if (display != null && (!stand.isValid() || !display.isValid())) {
                remove();
                return;
            }
            boolean standMoved = stand.teleport(to);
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

        public void lookAt(Location target) {
            if (display != null && (!stand.isValid() || !display.isValid())) {
                remove();
                return;
            }
            bankRoll *= TURN_BANK_DECAY;
            if (Math.abs(bankRoll) < 1e-4) {
                bankRoll = 0.0;
            }
            if (target == null) {
                tracking = false;
                aimPitch = 0.0;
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
            aimPitch = -Math.atan2(d.getY(), flat);
            applyPose();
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
            return true;
        }

        private void applyPose() {
            double pitch = tracking ? aimPitch : Math.sin(idleStep * IDLE_PHASE_STEP * 0.5) * MAX_IDLE_PITCH_RAD;
            double idleRoll = tracking ? 0.0 : Math.sin(idleStep * IDLE_PHASE_STEP) * MAX_IDLE_BANK_RAD;
            double roll = clamp(bankRoll + idleRoll, -MAX_TOTAL_BANK_RAD, MAX_TOTAL_BANK_RAD);
            stand.setHeadPose(new EulerAngle(pitch, 0.0, roll));
            if (display != null) {
                if (!display.isValid()) {
                    remove();
                    return;
                }
                display.setInterpolationDelay(0);
                display.setInterpolationDuration(DISPLAY_INTERPOLATION_DURATION);
                display.setTransformation(displayTransformation(lastYaw, pitch, roll));
            }
        }

        static Transformation displayTransformation(float yawDegrees, double pitchRadians, double rollRadians) {
            return new Transformation(new Vector3f(0f, DISPLAY_OFFSET_Y, 0f), displayRotation(yawDegrees, pitchRadians, rollRadians),
                    new Vector3f(DISPLAY_SCALE), new Quaternionf());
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

        private void removeDisplay() {
            if (display != null && display.isValid()) {
                display.remove();
            }
        }
    }
}
