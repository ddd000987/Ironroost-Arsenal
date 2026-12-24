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

/** P18 and P19: native muzzle flash, brass ejection, block material impacts and explosion accent. */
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

    private static final Muzzle.View VIEW = new Muzzle.View(List.of(), new Vector(1, 2, 3), new Vector(4, 5, 6));

    @Test
    void theFlashIsAtTheMuzzleAndTheBrassAtTheBreech() {
        ShotWorld s = new ShotWorld(dir);
        try {
            GunType rifle = s.w.type("rifle");
            RecordingEmitter out = new RecordingEmitter();
            GunVisualEffects.muzzleAndEjection(out, Mocks.WORLD, VIEW, rifle, rifle.part(ShotEffects.class), false);
            assertEquals(List.of("SMOKE", GunVisualEffects.MUZZLE_FLASH_PARTICLE),
                    out.particles.stream().map(ParticleCall::name).toList());
            assertTrue(out.particles.stream().allMatch(c -> c.at().toVector().equals(VIEW.start())));
            assertEquals(1, out.dusts.size());
            assertEquals(VIEW.breech(), out.dusts.getFirst().at().toVector());
            assertEquals(GunVisualEffects.BRASS_EJECTION_COUNT, out.dusts.getFirst().count());
            assertEquals(GunVisualEffects.BRASS_COLOR, out.dusts.getFirst().options().getColor());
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

            // Suppressed shoot particles (empty list or count 0)
            RecordingEmitter suppressed = new RecordingEmitter();
            GunVisualEffects.muzzleAndEjection(suppressed, Mocks.WORLD, VIEW, rifle, ShotEffects.NONE, false);
            GunVisualEffects.muzzleAndEjection(suppressed, Mocks.WORLD, VIEW, rifle,
                    new ShotEffects(List.of(), List.of(new ShotEffects.Particle("SMOKE", 0, 0)), List.of()), false);
            assertTrue(suppressed.particles.isEmpty());
            assertTrue(suppressed.dusts.isEmpty());

            // Explosive launcher and revolver emit muzzle flash without brass casing ejection
            RecordingEmitter launcher = new RecordingEmitter();
            GunVisualEffects.muzzleAndEjection(launcher, Mocks.WORLD, VIEW, rifle, rifle.part(ShotEffects.class), true);
            assertEquals(2, launcher.particles.size());
            assertTrue(launcher.dusts.isEmpty());

            RecordingEmitter rev = new RecordingEmitter();
            GunVisualEffects.muzzleAndEjection(rev, Mocks.WORLD, VIEW, revolver, revolver.part(ShotEffects.class), false);
            assertFalse(rev.particles.isEmpty());
            assertTrue(rev.dusts.isEmpty());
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
            assertTrue(s.w.platform.visuals.shots.isEmpty());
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
