package tw.sunlittown.turrets.ammo;

import tw.sunlittown.turrets.testkit.LegacyAmmo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.ammo.AmmoItem;
import tw.sunlittown.ironroost.store.UnitRecord;
import tw.sunlittown.ironroost.store.WriteResult;
import tw.sunlittown.ironroost.target.Priority;
import tw.sunlittown.ironroost.turret.TurretRecords;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The tick or so between the database refusing a turret's save (someone else wrote a newer version) and the main
 * thread taking that version: nothing done in it may overwrite the other change or hand out rounds the database
 * doesn't have.
 */
class RefusedWindowTest {

    @TempDir
    Path dir;

    @BeforeEach
    void legacyAmmo() {
        LegacyAmmo.install(dir);
    }

    TestCore t;
    Mocks.TestPlayer bob;
    Turret turret;
    AmmoItem shell;

    /** A saved turret with 64 shell rounds (2 items), which the database then changes behind this server's back. */
    private void changedElsewhere(long shellRoundsThere) throws SQLException {
        t = new TestCore(dir);
        bob = Mocks.player(t.platform, "Bob");
        turret = t.placeNew(bob, TestCore.pos(0, 64, 0));
        t.core.ammo().setByCommand(turret, 0);
        shell = t.core.ammo().catalog().get("shell");
        t.platform.putItem(bob.player, 0, "IRON_NUGGET", "shell", 2);
        assertEquals(2, t.core.ammo().deposit(bob.player, turret, shell, 2, -1));
        t.core.requestSave();
        t.core.storage().queue().drain(true);

        var units = t.core.storage().units();
        UnitRecord stored = units.load(turret.id()).orElseThrow();
        long free = stored.totalAmmo() - 64;
        tw.sunlittown.turrets.model.Turret other = TurretRecords.fromRecord(stored);
        tw.sunlittown.ironroost.ammo.AmmoLedger.setTotal(other.ammoAccount(), free + shellRoundsThere,
                t.core.ammo().rules(t.burst()), t.core.ammo().catalog());
        assertEquals(shellRoundsThere, other.ammoAccount().get("shell"));
        assertEquals(WriteResult.DONE, units.save(TurretRecords.toRecord(other, "standalone", stored.revision() + 1),
                stored.revision(), "admin-tool"));
    }

    /** This server's next save is refused; the main thread hasn't taken the database's version yet. */
    private void refusedSaveNotAppliedYet() {
        t.platform.holdSync = true;
        turret.settings().setPriority(Priority.LOWEST_HEALTH);
        t.core.requestSave();
    }

    private long shellsInDatabase() throws SQLException {
        return t.core.storage().units().load(turret.id()).orElseThrow().ammo().stream()
                .filter(e -> e.sourceId().equals("shell")).mapToLong(e -> e.rounds()).sum();
    }

    @Test
    void aWithdrawalInTheWindowHandsNothingOverAndKeepsTheOtherChange() throws Exception {
        changedElsewhere(32);
        refusedSaveNotAppliedYet();
        t.core.ammo().withdraw(bob.player, turret, shell, 2);
        t.platform.runHeldSync();
        t.core.storage().queue().drain(true);
        assertEquals(Map.of(), t.platform.receivedTotals(bob), "nothing handed over");
        assertEquals(32, shellsInDatabase(), "the other change stays");
        assertEquals(32, t.core.turrets().byId(turret.id()).ammoAccount().get("shell"));
    }

    @Test
    void anyOtherChangeInTheWindowDoesNotOverwriteTheOtherOne() throws Exception {
        changedElsewhere(32);
        refusedSaveNotAppliedYet();
        turret.setLevel(2);
        t.core.requestSave();
        t.platform.runHeldSync();
        t.core.storage().queue().drain(true);
        assertEquals(32, shellsInDatabase());
        assertEquals(32, turret.ammoAccount().get("shell"));
        assertEquals(1, turret.level(), "the database's version was taken");
    }

    @Test
    void nothingIsPutInDuringTheWindowSoNothingGetsLost() throws Exception {
        changedElsewhere(32);
        refusedSaveNotAppliedYet();
        t.platform.putItem(bob.player, 0, "IRON_NUGGET", "shell", 1);
        assertEquals(0, t.core.ammo().deposit(bob.player, turret, shell, 1, -1));
        assertEquals(0, t.core.ammo().depositAll(bob.player, turret));
        t.platform.runHeldSync();
        assertEquals(1, t.core.ammo().deposit(bob.player, turret, shell, 1, -1), "works again afterwards");
    }

    @Test
    void aTurretTakenDownInTheWindowStaysRemovedAndGivesOnlyWhatTheDatabaseHas() throws Exception {
        changedElsewhere(32);
        refusedSaveNotAppliedYet();
        t.core.service().pickUp(bob.player, turret);
        t.platform.runHeldSync();
        t.core.storage().queue().drain(true);
        t.core.storage().queue().drain(true);
        assertNull(t.core.turrets().byId(turret.id()));
        assertTrue(t.core.storage().units().state(turret.id()).deleted(), "the removal was not cancelled");
        assertEquals(1, t.platform.receivedTotals(bob).getOrDefault("ammo:shell", 0));
    }

    private void sql(String statement) throws SQLException {
        t.core.storage().database().transaction(c -> {
            try (Statement st = c.createStatement()) {
                st.execute(statement);
            }
            return null;
        });
    }

    /** The turret's row can still be checked, but reading the turret fails. */
    private void breakReads() throws SQLException {
        sql("ALTER TABLE " + t.core.storage().database().table("ammo_balances") + " RENAME TO hidden_balances");
    }

    private void mendReads() throws SQLException {
        sql("ALTER TABLE hidden_balances RENAME TO " + t.core.storage().database().table("ammo_balances"));
    }

    @Test
    void aTurretThatCannotBeReadAgainStaysStillUntilItCan() throws Exception {
        changedElsewhere(32);
        breakReads();
        turret.settings().setPriority(Priority.LOWEST_HEALTH);
        t.core.requestSave();
        t.core.storage().queue().drain(true);
        t.core.ammo().withdraw(bob.player, turret, shell, 2);
        turret.setLevel(2);
        t.core.requestSave();
        t.core.storage().queue().drain(true);
        mendReads();
        assertEquals(32, shellsInDatabase(), "not overwritten");
        assertEquals(Map.of(), t.platform.receivedTotals(bob), "nothing handed over");
        t.core.storage().queue().drain(true);
        assertEquals(32, turret.ammoAccount().get("shell"), "the database's version was taken");
        assertEquals(1, t.core.ammo().withdraw(bob.player, turret, shell, 2), "works again");
    }

    @Test
    void aTurretTakenDownWhileUnreadableIsStillRemoved() throws Exception {
        changedElsewhere(32);
        breakReads();
        turret.settings().setPriority(Priority.LOWEST_HEALTH);
        t.core.requestSave();
        t.core.storage().queue().drain(true);
        t.core.service().pickUp(bob.player, turret);
        t.core.storage().queue().drain(true);
        mendReads();
        for (int i = 0; i < 3; i++) {
            t.core.storage().queue().drain(true);
        }
        assertTrue(t.core.storage().units().state(turret.id()).deleted());
        assertEquals(1, t.platform.receivedTotals(bob).getOrDefault("ammo:shell", 0));
    }

    @Test
    void nothingIsBoughtForATurretDuringTheWindow() throws Exception {
        changedElsewhere(32);
        refusedSaveNotAppliedYet();
        t.core.storage().queue().drain(true);
        assertFalse(t.core.upgrades().upgrade(bob.player, turret));
        assertEquals(1, turret.level());
        assertFalse(t.core.ammo().setByCommand(turret, 640));
    }

    @Test
    void aRemovalThatItselfIsRefusedGivesOnlyWhatTheDatabaseHas() throws Exception {
        changedElsewhere(32);
        t.core.service().pickUp(bob.player, turret);
        t.core.storage().queue().drain(true);
        t.core.storage().queue().drain(true);
        assertTrue(t.core.storage().units().state(turret.id()).deleted());
        assertEquals(1, t.platform.receivedTotals(bob).getOrDefault("ammo:shell", 0));
    }

    @Test
    void aRemovalThatIsRefusedHandsOutOnlyOnceTheNewerVersionIsRemovedToo() throws Exception {
        changedElsewhere(32);
        String units = t.core.storage().database().table("units");
        sql("ALTER TABLE " + units + " RENAME TO hidden_units");
        t.core.service().pickUp(bob.player, turret); // the ammo waits for the removal, which can't be written yet
        sql("ALTER TABLE hidden_units RENAME TO " + units);
        assertEquals(0, t.core.storage().queue().refusedCount());
        // the removal finds a newer version and changes no row; the one of that version fails for now
        sql("CREATE TRIGGER no_removal BEFORE UPDATE ON " + units + " BEGIN SELECT RAISE(ABORT, 'not now'); END");
        t.core.storage().queue().drain(true);
        assertEquals(1, t.core.storage().queue().refusedCount());
        assertFalse(t.core.storage().units().state(turret.id()).deleted());
        assertEquals(0, t.platform.receivedTotals(bob).getOrDefault("ammo:shell", 0), "it is still in the database");
        sql("DROP TRIGGER no_removal");
        t.core.storage().queue().drain(true);
        assertTrue(t.core.storage().units().state(turret.id()).deleted());
        assertEquals(1, t.platform.receivedTotals(bob).getOrDefault("ammo:shell", 0));
    }
}
