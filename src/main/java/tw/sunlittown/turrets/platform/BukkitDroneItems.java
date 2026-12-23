package tw.sunlittown.turrets.platform;

import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import tw.sunlittown.ironroost.drone.DroneItems;

import tw.sunlittown.ironroost.gun.ModelMode;
import tw.sunlittown.ironroost.gun.pack.InventoryArt;
import java.util.function.Supplier;
import java.util.List;
import java.util.Locale;

/** The drone controller on a real server: any item carrying the plugin's {@code drone_controller} mark. */
public final class BukkitDroneItems implements DroneItems {

    public static final String CONTROLLER_KEY = "drone_controller";

    private final NamespacedKey key;

    private final Supplier<ModelMode> artMode;

    public BukkitDroneItems(JavaPlugin plugin) {
        this(plugin, () -> ModelMode.CUSTOM_MODEL_DATA);
    }

    BukkitDroneItems(JavaPlugin plugin, Supplier<ModelMode> artMode) {
        this.artMode = artMode;
        this.key = new NamespacedKey(plugin, CONTROLLER_KEY);
    }

    @Override
    public ItemStack controller(String material, Component name, List<Component> lore) {
        Material m = Material.matchMaterial(material == null ? "" : material.toUpperCase(Locale.ROOT));
        ItemStack item = ItemStack.of(m == null || !m.isItem() ? Material.GOLDEN_AXE : m);
        ItemMeta meta = item.getItemMeta();
        InventoryArt.apply(meta, artMode.get(), "controller", item.getType());
        meta.displayName(name);
        meta.lore(lore);
        meta.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    @Override
    public boolean isController(ItemStack item) {
        return item != null && !item.isEmpty() && item.getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    @Override
    public ItemStack held(Player player, boolean offHand) {
        return offHand ? player.getInventory().getItemInOffHand() : player.getInventory().getItemInMainHand();
    }

    @Override
    public void wear(Player player, boolean offHand, int amount) {
        if (amount <= 0) {
            return;
        }
        ItemStack item = held(player, offHand);
        if (!isController(item) || !(item.getItemMeta() instanceof Damageable) || item.getType().getMaxDurability() <= 0) {
            return;
        }
        player.damageItemStack(offHand ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND, amount);
    }
}
