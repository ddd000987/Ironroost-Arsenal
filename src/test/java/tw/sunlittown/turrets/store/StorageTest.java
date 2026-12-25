package tw.sunlittown.turrets.store;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.target.Priority;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class StorageTest {

    @Test
    void turretsSurviveARestart(@TempDir Path dir) {
        TestCore first = new TestCore(dir);
        Mocks.TestPlayer p = Mocks.player(first.platform, "Bob");
        Turret placed = first.place(p, TestCore.pos(5, 64, 5));
        placed.settings().setPriority(Priority.FARTHEST);
        first.core.stop();

        TestCore second = new TestCore(dir);
        Turret back = second.core.turrets().at(TestCore.pos(5, 64, 5));
        assertNotNull(back);
        assertEquals(placed.id(), back.id());
        assertEquals(Priority.FARTHEST, back.settings().priority());
    }

    @Test
    void placingSavesInTheBackground(@TempDir Path dir) throws Exception {
        TestCore t = new TestCore(dir);
        Mocks.TestPlayer p = Mocks.player(t.platform, "Bob");
        Turret placed = t.place(p, TestCore.pos(5, 64, 5));
        assertTrue(t.platform.asyncRuns > 0);
        assertEquals("Bob", t.core.storage().units().load(placed.id()).orElseThrow().ownerName());
    }

    @Test
    void menuChangesAreSavedByAutosave(@TempDir Path dir) throws Exception {
        TestCore t = new TestCore(dir);
        Mocks.TestPlayer p = Mocks.player(t.platform, "Bob");
        Turret turret = t.place(p, TestCore.pos(5, 64, 5));
        turret.settings().setPriority(Priority.LOWEST_HEALTH);
        t.core.turrets().markDirty();
        t.platform.runRepeating();
        assertEquals("LOWEST_HEALTH", t.core.storage().units().load(turret.id()).orElseThrow().targetSettings().get("priority"));
        assertFalse(t.core.turrets().isDirty());
    }

    @Test
    void unknownTypeIsKeptAndReported(@TempDir Path dir) throws Exception {
        TestCore first = new TestCore(dir);
        Turret odd = first.place(Mocks.player(first.platform, "Bob"), TestCore.pos(5, 64, 5));
        odd.setTypeId("removed-type");
        first.core.turrets().markDirty();
        first.core.stop();
        TestCore t = new TestCore(dir);
        assertNotNull(t.core.turrets().byId(odd.id()));
        assertTrue(t.core.problems().stream().anyMatch(x -> x.contains("removed-type")));
    }
}
