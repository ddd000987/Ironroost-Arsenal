package tw.sunlittown.ironroost.shop;

import org.bukkit.command.BlockCommandSender;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.ironroost.command.IronroostCommand;
import tw.sunlittown.turrets.command.TurretCommand;
import tw.sunlittown.turrets.config.Lang;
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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** config.yml {@code shop:} and the shop permissions: tabs, stores, and shopping only at a store. */
class ShopAccessTest {

    static final String STORES = """
              stores:
                gun-store:
                  tabs: [guns, ammo]
                drone-depot:
                  tabs: [drones]
            """.stripTrailing();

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
        platform.wallet.set(ann.player, 100_000);
    }

    @AfterEach
    void stop() {
        core.stop();
    }

    // ------------------------------------------------------------------ helpers

    ShopAccess access() {
        return core.turrets().shopAccess();
    }

    void run(String line) {
        cmd.onCommand(ann.player, command, "ars", line.isEmpty() ? new String[0] : line.split(" "));
    }

    void console(CommandSender sender, String line) {
        cmd.onCommand(sender, command, "ars", line.split(" "));
    }

    List<String> complete(CommandSender s, String... args) {
        return cmd.onTabComplete(s, command, "ars", args);
    }

    List<String> edit(String from, String to) throws IOException {
        Path f = dir.resolve("config.yml");
        String text = Files.readString(f).replace("\r\n", "\n");
        assertTrue(text.contains(from), "config.yml has " + from);
        Files.writeString(f, text.replace(from, to));
        return core.turrets().reload();
    }

    void stores() throws IOException {
        edit("  stores: {}", STORES);
    }

    void onlyStores() throws IOException {
        stores();
        edit("open-anywhere: true", "open-anywhere: false");
    }

    MenuView open() {
        return platform.openMenus.get(ann.player);
    }

    String page() {
        return open() == null ? null : open().page();
    }

    void close() {
        platform.openMenus.remove(ann.player);
    }

    void click(int slot) {
        MenuView v = open();
        Button b = v.at(slot);
        assertNotNull(b, "a button at " + slot + " of " + v.page());
        b.click(new MenuClick(ann.player, v, slot, false, false));
    }

    double balance() {
        return platform.wallet.balance(ann.player);
    }

    String said() {
        return ann.messages.isEmpty() ? "" : ann.lastMessage();
    }

    /** A message as it is sent. */
    String text(String key, Object... ph) {
        CommandSender to = mock(CommandSender.class);
        core.turrets().lang().send(to, key, ph);
        var sent = org.mockito.ArgumentCaptor.forClass(net.kyori.adventure.text.Component.class);
        verify(to).sendMessage(sent.capture());
        return Lang.plain(sent.getValue());
    }

    void assertNothingSold() {
        assertEquals(100_000, balance(), 1e-9, "nothing was paid");
        assertTrue(ann.received.isEmpty(), () -> "nothing was given: " + platform.receivedTotals(ann));
        assertTrue(core.drones().player(ann.id).drones().isEmpty(), "no drone was unlocked");
    }

    /** Which of the tab buttons (guns, turrets, drones, ammo) the open page has. */
    List<Boolean> tabButtons() {
        return List.of(open().at(1) != null, open().at(3) != null, open().at(5) != null, open().at(7) != null);
    }

    /** Every purchase there is, outside a store. */
    void tryToBuyEverything() {
        assertFalse(core.guns().shop().buyGun(ann.player, "rifle").ok());
        assertFalse(core.guns().shop().buyAmmo(ann.player, "rifle-round").ok());
        assertFalse(core.turretShop().buy(ann.player, "burst").ok());
        assertFalse(core.drones().buy(ann.player, "machine_gun").ok());
        assertFalse(core.drones().control().buy(ann.player, null).ok());
    }

    // ------------------------------------------------------------------ defaults and the config

    @Test
    void theDefaultsAreTheWholeShopAnywhere() {
        assertEquals(List.of(), core.turrets().problems().stream().filter(p -> p.contains("shop.")).toList());
        assertTrue(access().stores().isEmpty());
        assertTrue(access().anywhere(ann.player));
        assertEquals(List.of(ShopMenus.Tab.values()), access().tabs(ann.player, null));
        run("shop");
        assertEquals("gun-shop", page());
        assertEquals(List.of(true, true, true, true), tabButtons());
        assertNotNull(open().at(45), "back");
        assertNotNull(open().at(46), "home");
        assertTrue(core.guns().shop().buyGun(ann.player, "pistol").ok());
        assertTrue(core.drones().buy(ann.player, "machine_gun").ok());
        assertTrue(core.drones().control().buy(ann.player, null).ok());
        assertEquals(List.of("guns", "turrets", "drones", "ammo"), complete(ann.player, "shop", ""), "no stores, no open");
    }

    @Test
    void mistakesInTheShopSectionAreReported() throws IOException {
        List<String> problems = edit("    guns: true\n", "    guns: true\n    pets: false\n");
        assertTrue(problems.stream().anyMatch(p -> p.startsWith("config.yml shop.tabs.pets:")), problems.toString());
        problems = edit("  stores: {}", "  stores:\n    Gun-Store:\n      tabs: [guns]\n    all:\n      tabs: [guns]\n"
                + "    empty:\n      tabs: []\n    none:\n      name: x\n    odd:\n      tabs: [guns, hats]");
        for (String at : List.of("shop.stores.Gun-Store:", "shop.stores.all:", "shop.stores.empty.tabs:",
                "shop.stores.none.tabs:", "shop.stores.odd.tabs: 'hats'")) {
            assertTrue(problems.stream().anyMatch(p -> p.startsWith("config.yml " + at)), at + " in " + problems);
        }
        assertEquals(List.of("odd"), List.copyOf(access().stores()), "what is left of a store is kept");
    }

    @Test
    void shoppingOnlyAtStoresWithoutAStoreIsReported() throws IOException {
        List<String> problems = edit("open-anywhere: true", "open-anywhere: false");
        assertTrue(problems.stream().anyMatch(p -> p.startsWith("config.yml shop.open-anywhere")), problems.toString());
        problems = edit("  stores: {}", STORES);
        assertFalse(problems.stream().anyMatch(p -> p.startsWith("config.yml shop.")), problems.toString());
    }

    // ------------------------------------------------------------------ tabs

    @Test
    void aTabSwitchedOffIsGoneForEverybody() throws IOException {
        edit("    guns: true\n    turrets: true\n    drones: true\n    ammo: true",
                "    guns: false\n    turrets: false\n    drones: true\n    ammo: false");
        ann.with("ironroost.arsenal.shop.anywhere");
        run("shop guns");
        assertEquals("drone-shop", page(), "the first tab there is");
        assertEquals(List.of(false, false, true, false), tabButtons());
        assertEquals(List.of("drones"), complete(ann.player, "shop", ""));
        assertEquals("not-sold", core.guns().shop().buyGun(ann.player, "rifle").key());
        assertEquals("not-sold", core.guns().shop().buyAmmo(ann.player, "rifle-round").key());
        assertEquals("not-sold", core.turretShop().buy(ann.player, "burst").key());
        close();
        run("gun shop");
        assertNull(page());
        assertEquals(text("shop.closed"), said());
        assertNothingSold();

        edit("    drones: true", "    drones: false");
        close();
        run("shop");
        assertNull(page(), "no tab at all");
        assertEquals(text("shop.closed"), said());
        run("drone shop");
        assertNull(page());
        run("drone buy machine_gun");
        assertFalse(core.drones().control().buy(ann.player, null).ok());
        assertNothingSold();
        run("");
        assertNull(open().at(14), "no shop button on the first page");
        run("drone menu");
        assertNull(open().at(52), "nor on the drone list");
        run("drone");
        assertEquals("drones", page(), "with no drone and no drone shop, the list");
    }

    @Test
    void thePermissionsCloseTheShopOrOneTab() {
        ann.denied.add("ironroost.arsenal.shop.tab.drones");
        ann.denied.add("ironroost.arsenal.shop.tab.turrets");
        run("shop drones");
        assertEquals("gun-shop", page());
        assertEquals(List.of(true, false, false, true), tabButtons());
        assertEquals(List.of("guns", "ammo"), complete(ann.player, "shop", ""));
        assertEquals("no-permission", core.turretShop().buy(ann.player, "burst").key());
        assertFalse(core.drones().buy(ann.player, "machine_gun").ok());
        assertFalse(core.drones().control().buy(ann.player, null).ok());
        run("drone menu");
        assertNull(open().at(52), "no drone shop button");
        run("");
        click(10); // the turrets' list
        assertEquals("turrets", page());
        assertNull(open().at(52), "no turret shop button");

        ann.denied.add("ironroost.arsenal.shop.use");
        run("");
        assertNull(open().at(14));
        close();
        run("shop");
        assertNull(page());
        assertEquals(text("shop.closed"), said());
        assertEquals(List.of(), complete(ann.player, "shop", ""));
        assertFalse(complete(ann.player, "").contains("shop"));
        tryToBuyEverything();
        assertNothingSold();
    }

    @Test
    void aPageLeftOpenBuysNothingOnceTheTabIsTaken() {
        run("shop ammo");
        ann.denied.add("ironroost.arsenal.shop.tab.ammo");
        click(10);
        assertNothingSold();
        run("shop turrets");
        ann.denied.add("ironroost.arsenal.shop.tab.turrets");
        click(10);
        assertNothingSold();
    }

    // ------------------------------------------------------------------ ammo

    @Test
    void ammoAndBagsHaveTheirOwnPermissions() {
        run("shop ammo");
        long all = ammoListed();
        ann.denied.add("ironroost.arsenal.ammo.shop.pistol-round");
        ann.denied.add("ironroost.arsenal.ammo.shop.ammo-bag");
        run("shop ammo");
        assertEquals(all - 2, ammoListed(), "what may not be bought isn't listed");
        assertEquals("no-permission", core.guns().shop().buyAmmo(ann.player, "pistol-round").key());
        assertEquals("no-permission", core.guns().shop().buyAmmo(ann.player, "ammo-bag").key());
        assertNothingSold();
        ann.permissions.remove("ironroost.arsenal.ammo.shop.all");
        ann.with("ironroost.arsenal.ammo.shop.rifle-round");
        run("shop ammo");
        assertEquals(1, ammoListed());
        click(10);
        assertEquals(1, platform.receivedTotals(ann).size());
        assertTrue(platform.receivedTotals(ann).containsKey("ammo:rifle-round"));
    }

    /** The entries of the ammo page (it has one page of them). */
    long ammoListed() {
        return java.util.stream.IntStream.range(9, 45).filter(s -> open().at(s) != null).count();
    }

    // ------------------------------------------------------------------ only at a store

    @Test
    void outsideAStoreNothingCanBeBought() throws IOException {
        onlyStores();
        for (String line : List.of("shop", "shop ammo", "gun shop", "drone shop")) {
            close();
            run(line);
            assertNull(page(), "/ars " + line);
            assertEquals(text("shop.store-only"), said(), line);
        }
        run("drone buy machine_gun");
        assertEquals(text("drone.shop.store-only", "type", core.drones().typeName(core.drones().type("machine_gun"))), said());
        assertEquals("store-only", core.guns().shop().buyGun(ann.player, "rifle").key());
        assertEquals("store-only", core.guns().shop().buyAmmo(ann.player, "rifle-round").key());
        assertEquals("store-only", core.turretShop().buy(ann.player, "burst").key());
        tryToBuyEverything();
        assertNothingSold();
        assertEquals(List.of(), complete(ann.player, "shop", ""));
        assertFalse(complete(ann.player, "").contains("shop"));
        run("drone");
        assertEquals("drones", page(), "no drone yet: the list, not the shop");
        assertEquals(text("shop.store-only"), said());
        assertNull(open().at(52), "no shop button");
        run("");
        assertNull(open().at(14), "no shop button");
        click(10);
        assertNull(open().at(52), "no shop button on the turrets' list");
    }

    @Test
    void aNormalPageLeftOpenBuysNothingAfterTheShopWasRestricted() throws IOException {
        for (String tab : List.of("guns", "turrets", "drones", "ammo")) {
            run("shop " + tab);
            MenuView old = open();
            onlyStores();
            for (var e : old.buttons().entrySet()) {
                if (e.getKey() >= 9 && e.getKey() < 45 || tab.equals("drones") && e.getKey() == 53) {
                    e.getValue().click(new MenuClick(ann.player, old, e.getKey(), false, false));
                }
            }
            assertNothingSold();
            edit("open-anywhere: false", "open-anywhere: true");
            edit(STORES, "  stores: {}");
        }
    }

    @Test
    void shopAnywhereStillOpensTheWholeShop() throws IOException {
        onlyStores();
        ann.with("ironroost.arsenal.shop.anywhere");
        run("shop");
        assertEquals("gun-shop", page());
        assertEquals(List.of(true, true, true, true), tabButtons());
        assertNotNull(open().at(45), "back");
        assertNotNull(open().at(46), "home");
        run("");
        assertNotNull(open().at(14));
        assertTrue(core.guns().shop().buyGun(ann.player, "pistol").ok());
        assertTrue(core.drones().buy(ann.player, "machine_gun").ok());
    }

    @Test
    void upgradesStillWorkOutsideAStore() throws IOException {
        assertTrue(core.drones().buy(ann.player, "machine_gun").ok());
        onlyStores();
        var track = core.drones().type("machine_gun").def().upgrades(null).tracks().iterator().next();
        assertEquals("upgrade.done", core.drones().upgrade(ann.player, "machine_gun", track).key());
    }

    // ------------------------------------------------------------------ /ars shop open

    @Test
    void theConsoleCommandBlocksAndAllowedPlayersOpenStores() throws IOException {
        stores();
        for (CommandSender from : List.of(mock(ConsoleCommandSender.class), mock(BlockCommandSender.class))) {
            close();
            console(from, "shop open gun-store Ann");
            assertEquals("gun-shop", page());
        }
        close();
        run("shop open gun-store Ann");
        assertNull(page(), "a player needs command.shop.open");
        assertEquals(text("command.no-permission"), said());
        ann.with("ironroost.arsenal.command.shop.open");
        run("shop open DRONE-DEPOT ann");
        assertEquals("drone-shop", page());
    }

    @Test
    void theSenderHearsWhyAStoreDidNotOpen() throws IOException {
        stores();
        ConsoleCommandSender console = mock(ConsoleCommandSender.class);
        var said = org.mockito.ArgumentCaptor.forClass(net.kyori.adventure.text.Component.class);
        console(console, "shop open nowhere Ann");
        console(console, "shop open gun-store Nobody");
        console(console, "shop open gun-store");
        ann.denied.add("ironroost.arsenal.shop.store.gun-store");
        console(console, "shop open gun-store Ann");
        ann.denied.clear();
        ann.denied.add("ironroost.arsenal.shop.use");
        console(console, "shop open gun-store Ann");
        ann.denied.clear();
        ann.denied.add("ironroost.arsenal.shop.tab.drones");
        console(console, "shop open drone-depot Ann");
        assertNull(page());
        verify(console, org.mockito.Mockito.times(6)).sendMessage(said.capture());
        List<String> got = said.getAllValues().stream().map(Lang::plain).toList();
        assertEquals(text("shop.unknown-store", "store", "nowhere", "list", "gun-store, drone-depot"), got.get(0));
        assertEquals(text("command.player-not-found", "player", "Nobody"), got.get(1));
        assertEquals(text("shop.usage-open", "label", "ars"), got.get(2));
        for (int i = 3; i < 5; i++) {
            assertEquals(text("shop.refused", "player", "Ann", "store", "gun-store"), got.get(i));
        }
        assertEquals(text("shop.refused", "player", "Ann", "store", "drone-depot"), got.get(5));
        assertEquals(text("shop.closed"), said(), "the player is told too");
    }

    @Test
    void storePermissionsFollowTheOwnNodeThenAll() throws IOException {
        stores();
        ann.permissions.remove("ironroost.arsenal.shop.store.all");
        assertFalse(core.shopMenus().openStore(ann.player, "gun-store"));
        ann.with("ironroost.arsenal.shop.store.gun-store");
        assertTrue(core.shopMenus().openStore(ann.player, "gun-store"));
        assertFalse(core.shopMenus().openStore(ann.player, "drone-depot"));
    }

    @Test
    void openCompletesStoresAndPlayers() throws IOException {
        ConsoleCommandSender console = mock(ConsoleCommandSender.class);
        assertEquals(List.of(), complete(console, "shop", ""), "nothing to open without a store");
        stores();
        assertEquals(List.of("open"), complete(console, "shop", ""));
        assertEquals(List.of("gun-store", "drone-depot"), complete(console, "shop", "open", ""));
        assertEquals(List.of("drone-depot"), complete(console, "shop", "open", "d"));
        assertEquals(List.of("Ann"), complete(console, "shop", "open", "gun-store", "a"));
        assertTrue(complete(console, "").contains("shop"));
        assertFalse(complete(ann.player, "shop", "").contains("open"));
        assertEquals(List.of(), complete(ann.player, "shop", "open", ""));
        ann.with("ironroost.arsenal.command.shop.open");
        assertTrue(complete(ann.player, "shop", "").contains("open"));
        run("help");
        assertTrue(ann.messages.stream().anyMatch(m -> m.contains("/ars shop open")), ann.messages.toString());
    }

    // ------------------------------------------------------------------ in a store

    @Test
    void aStoreHasOnlyItsTabsAndNoWayOut() throws IOException {
        onlyStores();
        assertTrue(core.shopMenus().openStore(ann.player, "gun-store"));
        assertEquals("gun-shop", page());
        assertEquals(List.of(true, false, false, true), tabButtons());
        assertNull(open().at(45), "no back");
        assertNull(open().at(46), "no home");
        double before = balance();
        click(10);
        assertTrue(balance() < before, "a store sells");
        assertEquals("gun-shop", page());
        assertNull(open().at(46), "still the store after buying");
        click(7);
        assertEquals("ammo-shop", page());
        assertEquals(List.of(true, false, false, true), tabButtons());
        assertNull(open().at(45));
        assertNull(open().at(46));
        before = balance();
        click(10);
        assertTrue(balance() < before);
        core.turrets().menus().redraw(ann.player, open());
        assertEquals("gun-store", open().context());
        click(1);
        assertEquals("gun-shop", page());
        assertEquals("gun-store", open().context());
    }

    @Test
    void aStoreOfOneTabHasNoTabButtons() throws IOException {
        onlyStores();
        assertTrue(core.shopMenus().openStore(ann.player, "drone-depot"));
        assertEquals("drone-shop", page());
        assertEquals(List.of(false, false, false, false), tabButtons());
        assertNull(open().at(45));
        assertNull(open().at(46));
        click(53); // the controller
        assertTrue(balance() < 100_000, "bought");
        double before = balance();
        click(10);
        assertTrue(balance() < before, "a drone too");
        assertEquals("drone-depot", open().context());
        click(52); // broken drones
        assertEquals("drone-repair", page());
        assertNull(open().at(46), "no home");
        click(45);
        assertEquals("drone-shop", page(), "back to the store");
        assertEquals("drone-depot", open().context());
        assertNull(open().at(45));
    }

    @Test
    void theStoreStaysOverPagesAndItsButtonsInPlace() throws IOException {
        Path menus = dir.resolve("menus.yml");
        YamlConfiguration y = YamlConfiguration.loadConfiguration(menus.toFile());
        y.set("gun-shop.buttons.entries.slots", "10-11");
        y.set("gun-shop.buttons.ammo.slot", 52); // a button an owner may add: it leads to the ammo tab
        y.save(menus.toFile());
        onlyStores();
        assertTrue(core.shopMenus().openStore(ann.player, "gun-store"));
        click(50); // next page
        assertEquals(1, open().pageIndex());
        assertEquals("gun-store", open().context());
        assertNull(open().at(45));
        click(48);
        assertNotNull(open().at(53), "the gun repair acts in place");
        click(53);
        assertEquals("gun-shop", page());
        assertEquals("gun-store", open().context());
        click(52);
        assertEquals("ammo-shop", page());
        assertEquals("gun-store", open().context());
        assertNull(open().at(45));

        edit("tabs: [guns, ammo]", "tabs: [guns]");
        assertTrue(core.shopMenus().openStore(ann.player, "gun-store"));
        assertNull(open().at(52), "the store has no ammo");
    }

    @Test
    void aStoreNeverLeaksIntoTheNormalShop() throws IOException {
        stores();
        assertTrue(core.shopMenus().openStore(ann.player, "gun-store"));
        run("shop");
        assertNull(open().context());
        assertEquals(List.of(true, true, true, true), tabButtons());
        assertNotNull(open().at(45));
        assertNotNull(open().at(46));
        click(46);
        click(14);
        assertNull(open().context());
        assertNotNull(open().at(46));
    }

    @Test
    void theStoreIsAskedAgainAtEveryClick() throws IOException {
        onlyStores();
        assertTrue(core.shopMenus().openStore(ann.player, "gun-store"));
        ann.denied.add("ironroost.arsenal.shop.store.gun-store");
        click(10);
        assertNothingSold();
        ann.denied.clear();

        assertTrue(core.shopMenus().openStore(ann.player, "gun-store"));
        edit("tabs: [guns, ammo]", "tabs: [ammo]");
        click(10);
        assertNothingSold();

        assertTrue(core.shopMenus().openStore(ann.player, "gun-store"));
        edit("gun-store:", "other-store:");
        click(10);
        assertNothingSold();
    }
}
