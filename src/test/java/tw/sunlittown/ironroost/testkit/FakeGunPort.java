package tw.sunlittown.ironroost.testkit;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.ironroost.gun.GunItemData;
import tw.sunlittown.ironroost.gun.GunLook;
import tw.sunlittown.ironroost.gun.GunPort;
import tw.sunlittown.ironroost.gun.GunStack;
import tw.sunlittown.ironroost.gun.Hand;
import tw.sunlittown.ironroost.gun.Motion;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

import static org.mockito.Mockito.mock;

/**
 * The guns' port for tests: gun items are Mockito stand-ins whose gun data is kept here, players' inventories are maps
 * of slot → item, and view turns, zooms and movement are recorded or set by the test.
 */
public final class FakeGunPort implements GunPort {

    /** The gun each item made here carries (identity: two items are two guns even with equal data). */
    public final Map<ItemStack, GunStack> data = new IdentityHashMap<>();
    public final Map<ItemStack, GunLook> looks = new IdentityHashMap<>();
    /** Plain (non-gun) items, by what they are. */
    public final Map<ItemStack, String> plain = new IdentityHashMap<>();
    public final Map<UUID, Map<Integer, ItemStack>> inventories = new HashMap<>();
    public final Map<UUID, Integer> heldSlot = new HashMap<>();
    public final List<String> rotations = new ArrayList<>();
    public final Map<UUID, Double> zoom = new HashMap<>();
    public final Map<UUID, Motion> motion = new HashMap<>();
    /** Items given (by player id). */
    public final Map<UUID, List<ItemStack>> given = new HashMap<>();
    /** Gun data writes onto items, in order. */
    public final List<GunStack> writes = new ArrayList<>();
    /** While true, writing a gun onto an item in a slot fails (as if the gun just left it). */
    public boolean failWrites;

    public Map<Integer, ItemStack> inventory(Player p) {
        return inventories.computeIfAbsent(p.getUniqueId(), k -> new TreeMap<>());
    }

    /** A gun item (not in any inventory yet). */
    public ItemStack item(GunStack stack) {
        ItemStack item = mock(ItemStack.class);
        data.put(item, stack);
        return item;
    }

    /** A plain item that is no gun. */
    public ItemStack plainItem(String what) {
        ItemStack item = mock(ItemStack.class);
        plain.put(item, what);
        return item;
    }

    public void put(Player p, int slot, ItemStack item) {
        if (item == null) {
            inventory(p).remove(slot);
        } else {
            inventory(p).put(slot, item);
        }
    }

    /** Selects a hotbar slot (the server would also send the slot-change event). */
    public void select(Player p, int slot) {
        heldSlot.put(p.getUniqueId(), slot);
    }

    public ItemStack itemAt(Player p, int slot) {
        return inventory(p).get(slot);
    }

    /** The gun data on the item in a slot, or null. */
    public GunStack gunAt(Player p, int slot) {
        ItemStack i = itemAt(p, slot);
        return i == null ? null : data.get(i);
    }

    public Optional<GunStack> held(Player p, Hand hand) {
        return at(p, slot(p, hand));
    }

    public int slot(Player p, Hand hand) {
        return hand == Hand.OFF ? OFF_HAND_SLOT : heldSlot.getOrDefault(p.getUniqueId(), 0);
    }

    public Optional<GunStack> at(Player p, int slot) {
        return Optional.ofNullable(gunAt(p, slot));
    }

    public boolean write(Player p, int slot, GunStack stack) {
        ItemStack i = itemAt(p, slot);
        if (failWrites || i == null || !data.containsKey(i)) {
            return false;
        }
        data.put(i, stack);
        writes.add(stack);
        return true;
    }

    public boolean writeBack(Player p, GunStack stack) {
        for (Map.Entry<Integer, ItemStack> e : inventory(p).entrySet()) {
            GunStack s = data.get(e.getValue());
            if (s != null && s.gunId().equals(stack.gunId())) {
                data.put(e.getValue(), stack);
                writes.add(stack);
                return true;
            }
        }
        return false;
    }

    public void rotateView(Player p, float yaw, float pitchUp) {
        rotations.add(p.getName() + ":" + yaw + ":" + pitchUp);
    }

    public void setZoom(Player p, double level) {
        zoom.put(p.getUniqueId(), level);
        zoomCalls.add(p.getName() + ":" + level + ":" + zoomMethod.key());
    }

    // ------------------------------------------------------------------ zoom (G04)

    /** Every setZoom call: "name:level:method". */
    public final List<String> zoomCalls = new ArrayList<>();
    /** Players who have the scope's night vision now. */
    public final java.util.Set<UUID> night = new java.util.HashSet<>();
    public final List<String> restored = new ArrayList<>();
    public int kept;
    /** Whether PacketEvents counts as installed and enabled. */
    public boolean packetEvents;
    /** Told by GunsCore that PacketEvents is in its disable event (it still counts as enabled then). */
    public boolean packetEventsLeaving;

    @Override
    public void packetEventsLeaving(boolean leaving) {
        packetEventsLeaving = leaving;
    }

    /** The zoom method chosen last. */
    public tw.sunlittown.ironroost.gun.scope.ZoomMethod zoomMethod = tw.sunlittown.ironroost.gun.scope.ZoomMethod.ATTRIBUTE;

    @Override
    public tw.sunlittown.ironroost.gun.scope.ZoomMethod selectZoom(tw.sunlittown.ironroost.gun.scope.ZoomMethod wanted,
                                                                  List<String> notes) {
        boolean usable = packetEvents && !packetEventsLeaving; // like BukkitGunPort#packetEventsUsable
        zoomMethod = tw.sunlittown.ironroost.gun.scope.ZoomMethod.resolve(wanted, usable);
        if ((wanted == tw.sunlittown.ironroost.gun.scope.ZoomMethod.AUTO
                || wanted == tw.sunlittown.ironroost.gun.scope.ZoomMethod.PACKETEVENTS) && !usable) {
            notes.add(packetEvents ? "PacketEvents is being switched off" : "PacketEvents is not installed");
        }
        return zoomMethod;
    }

    @Override
    public void nightVision(Player p, boolean on) {
        if (on) {
            night.add(p.getUniqueId());
        } else {
            night.remove(p.getUniqueId());
        }
    }

    @Override
    public void keepZoom(Player p) {
        kept++;
    }

    @Override
    public void restoreView(Player p) {
        restored.add(p.getName());
    }

    /** The zoom level a player's view shows (0 = none). */
    public double zoomOf(Player p) {
        return zoom.getOrDefault(p.getUniqueId(), 0.0);
    }

    public ItemStack create(GunStack stack, GunLook look) {
        ItemStack item = item(stack);
        looks.put(item, look);
        return item;
    }

    public Optional<GunItemData.Read> read(ItemStack item) {
        GunStack s = item == null ? null : data.get(item);
        return s == null ? Optional.empty() : Optional.of(new GunItemData.Read(s, false));
    }

    public void rewrite(ItemStack item, GunStack stack) {
        if (data.containsKey(item)) {
            data.put(item, stack);
            writes.add(stack);
        }
    }

    public void give(Player p, ItemStack item) {
        given.computeIfAbsent(p.getUniqueId(), k -> new ArrayList<>()).add(item);
        Map<Integer, ItemStack> inv = inventory(p);
        for (int slot = 0; slot <= 35; slot++) {
            if (!inv.containsKey(slot)) {
                inv.put(slot, item);
                return;
            }
        }
    }

    public Motion motion(Player p) {
        return motion.getOrDefault(p.getUniqueId(), new Motion(0, 64, 0, false, false));
    }

    // ------------------------------------------------------------------ shooting (G02)

    /** Solid blocks bullets stop at (boxes in world coordinates). */
    public final List<org.bukkit.util.BoundingBox> walls = new ArrayList<>();
    /** Entities bullets can hit; their hit box follows their location (0.6 wide, their height tall). */
    public final List<org.bukkit.entity.LivingEntity> entities = new ArrayList<>();
    /** Entities whose hit box is set by the test instead. */
    public final Map<UUID, org.bukkit.util.BoundingBox> boxes = new HashMap<>();
    /** Yaw and pitch of a player's eyes (degrees); missing = their location's. */
    public final Map<UUID, float[]> eyes = new HashMap<>();
    public final Map<UUID, java.util.Set<tw.sunlittown.ironroost.gun.GunSituation>> targetStates = new HashMap<>();
    public final List<UUID> cooldownsCleared = new ArrayList<>();
    public final List<String> armorWorn = new ArrayList<>();
    public final List<String> bulletEvents = new ArrayList<>();
    public int traces;

    /** The hit box of an entity now. */
    public org.bukkit.util.BoundingBox box(org.bukkit.entity.LivingEntity e) {
        org.bukkit.util.BoundingBox set = boxes.get(e.getUniqueId());
        if (set != null) {
            return set.clone();
        }
        org.bukkit.Location l = e.getLocation();
        double h = e.getHeight() > 0 ? e.getHeight() : 1.8;
        return new org.bukkit.util.BoundingBox(l.getX() - 0.3, l.getY(), l.getZ() - 0.3, l.getX() + 0.3, l.getY() + h,
                l.getZ() + 0.3);
    }

    /** The player's eye: 1.62 above their feet, looking as {@link #eyes} says (or along their location). */
    @Override
    public org.bukkit.Location eye(Player p) {
        org.bukkit.Location l = p.getLocation().clone().add(0, 1.62, 0);
        float[] look = eyes.get(p.getUniqueId());
        if (look != null) {
            l.setYaw(look[0]);
            l.setPitch(look[1]);
        }
        return l;
    }

    /** Points a player's eyes. */
    public void look(Player p, float yaw, float pitch) {
        eyes.put(p.getUniqueId(), new float[] {yaw, pitch});
    }

    @Override
    public tw.sunlittown.ironroost.gun.projectile.BulletWorld bulletWorld() {
        return (world, from, dir, distance, size, ignore) -> {
            traces++;
            tw.sunlittown.ironroost.gun.projectile.BulletHit best = null;
            for (org.bukkit.util.BoundingBox w : walls) {
                org.bukkit.util.RayTraceResult r = w.rayTrace(from, dir, distance);
                if (r != null) {
                    double along = r.getHitPosition().distance(from);
                    if (best == null || along < best.along()) {
                        best = tw.sunlittown.ironroost.gun.projectile.BulletHit.block(r.getHitPosition(), along, "STONE");
                    }
                }
            }
            for (org.bukkit.entity.LivingEntity e : entities) {
                if (e.getUniqueId().equals(ignore) || e.isDead()) {
                    continue;
                }
                org.bukkit.util.BoundingBox b = box(e);
                org.bukkit.util.RayTraceResult r = b.clone().expand(size / 2).rayTrace(from, dir, distance);
                if (r != null) {
                    double along = r.getHitPosition().distance(from);
                    if (best == null || along < best.along()) {
                        best = tw.sunlittown.ironroost.gun.projectile.BulletHit.entity(r.getHitPosition(), along, e, b);
                    }
                }
            }
            return best;
        };
    }

    @Override
    public java.util.Set<tw.sunlittown.ironroost.gun.GunSituation> targetSituations(org.bukkit.entity.LivingEntity t) {
        return targetStates.getOrDefault(t.getUniqueId(), java.util.Set.of());
    }

    @Override
    public void clearHurtCooldown(org.bukkit.entity.LivingEntity target) {
        cooldownsCleared.add(target.getUniqueId());
    }

    @Override
    public void wearArmor(org.bukkit.entity.LivingEntity target, String slot, int amount, double roll) {
        armorWorn.add(slot + " " + amount);
    }

    @Override
    public void showBullet(long id, org.bukkit.World world, org.bukkit.util.Vector at, String item) {
        bulletEvents.add("show " + id + " " + item);
    }

    @Override
    public void moveBullet(long id, org.bukkit.util.Vector to) {
        bulletEvents.add("move " + id);
    }

    @Override
    public void hideBullet(long id) {
        bulletEvents.add("hide " + id);
    }
}
