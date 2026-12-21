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
        if (i == null || !data.containsKey(i)) {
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
}
