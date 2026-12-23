package tw.sunlittown.turrets.platform;

import net.kyori.adventure.text.Component;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** A drone's head in a menu: its own skin, or without one the pack's model for the type. */
class DroneIconTest {

    private final Icons icons = mock(Icons.class, CALLS_REAL_METHODS);
    private final ItemStack head = mock(ItemStack.class);
    private final ItemStack modelled = mock(ItemStack.class);

    private ItemStack drone(String texture) {
        doReturn(head).when(icons).textured(any(), any(), any(), any(), anyBoolean());
        doReturn(modelled).when(icons).gear(head, "drone/laser", null);
        return icons.drone("laser", texture, "PLAYER_HEAD", Component.text("Laser"), List.of(), false);
    }

    @Test
    void aHeadWithoutASkinGetsThePacksModel() {
        assertSame(modelled, drone(""));
    }

    @Test
    void aSkinOfItsOwnIsKept() {
        assertSame(head, drone("https://textures.minecraft.net/texture/abc"));
        verify(icons, never()).gear(any(), any(), any());
    }
}
