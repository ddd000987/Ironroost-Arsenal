package tw.sunlittown.ironroost.gun;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.gun.explode.ExplosionShape;
import tw.sunlittown.ironroost.gun.explode.ExplosionSpec;
import tw.sunlittown.ironroost.gun.explode.Exposure;
import tw.sunlittown.ironroost.gun.projectile.BulletHit;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** P18 and P19: native muzzle flash, brass ejection, sparse auto tracer, block material impacts and explosion accent. */
class GunVisualEffectsTest {

    @TempDir
    Path dir;

    private record ParticleCall(Location at, String name, int count, double spread) {
    }

    private record DustCall(Location at, int count, Particle.DustOptions options) {
    }

    private record BlockCall(Location at, String material, int count, double spread, double speed) {
    }

    private static final class RecordingEmitter implements GunVisualEffects.Emitter {
        final List<ParticleCall> particles = new ArrayList<>();
        final List<DustCall> dusts = new ArrayList<>();
        final List<BlockCall> blocks = new ArrayList<>();

        @Override
        public void particle(Location at, String name, int count, double spread) {
            particles.add(new ParticleCall(at.clone(), name, count, spread));
        }

        @Override
        public void dust(Location at, int count, double spreadX, double spreadY, double spreadZ,
                         Particle.DustOptions options) {
            dusts.add(new DustCall(at.clone(), count, options));
        }

        @Override
        public void block(Location at, String materialName, int count, double spread, double speed) {
            blocks.add(new BlockCall(at.clone(), materialName, count, spread, speed));
        }
    }

    // ------------------------------------------------------------------ P18: muzzle flash & brass ejection

    @Test
    void muzzleFlashAndBrassEjectionStayOffsetFromAimAndMirrorForOffHand() {
        ShotWorld s = new ShotWorld(dir);
        try {
            GunType rifle = s.w.type("rifle");
            ShotEffects fx = rifle.part(ShotEffects.class);
            Location eye = new Location(Mocks.WORLD, 0, 65.62, 0, 0f, 0f); // looking along +Z

            RecordingEmitter main = new RecordingEmitter();
            GunVisualEffects.muzzleAndEjection(main, eye, Hand.MAIN, rifle, fx, false, false, false, false);
            assertEquals(1, main.particles.size());
            assertEquals(GunVisualEffects.MUZZLE_FLASH_PARTICLE, main.particles.getFirst().name());
            assertEquals(GunVisualEffects.MUZZLE_FLASH_COUNT, main.particles.getFirst().count());
            assertTrue(main.particles.getFirst().at().getY() < eye.getY(), "muzzle flash stays below crosshair");
            assertTrue(main.particles.getFirst().at().getX() < eye.getX(), "main hand offsets to the right (-X facing +Z)");

            assertEquals(1, main.dusts.size());
            assertEquals(GunVisualEffects.BRASS_EJECTION_COUNT, main.dusts.getFirst().count());
            assertEquals(GunVisualEffects.BRASS_COLOR, main.dusts.getFirst().options().getColor());
            assertEquals(0.45f, main.dusts.getFirst().options().getSize(), 1e-6f);
            assertTrue(main.dusts.getFirst().at().getX() < main.particles.getFirst().at().getX(),
                    "brass ejects further to the side than muzzle");

            RecordingEmitter off = new RecordingEmitter();
            GunVisualEffects.muzzleAndEjection(off, eye, Hand.OFF, rifle, fx, false, false, false, false);
            assertTrue(off.particles.getFirst().at().getX() > eye.getX(), "off hand mirrors to the left (+X facing +Z)");
            assertTrue(off.dusts.getFirst().at().getX() > eye.getX(), "off hand brass mirrors to the left");
        } finally {
            s.w.core.stop();
        }
    }

    @Test
    void muzzleAndEjectionRespectSuppressionAndWeaponType() {
        ShotWorld s = new ShotWorld(dir);
        try {
            GunType rifle = s.w.type("rifle");
            GunType revolver = s.w.type("revolver");
            Location eye = new Location(Mocks.WORLD, 0, 65.62, 0, 0f, 0f);

            // Suppressed shoot particles (empty list or count 0)
            RecordingEmitter suppressed = new RecordingEmitter();
            GunVisualEffects.muzzleAndEjection(suppressed, eye, Hand.MAIN, rifle, ShotEffects.NONE,
                    false, false, false, false);
            GunVisualEffects.muzzleAndEjection(suppressed, eye, Hand.MAIN, rifle,
                    new ShotEffects(List.of(), List.of(new ShotEffects.Particle("SMOKE", 0, 0)), List.of()),
                    false, false, false, false);
            assertTrue(suppressed.particles.isEmpty());
            assertTrue(suppressed.dusts.isEmpty());

            // Non-firearms (melee, injection, thrown)
            ShotEffects rifleFx = rifle.part(ShotEffects.class);
            RecordingEmitter nonFirearm = new RecordingEmitter();
            GunVisualEffects.muzzleAndEjection(nonFirearm, eye, Hand.MAIN, rifle, rifleFx, false, true, false, false);
            GunVisualEffects.muzzleAndEjection(nonFirearm, eye, Hand.MAIN, rifle, rifleFx, false, false, true, false);
            GunVisualEffects.muzzleAndEjection(nonFirearm, eye, Hand.MAIN, rifle, rifleFx, false, false, false, true);
            assertTrue(nonFirearm.particles.isEmpty());
            assertTrue(nonFirearm.dusts.isEmpty());

            // Explosive launcher and revolver emit muzzle flash without brass casing ejection
            RecordingEmitter launcher = new RecordingEmitter();
            GunVisualEffects.muzzleAndEjection(launcher, eye, Hand.MAIN, rifle, rifleFx, true, false, false, false);
            assertEquals(1, launcher.particles.size());
            assertTrue(launcher.dusts.isEmpty());

            RecordingEmitter rev = new RecordingEmitter();
            GunVisualEffects.muzzleAndEjection(rev, eye, Hand.MAIN, revolver, revolver.part(ShotEffects.class),
                    false, false, false, false);
            assertEquals(1, rev.particles.size());
            assertTrue(rev.dusts.isEmpty());
        } finally {
            s.w.core.stop();
        }
    }

    // ------------------------------------------------------------------ P18: sparse tracer for automatic fire

    @Test
    void sparseAutoTracerCadenceAndSpacingStayBounded() {
        assertFalse(GunVisualEffects.shouldEmitAutoTracer(FireMode.SEMI, "crit", 3));
        assertFalse(GunVisualEffects.shouldEmitAutoTracer(FireMode.BURST, "crit", 3));
        assertFalse(GunVisualEffects.shouldEmitAutoTracer(FireMode.AUTO, "", 3));
        assertFalse(GunVisualEffects.shouldEmitAutoTracer(FireMode.AUTO, "none", 3));
        assertFalse(GunVisualEffects.shouldEmitAutoTracer(FireMode.AUTO, "crit", 1));
        assertFalse(GunVisualEffects.shouldEmitAutoTracer(FireMode.AUTO, "crit", 2));
        assertTrue(GunVisualEffects.shouldEmitAutoTracer(FireMode.AUTO, "crit", 3));

        RecordingEmitter out = new RecordingEmitter();
        int emitted = GunVisualEffects.autoTracerSegment(out, Mocks.WORLD, new Vector(0, 65, 0), new Vector(0, 65, 100),
                0, GunVisualEffects.MAX_TRACER_POINTS);
        assertEquals(GunVisualEffects.MAX_TRACER_POINTS, emitted);
        assertEquals(GunVisualEffects.MAX_TRACER_POINTS, out.particles.size());
        assertEquals(GunVisualEffects.TRACER_START_OFFSET, out.particles.getFirst().at().getZ(), 1e-6,
                "first tracer point starts ahead of shooter to keep aim clear");
        assertEquals(GunVisualEffects.TRACER_START_OFFSET + GunVisualEffects.TRACER_SPACING,
                out.particles.get(1).at().getZ(), 1e-6);

        // Multi-tick flying bullet segments align without duplicates
        RecordingEmitter flying = new RecordingEmitter();
        int t1 = GunVisualEffects.autoTracerSegment(flying, Mocks.WORLD, new Vector(0, 65, 0), new Vector(0, 65, 2.5),
                0, 2);
        int t2 = GunVisualEffects.autoTracerSegment(flying, Mocks.WORLD, new Vector(0, 65, 2.5), new Vector(0, 65, 5.0),
                2.5, 2);
        int t3 = GunVisualEffects.autoTracerSegment(flying, Mocks.WORLD, new Vector(0, 65, 5.0), new Vector(0, 65, 7.5),
                5.0, 2);
        assertEquals(1, t1);
        assertEquals(0, t2);
        assertEquals(1, t3);
        assertEquals(2.5, flying.particles.get(0).at().getZ(), 1e-6);
        assertEquals(7.5, flying.particles.get(1).at().getZ(), 1e-6);
    }

    @Test
    void automaticRifleEmitsSparseTracerWithoutChangingConfiguredTrail() {
        ShotWorld s = new ShotWorld(dir);
        try {
            s.hold("rifle");
            // 3 auto shots: shots 1 and 2 have no tracer, shot 3 emits sparse END_ROD tracer alongside CRIT trail
            s.pull();
            long tracersAfter1 = s.w.platform.visuals.particles.stream()
                    .filter(GunVisualEffects.TRACER_PARTICLE::equals).count();
            assertEquals(0, tracersAfter1);
            assertTrue(s.w.platform.visuals.particles.contains("CRIT"), "configured trail remains intact");
            assertTrue(s.w.platform.visuals.particles.contains(GunVisualEffects.MUZZLE_FLASH_PARTICLE),
                    "muzzle flash plays on shot");

            s.ticks(2);
            s.pull();
            long tracersAfter2 = s.w.platform.visuals.particles.stream()
                    .filter(GunVisualEffects.TRACER_PARTICLE::equals).count();
            assertEquals(0, tracersAfter2);

            s.ticks(2);
            s.pull();
            long tracersAfter3 = s.w.platform.visuals.particles.stream()
                    .filter(GunVisualEffects.TRACER_PARTICLE::equals).count();
            assertTrue(tracersAfter3 > 0 && tracersAfter3 <= GunVisualEffects.MAX_TRACER_POINTS,
                    "third auto shot emits bounded sparse tracer: " + tracersAfter3);
        } finally {
            s.w.core.stop();
        }
    }

    // ------------------------------------------------------------------ P19: block material impact & shotgun bounds

    @Test
    void blockImpactOffsetsOffSurfaceAndPassesMaterial() {
        RecordingEmitter out = new RecordingEmitter();
        BulletHit hit = BulletHit.block(new Vector(0, 65, 10), 10.0, "OAK_PLANKS", new Vector(0, 0, -1));
        GunVisualEffects.blockImpact(out, Mocks.WORLD, hit, new Vector(0, 0, 1), 10);

        assertEquals(1, out.blocks.size());
        BlockCall call = out.blocks.getFirst();
        assertEquals("OAK_PLANKS", call.material());
        assertEquals(GunVisualEffects.SINGLE_BLOCK_IMPACT_COUNT, call.count(), "count is bounded");
        assertTrue(call.at().getZ() < 10.0, "impact point is offset slightly off the hit face");
    }

    @Test
    void shotgunWallHitCapsMuzzleAndImpactParticlesWhilePreservingCombat() {
        ShotWorld s = new ShotWorld(dir);
        try {
            // Wide stone wall 6 blocks in front of Ann so all 10 shotgun pellets hit it
            s.w.port().walls.add(new BoundingBox(-20, 60, 6, 20, 75, 7));
            s.hold("shotgun");
            int beforeRounds = s.rounds();

            s.pull();

            assertEquals(beforeRounds - 1, s.rounds(), "shotgun still consumes one shell");
            long flashes = s.w.platform.visuals.particles.stream()
                    .filter(GunVisualEffects.MUZZLE_FLASH_PARTICLE::equals).count();
            assertEquals(1, flashes, "shotgun emits exactly one muzzle flash, not one per pellet");

            // In headless tests Bukkit.getServer() is null, so block impact falls back to 1 SMOKE per capped impact.
            // Bundled shotgun adds 1 configured SMOKE call + at most MAX_PELLET_IMPACTS_PER_SHOT (4) impact calls.
            long smokeCalls = s.w.platform.visuals.particles.stream()
                    .filter("SMOKE"::equals).count();
            assertEquals(1 + GunVisualEffects.MAX_PELLET_IMPACTS_PER_SHOT, smokeCalls,
                    "shotgun block impacts play and stay capped at " + GunVisualEffects.MAX_PELLET_IMPACTS_PER_SHOT);
        } finally {
            s.w.core.stop();
        }
    }

    @Test
    void suppressedGunEmitsNoExtraShootTracerOrBlockImpactParticles() {
        String quiet = """
                shoot:
                  mode: auto
                  shots-per-second: 10
                  projectile-speed: 100
                  projectile: {range: 50, trail: ""}
                reload:
                  magazine: 10
                  ammo: none
                damage:
                  base: 5
                effects:
                  shoot:
                    particles: []
                """;
        ShotWorld s = new ShotWorld(dir, new String[] {"quiet.yml", quiet});
        try {
            s.w.port().walls.add(new BoundingBox(-5, 60, 8, 5, 70, 9));
            s.hold("quiet");
            for (int i = 0; i < 3; i++) {
                s.pull();
                s.ticks(2);
            }
            assertTrue(s.w.platform.visuals.particles.isEmpty(),
                    "fully suppressed gun emits no particles: " + s.w.platform.visuals.particles);
        } finally {
            s.w.core.stop();
        }
    }

    // ------------------------------------------------------------------ P19: compact explosion accent

    @Test
    void explosionAccentRespectsSuppressionAndSkipsNonDamagingBlasts() {
        Location at = new Location(Mocks.WORLD, 0, 65, 10);
        ExplosionSpec.Detonation det = new ExplosionSpec.Detonation(Set.of(ExplosionSpec.Trigger.BLOCK), 1);

        ExplosionSpec damaging = new ExplosionSpec(true, new ExplosionShape.Sphere(5.0), Exposure.DEFAULT, 12.0,
                ExplosionSpec.DEFAULT_DAMAGE_TYPE, 1.0, 0, false, det, ExplosionSpec.BlockDamage.NONE,
                List.of(), List.of(new ShotEffects.Particle("EXPLOSION_EMITTER", 1, 0)));

        RecordingEmitter active = new RecordingEmitter();
        GunVisualEffects.explosionAccent(active, at, damaging, 12.0);
        assertEquals(2, active.particles.size());
        assertEquals("FLAME", active.particles.get(0).name());
        assertEquals(GunVisualEffects.COMPACT_BLAST_FLAME, active.particles.get(0).count());
        assertEquals("SMOKE", active.particles.get(1).name());
        assertEquals(GunVisualEffects.COMPACT_BLAST_SMOKE, active.particles.get(1).count());
        assertEquals(1, active.dusts.size());
        assertEquals(GunVisualEffects.BLAST_EMBER_COLOR, active.dusts.getFirst().options().getColor());
        assertEquals(GunVisualEffects.COMPACT_BLAST_EMBER, active.dusts.getFirst().count());

        // Non-damaging blast (flashbang) emits no fiery accent
        RecordingEmitter flashbang = new RecordingEmitter();
        GunVisualEffects.explosionAccent(flashbang, at, damaging, 0.0);
        assertTrue(flashbang.particles.isEmpty());
        assertTrue(flashbang.dusts.isEmpty());

        // Suppressed explode particles emit no accent
        ExplosionSpec suppressed = new ExplosionSpec(true, new ExplosionShape.Sphere(5.0), Exposure.DEFAULT, 12.0,
                ExplosionSpec.DEFAULT_DAMAGE_TYPE, 1.0, 0, false, det, ExplosionSpec.BlockDamage.NONE,
                List.of(), List.of());
        RecordingEmitter none = new RecordingEmitter();
        GunVisualEffects.explosionAccent(none, at, suppressed, 12.0);
        assertTrue(none.particles.isEmpty());
        assertTrue(none.dusts.isEmpty());
    }

    @Test
    void grenadeExplosionEmitsCompactAccentWithoutChangingBlastDamage() {
        BlastWorld b = new BlastWorld(dir, List.of("block-damage: false"));
        try {
            b.hold("grenade", 1);
            b.pull();
            assertTrue(b.untilBlast(80) > 0, "grenade explodes on fuse");

            assertEquals(1, b.blasts().size());
            assertTrue(b.w.platform.visuals.particles.contains("EXPLOSION_EMITTER"),
                    "configured explosion particle remains intact");
            assertTrue(b.w.platform.visuals.particles.contains("FLAME"),
                    "compact explosion accent adds flame");
            assertTrue(b.w.platform.visuals.particles.contains("SMOKE"),
                    "compact explosion accent adds smoke");
        } finally {
            b.w.core.stop();
        }
    }
}
