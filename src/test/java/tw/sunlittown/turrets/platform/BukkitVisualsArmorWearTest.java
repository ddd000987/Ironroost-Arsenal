package tw.sunlittown.turrets.platform;

import org.bukkit.Material;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.*;

/** Which equipped pieces a turret's hit wears down. */
class BukkitVisualsArmorWearTest {

    private static ItemStack item(Material type) {
        ItemStack item = mock(ItemStack.class);
        when(item.getType()).thenReturn(type);
        return item;
    }

    @Test
    void armourWearsAndAnElytraDoesNot() {
        JavaPlugin plugin = mock(JavaPlugin.class);
        when(plugin.namespace()).thenReturn("ironroost");
        when(plugin.getName()).thenReturn("Ironroost-Arsenal");
        ItemStack helmet = item(Material.IRON_HELMET);
        ItemStack elytra = item(Material.ELYTRA);
        EntityEquipment equipment = mock(EntityEquipment.class);
        when(equipment.getItem(EquipmentSlot.HEAD)).thenReturn(helmet);
        when(equipment.getItem(EquipmentSlot.CHEST)).thenReturn(elytra);
        LivingEntity target = mock(LivingEntity.class);
        when(target.getEquipment()).thenReturn(equipment);

        new BukkitVisuals(plugin).damageArmor(target, 3);

        verify(target).damageItemStack(EquipmentSlot.HEAD, 3);
        verify(target, never()).damageItemStack(eq(EquipmentSlot.CHEST), anyInt());
    }
}
