package tw.sunlittown.turrets.display;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.model.Facing;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Facing from placement, following a locked target, turning back and sweeping. */
class TurretHeadMotionTest {

    @TempDir
    Path dir;

    private TestCore tc;
    private Turret turret;
    private LivingEntity target;
    private LivingEntity locked;

    @BeforeEach
    void start() {
        tc = new TestCore(dir);
        Mocks.TestPlayer owner = Mocks.player(tc.platform, "Alex");
        owner.location = new Location(Mocks.WORLD, 0.5, 64, -2.5, -100f, 30f); // looking east, a little north
        turret = tc.placeNew(owner, TestCore.pos(0, 64, 0));
        tc.core.heads().follow((t, preferred) -> locked);
        target = mock(LivingEntity.class);
        standAt(0.5, 10.5); // south
        when(target.getHeight()).thenReturn(2.0);
    }

    @AfterEach
    void stop() {
        tc.core.stop();
    }

    private void standAt(double x, double z) {
        when(target.getLocation()).thenReturn(new Location(Mocks.WORLD, x, 64.3, z));
    }

    /** Runs ticks of the heads alone and returns the yaw and pitch of every turn that was sent. */
    private List<float[]> run(int ticks) {
        List<float[]> sent = new ArrayList<>();
        for (int i = 0; i < ticks; i++) {
            float[] before = tc.platform.visuals.aims.get(turret.id());
            tc.core.heads().tick();
            float[] after = tc.platform.visuals.aims.get(turret.id());
            if (after != before) {
                sent.add(after);
            }
        }
        return sent;
    }

    @Test
    void theEightDirectionsAreSnapped() {
        float[] looked = {0, 22, 23, 45, 90, 135, 180, 225, 270, 315, 337, 338, 359, -1, -45, -90, -135, -180, -350, 720};
        int[] snapped = {0, 0, 45, 45, 90, 135, 180, 225, 270, 315, 315, 0, 0, 0, 315, 270, 225, 180, 0, 0};
        for (int i = 0; i < looked.length; i++) {
            assertEquals(snapped[i], Facing.snap(looked[i]), "yaw " + looked[i]);
        }
    }

    @Test
    void itFacesThePlayerWhoPlacedItAndThatIsSaved() {
        assertEquals("90", turret.data().get(Facing.KEY), "west, towards the player who looks east");
        tc.core.stop();
        tc = new TestCore(dir);
        Turret loaded = tc.core.turrets().byId(turret.id());
        assertNotNull(loaded);
        assertEquals(90f, Facing.of(loaded));
        loaded.data().remove(Facing.KEY);
        assertEquals(0f, Facing.of(loaded), "without the key it faces south");
    }

    @Test
    void aLockedTargetIsFollowedWithoutFiring() {
        tc.core.heads().upkeep();
        locked = target;
        List<float[]> first = run(TurretHeads.TRACK_TICKS);
        assertEquals(1, first.size());
        assertEquals(0f, first.getFirst()[0], 0.01f);
        assertFalse(tc.core.heads().recoiling(turret.id()), "no kick without a shot");

        assertTrue(run(30).isEmpty(), "nothing is sent while nothing changes");
        standAt(0.55, 10.5); // less than a degree
        assertTrue(run(30).isEmpty());

        standAt(-9.5, 0.5); // west
        List<float[]> turned = run(30);
        assertEquals(1, turned.size());
        assertEquals(90f, turned.getFirst()[0], 0.01f);
    }

    @Test
    void itTurnsBackAfterTheIdleTimeAndSweepsAroundTheFacing() {
        tc.core.heads().upkeep();
        locked = target;
        run(TurretHeads.TRACK_TICKS);
        locked = null;
        tc.platform.now += 2900;
        assertTrue(run(30).isEmpty(), "it waits idle-after-seconds");

        tc.platform.now += 200;
        List<float[]> back = run(TurretHeads.TRACK_TICKS);
        assertEquals(1, back.size());
        assertEquals(90f, back.getFirst()[0], 0.01f);
        assertEquals(0f, back.getFirst()[1], 0.01f);

        // one period is 8 seconds: two periods of steps
        List<float[]> swept = run(320 + TurretHeads.RETURN_TICKS);
        assertTrue(swept.size() <= 320 / TurretHeads.SWEEP_TICKS + 1, "at most one turn every few ticks");
        double min = swept.stream().mapToDouble(a -> a[0]).min().orElseThrow();
        double max = swept.stream().mapToDouble(a -> a[0]).max().orElseThrow();
        assertTrue(min >= 45 - 0.01 && min < 47, "low end " + min);
        assertTrue(max <= 135 + 0.01 && max > 133, "high end " + max);
        int crossings = 0;
        for (int i = 1; i < swept.size(); i++) {
            if ((swept.get(i - 1)[0] - 90) * (swept.get(i)[0] - 90) < 0 || swept.get(i)[0] == 90f) {
                crossings++;
            }
        }
        assertTrue(crossings >= 3 && crossings <= 5, "two periods cross the middle about four times: " + crossings);
    }

    @Test
    void aFastSweepTakesSmallerSteps() {
        tc.core.heads().upkeep();
        int slow = run(360).size();
        assertTrue(slow > 0 && slow <= 360 / TurretHeads.SWEEP_TICKS, "steps " + slow);

        tc.edit("config.yml", "sweep-seconds: 8", "sweep-seconds: 4");
        tc.core.heads().upkeep();
        int fast = run(360).size();
        assertTrue(fast > 360 / TurretHeads.SWEEP_TICKS && fast <= 360 / TurretHeads.FAST_SWEEP_TICKS, "steps " + fast);
    }

    @Test
    void sweepZeroKeepsTheHeadStill() {
        tc.edit("config.yml", "sweep-degrees: 90", "sweep-degrees: 0");
        tc.core.heads().follow((t, preferred) -> locked);
        tc.core.heads().upkeep();
        assertTrue(run(400).isEmpty());
        locked = target;
        assertEquals(1, run(TurretHeads.TRACK_TICKS).size());
        locked = null;
        tc.platform.now += 3000;
        assertEquals(1, run(400).size(), "only the turn back");
    }

    @Test
    void aTurretThatIsOffFacesAheadAndLowersItsHeadUntilItIsOnAgain() {
        tc.core.heads().upkeep();
        locked = target;
        run(TurretHeads.TRACK_TICKS);
        turret.settings().setEnabled(false);
        List<float[]> down = run(400); // at once, although the target is still locked
        assertEquals(1, down.size(), "it goes down and stays there");
        assertEquals(90f, down.getFirst()[0], 0.01f);
        assertEquals(25f, down.getFirst()[1], 0.01f);

        turret.settings().setEnabled(true);
        locked = null;
        List<float[]> up = run(TurretHeads.TRACK_TICKS);
        assertEquals(1, up.size(), "it comes up without waiting");
        assertEquals(90f, up.getFirst()[0], 0.01f);
        assertEquals(0f, up.getFirst()[1], 0.01f);
        assertFalse(run(160).isEmpty(), "and sweeps again");

        turret.settings().setEnabled(false);
        run(TurretHeads.TRACK_TICKS);
        turret.settings().setEnabled(true);
        locked = target;
        assertEquals(0f, run(TurretHeads.TRACK_TICKS).getFirst()[0], 0.01f, "a target is faced straight away");
    }

    @Test
    void theHeadOfATurretThatWasOffBeforeARestartGoesDownAgain() {
        turret.settings().setEnabled(false);
        tc.core.heads().upkeep();
        assertEquals(25f, run(TurretHeads.TRACK_TICKS).getFirst()[1], 0.01f);
    }

    @Test
    void theTurretLoopsLockIsFollowedByTheCore() {
        tc.core.stop();
        tc = new TestCore(dir);
        Turret loaded = tc.core.turrets().byId(turret.id());
        tc.platform.putBlock(loaded.pos(), tc.burst().block());
        tc.core.heads().upkeep();
        LivingEntity zombie = Mocks.mob(org.bukkit.entity.Zombie.class, org.bukkit.entity.EntityType.ZOMBIE, 0.5, 64, 6.5, 20);
        tc.core.ticker().runtime(loaded).lock().lock(List.of(zombie), tc.core.ticker().tick());
        turret = loaded;
        List<float[]> sent = run(TurretHeads.TRACK_TICKS);
        assertEquals(1, sent.size());
        assertEquals(0f, sent.getFirst()[0], 0.01f);
    }
}
