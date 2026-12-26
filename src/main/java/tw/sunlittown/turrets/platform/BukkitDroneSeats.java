package tw.sunlittown.turrets.platform;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import org.bukkit.Bukkit;
import org.bukkit.Input;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import tw.sunlittown.ironroost.drone.DroneBodies;
import tw.sunlittown.ironroost.drone.DroneSeats;

import java.lang.reflect.Method;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * A pilot rides an unseen display at the drone: invisible and tiny, so that their eyes are where the drone is and
 * nothing is hit in its place. A mannequin with their skin and gear stands where they were.
 *
 * <p>Where that was is written on the player before they leave. The server saves it together with their position, so
 * after a crash it is there exactly when they were saved at the drone.
 */
final class BukkitDroneSeats implements DroneSeats {

    /** How small a pilot is, and how far above the display their eyes are then (blocks): seat 0.6 below, eyes 1.62 above. */
    private static final double SMALL = 0.1, EYES = (1.62 - 0.6) * SMALL;
    private static final int GEAR_TICKS = 10;
    /** Mobs this near that were after the player go for the body they left (blocks). */
    private static final double HUNTERS = 32;
    private static final EquipmentSlot[] GEAR = {EquipmentSlot.HAND, EquipmentSlot.OFF_HAND, EquipmentSlot.HEAD,
            EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    private final JavaPlugin plugin;
    private Method getHandle;
    private Method setPos;
    private final NamespacedKey homeKey;
    private final NamespacedKey smallKey;
    private final BukkitVisuals visuals;
    private final Set<UUID> moving = new HashSet<>(), returning = new HashSet<>();
    /** The figures that stand for players, by entity id. */
    private final Map<UUID, UUID> figures = new HashMap<>();
    /** How many bodies stand in each chunk that is kept loaded for them. */
    private final Map<List<Object>, Integer> kept = new HashMap<>();

    BukkitDroneSeats(JavaPlugin plugin, BukkitVisuals visuals) {
        this.plugin = plugin;
        this.visuals = visuals;
        this.homeKey = new NamespacedKey(plugin, "pilot_home");
        this.smallKey = new NamespacedKey(plugin, "pilot_small");
    }

    @Override
    public boolean moving(UUID player) {
        return moving.contains(player);
    }

    @Override
    public boolean returning(UUID player) {
        return returning.contains(player);
    }

    /** Puts a player where their body is. False if that didn't work. */
    private boolean teleportHome(Player p, Location home) {
        returning.add(p.getUniqueId());
        try {
            return p.teleport(home, TeleportCause.PLUGIN);
        } finally {
            returning.remove(p.getUniqueId());
        }
    }

    @Override
    public UUID standsFor(Entity e) {
        return e instanceof Mannequin ? figures.get(e.getUniqueId()) : null;
    }

    @Override
    public Seat board(Player p, Location eyes, DroneBodies.Body drone) {
        World w = eyes.getWorld();
        if (w == null || !w.isChunkLoaded(eyes.getBlockX() >> 4, eyes.getBlockZ() >> 4)) {
            return null;
        }
        BukkitSeat seat = new BukkitSeat(p, drone);
        moving.add(p.getUniqueId());
        try {
            if (seat.board(eyes)) {
                return seat;
            }
        } catch (RuntimeException e) {
            plugin.getLogger().warning("Could not put " + p.getName() + " at their drone: " + e);
        } finally {
            moving.remove(p.getUniqueId());
        }
        seat.leave();
        return null;
    }

    // ------------------------------------------------------------------ the way back

    private void remember(Player p, Location home) {
        p.getPersistentDataContainer().set(homeKey, PersistentDataType.STRING, String.join(";", home.getWorld().getUID().toString(),
                "" + home.getX(), "" + home.getY(), "" + home.getZ(), "" + home.getYaw(), "" + home.getPitch()));
    }

    @Override
    public void forgetHome(Player p) {
        p.getPersistentDataContainer().remove(homeKey);
    }

    @Override
    public void bringHome(Player p) {
        String saved = p.getPersistentDataContainer().get(homeKey, PersistentDataType.STRING);
        if (saved == null) {
            return;
        }
        p.setInvisible(p.hasPotionEffect(PotionEffectType.INVISIBILITY)); // the server saves this, too
        Location home = null;
        try {
            String[] v = saved.split(";");
            World w = Bukkit.getWorld(UUID.fromString(v[0]));
            home = w == null ? null : new Location(w, Double.parseDouble(v[1]), Double.parseDouble(v[2]), Double.parseDouble(v[3]),
                    Float.parseFloat(v[4]), Float.parseFloat(v[5]));
        } catch (RuntimeException e) {
            plugin.getLogger().warning("Can't read where the body of " + p.getName() + " was: " + saved);
        }
        if (home == null || teleportHome(p, home)) {
            p.setFallDistance(0);
            forgetHome(p);
        }
    }

    // ------------------------------------------------------------------ one pilot

    private final class BukkitSeat implements Seat {
        private final Player p;
        private final DroneBodies.Body drone;
        private final Location home;
        private ItemDisplay display;
        /** The fire and the healing beam of the drone in their view, and ticks until each is over. */
        private ItemDisplay fire, beam;
        private int fires, shines;
        private Mannequin figure;
        private boolean left;
        private int age;

        BukkitSeat(Player p, DroneBodies.Body drone) {
            this.p = p;
            this.drone = drone;
            this.home = p.getLocation();
        }

        boolean board(Location eyes) {
            remember(p, home);
            keep(1);
            figure = figure();
            for (Entity e : home.getWorld().getNearbyEntities(home, HUNTERS, HUNTERS, HUNTERS)) {
                if (e instanceof Mob m && p.equals(m.getTarget())) {
                    m.setTarget(figure);
                }
            }
            Location under = eyes.clone().subtract(0, EYES, 0);
            under.setYaw(home.getYaw());
            under.setPitch(home.getPitch());
            if (!p.teleport(under, TeleportCause.PLUGIN)) {
                return false; // another plugin keeps them out of there
            }
            AttributeInstance size = p.getAttribute(Attribute.SCALE);
            if (size != null) {
                size.removeModifier(smallKey);
                size.addTransientModifier(new AttributeModifier(smallKey, SMALL - 1, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
            }
            p.setInvisible(true);
            showGear(false);
            for (Entity part : drone.parts()) {
                p.hideEntity(plugin, part);
            }
            display = under.getWorld().spawn(flat(under), ItemDisplay.class, d -> {
                d.setPersistent(false);
                d.setTeleportDuration(GLIDE_TICKS);
            });
            move(eyes); // fails here, with the player still to be put back, on a server where it can't be done
            if (!display.addPassenger(p)) {
                return false;
            }
            // once for the whole flight: every new passenger seats the player anew
            fire = inView();
            beam = inView();
            return true;
        }

        /** An empty display that rides along with the player and always faces them. */
        private ItemDisplay inView() {
            ItemDisplay made = display.getWorld().spawn(display.getLocation(), ItemDisplay.class, d -> {
                d.setPersistent(false);
                d.setVisibleByDefault(false);
                d.setBillboard(Display.Billboard.CENTER);
                d.setBrightness(new Display.Brightness(15, 15));
            });
            display.addPassenger(made);
            p.showEntity(plugin, made);
            return made;
        }

        @Override
        public boolean healBeam(float pitch, double far) {
            if (beam == null || !beam.isValid() || !visuals.hasPack(p)) {
                return false;
            }
            visuals.heals().inView(beam, pitch, far, EYES, shines == 0);
            shines = 2;
            return true;
        }

        @Override
        public void flash(UUID unit, Location seen, double size) {
            if (fire != null && fire.isValid() && visuals.shots().flashInView(p, unit, fire, seen, size, EYES)) {
                fires = ShotDisplays.FLASH_TICKS + 1;
            }
        }

        private Mannequin figure() {
            Mannequin made = home.getWorld().spawn(home, Mannequin.class, m -> {
                m.setPersistent(false);
                m.setProfile(ResolvableProfile.resolvableProfile(p.getPlayerProfile()));
                m.setDescription(null);
                m.setImmovable(true);
                m.customName(p.displayName());
                m.setCustomNameVisible(true);
                m.setMainHand(p.getMainHand());
                m.setSilent(true);
                m.setCanPickupItems(false);
                for (EquipmentSlot slot : GEAR) {
                    m.getEquipment().setItem(slot, p.getInventory().getItem(slot).clone());
                }
                m.getEquipment().setItemInOffHand(unseenSpear());
            });
            figures.put(made.getUniqueId(), p.getUniqueId());
            return made;
        }

        @Override
        public boolean taken() {
            return !left && display != null && display.isValid() && display.equals(p.getVehicle()) && figure.isValid();
        }

        @Override
        public void move(Location eyes) {
            setPlace(display, eyes.getX(), eyes.getY() - EYES, eyes.getZ());
            if (fires > 0 && --fires == 0) {
                ShotDisplays.endView(fire);
            }
            if (shines > 0 && --shines == 0) {
                ShotDisplays.endView(beam);
            }
            if (!p.isInvisible()) {
                p.setInvisible(true); // a potion effect that ended turned it off
            }
            if (++age % GEAR_TICKS == 0) {
                showGear(false); // for players who have only come near now
            }
        }

        @Override
        public Keys keys() {
            Input in = p.getCurrentInput();
            return new Keys(in.isForward(), in.isBackward(), in.isLeft(), in.isRight(), in.isJump(), in.isSneak());
        }

        @Override
        public Location home() {
            return home.clone();
        }

        @Override
        public void leave() {
            if (left) {
                return;
            }
            left = true;
            moving.add(p.getUniqueId());
            try {
                p.leaveVehicle();
                AttributeInstance size = p.getAttribute(Attribute.SCALE);
                if (size != null) {
                    size.removeModifier(smallKey);
                }
                p.setInvisible(p.hasPotionEffect(PotionEffectType.INVISIBILITY));
                p.setVelocity(new Vector());
                p.setFallDistance(0);
                Location back = home.clone();
                back.setYaw(p.getLocation().getYaw());
                back.setPitch(p.getLocation().getPitch());
                if (p.isDead() || teleportHome(p, back)) {
                    forgetHome(p); // otherwise they are put there when they come back
                }
                p.setFallDistance(0);
                for (Entity part : drone.parts()) {
                    p.showEntity(plugin, part);
                }
                showGear(true);
            } finally {
                moving.remove(p.getUniqueId());
                if (fire != null) {
                    fire.remove();
                }
                if (beam != null) {
                    beam.remove();
                }
                if (display != null) {
                    display.remove();
                }
                if (figure != null) {
                    figures.remove(figure.getUniqueId());
                    figure.remove();
                }
                keep(-1);
            }
        }

        /** What others see the player wear and hold: an invisible player's gear would float at the drone. */
        private void showGear(boolean shown) {
            Map<EquipmentSlot, ItemStack> gear = new EnumMap<>(EquipmentSlot.class);
            for (EquipmentSlot slot : GEAR) {
                gear.put(slot, shown ? p.getInventory().getItem(slot) : ItemStack.empty());
            }
            for (Player viewer : p.getTrackedBy()) {
                if (!viewer.equals(p)) {
                    viewer.sendEquipmentChange(p, gear);
                }
            }
        }

        /** The chunk of the body stays loaded: it can be hurt however far the drone is. */
        private void keep(int more) {
            World w = home.getWorld();
            int x = home.getBlockX() >> 4, z = home.getBlockZ() >> 4;
            List<Object> chunk = List.of(w.getUID(), x, z);
            int now = kept.merge(chunk, more, Integer::sum);
            if (now <= 0) {
                kept.remove(chunk);
                w.removePluginChunkTicket(x, z, plugin);
            } else if (now == 1 && more > 0) {
                w.addPluginChunkTicket(x, z, plugin);
            }
        }
    }

    /**
     * Moves an entity as the game moves its own. The API only has teleports, and those take a player off what they ride
     * and set them down again: a jolt for them, every tick.
     */
    private void setPlace(Entity e, double x, double y, double z) {
        try {
            if (setPos == null) {
                getHandle = e.getClass().getMethod("getHandle");
                setPos = getHandle.invoke(e).getClass().getMethod("setPos", double.class, double.class, double.class);
            }
            setPos.invoke(getHandle.invoke(e), x, y, z);
        } catch (ReflectiveOperationException failed) {
            throw new IllegalStateException("this server can't move a drone's pilot", failed);
        }
    }

    /** Whoever holds a spear in each hand has both arms up in front: the body holds the controller with both hands. */
    private static ItemStack unseenSpear() {
        ItemStack item = ItemStack.of(Material.GOLDEN_SPEAR);
        item.unsetData(DataComponentTypes.ITEM_MODEL); // no model at all: nothing is drawn
        return item;
    }

    /** The display itself never turns. */
    private static Location flat(Location at) {
        at.setYaw(0);
        at.setPitch(0);
        return at;
    }
}
