package tw.sunlittown.turrets.display;

import org.bukkit.entity.EntityType;
import org.bukkit.entity.Zombie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.health.TurretHealth;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Floating damage numbers and the turning heads on top of turrets. */
class EffectsDisplayTest {

    @TempDir
    Path dir;
    TestCore t;
    Mocks.TestPlayer owner;
    Turret turret;
    Zombie zombie;

    @BeforeEach
    void setUp() {
        t = new TestCore(dir);
        owner = Mocks.player(t.platform, "Owner");
        turret = t.place(owner, TestCore.pos(0, 64, 0));
        zombie = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 5, 64, 0, 20);
        t.platform.entities.add(zombie);
    }

    // ------------------------------------------------------------------ numbers

    @Test
    void hitsShowANumberAboveTheTarget() {
        t.fire();
        assertEquals(List.of("-4.0"), t.platform.visuals.numberTexts());
        var n = t.platform.visuals.numbers.getFirst();
        assertTrue(n.at().getY() > 65, "above its head");
        assertNull(n.viewers(), "everyone nearby sees it");
    }

    @Test
    void numbersCanBeForOwnerAndTargetOnly() {
        t.edit("config.yml", "  only-owner-and-target: false", "  only-owner-and-target: true");
        t.fire();
        assertEquals(List.of(owner.id), t.platform.visuals.numbers.getFirst().viewers());
    }

    @Test
    void missesShowToo() {
        t.edit("types/burst.yml", "    accuracy: 1.0\n    max-ammo: 256", "    accuracy: 0.0\n    max-ammo: 256");
        t.fire();
        assertEquals(List.of("miss"), t.platform.visuals.numberTexts());
    }

    @Test
    void eachKindAndTheWholeThingCanBeSwitchedOff() {
        t.edit("config.yml", "    damage: true\n    critical: true", "    damage: false\n    critical: true");
        t.fire();
        assertTrue(t.platform.visuals.numbers.isEmpty());
        t.edit("config.yml", "    damage: false\n    critical: true", "    damage: true\n    critical: true");
        t.edit("config.yml", "  # Switches damage numbers as a whole\n  enabled: true", "  # Switches damage numbers as a whole\n  enabled: false");
        t.fire();
        t.core.health().damage(turret, 3, TurretHealth.Cause.OTHER, null);
        assertTrue(t.platform.visuals.numbers.isEmpty());
    }

    @Test
    void decimalsCanBeChanged() {
        t.edit("config.yml", "  decimals: 1", "  decimals: 0");
        t.fire();
        assertEquals(List.of("-4"), t.platform.visuals.numberTexts());
    }

    // ------------------------------------------------------------------ heads

    @Test
    void turretsGetAHeadThatTurnsToTheTarget() {
        t.core.heads().upkeep();
        assertEquals("CROSSBOW", t.platform.visuals.heads.get(turret.id()).item());
        t.fire();
        float[] aim = t.platform.visuals.aims.get(turret.id());
        assertNotNull(aim);
        assertEquals(-90, aim[0], 10, "east is -90 degrees in Minecraft");
        assertEquals(1, t.platform.visuals.headsMade);
        t.core.heads().upkeep();
        assertEquals(1, t.platform.visuals.headsMade, "not made again every second");
    }

    @Test
    void siegeHeadsPointUpward() {
        Turret siege = t.placeType(owner, "siege", TestCore.pos(0, 64, 20));
        t.platform.entities.add(Mocks.mob(Zombie.class, EntityType.ZOMBIE, 0, 64, 30, 20));
        t.core.heads().upkeep();
        assertEquals("DISPENSER", t.platform.visuals.heads.get(siege.id()).item());
        t.fire();
        assertEquals(-35, t.platform.visuals.aims.get(siege.id())[1], 1e-6);
    }

    @Test
    void headsGoWithTheTurret() {
        t.core.heads().upkeep();
        t.core.health().damage(turret, 1000, TurretHealth.Cause.OTHER, null);
        assertFalse(t.platform.visuals.heads.containsKey(turret.id()));
    }

    @Test
    void headsCanBeSwitchedOff() {
        t.core.heads().upkeep();
        t.edit("types/burst.yml", "head:\n  enabled: true", "head:\n  enabled: false");
        t.core.heads().upkeep();
        assertTrue(t.platform.visuals.heads.isEmpty(), "this type has none");
        t.edit("types/burst.yml", "head:\n  enabled: false", "head:\n  enabled: true");
        t.edit("config.yml", "When off, turrets have no head\n  enabled: true", "When off, turrets have no head\n  enabled: false");
        t.core.heads().upkeep();
        t.fire();
        assertTrue(t.platform.visuals.heads.isEmpty());
        assertTrue(t.platform.visuals.aims.isEmpty());
    }

    @Test
    void stoppingThePluginRemovesHeads() {
        t.core.heads().upkeep();
        t.core.stop();
        assertTrue(t.platform.visuals.heads.isEmpty());
    }
}
