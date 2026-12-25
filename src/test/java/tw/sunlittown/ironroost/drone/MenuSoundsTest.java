package tw.sunlittown.ironroost.drone;

import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.inventory.Inventory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.sound.MenuSounds;
import tw.sunlittown.ironroost.gun.pack.PackSoundRouter;
import tw.sunlittown.turrets.listener.TurretListener;
import tw.sunlittown.turrets.menu.Button;
import tw.sunlittown.turrets.menu.MenuClick;
import tw.sunlittown.turrets.menu.MenuHolder;
import tw.sunlittown.turrets.menu.MenuView;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** One click in a menu makes one sound: that of what it did, else that of the button. */
class MenuSoundsTest {

    @TempDir
    Path dir;

    DroneWorld w;
    Mocks.TestPlayer p;
    PackSoundRouter router;
    final List<String> heard = new java.util.ArrayList<>();

    @BeforeEach
    void setUp() {
        w = new DroneWorld(dir);
        p = w.join("Pilot");
        router = mock(PackSoundRouter.class);
        when(router.hasPack(p.player)).thenReturn(true);
        doAnswer(i -> heard.add(((PackSoundRouter.Cue) i.<List<?>>getArgument(2).getFirst()).name()))
                .when(router).play(any(), org.mockito.ArgumentMatchers.<List<PackSoundRouter.Cue>>any(), any());
        doAnswer(i -> heard.add(i.getArgument(1))).when(p.player)
                .playSound(any(org.bukkit.Location.class), anyString(), anyFloat(), anyFloat());
        sounds().router(router);
    }

    private MenuSounds sounds() {
        return w.core.turrets().menus().sounds();
    }

    private String click(int slot, boolean right) {
        heard.clear();
        MenuView v = w.platform.openMenus.get(p.player);
        sounds().click(new MenuClick(p.player, v, slot, right, false), v.at(slot));
        return String.join(",", heard).replace("ironroost:", "");
    }

    @Test
    void buttonsSoundLikeWhatTheyAre() {
        w.unlock(p);
        w.drones().menus().openMain(p.player);
        assertEquals("menu.click", click(10, true), "to the drone's page");
        assertEquals("", click(4, false), "only shows something");
        assertEquals("drone.out", click(10, false), "no click on top of it");
        assertEquals("drone.away", click(10, false));
        assertEquals("drones", w.platform.openMenus.get(p.player).page());
        assertEquals("menu.back", click(45, false));
    }

    @Test
    void aMenuIsHeardWhenItOpensAndClosesButNotFromPageToPage() {
        w.unlock(p);
        w.drones().menus().openMain(p.player);
        assertEquals(List.of("ironroost:menu.open"), heard);
        assertEquals("menu.click", click(10, true), "another page is no opening");
        heard.clear();
        close(InventoryCloseEvent.Reason.OPEN_NEW);
        close(InventoryCloseEvent.Reason.PLUGIN);
        assertEquals(List.of(), heard);
        close(InventoryCloseEvent.Reason.PLAYER);
        assertEquals(List.of("ironroost:menu.close"), heard);
    }

    @Test
    void aButtonThatClosesTheMenuSoundsLikeThat() {
        w.unlock(p);
        w.drones().menus().openMain(p.player);
        heard.clear();
        MenuView v = w.platform.openMenus.get(p.player);
        sounds().click(new MenuClick(p.player, v, 45, false, false),
                Button.back(null, c -> w.core.turrets().menus().platformClose(c.player())));
        assertEquals(List.of("ironroost:menu.close"), heard);
    }

    private void close(InventoryCloseEvent.Reason reason) {
        Inventory top = mock(Inventory.class);
        when(top.getHolder(false)).thenReturn(new MenuHolder(w.platform.openMenus.get(p.player)));
        InventoryCloseEvent e = mock(InventoryCloseEvent.class);
        when(e.getReason()).thenReturn(reason);
        when(e.getPlayer()).thenReturn(p.player);
        when(e.getInventory()).thenReturn(top);
        new TurretListener(w.core.turrets()).onMenuClose(e);
    }

    @Test
    void switchesGoUpAndDown() {
        w.unlock(p);
        w.drones().menus().openDrone(p.player, "machine_gun");
        int slot = -1; // attack monsters: on or off
        MenuView v = w.platform.openMenus.get(p.player);
        for (int i = 27; i < 36; i++) {
            if ("on".equals(v.state(i))) {
                slot = i;
                break;
            }
        }
        assertTrue(slot >= 0, "something is on");
        assertEquals("menu.off", click(slot, false));
        assertEquals("menu.on", click(slot, false));
    }

    @Test
    void buyingRingsTheTillAndTooLittleMoneyIsRefused() {
        w.platform.wallet.set(p.player, 200);
        w.drones().menus().openShop(p.player);
        assertEquals("menu.purchase", click(10, false));
        w.platform.wallet.set(p.player, 0);
        w.drones().menus().openShop(p.player);
        assertEquals("menu.refused", click(11, false));
    }

    @Test
    void aDroneThatComesAlongWithAPlayerWhoArrivesIsSilent() {
        w.unlock(p);
        w.summon(p);
        assertEquals(List.of("ironroost:drone.out"), heard);
        w.drones().deactivate(p.player);
        assertEquals("ironroost:drone.away", heard.getLast());
        heard.clear();
        w.drones().ownerMoved(p.player);
        assertEquals(List.of(), heard);
    }

    @Test
    void withoutThePackVanillaSoundsAndEachPartCanBeSwitchedOff() {
        when(router.hasPack(p.player)).thenReturn(false);
        w.unlock(p);
        w.drones().menus().openMain(p.player);
        assertEquals("minecraft:ui.button.click", click(10, true));
        w.edit("config.yml", "  menu:\n    enabled: true", "  menu:\n    enabled: false");
        w.drones().menus().openMain(p.player);
        assertEquals("", click(10, true));
        w.platform.wallet.set(p.player, 2000);
        w.drones().menus().openShop(p.player);
        assertTrue(click(11, false).contains("experience_orb"), heard.toString());
    }
}
