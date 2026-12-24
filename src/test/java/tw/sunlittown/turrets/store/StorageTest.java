package tw.sunlittown.turrets.store;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.ironroost.target.Priority;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.turrets.model.TargetSettings;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class StorageTest {

    static Turret turret(String world, int x) {
        Map<TargetCategory, Boolean> targets = new EnumMap<>(TargetCategory.class);
        targets.put(TargetCategory.PLAYERS, true);
        targets.put(TargetCategory.MONSTERS, false);
        targets.put(TargetCategory.ANIMALS, true);
        targets.put(TargetCategory.OTHERS, false);
        Turret t = new Turret(UUID.randomUUID(), "burst", UUID.randomUUID(), "Alice", new BlockPos(world, x, 70, -5),
                123456L, 3, 42, new TargetSettings(false, targets, Priority.HIGHEST_HEALTH));
        t.data().put("peacekeeping-until", "99");
        return t;
    }

    TurretStorage storage(Path dir) {
        return new TurretStorage(dir.resolve("data/turrets.yml"), Logger.getLogger("test"));
    }

    @Test
    void roundTripKeepsEverything(@TempDir Path dir) throws Exception {
        TurretStorage s = storage(dir);
        Turret a = turret("world", 1);
        Turret b = turret("world_nether", -200);
        s.write(s.snapshot(List.of(a, b)));
        List<String> problems = new ArrayList<>();
        List<Turret> loaded = s.load(problems);
        assertEquals(List.of(), problems);
        assertEquals(2, loaded.size());
        Turret c = loaded.stream().filter(t -> t.id().equals(a.id())).findFirst().orElseThrow();
        assertEquals(a.owner(), c.owner());
        assertEquals("Alice", c.ownerName());
        assertEquals(a.pos(), c.pos());
        assertEquals(123456L, c.placedAt());
        assertEquals(3, c.level());
        assertEquals(42, c.ammo());
        assertFalse(c.settings().enabled());
        assertTrue(c.settings().targets(TargetCategory.PLAYERS));
        assertFalse(c.settings().targets(TargetCategory.MONSTERS));
        assertEquals(Priority.HIGHEST_HEALTH, c.settings().priority());
        assertEquals("99", c.data().get("peacekeeping-until"));
    }

    @Test
    void secondWriteKeepsABackup(@TempDir Path dir) throws Exception {
        TurretStorage s = storage(dir);
        s.write(s.snapshot(List.of(turret("world", 1))));
        s.write(s.snapshot(List.of(turret("world", 1), turret("world", 2))));
        assertTrue(Files.exists(dir.resolve("data/turrets.yml.bak")));
        assertEquals(2, s.load(new ArrayList<>()).size());
    }

    @Test
    void badEntriesAreSkippedButNotLostOnSave(@TempDir Path dir) throws Exception {
        TurretStorage s = storage(dir);
        Turret good = turret("world", 1);
        String text = s.snapshot(List.of(good)) + "\n  not-a-uuid:\n    world: world\n    owner: also-bad\n";
        Files.createDirectories(dir.resolve("data"));
        Files.writeString(dir.resolve("data/turrets.yml"), text);
        List<String> problems = new ArrayList<>();
        List<Turret> loaded = s.load(problems);
        assertEquals(1, loaded.size());
        assertEquals(1, problems.size(), problems.toString());
        s.write(s.snapshot(loaded));
        assertTrue(Files.readString(dir.resolve("data/turrets.yml")).contains("not-a-uuid"),
                "the unreadable entry stays in the file so nothing is lost");
    }

    @Test
    void brokenFileUsesBackup(@TempDir Path dir) throws Exception {
        TurretStorage s = storage(dir);
        s.write(s.snapshot(List.of(turret("world", 1))));
        s.write(s.snapshot(List.of(turret("world", 1))));
        Files.writeString(dir.resolve("data/turrets.yml"), "turrets: [ {{{ broken");
        List<String> problems = new ArrayList<>();
        assertEquals(1, s.load(problems).size());
        assertEquals(1, problems.size());
    }

    /*
     * M04: turrets are kept in the database. data/turrets.yml is only read once (Ironroost-Arsenal 0.1 to 0.3 kept turrets
     * there) and moved into the database. This test replaces brokenFileWithoutBackupStopsSaving: a broken old file is
     * still never overwritten, but it no longer stops new turrets from being saved (they go to the database).
     */
    @Test
    void aBrokenOldFileIsLeftAsItIsAndNewTurretsAreStillSaved(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("data"));
        Files.writeString(dir.resolve("data/turrets.yml"), "turrets: [ {{{ broken");
        TestCore t = new TestCore(dir);
        assertTrue(t.core.problems().stream().anyMatch(x -> x.contains("data/turrets.yml")), t.core.problems().toString());
        Mocks.TestPlayer p = Mocks.player(t.platform, "Bob");
        Turret placed = t.place(p, TestCore.pos(0, 64, 0));
        t.core.stop();
        assertEquals("turrets: [ {{{ broken", Files.readString(dir.resolve("data/turrets.yml")),
                "the broken file is left for a person to fix");
        assertNotNull(new TestCore(dir).core.turrets().byId(placed.id()), "the new turret was saved in the database");
    }

    @Test
    void theOldFileIsMovedIntoTheDatabaseOnceAndKept(@TempDir Path dir) throws Exception {
        TurretStorage s = storage(dir);
        Turret a = turret("world", 1);
        Turret b = turret("world_nether", -200);
        s.write(s.snapshot(List.of(a, b)));
        TestCore first = new TestCore(dir);
        assertEquals(2, first.core.turrets().size());
        Turret back = first.core.turrets().byId(a.id());
        assertEquals(Priority.HIGHEST_HEALTH, back.settings().priority());
        assertEquals(42, back.ammo());
        assertEquals("99", back.data().get("peacekeeping-until"));
        assertFalse(Files.exists(dir.resolve("data/turrets.yml")));
        assertTrue(Files.exists(dir.resolve("data/turrets.yml.imported")), "the old file is kept under another name");
        first.core.turrets().remove(back);
        first.core.requestSave();
        first.core.stop();
        TestCore second = new TestCore(dir);
        assertEquals(1, second.core.turrets().size(), "the file isn't read again, so the removed turret stays removed");
    }

    @Test
    void anOldTurretTheDatabaseRefusesIsReportedAndTriedAgainNextStart(@TempDir Path dir) throws Exception {
        TestCore first = new TestCore(dir);
        Mocks.TestPlayer p = Mocks.player(first.platform, "Bob");
        Turret placed = first.place(p, TestCore.pos(3, 64, 3));
        first.core.stop();

        // an old file comes back with a turret on that same block (another id) and one elsewhere
        BlockPos taken = placed.pos();
        Turret clash = new Turret(UUID.randomUUID(), "burst", UUID.randomUUID(), "Carol",
                new BlockPos(taken.world(), taken.x(), taken.y(), taken.z()), 1L, 1, 0, turret("world", 0).settings().copy());
        Turret fine = turret("world", 40);
        TurretStorage s = storage(dir);
        s.write(s.snapshot(List.of(clash, fine)));

        TestCore second = new TestCore(dir);
        assertNotNull(second.core.turrets().byId(fine.id()), "the turret that fits is moved in");
        assertNotNull(second.core.turrets().byId(placed.id()), "the stored turret stays");
        assertNull(second.core.turrets().byId(clash.id()));
        assertTrue(second.core.problems().stream().anyMatch(x -> x.contains(clash.shortId())), second.core.problems().toString());
        assertTrue(Files.exists(dir.resolve("data/turrets.yml")), "kept, so the refused turret isn't lost");

        second.core.turrets().remove(second.core.turrets().byId(placed.id()));
        second.core.requestSave();
        second.core.stop();
        TestCore third = new TestCore(dir);
        assertNotNull(third.core.turrets().byId(clash.id()), "with its block free it goes in on the next start");
        assertEquals(2, third.core.turrets().size(), "the one already moved is not added twice");
        assertTrue(Files.exists(dir.resolve("data/turrets.yml.imported")));
        assertFalse(Files.exists(dir.resolve("data/turrets.yml")));
    }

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

    /* M04: the check reads the database instead of data/turrets.yml (where turrets are kept now). */
    @Test
    void placingSavesInTheBackground(@TempDir Path dir) throws Exception {
        TestCore t = new TestCore(dir);
        Mocks.TestPlayer p = Mocks.player(t.platform, "Bob");
        Turret placed = t.place(p, TestCore.pos(5, 64, 5));
        assertTrue(t.platform.asyncRuns > 0);
        assertEquals("Bob", t.core.storage().units().load(placed.id()).orElseThrow().ownerName());
    }

    /* M04: the check reads the database instead of data/turrets.yml (where turrets are kept now). */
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
        TurretStorage s = storage(dir);
        Turret odd = turret("world", 1);
        odd.setTypeId("removed-type");
        s.write(s.snapshot(List.of(odd)));
        TestCore t = new TestCore(dir);
        assertNotNull(t.core.turrets().byId(odd.id()));
        assertTrue(t.core.problems().stream().anyMatch(x -> x.contains("removed-type")));
    }
}
