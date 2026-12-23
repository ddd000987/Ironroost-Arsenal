package tw.sunlittown.turrets.ammo;

import tw.sunlittown.turrets.testkit.LegacyAmmo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.ammo.AmmoItem;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The M05 review's open point (decided in M09): a withdrawal whose save is refused because the database has a newer
 * version of the turret (an admin's change from another server, say). The server takes the database's version,
 * which still holds the rounds, so the items must not be handed over as well.
 */
class StaleWithdrawTest {

    @TempDir
    Path dir;

    @BeforeEach
    void legacyAmmo() {
        LegacyAmmo.install(dir);
    }

    @Test
    void aRefusedWithdrawalHandsNothingOverAndKeepsTheRounds() throws Exception {
        TestCore t = new TestCore(dir);
        Mocks.TestPlayer bob = Mocks.player(t.platform, "Bob");
        BlockPos at = TestCore.pos(0, 64, 0);
        Turret turret = t.placeNew(bob, at);
        t.core.ammo().setByCommand(turret, 0);
        AmmoItem shell = t.core.ammo().catalog().get("shell");
        t.platform.putItem(bob.player, 0, "IRON_NUGGET", "shell", 2);
        assertEquals(2, t.core.ammo().deposit(bob.player, turret, shell, 2, -1));
        t.core.requestSave();
        t.core.storage().queue().drain(true);

        // someone else writes a newer version of the turret in the database
        var db = t.core.storage().database();
        db.read(c -> {
            try (PreparedStatement ps = c.prepareStatement("UPDATE " + db.table("units") + " SET revision = revision + 1 WHERE unit_uuid = ?")) {
                ps.setString(1, turret.id().toString());
                return ps.executeUpdate();
            }
        });

        assertEquals(2, t.core.ammo().withdraw(bob.player, turret, shell, 2));
        assertEquals(Map.of(), t.platform.receivedTotals(bob), "nothing handed over");
        Turret now = t.core.turrets().byId(turret.id());
        assertEquals(64, now.ammoAccount().get("shell"), "the database's version still has them");
        assertTrue(bob.messages.stream().anyMatch(m -> m.toLowerCase().contains("changed")), bob.messages.toString());

        // taken out again, the save goes through and the items come
        assertEquals(2, t.core.ammo().withdraw(bob.player, now, shell, 2));
        assertEquals(Map.of("ammo:shell", 2), t.platform.receivedTotals(bob));
        assertEquals(0, t.core.turrets().byId(turret.id()).ammoAccount().get("shell"));
    }
}
