package tw.sunlittown.turrets.display;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.health.TurretHealth;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Low-health sparse smoke upkeep cue and destruction spark accent for turrets. */
class TurretDamageVisualsTest {

    @TempDir
    Path dir;

    private static void change(TestCore tc, String key, boolean value) throws Exception {
        var file = tc.platform.dataFolder.resolve("config.yml").toFile();
        var settings = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
        settings.set(key, value);
        settings.save(file);
        tc.core.reload();
    }

    @Test
    void lowHealthSmokeEmitsOnlyBelowQuarterHealthForLoadedTurret() {
        TestCore tc = new TestCore(dir);
        try {
            Mocks.TestPlayer owner = Mocks.player(tc.platform, "Owner");
            BlockPos pos = TestCore.pos(0, 64, 0);
            Turret turret = tc.place(owner, pos);
            double max = tc.core.health().max(turret, tc.burst());

            // Full health: no smoke
            tc.platform.visuals.particles.clear();
            tc.core.heads().upkeep();
            assertFalse(tc.platform.visuals.particles.contains(TurretHeads.LOW_HEALTH_SMOKE_PARTICLE));

            // Exactly 25% health: not below threshold, no smoke
            tc.core.health().set(turret, max * 0.25);
            tc.platform.visuals.particles.clear();
            tc.core.heads().upkeep();
            assertFalse(tc.platform.visuals.particles.contains(TurretHeads.LOW_HEALTH_SMOKE_PARTICLE));

            // Strictly below 25% health while loaded: emits sparse smoke cue once per upkeep
            tc.core.health().set(turret, max * 0.25 - 1.0);
            tc.platform.visuals.particles.clear();
            tc.core.heads().upkeep();
            long smokeCount = tc.platform.visuals.particles.stream()
                    .filter(TurretHeads.LOW_HEALTH_SMOKE_PARTICLE::equals)
                    .count();
            assertEquals(1, smokeCount);

            // Unloaded chunk: no smoke
            tc.platform.unloadedChunks.add(pos.world() + ":" + pos.chunkX() + ":" + pos.chunkZ());
            tc.platform.visuals.particles.clear();
            tc.core.heads().upkeep();
            assertFalse(tc.platform.visuals.particles.contains(TurretHeads.LOW_HEALTH_SMOKE_PARTICLE));
        } finally {
            tc.core.stop();
        }
    }

    @Test
    void lowHealthSmokeRespectsDisabledAnimationsAndDisabledHealth() throws Exception {
        TestCore tc = new TestCore(dir);
        try {
            Mocks.TestPlayer owner = Mocks.player(tc.platform, "Owner");
            BlockPos pos = TestCore.pos(0, 64, 0);
            Turret turret = tc.place(owner, pos);
            double max = tc.core.health().max(turret, tc.burst());
            tc.core.health().set(turret, max * 0.25 - 1.0);

            // animations.enabled: false suppresses head upkeep and smoke
            change(tc, "animations.enabled", false);
            tc.platform.visuals.particles.clear();
            tc.core.heads().upkeep();
            assertFalse(tc.platform.visuals.particles.contains(TurretHeads.LOW_HEALTH_SMOKE_PARTICLE));

            // Re-enable animations, disable health: no smoke
            change(tc, "animations.enabled", true);
            change(tc, "health.enabled", false);
            tc.platform.visuals.particles.clear();
            tc.core.heads().upkeep();
            assertFalse(tc.platform.visuals.particles.contains(TurretHeads.LOW_HEALTH_SMOKE_PARTICLE));
        } finally {
            tc.core.stop();
        }
    }

    @Test
    void turretDestroyEmitsCompactSparkOnlyWhenDestroyEffectEnabled() throws Exception {
        TestCore tc = new TestCore(dir);
        try {
            Mocks.TestPlayer owner = Mocks.player(tc.platform, "Owner");
            Mocks.TestPlayer raider = Mocks.player(tc.platform, "Raider");

            // Default on-destroy.effect: true emits blast and compact spark
            Turret first = tc.place(owner, TestCore.pos(0, 64, 0));
            tc.platform.visuals.blasts.clear();
            tc.platform.visuals.particles.clear();
            tc.core.health().damage(first, 100.0, TurretHealth.Cause.PLAYER, raider.player);
            assertNull(tc.core.turrets().byId(first.id()));
            assertEquals(1, tc.platform.visuals.blasts.size());
            assertEquals(1, tc.platform.visuals.particles.stream()
                    .filter("ELECTRIC_SPARK"::equals)
                    .count());

            // Disable on-destroy.effect: neither blast nor spark is emitted
            change(tc, "health.on-destroy.effect", false);
            Turret second = tc.place(owner, TestCore.pos(4, 64, 0));
            tc.platform.visuals.blasts.clear();
            tc.platform.visuals.particles.clear();
            tc.core.health().damage(second, 100.0, TurretHealth.Cause.PLAYER, raider.player);
            assertNull(tc.core.turrets().byId(second.id()));
            assertTrue(tc.platform.visuals.blasts.isEmpty());
            assertFalse(tc.platform.visuals.particles.contains("ELECTRIC_SPARK"));
        } finally {
            tc.core.stop();
        }
    }
}
