package tw.sunlittown.turrets.money;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.health.TurretHealth;
import tw.sunlittown.turrets.menu.MenuClick;
import tw.sunlittown.turrets.menu.MenuView;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Paying money to repair a turret (config.yml repair:, off by default). */
class RepairTest {

    @TempDir
    Path dir;
    TestCore t;
    Mocks.TestPlayer bob;
    Turret turret;
    final BlockPos at = TestCore.pos(0, 64, 0);
    static final int REPAIR = 14;

    @BeforeEach
    void setUp() {
        t = new TestCore(dir);
        bob = Mocks.player(t.platform, "Bob");
        turret = t.place(bob, at);
    }

    RepairService repair() {
        return t.core.repair();
    }

    void enable() {
        t.edit("config.yml", "repair:\n  # Switches repair (paying needs money above to work too)\n  enabled: false",
                "repair:\n  enabled: true");
    }

    /** Hurts the turret, then lets enough time pass that it may be repaired. */
    void hurt(double amount) {
        t.core.health().damage(turret, amount, TurretHealth.Cause.OTHER, null);
        t.platform.now += 11_000;
    }

    double health() {
        return t.core.health().current(turret, t.burst());
    }

    MenuView openMain(Mocks.TestPlayer p) {
        t.core.menus().open(p.player, turret, "main");
        return t.platform.openMenus.get(p.player);
    }

    @Test
    void offByDefault() {
        hurt(10);
        assertNull(openMain(bob).at(REPAIR), "no repair button");
        assertEquals(RepairService.Denial.DISABLED, repair().check(bob.player, turret, 100));
        assertFalse(repair().anyUsesMoney());
    }

    @Test
    void payingRepairsAndTheMoneyGoesToTheTreasury() {
        enable();
        hurt(10);
        t.platform.wallet.set(bob.player, 500);
        double total = t.platform.wallet.total();
        MenuView v = openMain(bob);
        List<String> lore = t.platform.iconOf(v.at(REPAIR).icon()).lore();
        assertTrue(lore.stream().anyMatch(l -> l.contains("100 coins")), lore.toString());
        assertTrue(lore.stream().anyMatch(l -> l.contains("30") && l.contains("40")), lore.toString());
        v.at(REPAIR).click(new MenuClick(bob.player, v, REPAIR, false, false));
        assertEquals(40, health(), 1e-9);
        assertEquals(400, t.platform.wallet.balance(bob.player));
        assertEquals(total, t.platform.wallet.total());
        assertTrue(t.platform.sounds.stream().anyMatch(s -> s.startsWith("minecraft:block.anvil.use")));
        assertTrue(bob.lastMessage().contains("100 coins"), bob.lastMessage());
    }

    @Test
    void fullHealthNeedsNoRepair() {
        enable();
        MenuView v = openMain(bob);
        assertTrue(t.platform.iconOf(v.at(REPAIR).icon()).lore().stream().anyMatch(l -> l.contains("no repair needed")));
        assertEquals(RepairService.Denial.FULL, repair().check(bob.player, turret, 100));
        assertFalse(repair().repair(bob.player, turret, 100));
        assertTrue(t.platform.wallet.log.isEmpty());
    }

    @Test
    void notEnoughMoneyRepairsWhatItCanPayFor() {
        enable();
        hurt(10);
        t.platform.wallet.set(bob.player, 45);
        RepairService.Quote q = repair().quote(bob.player, turret);
        assertTrue(q.partial());
        assertEquals(4, q.health(), 1e-9);
        assertEquals(40, q.price(), 1e-9);
        assertTrue(repair().repair(bob.player, turret, 100));
        assertEquals(34, health(), 1e-9);
        assertEquals(5, t.platform.wallet.balance(bob.player));
    }

    @Test
    void partialRepairsCanBeSwitchedOff() {
        enable();
        t.edit("config.yml", "allow-partial: true", "allow-partial: false");
        hurt(10);
        t.platform.wallet.set(bob.player, 45);
        assertEquals(RepairService.Denial.CANT_AFFORD, repair().check(bob.player, turret, 100));
        assertFalse(repair().repair(bob.player, turret, 100));
        assertEquals(30, health(), 1e-9);
        assertEquals(45, t.platform.wallet.balance(bob.player));
    }

    @Test
    void notRightAfterBeingHit() {
        enable();
        t.core.health().damage(turret, 10, TurretHealth.Cause.OTHER, null);
        t.platform.wallet.set(bob.player, 500);
        assertEquals(RepairService.Denial.RECENTLY_HIT, repair().check(bob.player, turret, 100));
        assertFalse(repair().repair(bob.player, turret, 100));
        assertTrue(bob.lastMessage().contains("10"), bob.lastMessage());
        t.platform.now += 10_001;
        assertNull(repair().check(bob.player, turret, 100));
    }

    @Test
    void withoutAnEconomyNothingBreaks() {
        enable();
        t.edit("config.yml", "enabled: auto", "enabled: false"); // no vouchers either
        t.platform.wallet.active = false;
        t.core.reload();
        assertTrue(t.core.problems().stream().anyMatch(p -> p.contains("repairs")), t.core.problems().toString());
        hurt(10);
        assertEquals(RepairService.Denial.PAYMENT_UNAVAILABLE, repair().check(bob.player, turret, 100));
        MenuView v = openMain(bob);
        assertTrue(t.platform.iconOf(v.at(REPAIR).icon()).lore().stream().anyMatch(l -> l.contains("Payments are unavailable")));
        v.at(REPAIR).click(new MenuClick(bob.player, v, REPAIR, false, false));
        assertEquals(30, health(), 1e-9);
    }

    @Test
    void freeRepairsNeedNoEconomy() {
        enable();
        t.edit("config.yml", "money-per-health: 10", "money-per-health: 0");
        t.platform.wallet.active = false;
        hurt(10);
        assertTrue(repair().repair(bob.player, turret, 100));
        assertEquals(40, health(), 1e-9);
        assertFalse(t.core.problems().stream().anyMatch(p -> p.contains("repairs")), t.core.problems().toString());
    }

    @Test
    void theFreePermissionPaysNothing() {
        enable();
        bob.with(RepairService.PERM_FREE);
        hurt(10);
        assertTrue(repair().repair(bob.player, turret, 100));
        assertEquals(40, health(), 1e-9);
        assertTrue(t.platform.wallet.log.isEmpty());
    }

    @Test
    void aClickOnlyPaysForTheDamageTheMenuShowed() {
        enable();
        hurt(10);
        t.platform.wallet.set(bob.player, 500);
        MenuView v = openMain(bob);
        t.core.health().damage(turret, 5, TurretHealth.Cause.OTHER, null);
        t.platform.now += 11_000;
        v.at(REPAIR).click(new MenuClick(bob.player, v, REPAIR, false, false));
        assertEquals(35, health(), 1e-9);
        assertEquals(400, t.platform.wallet.balance(bob.player));
    }

    @Test
    void whoMayRepairIsASetting() {
        enable();
        t.edit("config.yml", "can-open-menu: false", "can-open-menu: true");
        Mocks.TestPlayer eve = Mocks.player(t.platform, "Eve");
        t.core.trust().add(turret.owner(), eve.id, "Eve");
        t.platform.wallet.set(eve.player, 500);
        hurt(10);
        assertTrue(repair().repair(eve.player, turret, 100), "MANAGERS by default");
        assertTrue(bob.lastMessage().contains("Eve"), bob.lastMessage());
        hurt(10);
        t.edit("config.yml", "who-can-repair: MANAGERS", "who-can-repair: OWNER");
        assertEquals(RepairService.Denial.NOT_OWNER, repair().check(eve.player, turret, 100));
        Mocks.TestPlayer mallory = Mocks.player(t.platform, "Mallory");
        assertEquals(RepairService.Denial.NOT_OWNER, repair().check(mallory.player, turret, 100));
        bob.denied.add(RepairService.PERM_REPAIR);
        assertEquals(RepairService.Denial.NO_PERMISSION, repair().check(bob.player, turret, 100));
    }

    @Test
    void aTypeCanHaveItsOwnPrice() {
        enable();
        t.edit("turrets/burst.yml", "levels:\n", "repair:\n  money-per-health: 2\nlevels:\n");
        hurt(10);
        assertEquals(20, repair().quote(bob.player, turret).price(), 1e-9);
    }

    @Test
    void aMinimumPriceApplies() {
        enable();
        t.edit("config.yml", "minimum-price: 0", "minimum-price: 50");
        hurt(1);
        t.platform.wallet.set(bob.player, 100);
        assertEquals(50, repair().quote(bob.player, turret).price(), 1e-9);
        assertTrue(repair().repair(bob.player, turret, 100));
        assertEquals(50, t.platform.wallet.balance(bob.player));
    }

    @Test
    void afterADowngradeOnlyTheHealthTheTurretHasIsPaidFor() {
        enable();
        hurt(10);
        turret.data().put(TurretHealth.KEY, "500"); // more than its maximum: it was upgraded then, and lowered since
        double max = t.core.health().max(turret, t.burst());

        RepairService.Quote q = repair().quote(bob.player, turret);

        assertEquals(max, q.missing(), 0.001);
    }

    @Test
    void whoCannotPayTheMinimumPriceIsToldTheFullPriceAtOnce() {
        enable();
        t.edit("config.yml", "minimum-price: 0", "minimum-price: 50");
        hurt(20);
        t.platform.wallet.set(bob.player, 49);
        assertEquals(200, repair().quote(bob.player, turret).price(), 1e-9);
        assertFalse(repair().repair(bob.player, turret, 100));
        assertEquals(49, t.platform.wallet.balance(bob.player));
    }
}
