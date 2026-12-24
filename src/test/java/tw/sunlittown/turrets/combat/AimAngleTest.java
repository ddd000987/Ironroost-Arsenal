package tw.sunlittown.turrets.combat;

import org.bukkit.entity.EntityType;
import org.bukkit.entity.Zombie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;
import tw.sunlittown.turrets.type.TurretType;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** A turret's gun only tilts so far up and down ({@code aim-up-degrees}, {@code aim-down-degrees}). */
class AimAngleTest {

    @TempDir
    Path dir;

    @Test
    void whatIsTooHighOrTooLowIsLeftAlone() {
        assertFalse(shoots(2, 72), "nearly overhead");
        assertTrue(shoots(8, 70), "about 30 degrees up");
        assertTrue(shoots(6, 62), "about 25 degrees down");
        assertFalse(shoots(2, 60), "at the foot of a tower");
    }

    private boolean shoots(double x, double y) {
        TestCore t = new TestCore(dir.resolve(x + "_" + y), () -> 0L);
        t.placeType(Mocks.player(t.platform, "Owner"), "machine_gun", TestCore.pos(0, 64, 0));
        t.platform.entities.add(Mocks.mob(Zombie.class, EntityType.ZOMBIE, x, y, 0.5, 2000));
        for (int i = 0; i < 60; i++) {
            t.platform.runRepeating();
        }
        return !t.platform.hits.isEmpty();
    }

    @Test
    void theBundledTurretsHaveTheirLimits() {
        TestCore t = new TestCore(dir, () -> 0L);
        limits(t, "machine_gun", 60, 45);
        limits(t, "rapid", 45, 40);
        limits(t, "freeze", 45, 40);
        limits(t, "siege", 30, 30);
        limits(t, "healing", 90, 90);
        limits(t, "anti_air", 90, 90);
    }

    private static void limits(TestCore t, String id, double up, double down) {
        TurretType type = t.core.types().get(id);
        assertEquals(up, type.aimUp(), id);
        assertEquals(down, type.aimDown(), id);
    }
}
