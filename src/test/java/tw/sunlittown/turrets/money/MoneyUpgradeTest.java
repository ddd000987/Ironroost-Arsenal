package tw.sunlittown.turrets.money;

import net.kyori.adventure.text.Component;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.menu.MenuView;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;
import tw.sunlittown.turrets.upgrade.Cost;
import tw.sunlittown.turrets.upgrade.CostKind;
import tw.sunlittown.turrets.upgrade.MoneyCost;
import tw.sunlittown.turrets.upgrade.UpgradeService;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Upgrade prices in money (Vault): paying, no economy, refunds, rounding. */
class MoneyUpgradeTest {

    @TempDir
    Path dir;
    TestCore t;
    Mocks.TestPlayer bob;
    Turret turret;
    final BlockPos at = TestCore.pos(0, 64, 0);
    static final int BUY = 13;
    static final String LEVEL2_ITEMS = "      items:\n        IRON_INGOT: 16\n        REDSTONE: 8\n";

    @BeforeEach
    void setUp() {
        t = new TestCore(dir);
        t.edit("config.yml", "enabled: auto", "enabled: false"); // vouchers have a test of their own
        bob = Mocks.player(t.platform, "Bob");
        turret = t.place(bob, at);
    }

    UpgradeService upgrades() {
        return t.core.upgrades();
    }

    /** Level 2 costs its items plus this much money. */
    void priceLevel2(String money) {
        t.edit("turrets/burst.yml", LEVEL2_ITEMS, LEVEL2_ITEMS + "      money: " + money + "\n");
    }

    /** Level 2 costs only money. */
    void onlyMoney(String money) {
        t.edit("turrets/burst.yml", LEVEL2_ITEMS, "      money: " + money + "\n");
    }

    void giveItems() {
        t.platform.putItem(bob.player, 0, "IRON_INGOT", null, 16);
        t.platform.putItem(bob.player, 1, "REDSTONE", null, 8);
    }

    List<String> buyLore() {
        t.core.menus().open(bob.player, turret, "upgrade");
        MenuView v = t.platform.openMenus.get(bob.player);
        return t.platform.iconOf(v.at(BUY).icon()).lore();
    }

    @Test
    void moneyIsTakenAndGoesToTheTreasury() {
        priceLevel2("1000");
        giveItems();
        t.platform.wallet.set(bob.player, 1500);
        double total = t.platform.wallet.total();
        assertTrue(buyLore().stream().anyMatch(l -> l.contains("1,000 coins") && l.contains("✔")), buyLore().toString());
        assertTrue(upgrades().upgrade(bob.player, turret));
        assertEquals(2, turret.level());
        assertEquals(500, t.platform.wallet.balance(bob.player));
        assertEquals(1_001_000, t.platform.wallet.treasury);
        assertEquals(total, t.platform.wallet.total(), "no money made or lost");
        assertEquals(0, t.platform.carried(bob.player, "IRON_INGOT", null));
    }

    /** An upgrade stopped by another plugin (UnitUpgradeEvent) tells the player, as a drone's does. */
    @Test
    void anUpgradeStoppedByAnotherPluginTellsThePlayerAndTakesNothing() {
        priceLevel2("1000");
        giveItems();
        t.platform.wallet.set(bob.player, 1500);
        upgrades().beforeUpgrade = (p, tu) -> false;
        assertFalse(upgrades().upgrade(bob.player, turret));
        assertEquals(1, turret.level());
        assertEquals(1500, t.platform.wallet.balance(bob.player));
        assertEquals(16, t.platform.carried(bob.player, "IRON_INGOT", null));
        assertEquals(t.msg("upgrade.cancelled"), bob.lastMessage());
    }

    @Test
    void notEnoughMoneyTakesNothing() {
        priceLevel2("1000");
        giveItems();
        t.platform.wallet.set(bob.player, 999);
        assertEquals(UpgradeService.Denial.CANT_AFFORD, upgrades().check(bob.player, turret));
        assertTrue(buyLore().stream().anyMatch(l -> l.contains("1,000 coins") && l.contains("✘") && l.contains("999")), buyLore().toString());
        assertFalse(upgrades().upgrade(bob.player, turret));
        assertEquals(999, t.platform.wallet.balance(bob.player));
        assertEquals(16, t.platform.carried(bob.player, "IRON_INGOT", null));
        assertTrue(t.platform.wallet.log.isEmpty());
    }

    @Test
    void withoutAnEconomyTheMenuSaysSoAndNothingBreaks() {
        t.platform.wallet.active = false;
        priceLevel2("1000");
        giveItems();
        assertEquals(UpgradeService.Denial.PAYMENT_UNAVAILABLE, upgrades().check(bob.player, turret));
        List<String> lore = buyLore();
        assertTrue(lore.stream().anyMatch(l -> l.contains("ayments are unavailable")), lore.toString());
        assertFalse(upgrades().upgrade(bob.player, turret));
        assertEquals(1, turret.level());
        assertEquals(16, t.platform.carried(bob.player, "IRON_INGOT", null), "items stay");
        assertTrue(bob.lastMessage().contains("ayments are unavailable"), bob.lastMessage());
        assertTrue(t.core.problems().stream().anyMatch(p -> p.contains("economy plugin")), "the server owner is warned: " + t.core.problems());
    }

    @Test
    void moneyCanBeSwitchedOff() {
        priceLevel2("1000");
        t.edit("config.yml", "money:\n  # false = no money is taken: with vouchers on, vouchers pay it all, else what costs money can't be bought\n  enabled: true",
                "money:\n  enabled: false");
        giveItems();
        t.platform.wallet.set(bob.player, 5000);
        assertEquals(UpgradeService.Denial.PAYMENT_UNAVAILABLE, upgrades().check(bob.player, turret));
        assertTrue(buyLore().stream().anyMatch(l -> l.contains("turned off")), buyLore().toString());
        assertTrue(t.core.problems().stream().anyMatch(p -> p.contains("money.enabled")), t.core.problems().toString());
    }

    @Test
    void freeUpgradesTakeNoMoney() {
        priceLevel2("1000");
        bob.with(UpgradeService.PERM_FREE);
        t.platform.wallet.active = false;
        assertNull(upgrades().check(bob.player, turret));
        assertTrue(upgrades().upgrade(bob.player, turret));
        assertTrue(t.platform.wallet.log.isEmpty());
    }

    @Test
    void moneyIsTakenAfterTheItemsAndAFailedTakeGivesTheItemsBack() {
        // written before the items, still paid after them
        t.edit("turrets/burst.yml", LEVEL2_ITEMS, "      money: 1000\n" + LEVEL2_ITEMS);
        List<Cost> parts = upgrades().costOf(t.burst(), 2).parts();
        assertInstanceOf(MoneyCost.class, parts.getLast());
        giveItems();
        t.platform.wallet.set(bob.player, 1000);
        t.platform.wallet.failTakes = true; // the economy refuses after the check said yes
        assertFalse(upgrades().upgrade(bob.player, turret));
        assertEquals(1, turret.level());
        assertEquals(1000, t.platform.wallet.balance(bob.player));
        assertEquals(java.util.Map.of("IRON_INGOT", 16, "REDSTONE", 8), t.platform.receivedTotals(bob), "items come back");
    }

    /** A price part paid after the money, which then fails: the money has to come back. */
    static final class Failing implements CostKind {
        public String key() { return "never"; }
        public Cost read(ConfigurationSection cost, List<String> problems, String where) {
            return new Cost() {
                public boolean canPay(Player p) { return true; }
                public boolean pay(Player p) { return false; }
                public void refund(Player p) { }
                public int order() { return 200; }
                public List<Component> describe(Player p, Lang lang) { return List.of(); }
            };
        }
    }

    @Test
    void moneyIsRefundedWhenALaterPartFails() {
        upgrades().registerCostKind(new Failing());
        onlyMoney("1000\n      never: 1");
        t.platform.wallet.set(bob.player, 1000);
        double total = t.platform.wallet.total();
        assertFalse(upgrades().upgrade(bob.player, turret));
        assertEquals(1000, t.platform.wallet.balance(bob.player));
        assertEquals(total, t.platform.wallet.total());
        assertEquals(List.of("take Bob 1000.0", "give Bob 1000.0"), t.platform.wallet.log);
    }

    @Test
    void aRefundTheEconomyRefusesIsReported() {
        upgrades().registerCostKind(new Failing());
        onlyMoney("1000\n      never: 1");
        t.platform.wallet.set(bob.player, 1000);
        t.platform.wallet.failGives = true;
        assertFalse(upgrades().upgrade(bob.player, turret));
        assertTrue(t.platform.warnings.stream().anyMatch(w -> w.contains("Bob") && w.contains("1,000 coins")), t.platform.warnings.toString());
        assertTrue(bob.messages.stream().anyMatch(m -> m.contains("1,000 coins") && m.contains("admin")), bob.messages.toString());
    }

    @Test
    void fractionsAreRoundedUpWhenAsked() {
        t.edit("config.yml", "whole-amounts: false", "whole-amounts: true");
        t.platform.wallet.integerOnly = false;
        onlyMoney("99.2");
        t.platform.wallet.set(bob.player, 100);
        assertTrue(upgrades().upgrade(bob.player, turret));
        assertEquals(0, t.platform.wallet.balance(bob.player));
    }

    @Test
    void fractionsAreKeptByDefault() {
        t.platform.wallet.integerOnly = false;
        onlyMoney("99.25");
        t.platform.wallet.set(bob.player, 100);
        assertTrue(upgrades().upgrade(bob.player, turret));
        assertEquals(0.75, t.platform.wallet.balance(bob.player), 1e-9);
    }

    @Test
    void moneyPaidGoesIntoTheIncomeAccountOnlyOnceTheUpgradeWentThrough() {
        t.edit("config.yml", "income-account: \"\"", "income-account: \"treasury\"");
        onlyMoney("100");
        t.platform.wallet.set(bob.player, 150);
        double total = t.platform.wallet.total();
        assertTrue(upgrades().upgrade(bob.player, turret));
        assertEquals(50, t.platform.wallet.balance(bob.player));
        assertEquals(100, t.platform.wallet.accounts.get("treasury"));
        assertEquals(total, t.platform.wallet.total(), 1e-9, "money only moves, it is never made or lost");
    }

    @Test
    void aRefusedIncomeAccountLeavesThePaymentAndWarns() {
        t.edit("config.yml", "income-account: \"\"", "income-account: \"nobody\"");
        t.platform.wallet.failDeposits = true;
        onlyMoney("100");
        t.platform.wallet.set(bob.player, 150);
        assertTrue(upgrades().upgrade(bob.player, turret));
        assertEquals(50, t.platform.wallet.balance(bob.player));
        assertTrue(t.platform.warnings.stream().anyMatch(w -> w.contains("income account 'nobody'")), t.platform.warnings.toString());
    }

    @Test
    void badMoneyIsReported() {
        t.edit("turrets/burst.yml", LEVEL2_ITEMS, "      money: lots\n");
        t.edit("turrets/burst.yml", "      items:\n        GOLD_INGOT: 12", "      money: -5\n      items:\n        GOLD_INGOT: 12");
        assertTrue(t.core.problems().stream().anyMatch(p -> p.contains("levels.2.cost.money")), t.core.problems().toString());
        assertTrue(t.core.problems().stream().anyMatch(p -> p.contains("levels.3.cost.money")), t.core.problems().toString());
        // a price that couldn't be read can't be paid at all (it used to become free)
        assertEquals(java.util.List.of(tw.sunlittown.turrets.upgrade.UnreadableCost.INSTANCE), upgrades().costOf(t.burst(), 2).parts());
        assertFalse(upgrades().costOf(t.burst(), 3).parts().stream().anyMatch(tw.sunlittown.turrets.upgrade.MoneyCost.class::isInstance),
                "the bad money part is not paid");
        assertTrue(upgrades().costOf(t.burst(), 3).parts().contains(tw.sunlittown.turrets.upgrade.UnreadableCost.INSTANCE),
                "and the rest of that price (the gold) is not enough to buy the level");
    }

    @Test
    void theBundledPricesWarnAboutAMissingEconomyUnlessMoneyIsOff() {
        t.platform.wallet.active = false;
        t.core.reload();
        assertTrue(t.core.problems().stream().anyMatch(p -> p.contains("economy plugin")), t.core.problems().toString());
        t.edit("config.yml", "money:\n  # false = no money is taken: with vouchers on, vouchers pay it all, else what costs money can't be bought\n  enabled: true",
                "money:\n  # false = no money is taken: with vouchers on, vouchers pay it all, else what costs money can't be bought\n  enabled: false");
        assertFalse(t.core.problems().stream().anyMatch(p -> p.contains("economy plugin")), t.core.problems().toString());
    }
}
