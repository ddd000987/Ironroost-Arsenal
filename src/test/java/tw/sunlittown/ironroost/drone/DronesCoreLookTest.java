package tw.sunlittown.ironroost.drone;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Bundled drone helmet custom model data strings, preserved skins/names, and custom overrides. */
class DronesCoreLookTest {

    private static final List<String> BUNDLED_DRONES = List.of(
            "faf_missile", "flamethrower", "healing", "laser", "lightning",
            "machine_gun", "mortar", "rocket", "shield_generator", "teleport");

    @TempDir
    Path dir;

    @Test
    void allTenBundledDronesCarryExpectedCustomModelDataAndRetainSkinsAndNames() {
        DroneWorld w = new DroneWorld(dir);
        try {
            Mocks.TestPlayer p = w.join("Alex");
            for (String id : BUNDLED_DRONES) {
                w.unlock(p, id);
                w.summon(p, id);
                FakePlatform.FakeBody body = w.platform.bodies.spawned.getLast();
                assertEquals("ironroost:drone/" + id, body.look.customModelData(), "drone " + id);
                assertFalse(body.look.headTexture().isBlank(), "skin retained for " + id);
                assertEquals("PLAYER_HEAD", body.look.material(), "material for " + id);
                assertNotNull(body.look.name(), "name retained for " + id);
            }
        } finally {
            w.core.stop();
        }
    }

    @Test
    void nonPlayerHeadMaterialOverrideSuppressesBundledCustomModelData() {
        DroneWorld w = new DroneWorld(dir);
        try {
            w.edit("drones/machine_gun.yml",
                    "https://textures.minecraft.net/texture/3ff4b8e8deafc60c3319f449e5581b33efc2c1fb6ca8bdbe4c7227621b8b7",
                    "");
            w.edit("drones/machine_gun.yml", "head-material: PLAYER_HEAD", "head-material: IRON_BLOCK");
            Mocks.TestPlayer p = w.join("Alex");
            w.unlock(p, "machine_gun");
            w.summon(p, "machine_gun");
            FakePlatform.FakeBody body = w.platform.bodies.spawned.getLast();
            assertEquals("IRON_BLOCK", body.look.material());
            assertEquals("", body.look.customModelData());
        } finally {
            w.core.stop();
        }
    }

    @Test
    void customDroneTypeWithoutBundledIdUsesVanillaFallback() {
        DroneWorld w = new DroneWorld(dir);
        try {
            DroneType base = w.drones().type("machine_gun");
            DroneType custom = new DroneType(
                    new tw.sunlittown.ironroost.weapon.UnitTypeDef(
                            base.def().kind(), "custom_drone", base.def().file(),
                            base.def().weapon(), base.def().groups(), base.def().settings()),
                    base.targeting(), base.flight(), base.effects(), base.damageType(),
                    base.headTexture(), base.headMaterial(), base.name(), base.dead(),
                    base.hitDamage(), base.stationary(), base.looks());
            assertEquals("", DronesCore.resolveCustomModelData(custom, "default", 1, custom.look("default", 1)));
        } finally {
            w.core.stop();
        }
    }
}
