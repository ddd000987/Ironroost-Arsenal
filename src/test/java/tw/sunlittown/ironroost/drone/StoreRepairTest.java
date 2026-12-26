package tw.sunlittown.ironroost.drone;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.api.event.RepairEvent;
import tw.sunlittown.turrets.menu.MenuClick;
import tw.sunlittown.turrets.menu.MenuView;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Repairing a broken drone is part of the shop's drones tab: with open-anywhere false it needs a store. */
class StoreRepairTest {

    @TempDir
    Path dir;
    private DroneWorld w;
    private Mocks.TestPlayer pilot;

    @BeforeEach
    void setUp() {
        w = new DroneWorld(dir);
        pilot = w.join("Pilot");
        w.platform.wallet.set(pilot.player, 100_000);
    }

    @AfterEach
    void stop() {
        w.core.stop();
    }

    private MenuView open() {
        return w.platform.openMenus.get(pilot.player);
    }

    private void click(MenuView v, int slot) {
        assertNotNull(v.at(slot), "a button at " + slot + " of " + v.page());
        v.at(slot).click(new MenuClick(pilot.player, v, slot, false, false));
    }

    /** The pilot's drone breaks down and they carry it, in slot 3. */
    private DroneItems.Mark broken() {
        w.unlock(pilot);
        w.drones().hits().destroy(w.drones().player(pilot.id), w.summon(pilot));
        w.ticks(40);
        LooseDrones.Lying l = w.drones().loose().all().iterator().next();
        w.drones().bodyClicked(new DroneBodies.Tag(l.record.unitId(), LooseDrones.GENERATION, l.spot.by()), pilot.player);
        w.platform.setItem(pilot.player, 3, pilot.received.getLast());
        return w.drones().loose().carried(pilot.player).get(3);
    }

    @Test
    void aBrokenDroneIsOnlyRepairedInAStore() {
        DroneItems.Mark mark = broken();
        w.core.drones().menus().openShop(pilot.player);
        click(open(), 52);
        MenuView old = open(); // the normal repairs page, left open
        assertEquals("drone-repair", old.page());
        assertEquals(java.util.List.of(), w.edit("config.yml", "open-anywhere: true", "open-anywhere: false").stream()
                .filter(p -> p.contains("shop.") && !p.contains("open-anywhere")).toList());
        w.edit("config.yml", "  stores: {}", "  stores:\n    depot:\n      tabs: [drones]");

        click(old, 10);
        assertEquals("repair.store-only", w.drones().loose().mend(pilot.player, 3, mark.unit(), null, () -> { }).key());
        assertEquals(100_000, w.platform.wallet.balance(pilot.player), 1e-9);
        assertNotNull(w.drones().loose().carried(pilot.player).get(3), "still broken");

        assertTrue(w.core.shopMenus().openStore(pilot.player, "depot"));
        click(open(), 52);
        assertNull(open().at(46), "no home");
        click(open(), 10);
        assertNull(w.drones().loose().carried(pilot.player).get(3), "repaired");
        assertTrue(w.platform.wallet.balance(pilot.player) < 100_000);
        assertEquals("depot", open().context());
        click(open(), 45);
        assertEquals("drone-shop", open().page());
        assertEquals("depot", open().context());
    }

    @Test
    void repairingABrokenDroneCallsAnEventAndIsLogged() throws java.io.IOException {
        w.edit("config.yml", "  purchases: false\n", "  purchases: true\n");
        DroneItems.Mark mark = broken();
        java.util.function.Consumer<org.bukkit.event.Event> stop = e -> {
            if (e instanceof RepairEvent r) {
                r.setCancelled(true);
            }
        };
        w.platform.eventListeners.add(stop);
        assertEquals("repair.cancelled", w.drones().loose().mend(pilot.player, 3, mark.unit(), null, () -> { }).key());
        assertEquals(100_000, w.platform.wallet.balance(pilot.player), 1e-9);
        assertNotNull(w.drones().loose().carried(pilot.player).get(3), "still broken");
        w.platform.eventListeners.remove(stop);

        w.drones().loose().mend(pilot.player, 3, mark.unit(), null, () -> { });
        double paid = 100_000 - w.platform.wallet.balance(pilot.player);
        RepairEvent e = w.platform.events(RepairEvent.class).getLast();
        assertEquals(RepairEvent.Kind.DRONE, e.kind());
        assertEquals("machine_gun", e.type());
        assertEquals(paid, e.price(), 1e-9);
        w.core.turrets().tradeLog().close();
        try (var files = java.nio.file.Files.list(dir.resolve("logs"))) {
            var lines = java.nio.file.Files.readAllLines(files.findFirst().orElseThrow());
            assertEquals(1, lines.size(), lines.toString());
            assertTrue(lines.getFirst().contains("\tdrone-repair\tmachine_gun\t1\t-\tmoney="), lines.getFirst());
        }
    }

    @Test
    void theStoreMustStillSellDrones() {
        DroneItems.Mark mark = broken();
        w.edit("config.yml", "  stores: {}", "  stores:\n    depot:\n      tabs: [drones]");
        pilot.denied.add("ironroost.arsenal.shop.tab.drones");
        assertEquals("repair.no-permission", w.drones().loose().mend(pilot.player, 3, mark.unit(), "depot", () -> { }).key());
        pilot.denied.clear();
        assertEquals("repair.no-permission", w.drones().loose().mend(pilot.player, 3, mark.unit(), "gone", () -> { }).key());
        assertEquals(100_000, w.platform.wallet.balance(pilot.player), 1e-9);
    }
}
