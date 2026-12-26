package tw.sunlittown.ironroost.shop;

import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.ConsoleCommandSender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.ironroost.command.IronroostCommand;
import tw.sunlittown.turrets.command.TurretCommand;
import tw.sunlittown.turrets.menu.Button;
import tw.sunlittown.turrets.menu.MenuClick;
import tw.sunlittown.turrets.menu.MenuView;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The one shop: its four tabs, the turret page's purchases, and {@code /ars shop}. */
class ShopTest {

    static final List<String> PAGES = List.of("gun-shop", "turret-shop", "drone-shop", "ammo-shop");

    @TempDir
    Path dir;

    FakePlatform platform;
    IronroostCore core;
    IronroostCommand cmd;
    Mocks.TestPlayer ann;
    final Command command = mock(Command.class);

    @BeforeEach
    void setUp() {
        platform = new FakePlatform(dir);
        core = new IronroostCore(platform, new SplittableRandom(1));
        core.start();
        cmd = new IronroostCommand(core, new TurretCommand(core.turrets()));
        ann = Mocks.player(platform, "Ann");
        core.playerJoined(ann.id);
        core.guns().playerJoined(ann.player);
        platform.wallet.set(ann.player, 1000);
    }

    @AfterEach
    void stop() {
        core.stop();
    }

    void run(String line) {
        cmd.onCommand(ann.player, command, "ars", line.split(" "));
    }

    MenuView open() {
        return platform.openMenus.get(ann.player);
    }

    void click(int slot) {
        MenuView v = open();
        Button b = v.at(slot);
        assertNotNull(b, "a button at " + slot + " of " + v.page());
        b.click(new MenuClick(ann.player, v, slot, false, false));
    }

    FakePlatform.Icon icon(int slot) {
        return platform.icons.get(open().at(slot).icon());
    }

    double balance() {
        return platform.wallet.balance(ann.player);
    }

    void edit(String file, String from, String to) throws IOException {
        Path f = dir.resolve(file);
        String text = Files.readString(f).replace("\r\n", "\n");
        assertTrue(text.contains(from), file + " has " + from);
        Files.writeString(f, text.replace(from, to));
    }

    void reload() {
        core.turrets().reload();
    }

    TurretShop.Answer buy(String type) {
        return core.turretShop().buy(ann.player, type);
    }

    void assertNothingSold() {
        assertEquals(1000, balance(), 1e-9, "nothing was paid");
        assertTrue(ann.received.isEmpty(), "nothing was given");
    }

    // ------------------------------------------------------------------ buying turrets

    @Test
    void aClickBuysOneTurretAndPaysOnce() {
        run("shop turrets");
        assertEquals("turret-shop", open().page());
        click(10);
        assertEquals(1, ann.received.size());
        String type = platform.itemTypes.get(ann.received.getFirst());
        assertNotNull(type, "a turret item");
        assertEquals(1, platform.itemAmounts.get(ann.received.getFirst()));
        double price = core.turrets().types().get(type).section().getDouble("shop.cost.money");
        assertTrue(price > 0);
        assertEquals(1000 - price, balance(), 1e-9);
        assertEquals("turret-shop", open().page(), "the page stays open");
    }

    @Test
    void aTurretThatCannotBeMadeIsPaidBack() {
        platform.failTurretItems = true;
        TurretShop.Answer a = buy("burst");
        assertEquals("failed", a.key());
        assertFalse(a.ok());
        assertNothingSold();
    }

    @Test
    void thePermissionFollowsTheGunShopsRule() {
        ann.denied.add("ironroost.arsenal.turret.shop.burst");
        assertEquals("no-permission", buy("burst").key(), "denying a type wins over shop.all");
        assertNothingSold();
        ann.denied.clear();
        ann.permissions.remove("ironroost.arsenal.turret.shop.all");
        assertEquals("no-permission", buy("burst").key());
        assertNothingSold();
        run("shop turrets");
        assertEquals("Nothing for sale", icon(10).name());
        click(10);
        assertNothingSold();
        ann.permissions.add("ironroost.arsenal.turret.shop.burst");
        assertTrue(buy("burst").ok(), "the type's own permission is enough");
    }

    @Test
    void aPlayerWhoCannotAffordPaysNothing() {
        platform.wallet.set(ann.player, 10);
        assertEquals("cant-afford", buy("burst").key());
        assertEquals(10, balance(), 1e-9);
        assertTrue(ann.received.isEmpty());
    }

    @Test
    void turretsNotForSaleAreNotSold() throws IOException {
        assertEquals("unknown", buy("mg_example").key(), "a disabled type");
        assertEquals("unknown", buy("nothing").key());
        edit("turrets/burst.yml", "  # false = this type isn't sold\n  enabled: true", "  enabled: false");
        reload();
        assertEquals("not-sold", buy("burst").key());
        assertFalse(core.turretShop().offers().containsKey("burst"));
        Path siege = dir.resolve("turrets/siege.yml");
        Files.writeString(siege, Files.readString(siege).replace("\r\n", "\n")
                .replaceAll("(?m)^shop:\\n(  .*\\n)+", ""));
        reload();
        assertFalse(core.turretShop().offers().containsKey("siege"), "no shop: section");
        assertNothingSold();
    }

    @Test
    void aPriceThatCannotBeReadCannotBePaid() throws IOException {
        for (String bad : List.of("cost: 150", "cost: {gems: 3}")) {
            Path f = dir.resolve("turrets/burst.yml");
            String text = Files.readString(f).replace("\r\n", "\n");
            Files.writeString(f, text.replaceAll("(?m)^shop:\\n(  .*\\n)+", "shop:\n  enabled: true\n  " + bad + "\n"));
            reload();
            assertEquals("payment-unavailable", buy("burst").key(), bad);
            assertNothingSold();
        }
    }

    @Test
    void moneyWithoutAnEconomyCannotBePaid() throws IOException {
        edit("config.yml", "enabled: auto", "enabled: false"); // no vouchers either
        platform.wallet.active = false;
        assertEquals("payment-unavailable", buy("burst").key());
        assertTrue(ann.received.isEmpty());
        assertTrue(core.turrets().reload().stream().anyMatch(l -> l.contains("turret prices in money")));
    }

    @Test
    void aTurretThatDoesNotFitIsDroppedAtThePlayerAndPaidOnce() {
        World world = mock(World.class);
        when(ann.player.getWorld()).thenReturn(world);
        ann.inventoryFull = true;
        assertTrue(buy("burst").ok());
        verify(world).dropItem(any(), any());
        assertEquals(1000 - core.turrets().types().get("burst").section().getDouble("shop.cost.money"), balance(), 1e-9);
    }

    // ------------------------------------------------------------------ the tabs

    @Test
    void everyPageHasTheFourTabsTheOpenOneIsMarkedAndBackGoesHome() {
        List<String> materials = List.of("IRON_HOE", "DISPENSER", "ELYTRA", "GUNPOWDER");
        List<String> words = List.of("guns", "turrets", "drones", "ammo");
        for (int i = 0; i < 4; i++) {
            run("shop " + words.get(i));
            assertEquals(PAGES.get(i), open().page());
            for (int t = 0; t < 4; t++) {
                assertEquals(materials.get(t), icon(1 + 2 * t).material(), PAGES.get(i));
                assertEquals(t == i ? 1.0 : null, platform.bars.get(open().at(1 + 2 * t).icon()), "only the open tab has a line on " + PAGES.get(i));
            }
            for (int t = 0; t < 4; t++) {
                click(1 + 2 * t);
                assertEquals(PAGES.get(t), open().page(), "the tab opens its page");
                run("shop " + words.get(i));
            }
            click(45);
            assertEquals("home", open().page(), "back from " + PAGES.get(i));
        }
    }

    @Test
    void theTabsOfSwitchedOffFeaturesAreHidden() throws IOException {
        edit("config.yml", "guns:\n  # false = guns can't be used or given on this server (gun items stay as they are and work again when switched back on)\n  enabled: true",
                "guns:\n  enabled: false");
        reload();
        run("shop");
        assertEquals("turret-shop", open().page(), "the first tab there is");
        assertNull(open().at(1), "no guns tab");
        assertNotNull(open().at(3));
        assertNotNull(open().at(5));
        assertNotNull(open().at(7));
        run("shop guns");
        assertEquals("turret-shop", open().page());

        edit("config.yml", "drones:\n  # false = drones can't be summoned on this server (players keep their drones, ammo and levels for other servers)\n  enabled: true",
                "drones:\n  enabled: false");
        reload();
        run("shop drones");
        assertEquals("turret-shop", open().page());
        assertNull(open().at(5), "no drones tab");
        click(45);
        assertEquals("home", open().page());
        click(14);
        assertEquals("turret-shop", open().page(), "the first page's shop button does the same");
    }

    @Test
    void ammoIsSoldWhileGunsAreSwitchedOff() throws IOException {
        edit("config.yml", "guns:\n  # false = guns can't be used or given on this server (gun items stay as they are and work again when switched back on)\n  enabled: true",
                "guns:\n  enabled: false");
        reload();
        run("shop ammo");
        assertEquals("ammo-shop", open().page());
        click(10);
        assertTrue(balance() < 1000, "paid");
        assertFalse(platform.receivedTotals(ann).isEmpty(), "and got the ammo");
        double after = balance();
        ann.denied.add("ironroost.arsenal.shop.tab.ammo");
        assertEquals("no-permission", core.guns().shop().buyAmmo(ann.player, "rifle-round").key(),
                "buying ammo still needs ironroost.arsenal.shop.tab.ammo");
        assertEquals(after, balance(), 1e-9);
    }

    // ------------------------------------------------------------------ the home page and /ars shop

    @Test
    void theHomePageHasOneWayIntoEachThing() {
        cmd.onCommand(ann.player, command, "ars", new String[0]);
        assertEquals("home", open().page());
        for (int slot = 0; slot < 27; slot++) {
            boolean used = slot == 10 || slot == 12 || slot == 14 || slot == 16;
            MenuView v = open();
            if (used) {
                assertNotNull(v.at(slot), "a button at " + slot);
            } else {
                assertNull(v.at(slot), "nothing at " + slot);
            }
        }
        click(14);
        assertEquals("gun-shop", open().page(), "the shop opens on its first tab");
    }

    @Test
    void irShopTakesATabAndTheOlderCommandsOpenTheirTab() {
        for (String[] c : new String[][] {{"shop", "gun-shop"}, {"shop guns", "gun-shop"}, {"shop turrets", "turret-shop"},
                {"shop DRONES", "drone-shop"}, {"shop ammo", "ammo-shop"}, {"shop nonsense", "gun-shop"},
                {"gun shop", "gun-shop"}, {"drone shop", "drone-shop"}}) {
            platform.openMenus.remove(ann.player);
            run(c[0]);
            assertEquals(c[1], open().page(), "/ars " + c[0]);
        }
        assertEquals(List.of("guns", "turrets", "drones", "ammo"),
                cmd.onTabComplete(ann.player, command, "ars", new String[] {"shop", ""}));
        assertEquals(List.of("turrets"), cmd.onTabComplete(ann.player, command, "ars", new String[] {"shop", "t"}));
        ConsoleCommandSender console = mock(ConsoleCommandSender.class);
        cmd.onCommand(console, command, "ars", new String[] {"shop"});
        var said = org.mockito.ArgumentCaptor.forClass(net.kyori.adventure.text.Component.class);
        verify(console).sendMessage(said.capture());
        assertTrue(tw.sunlittown.turrets.config.Lang.plain(said.getValue()).contains("Only players"));
    }
}
