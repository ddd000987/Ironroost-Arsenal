package tw.sunlittown.turrets.display;

import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.TargetSettings;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.platform.Visuals;
import tw.sunlittown.turrets.platform.WorldBridge;
import tw.sunlittown.turrets.store.TurretRegistry;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;
import tw.sunlittown.turrets.type.TurretType;
import tw.sunlittown.turrets.type.TypeRegistry;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Bundled turret head custom model data, overrides, recoil recovery and subtle idle scan. */
class TurretHeadsVisualsTest {

    @TempDir
    Path dir;

    @Test
    void bundledTurretsReceiveExpectedCustomModelDataStrings() {
        assertEquals("ironroost:turret/burst", TurretHeads.defaultCustomModelData("burst", "CROSSBOW", ""));
        assertEquals("ironroost:turret/siege", TurretHeads.defaultCustomModelData("siege", "DISPENSER", ""));
        assertEquals("ironroost:turret/healing", TurretHeads.defaultCustomModelData("healing", "GOLDEN_APPLE", ""));
        assertEquals("ironroost:turret/slowness", TurretHeads.defaultCustomModelData("slowness", "BLUE_ICE", ""));

        // custom overrides and non-bundled types keep ordinary vanilla fallback
        assertEquals("", TurretHeads.defaultCustomModelData("burst", "CROSSBOW", "custom:burst_head"));
        assertEquals("", TurretHeads.defaultCustomModelData("burst", "IRON_BLOCK", ""));
        assertEquals("", TurretHeads.defaultCustomModelData("custom_turret", "CROSSBOW", ""));
    }

    @Test
    void headStyleFourArgConstructorRemainsCompatible() {
        Visuals.HeadStyle style = new Visuals.HeadStyle("CROSSBOW", "", 1.3, 0.5f);
        assertEquals("", style.customModelData());
        assertEquals("CROSSBOW", style.item());
        assertEquals(1.3, style.height());
        assertEquals(0.5f, style.scale());
    }

    @Test
    void bundledConfigLoadsExpectedHeadStylesAndRespectsOverrides() throws Exception {
        TestCore tc = new TestCore(dir);
        try {
            assertEquals("ironroost:turret/burst", tc.core.heads().style(tc.core.types().get("burst")).customModelData());
            assertEquals("ironroost:turret/siege", tc.core.heads().style(tc.core.types().get("siege")).customModelData());
            assertEquals("ironroost:turret/healing", tc.core.heads().style(tc.core.types().get("healing")).customModelData());
            assertEquals("ironroost:turret/slowness", tc.core.heads().style(tc.core.types().get("slowness")).customModelData());

            // overriding item-model suppresses bundled custom_model_data
            Path burstFile = tc.platform.dataFolder.resolve("turrets/burst.yml");
            String original = Files.readString(burstFile);
            Files.writeString(burstFile, original.replace("  item-model: \"\"", "  item-model: \"custom:my_burst\""));
            tc.core.reload();
            Visuals.HeadStyle overriddenModel = tc.core.heads().style(tc.core.types().get("burst"));
            assertEquals("custom:my_burst", overriddenModel.itemModel());
            assertEquals("", overriddenModel.customModelData());

            // overriding base material suppresses bundled custom_model_data
            Files.writeString(burstFile, original.replace("  item: CROSSBOW", "  item: BOW"));
            tc.core.reload();
            Visuals.HeadStyle overriddenItem = tc.core.heads().style(tc.core.types().get("burst"));
            assertEquals("BOW", overriddenItem.item());
            assertEquals("", overriddenItem.customModelData());
        } finally {
            tc.core.stop();
        }
    }

    @Test
    void recoilRecoversOnUpkeepAndIdleScanPreservesTracking() {
        AtomicLong now = new AtomicLong(10_000L);
        RecordingVisuals visuals = new RecordingVisuals();
        WorldBridge worlds = mock(WorldBridge.class);
        when(worlds.isLoaded(any())).thenReturn(true);
        Platform platform = mock(Platform.class);
        when(platform.visuals()).thenReturn(visuals);
        when(platform.worlds()).thenReturn(worlds);
        when(platform.nowMillis()).thenAnswer(inv -> now.get());

        TurretType burst = mock(TurretType.class);
        when(burst.id()).thenReturn("burst");
        when(burst.attack()).thenReturn("hitscan");
        when(burst.section()).thenReturn(new YamlConfiguration());

        TurretRegistry turrets = new TurretRegistry();
        BlockPos pos = new BlockPos("world", 0, 64, 0);
        Turret turret = new Turret(UUID.randomUUID(), "burst", UUID.randomUUID(), "Alex", pos, 0L, 1, 32,
                mock(TargetSettings.class));
        turrets.add(turret);

        TypeRegistry types = mock(TypeRegistry.class);
        when(types.get("burst")).thenReturn(burst);

        TestCore tc = new TestCore(dir);
        try {
            TurretHeads heads = new TurretHeads(platform, turrets, types, tc.core.service());
            YamlConfiguration cfg = new YamlConfiguration();
            cfg.set("animations.enabled", true);
            cfg.set("animations.turn-ticks", 4);
            cfg.set("animations.idle-spin-degrees-per-second", 0);
            cfg.set("animations.idle-after-seconds", 3);
            heads.load(cfg, List.of(burst), new ArrayList<>());

            LivingEntity target = mock(LivingEntity.class);
            when(target.getLocation()).thenReturn(new Location(Mocks.WORLD, 0.5, 65.3, 10.5));
            when(target.getHeight()).thenReturn(2.0);

            // shots of the large look leave from the barrel's end, never past half the way
            tw.sunlittown.turrets.combat.CombatHooks hooks = new tw.sunlittown.turrets.combat.CombatHooks();
            heads.register(hooks);
            Location from = new Location(Mocks.WORLD, 0.5, 65.65, 0.5);
            var ctx = new tw.sunlittown.turrets.combat.FireContext(turret, burst, null, from, List.of(target), null, null,
                    hooks, null);
            assertFalse(heads.isLarge(burst));
            assertSame(from, ctx.barrelEnd(), "the small look");
            YamlConfiguration large = new YamlConfiguration();
            large.set("head.item", "CROSSBOW");
            large.set("head.height", 1.65);
            large.set("head.scale", 1.0);
            when(burst.section()).thenReturn(large);
            heads.load(cfg, List.of(burst), new ArrayList<>());
            assertTrue(heads.isLarge(burst));
            assertEquals(TurretHeads.BARREL_LENGTH, ctx.barrelEnd().distance(from), 1e-6);
            assertTrue(ctx.barrelEnd().getZ() > 1.6, "towards the target");
            assertEquals(65.65, from.getY(), 0, "the muzzle itself stays");
            when(target.getLocation()).thenReturn(new Location(Mocks.WORLD, 0.5, 64.65, 1.5));
            assertEquals(0.5, ctx.barrelEnd().distance(from), 1e-6);
            when(target.getLocation()).thenReturn(new Location(Mocks.WORLD, 0.5, 65.3, 10.5));

            Location muzzle = new Location(Mocks.WORLD, 0.5, 65.3, 0.5);
            heads.aimAt(turret, muzzle, target, false);
            assertEquals(1, visuals.aims.size());
            AimCall shot = visuals.aims.getLast();
            assertEquals(0f, shot.yaw(), 0.01f);
            assertEquals(TurretHeads.DEFAULT_RECOIL, shot.recoil(), 1e-5f);
            assertEquals(4, shot.turnTicks());

            // the once-a-second upkeep doesn't cut the kick short; it ends by itself after the ticks it took to move back
            heads.upkeep();
            tick(heads, 3);
            assertEquals(1, visuals.aims.size());
            tick(heads, 1);
            assertEquals(2, visuals.aims.size());
            AimCall recover = visuals.aims.getLast();
            assertEquals(shot.yaw(), recover.yaw(), 1e-5f);
            assertEquals(shot.pitch(), recover.pitch(), 1e-5f);
            assertEquals(0f, recover.recoil(), 1e-5f);
            assertEquals(4, recover.turnTicks());

            // 2s later (still < 3s): holds steady without redundant recoil recovery
            now.addAndGet(2000L);
            tick(heads, 1);
            heads.upkeep();
            assertEquals(2, visuals.aims.size());

            // 3s after last shot: subtle idle scan begins around anchor yaw with 0 recoil
            now.addAndGet(1000L);
            heads.upkeep();
            assertEquals(3, visuals.aims.size());
            AimCall scan1 = visuals.aims.getLast();
            assertEquals(0f, scan1.pitch(), 1e-5f);
            assertEquals(0f, scan1.recoil(), 1e-5f);
            assertTrue(Math.abs(scan1.yaw()) > 1f && Math.abs(scan1.yaw()) <= TurretHeads.IDLE_SCAN_AMPLITUDE_DEGREES + 0.01f);

            // firing again immediately overrides idle scan and tracks the new target
            when(target.getLocation()).thenReturn(new Location(Mocks.WORLD, -9.5, 65.3, 0.5));
            heads.aimAt(turret, muzzle, target, true);
            AimCall siegeShot = visuals.aims.getLast();
            assertEquals(90f, siegeShot.yaw(), 0.01f);
            assertEquals(-35f, siegeShot.pitch(), 0.01f);
            assertEquals(TurretHeads.SIEGE_RECOIL, siegeShot.recoil(), 1e-5f);

            // a second shot during the kick starts it again: one return, counted from the last shot
            int before = visuals.aims.size();
            tick(heads, 2);
            heads.aimAt(turret, muzzle, target, true);
            tick(heads, 3);
            assertEquals(before + 1, visuals.aims.size());
            tick(heads, 2);
            assertEquals(before + 2, visuals.aims.size());
            assertEquals(0f, visuals.aims.getLast().recoil(), 1e-5f);

            // a slow turn keeps the short kick and still reaches the target after turn-ticks in all
            cfg.set("animations.turn-ticks", 20);
            heads.load(cfg, List.of(burst), new ArrayList<>());
            heads.aimAt(turret, muzzle, target, false);
            tick(heads, TurretHeads.RECOIL_TICKS);
            assertEquals(0f, visuals.aims.getLast().recoil(), 1e-5f);
            assertEquals(16, visuals.aims.getLast().turnTicks());

            // a reload during the kick forgets it
            heads.aimAt(turret, muzzle, target, false);
            heads.load(cfg, List.of(burst), new ArrayList<>());
            int afterReload = visuals.aims.size();
            tick(heads, 10);
            assertEquals(afterReload, visuals.aims.size());
        } finally {
            tc.core.stop();
        }
    }

    private static void tick(TurretHeads heads, int ticks) {
        for (int i = 0; i < ticks; i++) {
            heads.tick();
        }
    }

    @Test
    void theTurretLoopEndsTheKick() {
        TestCore tc = new TestCore(dir);
        try {
            Turret turret = new Turret(UUID.randomUUID(), "burst", UUID.randomUUID(), "Alex",
                    new BlockPos("world", 0, 64, 0), 0L, 1, 32, mock(TargetSettings.class));
            LivingEntity target = mock(LivingEntity.class);
            when(target.getLocation()).thenReturn(new Location(Mocks.WORLD, 0.5, 65.3, 10.5));
            when(target.getHeight()).thenReturn(2.0);
            tc.core.heads().aimAt(turret, new Location(Mocks.WORLD, 0.5, 65.3, 0.5), target, false);
            assertTrue(tc.core.heads().recoiling(turret.id()));
            for (int i = 0; i < TurretHeads.RECOIL_TICKS; i++) {
                for (int task = 0; task < tc.platform.repeating.size(); task++) {
                    if (tc.platform.repeatPeriods.get(task) == 1) {
                        tc.platform.repeating.get(task).run();
                    }
                }
            }
            assertFalse(tc.core.heads().recoiling(turret.id()));
        } finally {
            tc.core.stop();
        }
    }

    private record AimCall(UUID turret, float yaw, float pitch, int turnTicks, float recoil) {
    }

    private static final class RecordingVisuals implements Visuals {
        final List<AimCall> aims = new ArrayList<>();

        @Override public void lob(Location from, Location to, int flightTicks, double arcHeight, ShellStyle style, Runnable onLand) { }
        @Override public void blast(Location at, double radius, BlastStyle style) { }
        @Override public void breakBlocks(Location at, float power, boolean breakBlocks, boolean fire) { }
        @Override public void particle(Location at, String particle, int count, double spread) { }
        @Override public void sound(Location at, String sound, float volume, float pitch) { }
        @Override public void number(Location at, Component text, NumberStyle style, Collection<? extends Player> viewers) { }
        @Override public void head(UUID turret, BlockPos pos, HeadStyle style) { }
        @Override public void aim(UUID turret, float yaw, float pitch, int turnTicks) { aim(turret, yaw, pitch, turnTicks, 0f); }
        @Override public void aim(UUID turret, float yaw, float pitch, int turnTicks, float recoil) { aims.add(new AimCall(turret, yaw, pitch, turnTicks, recoil)); }
        @Override public void removeHead(UUID turret) { }
        @Override public void removeAllHeads() { }
    }
}
