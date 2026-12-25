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

/** Bundled turret head custom model data, overrides, recoil recovery and the turn back afterwards. */
class TurretHeadsVisualsTest {

    @TempDir
    Path dir;

    @Test
    void bundledTurretsReceiveExpectedCustomModelDataStrings() {
        assertEquals("ironroost:turret/rapid", TurretHeads.defaultCustomModelData("rapid", "CROSSBOW", ""));
        assertEquals("ironroost:turret/siege", TurretHeads.defaultCustomModelData("siege", "DISPENSER", ""));
        assertEquals("ironroost:turret/healing", TurretHeads.defaultCustomModelData("healing", "GOLDEN_APPLE", ""));
        assertEquals("ironroost:turret/freeze", TurretHeads.defaultCustomModelData("freeze", "BLUE_ICE", ""));

        // custom overrides and non-bundled types keep ordinary vanilla fallback
        assertEquals("", TurretHeads.defaultCustomModelData("rapid", "CROSSBOW", "custom:burst_head"));
        assertEquals("", TurretHeads.defaultCustomModelData("rapid", "IRON_BLOCK", ""));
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

    /** Its mocks must exist before a test uses them in the middle of its own stubbing. */
    private static final org.bukkit.World WORLD = Mocks.WORLD;

    @Test
    void bundledConfigLoadsExpectedHeadStylesAndRespectsOverrides() throws Exception {
        TestCore tc = new TestCore(dir);
        try {
            assertEquals("ironroost:turret/rapid", tc.core.heads().style(tc.core.types().get("rapid")).customModelData());
            assertEquals("ironroost:turret/siege", tc.core.heads().style(tc.core.types().get("siege")).customModelData());
            assertEquals("ironroost:turret/healing", tc.core.heads().style(tc.core.types().get("healing")).customModelData());
            assertEquals("ironroost:turret/freeze", tc.core.heads().style(tc.core.types().get("freeze")).customModelData());

            // overriding item-model suppresses bundled custom_model_data
            Path burstFile = tc.platform.dataFolder.resolve("turrets/rapid.yml");
            String original = Files.readString(burstFile);
            Files.writeString(burstFile, original.replace("  item-model: \"\"", "  item-model: \"custom:my_burst\""));
            tc.core.reload();
            Visuals.HeadStyle overriddenModel = tc.core.heads().style(tc.core.types().get("rapid"));
            assertEquals("custom:my_burst", overriddenModel.itemModel());
            assertEquals("", overriddenModel.customModelData());

            // overriding base material suppresses bundled custom_model_data
            Files.writeString(burstFile, original.replace("  item: CROSSBOW", "  item: BOW"));
            tc.core.reload();
            Visuals.HeadStyle overriddenItem = tc.core.heads().style(tc.core.types().get("rapid"));
            assertEquals("BOW", overriddenItem.item());
            assertEquals("", overriddenItem.customModelData());
        } finally {
            tc.core.stop();
        }
    }

    @Test
    void recoilRecoversAndTheHeadTurnsBackWhenIdle() {
        AtomicLong now = new AtomicLong(10_000L);
        RecordingVisuals visuals = new RecordingVisuals();
        WorldBridge worlds = mock(WorldBridge.class);
        when(worlds.isLoaded(any())).thenReturn(true);
        Platform platform = mock(Platform.class);
        when(platform.visuals()).thenReturn(visuals);
        when(platform.worlds()).thenReturn(worlds);
        when(platform.nowMillis()).thenAnswer(inv -> now.get());

        TurretType burst = mock(TurretType.class);
        when(burst.id()).thenReturn("healing");
        when(burst.attack()).thenReturn("hitscan");
        when(burst.section()).thenReturn(new YamlConfiguration());

        TurretRegistry turrets = new TurretRegistry();
        BlockPos pos = new BlockPos("world", 0, 64, 0);
        Turret turret = new Turret(UUID.randomUUID(), "healing", UUID.randomUUID(), "Alex", pos, 0L, 1, 32,
                mock(TargetSettings.class));
        when(turret.settings().enabled()).thenReturn(true);
        turrets.add(turret);

        TypeRegistry types = mock(TypeRegistry.class);
        when(types.get("healing")).thenReturn(burst);

        TestCore tc = new TestCore(dir);
        try {
            TurretHeads heads = new TurretHeads(platform, turrets, types, tc.core.service());
            YamlConfiguration cfg = new YamlConfiguration();
            cfg.set("animations.enabled", true);
            cfg.set("animations.turn-ticks", 4);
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
            large.set("head.item", "GOLDEN_APPLE");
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
            tick(heads, TurretHeads.SWEEP_TICKS);
            heads.upkeep();
            assertEquals(2, visuals.aims.size());

            // 3s after last shot: turns back to the facing, level, with no recoil
            now.addAndGet(1000L);
            tick(heads, TurretHeads.TRACK_TICKS);
            assertEquals(3, visuals.aims.size());
            AimCall back = visuals.aims.getLast();
            assertEquals(0f, back.yaw(), 1e-5f);
            assertEquals(0f, back.pitch(), 1e-5f);
            assertEquals(0f, back.recoil(), 1e-5f);
            assertEquals(TurretHeads.RETURN_TICKS, back.turnTicks());

            // firing again immediately overrides the idle head and tracks the new target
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

    /** Where the barrels were sent, by a mock server's heads. */
    private record Move(float yaw, int ticks, float recoil, Visuals.Barrels barrels) { }

    private List<Move> moves(TestCore tc) {
        List<Move> moves = new ArrayList<>();
        tc.platform.visuals.onAim = (yaw, ticks, recoil, barrels) -> moves.add(new Move(yaw, ticks, recoil, barrels));
        return moves;
    }

    @Test
    void theTwoBarrelsKickBackInTurnAndShotsLeaveFromTheOneThatFires() {
        TestCore tc = new TestCore(dir);
        try {
            Mocks.TestPlayer bob = Mocks.player(tc.platform, "Bob");
            Turret turret = tc.placeType(bob, "rapid", new BlockPos("world", 0, 64, 0));
            TurretType rapid = tc.core.types().get("rapid");
            LivingEntity target = mock(LivingEntity.class);
            when(target.getLocation()).thenReturn(new Location(Mocks.WORLD, 0.5, 64.65, 10.5)); // to the south
            when(target.getHeight()).thenReturn(2.0);
            Location muzzle = new Location(Mocks.WORLD, 0.5, 65.65, 0.5);
            var hooks = new tw.sunlittown.turrets.combat.CombatHooks();
            tc.core.heads().register(hooks);
            var ctx = new tw.sunlittown.turrets.combat.FireContext(turret, rapid, null, muzzle, List.of(target), null, null,
                    hooks, null);
            List<Move> moves = moves(tc);

            assertEquals(0.5 + TurretHeads.BARREL_SIDE, ctx.barrelEnd().getX(), 1e-6, "the left barrel is to the east");
            assertEquals(0.5 + TurretHeads.BARREL_LENGTH, ctx.barrelEnd().getZ(), 1e-6);
            tc.core.heads().aimAt(turret, muzzle, target, false);
            assertEquals(new Visuals.Barrels(TurretHeads.BARREL_KICK, 0f, 0f), moves.getLast().barrels());
            assertEquals(TurretHeads.BARREL_KICK_TICKS, moves.getLast().ticks());
            assertEquals(0.5 - TurretHeads.BARREL_SIDE, ctx.barrelEnd().getX(), 1e-6, "the right one is next");
            tick(tc.core.heads(), TurretHeads.BARREL_KICK_TICKS);
            assertEquals(Visuals.Barrels.REST, moves.getLast().barrels(), "and slides out again");
            assertEquals(TurretHeads.BARREL_RETURN_TICKS, moves.getLast().ticks());
            tc.core.heads().aimAt(turret, muzzle, target, false);
            assertEquals(new Visuals.Barrels(0f, TurretHeads.BARREL_KICK, 0f), moves.getLast().barrels());
            // each barrel is back out before it fires again, at the highest level too
            int fastest = rapid.stats(rapid.maxLevel()).cooldownTicks();
            assertTrue(TurretHeads.BARREL_KICK_TICKS + TurretHeads.BARREL_RETURN_TICKS <= fastest);
        } finally {
            tc.core.stop();
        }
    }

    @Test
    void gunsThrowOutTheirCases() throws Exception {
        TestCore tc = new TestCore(dir);
        try {
            assertEquals(Visuals.ShotStyle.DEFAULT, tc.platform.visuals.shotStyle, "config.yml's values");
            assertEquals(Visuals.LightStyle.DEFAULT, tc.platform.visuals.lightStyle);
            java.util.Map<String, Double> fire = new java.util.HashMap<>(), light = new java.util.HashMap<>();
            Mocks.TestPlayer bob = Mocks.player(tc.platform, "Bob");
            LivingEntity target = mock(LivingEntity.class);
            when(target.getLocation()).thenReturn(new Location(Mocks.WORLD, 0.5, 64.65, 10.5)); // to the south
            when(target.getHeight()).thenReturn(2.0);
            Location muzzle = new Location(Mocks.WORLD, 0.5, 65.65, 0.5);
            var hooks = new tw.sunlittown.turrets.combat.CombatHooks();
            tc.core.heads().register(hooks);
            var seen = tc.platform.visuals;
            int x = 0;
            for (String id : List.of("rapid", "machine_gun", "siege", "healing", "freeze")) {
                Turret turret = tc.placeType(bob, id, new BlockPos("world", x++ * 5, 64, 0));
                var ctx = new tw.sunlittown.turrets.combat.FireContext(turret, tc.core.types().get(id),
                        tc.core.types().get(id).levels().getFirst(), muzzle, List.of(target), null, null, hooks, null);
                hooks.afterFire.getFirst().afterFire(ctx, 0, 0);
                assertTrue(seen.cases.isEmpty() && seen.flashes.isEmpty() && seen.lights.isEmpty(), id + " fired nothing");
                hooks.afterFire.getFirst().afterFire(ctx, 1, 1);
                hooks.afterFire.getFirst().afterFire(ctx, 1, 0);
                if (!seen.flashes.isEmpty()) {
                    var flash = seen.flashes.getFirst();
                    fire.put(id, flash.size());
                    light.put(id, seen.lights.getFirst().size());
                    assertEquals(0, flash.at().distance(ctx.barrelEnd()), 0.5, "at the barrel");
                    assertEquals(id.equals("siege") ? 35 : 0, -flash.at().getPitch(), 0.01, "the way the barrel points");
                    // all levels: only the machine gun fires so fast that its light stays on
                    for (var level : tc.core.types().get(id).levels()) {
                        assertEquals(id.equals("machine_gun"), level.cooldownTicks() <= 5, id);
                    }
                    assertEquals(ctx.stats().cooldownTicks(), seen.pauses.getLast(), id);
                    seen.flashes.clear();
                    seen.lights.clear();
                }
                switch (id) {
                    case "rapid" -> { // a turn without a shot moved it on to the right barrel, whose side is the west
                        assertEquals(-1, seen.cases.get(0).at().getDirection().getX(), 1e-6);
                        assertEquals(1, seen.cases.get(1).at().getDirection().getX(), 1e-6);
                        assertEquals(tw.sunlittown.turrets.platform.Casing.LIGHT, seen.cases.get(0).kind());
                    }
                    case "machine_gun" -> {
                        assertEquals(0.5 - TurretHeads.CASE_SIDE, seen.cases.get(1).at().getX(), 1e-6, "always to its right");
                        assertEquals(0.5 - TurretHeads.CASE_BACK, seen.cases.get(1).at().getZ(), 1e-6, "at the back");
                        assertEquals(65.65 + TurretHeads.CASE_UP, seen.cases.get(1).at().getY(), 1e-6);
                        // raised at a target above it, the back of the gun goes down and the case with it
                        when(target.getLocation()).thenReturn(new Location(Mocks.WORLD, 0.5, 74.65, 10.5));
                        hooks.afterFire.getFirst().afterFire(ctx, 1, 1);
                        assertEquals(65.65 - (TurretHeads.CASE_BACK - TurretHeads.CASE_UP) * Math.sqrt(0.5),
                                seen.cases.removeLast().at().getY(), 1e-6);
                        when(target.getLocation()).thenReturn(new Location(Mocks.WORLD, 0.5, 64.65, 10.5));
                    }
                    case "siege" -> {
                        Location at = seen.cases.getFirst().at();
                        assertTrue(at.getZ() < 0.3 && at.getY() < muzzle.getY(), "behind the raised gun: " + at);
                        assertTrue(at.getDirection().getZ() < 0);
                    }
                    default -> assertTrue(seen.cases.isEmpty(), id + " has no cases");
                }
                seen.cases.clear();
                seen.flashes.clear();
                seen.lights.clear();
            }
            assertEquals(java.util.Set.of("rapid", "machine_gun", "siege"), fire.keySet(), "the rest don't burn powder");
            for (var by : List.of(fire, light)) {
                assertTrue(by.get("machine_gun") < by.get("rapid") && by.get("rapid") < by.get("siege"), "by caliber: " + by);
            }
            Path config = tc.platform.dataFolder.resolve("config.yml");
            Files.writeString(config, Files.readString(config).replace("    casings: true", "    casings: false")
                    .replace("  mode: STEADY", "  mode: NONE"));
            tc.core.reload();
            assertFalse(seen.shotStyle.casings());
            assertEquals(Visuals.LightMode.NONE, seen.lightStyle.mode());
        } finally {
            tc.core.stop();
        }
    }

    @Test
    void theRotorSpeedsUpWhileFiringAndRunsDownAfterwards() {
        TestCore tc = new TestCore(dir);
        try {
            Mocks.TestPlayer bob = Mocks.player(tc.platform, "Bob");
            Turret turret = tc.placeType(bob, "machine_gun", new BlockPos("world", 0, 64, 0));
            LivingEntity target = mock(LivingEntity.class);
            when(target.getLocation()).thenReturn(new Location(Mocks.WORLD, 0.5, 64.65, 10.5));
            when(target.getHeight()).thenReturn(2.0);
            Location muzzle = new Location(Mocks.WORLD, 0.5, 65.65, 0.5);
            List<Move> moves = moves(tc);
            for (int i = 0; i < 30; i++) {
                if (i % 4 == 0) {
                    tc.core.heads().aimAt(turret, muzzle, target, false);
                }
                tick(tc.core.heads(), 1);
            }
            assertEquals(10, moves.size(), "one step every three ticks, however fast it fires");
            assertEquals(48f, turned(moves, 1) - 48f, 1e-3f, "it speeds up");
            assertEquals(TurretHeads.SPIN_SPEED * TurretHeads.TRACK_TICKS, turned(moves, 9), 1e-3);
            assertTrue(TurretHeads.SPIN_SPEED * TurretHeads.TRACK_TICKS < 180, "or the game would turn it the short way back");

            tick(tc.core.heads(), 60);
            int stopped = moves.size();
            assertTrue(stopped > 14 && stopped < 28, "it runs down for a while: " + stopped);
            assertTrue(turned(moves, stopped - 2) < 10, "slower and slower");
            assertTrue(moves.stream().allMatch(m -> m.recoil() == 0), "only the rotor moves, the gun isn't pushed back");
            float end = moves.getLast().barrels().turned();
            tick(tc.core.heads(), 30);
            assertTrue(moves.stream().skip(stopped).allMatch(m -> m.barrels() == null || m.barrels().turned() == end));
        } finally {
            tc.core.stop();
        }
    }

    /** How far the rotor turned in one step. */
    private static float turned(List<Move> moves, int step) {
        float d = moves.get(step).barrels().turned() - moves.get(step - 1).barrels().turned();
        return d < 0 ? d + 360 : d;
    }

    private record AimCall(UUID turret, float yaw, float pitch, int turnTicks, float recoil) {
    }

    private static final class RecordingVisuals implements Visuals {
        final List<AimCall> aims = new ArrayList<>();

        @Override public Shown lob(Location from, Location to, int flightTicks, double arcHeight, ShellStyle style, Runnable onLand) { return Shown.NOTHING; }
        @Override public void blast(Location at, double radius, BlastStyle style) { }
        @Override public void breakBlocks(Location at, float power, boolean breakBlocks, boolean fire) { }
        @Override public void particle(Location at, String particle, int count, double spread) { }
        @Override public void sound(Location at, String sound, float volume, float pitch) { }
        @Override public void number(Location at, Component text, NumberStyle style, Collection<? extends Player> viewers) { }
        @Override public boolean head(UUID turret, BlockPos pos, HeadStyle style, float facing) { return false; }
        @Override public void aim(UUID turret, float yaw, float pitch, int turnTicks) { aim(turret, yaw, pitch, turnTicks, 0f); }
        @Override public void aim(UUID turret, float yaw, float pitch, int turnTicks, float recoil) { aims.add(new AimCall(turret, yaw, pitch, turnTicks, recoil)); }
        @Override public void removeHead(UUID turret) { }
        @Override public void removeAllHeads() { }
    }
}
