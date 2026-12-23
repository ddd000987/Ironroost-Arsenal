package tw.sunlittown.turrets.platform;

import io.papermc.paper.event.player.PlayerInventorySlotChangeEvent;
import org.bukkit.NamespacedKey;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;
import tw.sunlittown.ironroost.gun.ModelMode;
import tw.sunlittown.ironroost.gun.pack.InventoryArt;

import java.util.function.Supplier;

/** Fill missing artwork on equipment issued before the inventory pack was installed. */
public final class InventoryArtListener implements Listener {
    private final NamespacedKey turret;
    private final NamespacedKey ammo;
    private final NamespacedKey controller;
    private final Supplier<ModelMode> mode;

    public InventoryArtListener(org.bukkit.plugin.Plugin plugin, Supplier<ModelMode> mode) {
        turret = new NamespacedKey(plugin, BukkitPlatform.TURRET_TYPE_KEY);
        ammo = new NamespacedKey(plugin, BukkitPlatform.AMMO_KEY);
        controller = new NamespacedKey(plugin, BukkitDroneItems.CONTROLLER_KEY);
        this.mode = mode;
    }

    @EventHandler
    public void join(PlayerJoinEvent event) {
        PlayerInventory inv = event.getPlayer().getInventory();
        for (int slot = 0; slot < inv.getSize(); slot++) {
            refresh(inv, slot);
        }
    }

    @EventHandler
    public void changed(PlayerInventorySlotChangeEvent event) {
        refresh(event.getPlayer().getInventory(), event.getSlot());
    }

    private void refresh(PlayerInventory inv, int slot) {
        if (slot < 0 || slot >= inv.getSize() || mode.get() == null) {
            return;
        }
        ItemStack stack = inv.getItem(slot);
        if (stack == null || stack.isEmpty()) {
            return;
        }
        var marks = stack.getPersistentDataContainer();
        String id;
        if (marks.has(ammo, PersistentDataType.STRING)) {
            id = "ammo/" + marks.get(ammo, PersistentDataType.STRING);
        } else if (marks.has(turret, PersistentDataType.STRING)) {
            id = "turret/" + marks.get(turret, PersistentDataType.STRING);
        } else if (marks.has(controller, PersistentDataType.BYTE)) {
            id = "controller";
        } else {
            return;
        }
        var meta = stack.getItemMeta();
        if (!meta.hasItemModel() && !meta.hasCustomModelDataComponent()
                && InventoryArt.apply(meta, mode.get(), id, stack.getType())) {
            stack.setItemMeta(meta);
            inv.setItem(slot, stack);
        }
    }
}
