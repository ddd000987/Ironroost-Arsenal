package tw.sunlittown.ironroost.drone.weapon;

import org.bukkit.Location;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tw.sunlittown.turrets.platform.ProjectileLook;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** What holds for the mortar's shell and the missile alike. */
class BlastProjectileTest {

    static List<DroneWeapon> weapons() {
        return List.of(new MortarWeapon(), new HomingMissileWeapon());
    }

    @ParameterizedTest
    @MethodSource("weapons")
    void itIsSeenFlyingUntilItIsOver(DroneWeapon weapon) {
        FakeShot shot = new FakeShot();
        shot.target(10, 64, 0);
        weapon.fire(shot);
        assertTrue(shot.visuals.seen.isEmpty(), "shown from its first tick on");
        List<Location> way = shot.fly(200);
        assertEquals(1, shot.visuals.seen.size());
        var seen = shot.visuals.seen.getFirst();
        assertEquals(way.subList(0, way.size() - 1), seen.way, "it goes where the projectile goes");
        assertEquals(weapon instanceof MortarWeapon ? ProjectileLook.MORTAR : ProjectileLook.MISSILE, seen.style.look());
        assertFalse(seen.gone);
        shot.launched.getFirst().gone();
        assertTrue(seen.gone);
        shot.launched.getFirst().gone(); // a second time does nothing
    }

    @ParameterizedTest
    @MethodSource("weapons")
    void theServersFilesCanChangeWhatIsSeen(DroneWeapon weapon) {
        FakeShot shot = new FakeShot();
        shot.settings.set(weapon.id() + ".shell.item", "SNOWBALL");
        shot.settings.set(weapon.id() + ".shell.scale", 0.9);
        shot.target(10, 64, 0);
        weapon.fire(shot);
        shot.fly(200);
        var style = shot.visuals.seen.getFirst().style;
        assertEquals("SNOWBALL", style.item());
        assertNull(style.look(), "the pack's model is for the bundled item only");
        assertEquals(0.9f, style.scale());
    }

    @ParameterizedTest
    @MethodSource("weapons")
    void itExplodesOnceHoweverOftenItIsMoved(DroneWeapon weapon) {
        FakeShot shot = new FakeShot();
        shot.target(10, 64, 0);
        weapon.fire(shot);
        shot.fly(200);
        for (int i = 0; i < 5; i++) {
            shot.launched.getFirst().step();
        }
        assertEquals(1, shot.visuals.blasts.size());
        assertEquals(1, shot.strikes.size());
    }

    @ParameterizedTest
    @MethodSource("weapons")
    void nothingIsAskedAboutAnUnloadedChunk(DroneWeapon weapon) {
        FakeShot shot = new FakeShot();
        shot.muzzle.add(3, 0, 3);
        shot.target(28, 64, 28);
        // everything but the drone's own chunk: the diagonal way touches a corner
        shot.unloaded = l -> l.getBlockX() >= 16 || l.getBlockZ() >= 16;
        weapon.fire(shot);
        shot.lookedAt.clear();
        shot.fly(200);
        assertFalse(shot.lookedAt.isEmpty());
        assertTrue(shot.lookedAt.stream().noneMatch(shot.unloaded), "nothing there was looked at");
        assertTrue(shot.visuals.blasts.isEmpty(), "it ends quietly");
        assertTrue(shot.strikes.isEmpty());
    }

    @ParameterizedTest
    @MethodSource("weapons")
    void aStepAcrossACornerAsksAboutTheChunkItTouchesOnTheWay(DroneWeapon weapon) {
        FakeShot shot = new FakeShot();
        shot.muzzle.add(3, 0, 3.05);
        shot.target(28, 64, 28.05);
        shot.unloaded = l -> l.getBlockX() < 16 && l.getBlockZ() >= 16; // only the chunk beside the way
        weapon.fire(shot);
        shot.fly(200);
        for (Location at : shot.lookedAt) {
            assertFalse(shot.unloaded.test(at), at.toString());
        }
        assertTrue(shot.visuals.blasts.isEmpty());
    }

    @ParameterizedTest
    @MethodSource("weapons")
    void withoutItsDroneItLeavesNoBlastAndNoDamage(DroneWeapon weapon) {
        FakeShot shot = new FakeShot();
        shot.target(10, 64, 0);
        weapon.fire(shot);
        shot.current = false;
        shot.fly(200);
        assertTrue(shot.visuals.blasts.isEmpty());
        assertTrue(shot.strikes.isEmpty());
    }

    @ParameterizedTest
    @MethodSource("weapons")
    void aHitAnotherPluginCancelledHasNoEffects(DroneWeapon weapon) {
        for (boolean dealt : new boolean[] {true, false}) {
            FakeShot shot = new FakeShot();
            shot.settings.set(weapon.id() + ".on-hit.chance", 1);
            shot.settings.set(weapon.id() + ".on-hit.players-only", false);
            shot.settings.set(weapon.id() + ".on-hit.effects", List.of(java.util.Map.of("effect", "NAUSEA", "seconds", 3)));
            shot.outcome = dealt ? shot.outcome : tw.sunlittown.ironroost.combat.DamageResult.CANCELLED;
            shot.target(10, 64, 0);
            weapon.fire(shot);
            shot.fly(200);
            assertEquals(1, shot.strikes.size());
            assertEquals(dealt ? 1 : 0, shot.actions.potions.size());
        }
    }
}
