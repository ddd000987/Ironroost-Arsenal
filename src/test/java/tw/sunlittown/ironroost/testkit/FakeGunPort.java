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
        rewrite(i, stack);
        return true;
    }

    public boolean writeBack(Player p, GunStack stack) {
        for (Map.Entry<Integer, ItemStack> e : inventory(p).entrySet()) {
            GunStack s = data.get(e.getValue());
            if (s != null && s.gunId().equals(stack.gunId())) {
                rewrite(e.getValue(), stack);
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

    // ------------------------------------------------------------------ zoom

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

    // ------------------------------------------------------------------ holding guns

    /** Every change of the aiming pose, in order: "name:true" or "name:false". */
    public final List<String> poses = new ArrayList<>();
    /** How often the pose was sent again: to the player, and to everyone. */
    public int posesKept;
    public int posesKeptForAll;
    /** The gun items whose clicks no longer swing the arm. */
    public final java.util.Set<UUID> stillArms = new java.util.HashSet<>();
    /** The item that counts as the one clients are shown for the pose. */
    public ItemStack poseItem;

    @Override
    public void aimPose(Player p, boolean on) {
        poses.add(p.getName() + ":" + on);
    }

    @Override
    public void keepAimPose(Player p, boolean others) {
        posesKept++;
        posesKeptForAll += others ? 1 : 0;
    }

    @Override
    public boolean isAimPose(ItemStack item) {
        return item != null && item == poseItem;
    }

    @Override
    public boolean stillArm(Player p, int slot, UUID gunId) {
        GunStack s = data.get(itemAt(p, slot));
        return s != null && s.gunId().equals(gunId) && stillArms.add(gunId);
    }

    // ------------------------------------------------------------------ state models

    /** The custom model data strings each item carries, once something set them (absent = as made). */
    public final Map<ItemStack, List<String>> modelStrings = new IdentityHashMap<>();
    /** Every change of an item's custom model data strings, in order: "slot:strings" ("item:strings" off the slots). */
    public final List<String> modelChanges = new ArrayList<>();

    @Override
    public boolean modelStrings(Player p, int slot, UUID gunId, List<String> strings) {
        ItemStack i = itemAt(p, slot);
        GunStack s = i == null ? null : data.get(i);
        if (s == null || !s.gunId().equals(gunId) || strings.equals(stringsOf(i))) {
            return false;
        }
        modelStrings.put(i, List.copyOf(strings));
        modelChanges.add(slot + ":" + strings);
        return true;
    }

    @Override
    public boolean modelStrings(ItemStack item, List<String> strings) {
        if (item == null || !data.containsKey(item) || strings.equals(stringsOf(item))) {
            return false;
        }
        modelStrings.put(item, List.copyOf(strings));
        modelChanges.add("item:" + strings);
        return true;
    }

    @Override
    public List<String> modelStrings(Player p, int slot, UUID gunId) {
        ItemStack i = itemAt(p, slot);
        GunStack s = i == null ? null : data.get(i);
        return s == null || !s.gunId().equals(gunId) ? null : stringsOf(i);
    }

    /** The custom model data strings an item carries now (as made: the look's model string, if any). */
    public List<String> stringsOf(ItemStack item) {
        List<String> set = modelStrings.get(item);
        if (set != null) {
            return set;
        }
        GunLook look = looks.get(item);
        return look == null || look.model() == null || look.model().isEmpty()
                || look.modelMode() == tw.sunlittown.ironroost.gun.ModelMode.ITEM_MODEL
                ? List.of() : List.of(tw.sunlittown.ironroost.gun.ModelMode.customModelData(look.model()));
    }

    public ItemStack create(GunStack stack, GunLook look) {
        ItemStack item = item(stack);
        looks.put(item, look);
        syncBar(item, stack);
        return item;
    }

    public Optional<GunItemData.Read> read(ItemStack item) {
        GunStack s = item == null ? null : data.get(item);
        return s == null ? Optional.empty() : Optional.of(new GunItemData.Read(s, false));
    }

    public void rewrite(ItemStack item, GunStack stack) {
        if (data.containsKey(item)) {
            data.put(item, stack);
            syncBar(item, stack);
            writes.add(stack);
            if (loreUpdater != null) {
                GunLook old = looks.get(item);
                List<net.kyori.adventure.text.Component> updated = loreUpdater.apply(stack);
                if (old != null && updated != null) {
                    looks.put(item, new GunLook(old.name(), updated, old.material(), old.model(), old.modelMode(), old.stackSize()));
                }
            }
        }
    }

    /** The magazine size shown on the durability bar per gun type (0 = no bar). */
    public java.util.function.ToIntFunction<String> ammoBarSizes = id -> 0;
    /** The durability bar on each item: {@code int[]{maxDamage, damage}}, absent when no bar is shown. */
    public final Map<ItemStack, int[]> ammoBars = new IdentityHashMap<>();
    /** Live bar updates through {@link #showAmmoBar}: {@code "slot:damage/max"} (or {@code "slot:none"}). */
    public final List<String> ammoBarUpdates = new ArrayList<>();
    public java.util.function.Function<GunStack, List<net.kyori.adventure.text.Component>> loreUpdater;

    @Override
    public void ammoBarSizes(java.util.function.ToIntFunction<String> magazineSize) {
        ammoBarSizes = magazineSize == null ? id -> 0 : magazineSize;
    }

    @Override
    public boolean showAmmoBar(Player p, int slot, UUID gunId, int rounds, int magazine) {
        ItemStack i = itemAt(p, slot);
        GunStack s = i == null ? null : data.get(i);
        if (s == null || !s.gunId().equals(gunId)) {
            return false;
        }
        int[] had = ammoBars.get(i);
        if (magazine <= 0) {
            if (had == null) {
                return false;
            }
            ammoBars.remove(i);
            ammoBarUpdates.add(slot + ":none");
            return true;
        }
        int wantDamage = tw.sunlittown.ironroost.gun.AmmoBar.damage(rounds, magazine);
        int wantMax = tw.sunlittown.ironroost.gun.AmmoBar.MAX_DAMAGE;
        if (had != null && had[0] == wantMax && had[1] == wantDamage) {
            return false;
        }
        ammoBars.put(i, new int[] {wantMax, wantDamage});
        ammoBarUpdates.add(slot + ":" + wantDamage + "/" + wantMax);
        return true;
    }

    private void syncBar(ItemStack item, GunStack stack) {
        int mag = ammoBarSizes.applyAsInt(stack.typeId());
        if (mag <= 0) {
            ammoBars.remove(item);
        } else {
            ammoBars.put(item, new int[] {tw.sunlittown.ironroost.gun.AmmoBar.MAX_DAMAGE,
                    tw.sunlittown.ironroost.gun.AmmoBar.damage(stack.magazine(), mag)});
        }
    }

    @Override
    public void loreOnWrite(java.util.function.Function<GunStack, List<net.kyori.adventure.text.Component>> lore) {
        loreUpdater = lore;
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

    // ------------------------------------------------------------------ shooting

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
    /** Where what flies was shown, from its start on. */
    public final List<org.bukkit.util.Vector> bulletWay = new ArrayList<>();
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

    /** True to give no eye at all, as for a player whose world is gone. */
    public boolean noEye;

    /** The player's eye: 1.62 above their feet, looking as {@link #eyes} says (or along their location). */
    @Override
    public org.bukkit.Location eye(Player p) {
        if (noEye) {
            return null;
        }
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
        return new tw.sunlittown.ironroost.gun.projectile.BulletWorld() {
            public tw.sunlittown.ironroost.gun.projectile.BulletHit trace(org.bukkit.World world, org.bukkit.util.Vector from,
                    org.bukkit.util.Vector dir, double distance, double size, UUID ignore) {
                return trace(world, from, dir, distance, size, ignore, java.util.Set.of());
            }

            public tw.sunlittown.ironroost.gun.projectile.BulletHit trace(org.bukkit.World world, org.bukkit.util.Vector from,
                    org.bukkit.util.Vector dir, double distance, double size, UUID ignore, java.util.Set<UUID> passed) {
                traces++;
                tw.sunlittown.ironroost.gun.projectile.BulletHit best = traceBlocks(world, from, dir, distance);
                for (org.bukkit.entity.LivingEntity e : entities) {
                    if (e.getUniqueId().equals(ignore) || e.isDead() || passed.contains(e.getUniqueId())
                            || passThrough.test(e, ignore)) {
                        continue;
                    }
                    org.bukkit.util.BoundingBox b = box(e);
                    org.bukkit.util.RayTraceResult r = Rays.trace(b.clone().expand(size / 2), from, dir, distance);
                    if (r != null) {
                        double along = r.getHitPosition().distance(from);
                        if (best == null || along < best.along()) {
                            best = tw.sunlittown.ironroost.gun.projectile.BulletHit.entity(r.getHitPosition(), along, e, b);
                        }
                    }
                }
                return best;
            }

            public tw.sunlittown.ironroost.gun.projectile.BulletHit traceBlocks(org.bukkit.World world,
                    org.bukkit.util.Vector from, org.bukkit.util.Vector dir, double distance) {
                tw.sunlittown.ironroost.gun.projectile.BulletHit best = null;
                for (org.bukkit.util.BoundingBox w : solids()) {
                    org.bukkit.util.RayTraceResult r = Rays.trace(w, from, dir, distance);
                    if (r != null) {
                        double along = r.getHitPosition().distance(from);
                        if (best == null || along < best.along()) {
                            org.bukkit.block.BlockFace f = r.getHitBlockFace();
                            best = tw.sunlittown.ironroost.gun.projectile.BulletHit.block(r.getHitPosition(), along, "STONE",
                                    f == null ? null : f.getDirection());
                        }
                    }
                }
                return best;
            }
        };
    }

    // ------------------------------------------------------------------ explosions and throwing

    /** Blocks an explosion can see and break (missing = air). Solid ones also stop bullets and rays. */
    public final Map<tw.sunlittown.ironroost.gun.explode.BlockSpot, tw.sunlittown.ironroost.gun.explode.BlockInfo> blocks =
            new HashMap<>();
    /** What the explode event leaves: null = all; an empty set cancels it. */
    public java.util.Set<tw.sunlittown.ironroost.gun.explode.BlockSpot> eventKeeps;
    public int explodeEvents;
    public final List<tw.sunlittown.ironroost.gun.explode.BlockSpot> broken = new ArrayList<>();
    public final List<tw.sunlittown.ironroost.gun.explode.BlockSpot> blocksRestored = new ArrayList<>();
    /** The next this many {@link #restoreBlock} calls throw (as for a world that was unloaded). */
    public int restoreFailures;
    public final List<String> pushes = new ArrayList<>();
    public final Map<UUID, Integer> fire = new HashMap<>();
    /** How many items each gun item stack holds (missing = 1). */
    public final Map<ItemStack, Integer> amounts = new IdentityHashMap<>();

    /** A solid stone block at x, y, z. */
    public void stone(int x, int y, int z) {
        blocks.put(new tw.sunlittown.ironroost.gun.explode.BlockSpot(x, y, z),
                new tw.sunlittown.ironroost.gun.explode.BlockInfo("STONE", 6, false, false, true, false));
    }

    /** The walls and the solid blocks, as boxes. */
    List<org.bukkit.util.BoundingBox> solids() {
        List<org.bukkit.util.BoundingBox> out = new ArrayList<>(walls);
        blocks.forEach((b, info) -> {
            if (info.solid()) {
                out.add(new org.bukkit.util.BoundingBox(b.x(), b.y(), b.z(), b.x() + 1, b.y() + 1, b.z() + 1));
            }
        });
        return out;
    }

    @Override
    public tw.sunlittown.ironroost.gun.explode.ExplosionWorld explosionWorld() {
        return new tw.sunlittown.ironroost.gun.explode.ExplosionWorld() {
            public tw.sunlittown.ironroost.gun.explode.BlockInfo block(org.bukkit.World world, int x, int y, int z) {
                return blocks.getOrDefault(new tw.sunlittown.ironroost.gun.explode.BlockSpot(x, y, z),
                        tw.sunlittown.ironroost.gun.explode.BlockInfo.AIR);
            }

            public boolean blocked(org.bukkit.World world, org.bukkit.util.Vector a, org.bukkit.util.Vector b) {
                org.bukkit.util.Vector d = b.clone().subtract(a);
                double len = d.length();
                if (len < 1e-6) {
                    return false;
                }
                d.multiply(1 / len);
                for (org.bukkit.util.BoundingBox w : solids()) {
                    if (Rays.trace(w, a, d, Math.max(0, len - 0.05)) != null) {
                        return true;
                    }
                }
                return false;
            }

            public List<org.bukkit.entity.LivingEntity> nearby(org.bukkit.World world, org.bukkit.util.Vector c, double reach) {
                List<org.bukkit.entity.LivingEntity> out = new ArrayList<>();
                for (org.bukkit.entity.LivingEntity e : entities) {
                    org.bukkit.Location l = e.getLocation();
                    if (Math.abs(l.getX() - c.getX()) <= reach && Math.abs(l.getY() - c.getY()) <= reach
                            && Math.abs(l.getZ() - c.getZ()) <= reach) {
                        out.add(e);
                    }
                }
                return out;
            }

            public org.bukkit.util.BoundingBox box(org.bukkit.entity.LivingEntity e) {
                return FakeGunPort.this.box(e);
            }
        };
    }

    @Override
    public List<tw.sunlittown.ironroost.gun.explode.BlockSpot> explodeEvent(Player cause, org.bukkit.World world,
            org.bukkit.util.Vector origin, List<tw.sunlittown.ironroost.gun.explode.BlockSpot> list) {
        explodeEvents++;
        if (eventKeeps == null) {
            return list;
        }
        if (eventKeeps.isEmpty()) {
            return null;
        }
        return list.stream().filter(eventKeeps::contains).toList();
    }

    @Override
    public Object breakBlock(org.bukkit.World world, tw.sunlittown.ironroost.gun.explode.BlockSpot at, boolean regenerate,
                             boolean drop) {
        tw.sunlittown.ironroost.gun.explode.BlockInfo info = blocks.get(at);
        if (info == null || info.kept() || info.liquid()) {
            return null;
        }
        blocks.remove(at);
        broken.add(at);
        return new Object[] {at, info};
    }

    /** Spots whose chunk counts as not loaded: blocks broken there wait to come back. */
    public final java.util.Set<tw.sunlittown.ironroost.gun.explode.BlockSpot> unloaded = new java.util.HashSet<>();

    @Override
    public boolean blockLoaded(Object snapshot) {
        return !unloaded.contains(((Object[]) snapshot)[0]);
    }

    @Override
    public boolean restoreBlock(Object snapshot) {
        if (restoreFailures > 0) {
            restoreFailures--;
            throw new IllegalStateException("world gone (test)");
        }
        Object[] s = (Object[]) snapshot;
        tw.sunlittown.ironroost.gun.explode.BlockSpot at = (tw.sunlittown.ironroost.gun.explode.BlockSpot) s[0];
        if (blocks.containsKey(at)) {
            return false;
        }
        blocks.put(at, (tw.sunlittown.ironroost.gun.explode.BlockInfo) s[1]);
        blocksRestored.add(at);
        return true;
    }

    @Override
    public void push(org.bukkit.entity.LivingEntity e, org.bukkit.util.Vector velocity) {
        pushes.add(e.getName() + " " + Math.round(velocity.length() * 100) / 100.0);
    }

    @Override
    public void setFire(org.bukkit.entity.LivingEntity e, int ticks) {
        fire.merge(e.getUniqueId(), ticks, Math::max);
    }

    @Override
    public boolean takeOne(Player p, int slot, UUID gunId) {
        ItemStack item = inventory(p).get(slot);
        GunStack s = item == null ? null : data.get(item);
        if (s == null || !s.gunId().equals(gunId)) {
            return false;
        }
        int n = amounts.getOrDefault(item, 1);
        if (n <= 1) {
            inventory(p).remove(slot);
            amounts.remove(item);
        } else {
            amounts.put(item, n - 1);
        }
        return true;
    }

    /** How many items the stack in a slot holds (0 = empty). */
    public int amountAt(Player p, int slot) {
        ItemStack item = inventory(p).get(slot);
        return item == null ? 0 : amounts.getOrDefault(item, 1);
    }

    @Override
    public void showBulletItem(long id, org.bukkit.World world, org.bukkit.util.Vector at, ItemStack item,
                               org.joml.Quaternionf turn, double radius) {
        GunStack s = data.get(item);
        bulletEvents.add("show " + id + " gun:" + (s == null ? "?" : s.typeId()));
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
    public void showBullet(long id, org.bukkit.World world, org.bukkit.util.Vector at, org.bukkit.util.Vector motion,
                           String item, tw.sunlittown.turrets.platform.ProjectileLook look) {
        bulletWay.add(at.clone());
        bulletEvents.add("show " + id + " " + item + (look == null ? "" : " as " + look));
    }

    @Override
    public void moveBullet(long id, org.bukkit.util.Vector to) {
        bulletWay.add(to.clone());
        bulletEvents.add("move " + id);
    }

    @Override
    public void burnBullet(long id) {
        bulletEvents.add("burn " + id);
    }

    /** Every turn a thrown weapon was shown in. */
    public final List<org.joml.Quaternionf> bulletTurns = new ArrayList<>();

    @Override
    public void turnBullet(long id, org.joml.Quaternionf turn) {
        bulletTurns.add(turn);
    }

    @Override
    public void hideBullet(long id) {
        bulletEvents.add("hide " + id);
    }

    // ------------------------------------------------------------------ the other weapons

    /** What bullets and blasts reach besides {@link #entities} (set by the guns: drone bodies). */
    public java.util.function.Predicate<org.bukkit.entity.Entity> alsoHit = e -> false;
    /** Effects given: "name effect ticks amplifier". */
    public final List<String> effects = new ArrayList<>();
    /** Health healed per player. */
    public final Map<UUID, Double> healed = new HashMap<>();

    @Override
    public void alsoHit(java.util.function.Predicate<org.bukkit.entity.Entity> alsoHit) {
        this.alsoHit = alsoHit;
    }

    /** What a shooter's bullets fly through (set by the guns: their own drone bodies), as the real tracer does. */
    public java.util.function.BiPredicate<org.bukkit.entity.Entity, UUID> passThrough = (e, shooter) -> false;

    @Override
    public void passThrough(java.util.function.BiPredicate<org.bukkit.entity.Entity, UUID> passes) {
        this.passThrough = passes;
    }

    @Override
    public boolean addEffect(org.bukkit.entity.LivingEntity e, String effect, int ticks, int amplifier) {
        effects.add((e.getName() != null ? e.getName() : String.valueOf(e.getType())) + " " + effect + " " + ticks + " " + amplifier);
        return true;
    }

    /** Mobs kept where they are now. */
    public final List<org.bukkit.entity.Mob> held = new ArrayList<>();

    @Override
    public Runnable holdStill(org.bukkit.entity.Mob mob) {
        held.add(mob);
        return () -> held.remove(mob);
    }

    @Override
    public double heal(Player p, double amount) {
        double room = Math.max(0, 20 - p.getHealth());
        double done = Math.min(room, amount);
        healed.merge(p.getUniqueId(), done, Double::sum);
        return done;
    }

    @Override
    public boolean fullHealth(Player p) {
        return p.getHealth() >= 20;
    }
}
