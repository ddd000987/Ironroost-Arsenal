package tw.sunlittown.ironroost.gun;

import org.bukkit.Material;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.*;

/** A bullet's armour wear leaves an elytra alone, as the game does. */
class BukkitGunPortArmorWearTest {

    @Test
    void anElytraIsNotWornDownByABullet() {
        ItemStack elytra = mock(ItemStack.class);
        when(elytra.getType()).thenReturn(Material.ELYTRA);
        EntityEquipment equipment = mock(EntityEquipment.class);
        when(equipment.getItem(EquipmentSlot.CHEST)).thenReturn(elytra);
        LivingEntity target = mock(LivingEntity.class);
        when(target.getEquipment()).thenReturn(equipment);

        mock(BukkitGunPort.class, CALLS_REAL_METHODS).wearArmor(target, "CHEST", 3, 0);

        verify(elytra, never()).getItemMeta();
        verify(equipment, never()).setItem(any(), any());
    }
}
