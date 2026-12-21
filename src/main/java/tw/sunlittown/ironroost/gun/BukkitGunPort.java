package tw.sunlittown.ironroost.gun;

import io.papermc.paper.persistence.PersistentDataContainerView;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The guns' {@link GunPort} on a real server: gun items carry their {@link GunItemData} in the item's persistent data
 * under the {@code ironroost} namespace, and their model as plan 6.6 says. Main thread only.
 */
public final class BukkitGunPort implements GunPort {

    @Override
    public Optional<GunStack> held(Player p, Hand hand) {
        return at(p, slot(p, hand));
    }

    @Override
    public int slot(Player p, Hand hand) {
        return hand == Hand.OFF ? OFF_HAND_SLOT : p.getInventory().getHeldItemSlot();
    }

    @Override
    public Optional<GunStack> at(Player p, int slot) {
        ItemStack item = item(p.getInventory(), slot);
        Optional<GunItemData.Read> read = read(item);
        if (read.isEmpty()) {
            return Optional.empty();
        }
        if (read.get().repaired()) {
            rewrite(item, read.get().stack()); // a missing id must not come out new on every look
        }
        return Optional.of(read.get().stack());
    }

    private static ItemStack item(PlayerInventory inv, int slot) {
        return slot < 0 || slot >= inv.getSize() ? null : inv.getItem(slot);
    }

    @Override
    public boolean write(Player p, int slot, GunStack stack) {
        ItemStack item = item(p.getInventory(), slot);
        if (read(item).isEmpty()) {
            return false;
        }
        rewrite(item, stack);
        return true;
    }

    @Override
    public boolean writeBack(Player p, GunStack stack) {
        PlayerInventory inv = p.getInventory();
        int held = inv.getHeldItemSlot();
        if (writeIfSame(inv, held, stack) || writeIfSame(inv, OFF_HAND_SLOT, stack)) {
            return true;
        }
        for (int slot = 0; slot < inv.getSize(); slot++) {
            if (slot != held && slot != OFF_HAND_SLOT && writeIfSame(inv, slot, stack)) {
                return true;
            }
        }
        return false;
    }

    private boolean writeIfSame(PlayerInventory inv, int slot, GunStack stack) {
        ItemStack item = item(inv, slot);
        Optional<GunItemData.Read> read = read(item);
        if (read.isEmpty() || !read.get().stack().gunId().equals(stack.gunId())) {
            return false;
        }
        if (!read.get().stack().equals(stack)) {
            rewrite(item, stack);
        }
        return true;
    }

    @Override
    public void rotateView(Player p, float yaw, float pitchUp) {
        ViewRotation.turn(p, yaw, pitchUp);
    }

    @Override
    public void setZoom(Player p, double level) {
        // G04: attribute zoom by default, PacketEvents when installed (plan 6.4)
    }

    @Override
    public ItemStack create(GunStack stack, GunLook look) {
        Material m = Material.matchMaterial(look.material() == null ? "" : look.material().toUpperCase(Locale.ROOT));
        ItemStack item = ItemStack.of(m == null || !m.isItem() || m.isAir() ? Material.FEATHER : m);
        item.editMeta(meta -> {
            decorate(meta, look);
            GunItemData.write(new Store(meta.getPersistentDataContainer()), stack);
        });
        return item;
    }

    /** Puts a gun's look on an item's meta: name, description, one per stack, and its model (plan 6.6). */
    static void decorate(ItemMeta meta, GunLook look) {
        meta.displayName(look.name());
        meta.lore(look.lore().isEmpty() ? null : look.lore());
        meta.setMaxStackSize(1);
        if (look.model() == null || look.model().isEmpty()) {
            return;
        }
        if (look.modelMode() == ModelMode.ITEM_MODEL) {
            meta.setItemModel(new NamespacedKey(ModelMode.NAMESPACE, ModelMode.itemModelPath(look.model())));
        } else {
            CustomModelDataComponent cmd = meta.getCustomModelDataComponent();
            cmd.setStrings(List.of(ModelMode.customModelData(look.model())));
            meta.setCustomModelDataComponent(cmd);
        }
    }

    @Override
    public Optional<GunItemData.Read> read(ItemStack item) {
        if (item == null || item.isEmpty()) {
            return Optional.empty();
        }
        return Optional.ofNullable(GunItemData.read(new Store(item.getPersistentDataContainer())));
    }

    @Override
    public void rewrite(ItemStack item, GunStack stack) {
        item.editMeta(meta -> GunItemData.write(new Store(meta.getPersistentDataContainer()), stack));
    }

    @Override
    public void give(Player p, ItemStack item) {
        for (ItemStack left : p.getInventory().addItem(item).values()) {
            p.getWorld().dropItemNaturally(p.getLocation(), left);
        }
    }

    @Override
    public Motion motion(Player p) {
        Location at = p.getLocation();
        boolean swimming = false;
        if (!p.isInsideVehicle()) {
            Block eye = p.getEyeLocation().getBlock();
            swimming = p.isSwimming() || eye.isLiquid() || eye.getBlockData() instanceof Waterlogged w && w.isWaterlogged();
        }
        Block feet = at.getBlock();
        Block below = feet.getRelative(BlockFace.DOWN);
        boolean airborne = !feet.isLiquid() && !below.isLiquid() && !feet.isCollidable() && !below.isCollidable();
        return new Motion(at.getX(), at.getY(), at.getZ(), swimming, airborne);
    }

    /** {@link GunItemData}'s values in an item's persistent data (read-only when given a view). */
    static final class Store implements GunItemData.Store {
        private final PersistentDataContainerView view;

        Store(PersistentDataContainerView view) {
            this.view = view;
        }

        private static NamespacedKey key(String k) {
            return new NamespacedKey(ModelMode.NAMESPACE, k);
        }

        public String getString(String k) {
            return view.has(key(k), PersistentDataType.STRING) ? view.get(key(k), PersistentDataType.STRING) : null;
        }

        public Integer getInt(String k) {
            return view.has(key(k), PersistentDataType.INTEGER) ? view.get(key(k), PersistentDataType.INTEGER) : null;
        }

        public void setString(String k, String value) {
            ((PersistentDataContainer) view).set(key(k), PersistentDataType.STRING, value);
        }

        public void setInt(String k, int value) {
            ((PersistentDataContainer) view).set(key(k), PersistentDataType.INTEGER, value);
        }
    }
}
