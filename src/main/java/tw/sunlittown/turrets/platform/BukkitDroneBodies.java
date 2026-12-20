package tw.sunlittown.turrets.platform;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.EulerAngle;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.drone.DroneBodies;

import java.net.URI;
import java.util.Locale;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.logging.Logger;

/**
 * Drone bodies on a real server: a small, invisible, invulnerable armour stand without gravity that wears the drone's
 * head. It is never saved with its chunk ({@code setPersistent(false)}), so a crash leaves nothing behind, and it
 * carries the plugin's mark (unit id, generation, owner) so only bodies the plugin can prove it made are removed.
 *
 * <p>The look (a small armour stand wearing a textured head) is adapted from BattleDrones by MathiasMC (GPL-3.0,
 * https://github.com/MathiasMC/BattleDrones); see NOTICE.
 */
public final class BukkitDroneBodies implements DroneBodies {

    /** Keys of the mark, in the {@code ironroost} namespace; every drone key starts with {@code drone_}. */
    public static final String UNIT_KEY = "drone_unit";
    public static final String GENERATION_KEY = "drone_generation";
    public static final String OWNER_KEY = "drone_owner";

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
            PersistentDataContainer pdc = as.getPersistentDataContainer();
            pdc.set(unitKey, PersistentDataType.STRING, tag.unitId().toString());
            pdc.set(generationKey, PersistentDataType.LONG, tag.generation());
            pdc.set(ownerKey, PersistentDataType.STRING, tag.owner().toString());
            if (look.name() != null) {
                as.customName(look.name());
                as.setCustomNameVisible(true);
            }
            as.getEquipment().setHelmet(head(look));
        });
        return new StandBody(stand);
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
                item.setItemMeta(meta);
                return item;
            } catch (Exception e) {
                logger.warning("Drone head texture '" + look.headTexture() + "' can't be used (" + e.getMessage()
                        + "); the drone wears a plain head.");
            }
        }
        Material m = Material.matchMaterial(look.material() == null ? "" : look.material().toUpperCase(Locale.ROOT));
        return ItemStack.of(m == null || !m.isItem() ? Material.PLAYER_HEAD : m);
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
            for (ArmorStand as : w.getEntitiesByClass(ArmorStand.class)) {
                Tag t = tagOf(as);
                if (t != null && !alive.test(t.unitId(), t.generation())) {
                    as.remove();
                    removed++;
                }
            }
        }
        return removed;
    }

    private static final class StandBody implements Body {
        private final ArmorStand stand;

        StandBody(ArmorStand stand) {
            this.stand = stand;
        }

        public Location location() { return stand.getLocation(); }
        public Location eye() { return stand.getEyeLocation(); }
        public boolean valid() { return stand.isValid(); }
        public void move(Location to) { stand.teleport(to); }
        public UUID entityId() { return stand.getUniqueId(); }

        public void lookAt(Location target) {
            if (target == null) {
                stand.setHeadPose(EulerAngle.ZERO);
                return;
            }
            Vector d = target.toVector().subtract(stand.getEyeLocation().toVector());
            double flat = Math.sqrt(d.getX() * d.getX() + d.getZ() * d.getZ());
            if (flat < 1e-6 && Math.abs(d.getY()) < 1e-6) {
                return;
            }
            stand.setHeadPose(new EulerAngle(-Math.atan2(d.getY(), flat), 0, 0));
        }

        public void remove() {
            if (stand.isValid()) {
                stand.remove();
            }
        }
    }
}
