package tw.sunlittown.ironroost.drone;

import org.bukkit.command.Command;
import org.bukkit.command.ConsoleCommandSender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.api.event.DroneBuyEvent;
import tw.sunlittown.ironroost.api.event.RepairEvent;
import tw.sunlittown.ironroost.api.event.ShopPurchaseEvent;
import tw.sunlittown.ironroost.api.event.ShopPurchaseEvent.Kind;
import tw.sunlittown.ironroost.command.IronroostCommand;
import tw.sunlittown.ironroost.shop.ShopAccess;
import tw.sunlittown.turrets.command.TurretCommand;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.menu.MenuView;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/** Shop discounts, the trade log and the purchase and repair events. */
class TradeTest {

    private static final BlockPos AT = new BlockPos("world", 4, 64, 4);
    private static final double MONEY = 1_000_000;

    @TempDir
    Path dir;
    private DroneWorld w;
    private Mocks.TestPlayer ann;
    private IronroostCommand cmd;
    private final Command command = mock(Command.class);

    @BeforeEach
    void setUp() {
        w = new DroneWorld(dir);
        cmd = new IronroostCommand(w.core, new TurretCommand(w.core.turrets()));
        ann = w.join("Ann");
        w.core.guns().playerJoined(ann.player);
        w.platform.wallet.set(ann.player, MONEY);
        w.platform.wallet.integerOnly = false; // an economy that takes cents
    }

    @AfterEach
    void stop() {
        w.core.stop();
    }

    private void discounts(String yaml) {
        w.edit("config.yml", "  discounts: {}", "  discounts: " + yaml);
    }

    private void logging() {
        w.edit("config.yml", "  purchases: false\n", "  purchases: true\n");
        w.edit("config.yml", "  gives: false\n", "  gives: true\n");
    }

    private double paid() {
        double spent = MONEY - w.platform.wallet.balance(ann.player);
        w.platform.wallet.set(ann.player, MONEY);
        return spent;
    }

    private double turretPrice() {
        return w.core.turrets().types().get("burst").section().getDouble("shop.cost.money");
    }

    private double gunPrice() {
        return w.core.guns().shop().moneyPricePerGun("rifle") * w.core.guns().shop().guns().get("rifle").amount();
    }

    /** The log's lines, each as its columns without the time. */
    private List<List<String>> log() {
        w.core.turrets().tradeLog().close(); // waits for the writer thread
        Path logs = dir.resolve("logs");
        if (!Files.exists(logs)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(logs)) {
            List<Path> all = files.sorted().toList();
            all.forEach(f -> assertTrue(f.getFileName().toString().matches("\\d{4}-\\d\\d-\\d\\d\\.log"), f.toString()));
            return all.stream().flatMap(f -> {
                try {
                    return Files.readAllLines(f).stream();
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }).map(l -> {
                List<String> columns = List.of(l.split("\t", -1));
                assertEquals(10, columns.size(), l);
                return columns.subList(1, columns.size());
            }).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** What upgrading the burst turret to level 2 takes. */
    private void upgradeItems() {
        w.platform.putItem(ann.player, 9, "IRON_INGOT", null, 16);
        w.platform.putItem(ann.player, 10, "REDSTONE", null, 8);
    }

    private void buyOneOfEach(String store) {
        assertTrue(w.core.guns().shop().buyGun(ann.player, "rifle", store).ok());
        assertTrue(w.core.turretShop().buy(ann.player, "burst", store).ok());
        assertTrue(w.drones().buy(ann.player, "laser", store).ok());
        assertTrue(w.drones().control().buy(ann.player, store).ok());
        assertTrue(w.core.guns().shop().buyAmmo(ann.player, "rifle-round", store).ok());
    }

    // ------------------------------------------------------------------ discounts

    @Test
    void theHighestDiscountLowersTheMoneyOfEveryShopPrice() {
        buyOneOfEach(null);
        double full = paid();
        w.drones().lock(ann.player, "laser");
        discounts("{vip: 10, Elite: 25, bronze: 5}");
        assertEquals(Boolean.FALSE, w.platform.declaredPermissions.get(ShopAccess.PERM_DISCOUNT + "elite"),
                "nobody's by default, operators included");
        assertEquals(0, w.core.turrets().shopAccess().discount(ann.player));
        ann.with(ShopAccess.PERM_DISCOUNT + "vip", ShopAccess.PERM_DISCOUNT + "elite");
        assertEquals(25, w.core.turrets().shopAccess().discount(ann.player));
        buyOneOfEach(null);
        assertEquals(full * 0.75, paid(), 0.05);
        List<ShopPurchaseEvent> events = w.platform.events(ShopPurchaseEvent.class);
        assertEquals(turretPrice() * 0.75, events.get(events.size() - 4).price(), 1e-9);
    }

    @Test
    void theShownPriceIsChargedAndGivenBackWithVouchersAndWholeAmounts() {
        w.edit("config.yml", "whole-amounts: false", "whole-amounts: true");
        w.edit("config.yml", "enabled: auto", "enabled: true");
        w.edit("turrets/burst.yml", "  cost:\n    money: ", "  cost:\n    items:\n      IRON_INGOT: 4\n    money: 1");
        discounts("{vip: 33}");
        ann.with(ShopAccess.PERM_DISCOUNT + "vip");
        double charged = Math.ceil(turretPrice() * 0.67 - 1e-9);
        w.platform.putItem(ann.player, 9, "IRON_INGOT", null, 8);
        double before = w.core.turrets().purse().balance(ann.player);

        w.core.shopMenus().open(ann.player, tw.sunlittown.ironroost.shop.ShopMenus.Tab.TURRETS);
        MenuView menu = w.platform.openMenus.get(ann.player);
        String shown = Lang.plain(w.core.turretShop().line(ann.player, w.core.turretShop().price(ann.player, "burst")));
        assertTrue(shown.contains(Long.toString((long) charged)), shown);
        assertTrue(java.util.stream.IntStream.range(0, 54).filter(i -> menu.at(i) != null)
                .mapToObj(i -> w.platform.icons.get(menu.at(i).icon())).filter(java.util.Objects::nonNull)
                .anyMatch(i -> i.lore().stream().anyMatch(l -> l.contains(Long.toString((long) charged)))));

        w.platform.failTurretItems = true;
        assertEquals("failed", w.core.turretShop().buy(ann.player, "burst").key());
        assertEquals(before, w.core.turrets().purse().balance(ann.player), 1e-9, "all of it came back");
        w.platform.failTurretItems = false;
        assertTrue(w.core.turretShop().buy(ann.player, "burst").ok());
        assertEquals(before - charged, w.core.turrets().purse().balance(ann.player), 1e-9);
        assertEquals(charged, w.platform.events(ShopPurchaseEvent.class).getLast().price(), 1e-9);
    }

    @Test
    void upgradesAndRepairsCostTheSameAndAFullDiscountIsFree() {
        Turret t = w.burst(ann, AT);
        Drone d = w.unlock(ann);
        double broken = w.drones().loose().price(d);
        discounts("{all: 100}");
        ann.with(ShopAccess.PERM_DISCOUNT + "all");
        assertFalse(w.core.turrets().upgrades().upgrade(ann.player, t), "the items of a price are still asked");
        upgradeItems();
        assertTrue(w.core.turrets().upgrades().upgrade(ann.player, t));
        assertEquals(0, w.core.turrets().platform().inventories().count(ann.player,
                tw.sunlittown.turrets.platform.PlayerItems.ItemMatch.plain("IRON_INGOT")));
        assertEquals(broken, w.drones().loose().price(d), 1e-9, "a repair price made of shop prices isn't lowered");
        buyOneOfEach(null);
        assertEquals(0, paid(), 1e-9);
    }

    @Test
    void badDiscountsAreReported() {
        List<String> problems = w.edit("config.yml", "  discounts: {}",
                "  discounts: {vip: 101, mvp: lots, 'a b': 5, ok: 12.5}");
        for (String name : List.of("shop.discounts.vip", "shop.discounts.mvp", "shop.discounts.a b")) {
            assertTrue(problems.stream().anyMatch(p -> p.contains(name)), name + " in " + problems);
        }
        assertFalse(problems.stream().anyMatch(p -> p.contains("shop.discounts.ok")), problems.toString());
        ann.with(ShopAccess.PERM_DISCOUNT + "vip", ShopAccess.PERM_DISCOUNT + "ok");
        assertEquals(12.5, w.core.turrets().shopAccess().discount(ann.player));
    }

    // ------------------------------------------------------------------ events

    @Test
    void everyShopPurchaseCallsAnEventAndCancellingItCostsNothing() {
        logging();
        w.edit("config.yml", "  stores: {}", "  stores:\n    depot:\n      tabs: [guns, turrets, drones, ammo]");
        buyOneOfEach("depot");
        List<ShopPurchaseEvent> events = w.platform.events(ShopPurchaseEvent.class);
        assertEquals(List.of(Kind.GUN, Kind.TURRET, Kind.DRONE, Kind.CONTROLLER, Kind.AMMO),
                events.stream().map(ShopPurchaseEvent::kind).toList());
        assertEquals(List.of("rifle", "burst", "laser", "controller", "rifle-round"),
                events.stream().map(ShopPurchaseEvent::item).toList());
        assertEquals(gunPrice(), events.getFirst().price(), 1e-9);
        assertEquals(w.core.guns().shop().ammo().get("rifle-round").amount(), events.getLast().amount());
        assertTrue(events.stream().allMatch(e -> e.player() == ann.player && "depot".equals(e.store())));
        assertEquals(1, w.platform.events(DroneBuyEvent.class).size(), "drones still call their own");

        paid();
        w.drones().lock(ann.player, "laser");
        int received = ann.received.size();
        int lines = log().size();
        w.platform.eventListeners.add(e -> {
            if (e instanceof ShopPurchaseEvent p) {
                p.setCancelled(true);
            }
        });
        assertEquals("cancelled", w.core.guns().shop().buyGun(ann.player, "rifle").key());
        assertEquals("cancelled", w.core.turretShop().buy(ann.player, "burst").key());
        assertEquals("shop.cancelled", w.drones().buy(ann.player, "laser").key());
        assertEquals("shop.cancelled", w.drones().control().buy(ann.player, null).key());
        assertEquals("cancelled", w.core.guns().shop().buyAmmo(ann.player, "rifle-round").key());
        assertNull(w.platform.events(ShopPurchaseEvent.class).getLast().store());
        assertEquals(0, paid(), 1e-9);
        assertEquals(received, ann.received.size());
        assertFalse(w.drones().player(ann.id).drone("laser").unlocked());
        assertEquals(lines, log().size());
        w.core.turretShop().tell(ann.player, w.core.turretShop().buy(ann.player, "burst"));
        assertTrue(ann.lastMessage().contains("canceled"), ann.lastMessage());
    }

    @Test
    void repairsCallAnEventAndCancellingOneCostsNothing() {
        logging();
        w.edit("config.yml", "money above to work too)\n  enabled: false", "money above to work too)\n  enabled: true");
        w.edit("config.yml", "  repair:\n    enabled: false", "  repair:\n    enabled: true");
        Turret t = w.burst(ann, AT);
        w.core.turrets().health().set(t, 10);
        Drone d = w.unlock(ann);
        d.setDamageTaken(5);
        w.platform.eventListeners.add(e -> {
            if (e instanceof RepairEvent r) {
                r.setCancelled(true);
            }
        });
        assertFalse(w.core.turrets().repair().repair(ann.player, t, Double.MAX_VALUE));
        assertEquals("repair.cancelled", w.drones().repair(ann.player, "machine_gun").key());
        assertEquals(0, paid(), 1e-9);
        assertEquals(5, d.damageTaken(), 1e-9);
        assertEquals(List.of(), log());
        List<RepairEvent> events = w.platform.events(RepairEvent.class);
        assertEquals(List.of(RepairEvent.Kind.TURRET, RepairEvent.Kind.DRONE), events.stream().map(RepairEvent::kind).toList());
        assertEquals(List.of("burst", "machine_gun"), events.stream().map(RepairEvent::type).toList());

        w.platform.eventListeners.clear();
        assertTrue(w.core.turrets().repair().repair(ann.player, t, Double.MAX_VALUE));
        assertEquals(events.getFirst().price(), paid(), 1e-9);
        assertTrue(w.drones().repair(ann.player, "machine_gun").ok());
        assertEquals(events.getLast().price(), paid(), 1e-9);
        assertEquals(List.of("turret-repair", "drone-repair"), log().stream().map(l -> l.get(3)).toList());
    }

    // ------------------------------------------------------------------ the trade log

    @Test
    void nothingIsLoggedByDefault() {
        buyOneOfEach(null);
        cmd.onCommand(mock(ConsoleCommandSender.class), command, "ars", "give Ann gun rifle".split(" "));
        assertEquals(List.of(), log());
    }

    @Test
    void eachPurchaseAndUpgradeIsALine() {
        logging();
        w.edit("config.yml", "  stores: {}", "  stores:\n    depot:\n      tabs: [guns, turrets, drones, ammo]");
        buyOneOfEach("depot");
        Turret t = w.burst(ann, AT);
        upgradeItems();
        assertTrue(w.core.turrets().upgrades().upgrade(ann.player, t));
        assertTrue(w.drones().summon(ann.player, "laser").ok());
        var track = w.drones().type("laser").def().upgrades("default").tracks().iterator().next();
        assertTrue(w.drones().upgrade(ann.player, "laser", track).ok());
        w.platform.failTurretItems = true;
        assertFalse(w.core.turretShop().buy(ann.player, "burst").ok()); // refunded: no line

        List<List<String>> lines = log();
        assertEquals(List.of("gun", "turret", "drone", "controller", "ammo", "turret-upgrade", "drone-upgrade"),
                lines.stream().map(l -> l.get(3)).toList());
        String who = "Ann (" + ann.id + ")";
        String price = "money=" + java.math.BigDecimal.valueOf(gunPrice()).stripTrailingZeros().toPlainString() + " vouchers=0";
        assertEquals(List.of("BUY", who, "-", "gun", "rifle", "1", "-", price, "depot"), lines.getFirst());
        assertEquals(List.of("burst", "1", "2", "money=0 vouchers=0 items=IRON_INGOTx16,REDSTONEx8"),
                lines.get(5).subList(4, 8));
        assertEquals("laser", lines.get(6).get(4)); // the drone as a whole goes up
        assertEquals("2", lines.get(6).get(6));
    }

    @Test
    void eachThingAnAdminHandsOutIsALine() {
        logging();
        w.edit("config.yml", "enabled: auto", "enabled: true");
        Turret t = w.burst(ann, AT);
        ConsoleCommandSender console = mock(ConsoleCommandSender.class);
        org.mockito.Mockito.when(console.hasPermission(org.mockito.ArgumentMatchers.anyString())).thenReturn(true);
        for (String line : List.of("give Ann gun rifle 2", "give Ann turret burst 3", "give Ann ammo rifle-round 5",
                "gun ammo Ann rifle-round 1", "give Ann drone laser", "drone item Ann laser 2", "drone controller Ann",
                "voucher give Ann 7", "turret setlevel " + t.shortId() + " 2", "turret setammo " + t.shortId() + " 9",
                "drone setlevel Ann laser 99",
                "give Ann drone laser", "give Nobody gun rifle")) { // the last two hand out nothing
            cmd.onCommand(console, command, "ars", line.split(" "));
        }
        List<List<String>> lines = log();
        assertEquals(List.of("gun", "turret", "ammo", "ammo", "drone-unlock", "drone", "controller", "vouchers",
                "turret-level", "turret-ammo", "drone-level"), lines.stream().map(l -> l.get(3)).toList(), lines.toString());
        assertEquals(List.of("GIVE", "CONSOLE", "Ann (" + ann.id + ")", "gun", "rifle", "2", "-", "-", "-"), lines.getFirst());
        assertEquals("7", lines.get(7).get(5));
        assertEquals("2", lines.get(8).get(6));
        assertEquals("9", lines.get(9).get(5));
        assertEquals(Integer.toString(w.drones().type("laser").def().maxLevel("default")), lines.get(10).get(6),
                "the level really set");
    }

    @Test
    void aLogThatCannotBeWrittenWarnsOnceAndSellsAnyway() throws IOException {
        logging();
        Files.writeString(dir.resolve("logs"), "not a folder");
        buyOneOfEach(null);
        w.core.turrets().tradeLog().close();
        assertEquals(1, w.platform.warnings.stream().filter(m -> m.contains("trade log")).count(), w.platform.warnings.toString());
    }
}
