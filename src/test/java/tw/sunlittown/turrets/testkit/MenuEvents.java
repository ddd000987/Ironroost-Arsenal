package tw.sunlittown.turrets.testkit;

import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.DragType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import tw.sunlittown.turrets.listener.TurretListener;
import tw.sunlittown.turrets.menu.MenuHolder;
import tw.sunlittown.turrets.menu.MenuView;

import java.util.Set;

import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Sends the menu a player has open the clicks and drags the server would, through the listener. Raw slots are the
 * menu's; the player's own inventory is below it.
 */
public final class MenuEvents {

    private final FakePlatform platform;
    private final TurretListener listener;
    private final Mocks.TestPlayer player;

    public MenuEvents(FakePlatform platform, TurretListener listener, Mocks.TestPlayer player) {
        this.platform = platform;
        this.listener = listener;
        this.player = player;
    }

    public MenuView view() {
        return platform.openMenus.get(player.player);
    }

    private InventoryView window(MenuView view) {
        Inventory top = mock(Inventory.class);
        when(top.getHolder(false)).thenReturn(new MenuHolder(view));
        InventoryView window = mock(InventoryView.class);
        when(window.getTopInventory()).thenReturn(top);
        return window;
    }

    /** A click on a slot of the menu; true if it was cancelled. */
    public boolean click(int slot, ClickType type) {
        return click(slot, -1, type, InventoryAction.NOTHING);
    }

    /** A click on a slot of the player's own inventory while the menu is open; true if it was cancelled. */
    public boolean clickOwn(int inventorySlot, ClickType type) {
        return clickOwn(inventorySlot, type, InventoryAction.NOTHING);
    }

    public boolean clickOwn(int inventorySlot, ClickType type, InventoryAction action) {
        return click(view().size() + inventorySlot, inventorySlot, type, action);
    }

    private boolean click(int raw, int inventorySlot, ClickType type, InventoryAction action) {
        InventoryView window = window(view());
        Inventory clicked = inventorySlot < 0 ? window.getTopInventory() : player.player.getInventory();
        InventoryClickEvent e = mock(InventoryClickEvent.class);
        when(e.getView()).thenReturn(window);
        when(e.getWhoClicked()).thenReturn(player.player);
        when(e.getRawSlot()).thenReturn(raw);
        when(e.getSlot()).thenReturn(inventorySlot < 0 ? raw : inventorySlot);
        when(e.getClickedInventory()).thenReturn(clicked);
        when(e.getClick()).thenReturn(type);
        when(e.getAction()).thenReturn(action);
        when(e.isRightClick()).thenReturn(type.isRightClick());
        when(e.isShiftClick()).thenReturn(type.isShiftClick());
        boolean[] cancelled = {false};
        doAnswer(i -> cancelled[0] = i.getArgument(0)).when(e).setCancelled(anyBoolean());
        listener.onMenuClick(e);
        return cancelled[0];
    }

    /** A drag of the cursor's item over these raw slots; true if it was cancelled. */
    public boolean drag(DragType type, Integer... rawSlots) {
        InventoryView window = window(view());
        InventoryDragEvent e = mock(InventoryDragEvent.class);
        when(e.getView()).thenReturn(window);
        when(e.getWhoClicked()).thenReturn(player.player);
        when(e.getRawSlots()).thenReturn(Set.of(rawSlots));
        when(e.getType()).thenReturn(type);
        boolean[] cancelled = {false};
        doAnswer(i -> cancelled[0] = i.getArgument(0)).when(e).setCancelled(anyBoolean());
        listener.onMenuDrag(e);
        return cancelled[0];
    }
}
