package tw.sunlittown.ironroost.gun;

import org.bukkit.Location;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Zombie;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.api.event.GunShootEvent;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

/**
 * The weapons that aren't guns, through the guns' own use and hit paths: the knife (melee, backstab), the stim
 * (injection), the flashbang (effects by exposure, no damage), the cluster grenade (bomblets), the airstrike (waves of
 * bombs called in by a marker) and the sticky grenade (sticks to a block or moves with whoever it hit).
 */
class SpecialWeaponsTest {

    @TempDir
    Path dir;

    BlastWorld world(String... gunsConfig) {
        tw.sunlittown.turrets.testkit.RetiredUnits.guns(dir);
        return new BlastWorld(dir, List.of(gunsConfig));
    }

    /** A zombie at a point facing along {@code yaw} (0 = +z, 180 = -z), whose place can be moved. */
    static final class Mob {
        final LivingEntity e;
        Location at;

        Mob(BlastWorld b, double x, double y, double z, float yaw) {
            e = Mocks.mob(Zombie.class, EntityType.ZOMBIE, x, y, z, 20);
            at = new Location(Mocks.WORLD, x, y, z, yaw, 0);
            when(e.getLocation()).thenAnswer(i -> at.clone());
            b.w.port().entities.add(e);
        }
    }

    List<GunFiring.HitReport> hits(BlastWorld b, LivingEntity target) {
        return b.guns().firing().recentHits().stream().filter(h -> h.target() == target).toList();
    }

    // ------------------------------------------------------------------ the knife

    @Test
    void theKnifeStabsWhatIsInReachWithTheAttackKeyAndNeedsNoRounds() {
        BlastWorld b = world();
        Mob near = new Mob(b, 0, 64, 2, 180);
        b.hold("knife", 1);
        GunStack before = b.w.inSlot(b.ann, 0);
        assertFalse(b.pull().handled(), "right click: a knife does nothing with it");
        assertTrue(b.guns().keys().input(b.ann.player, GunTrigger.Key.LEFT_CLICK).handled(), "the attack key stabs");
        List<GunFiring.HitReport> h = hits(b, near.e);
        assertEquals(1, h.size());
        assertNull(h.getFirst().refusal());
        assertTrue(h.getFirst().damage() > 0);
        assertEquals(before.magazine(), b.guns().holder(b.ann.player).current().magazine(), "no round is used");
        assertEquals(1, b.w.platform.events(GunShootEvent.class).size(), "the same use path as a gun");
        b.guns().keys().input(b.ann.player, GunTrigger.Key.LEFT_CLICK);
        assertEquals(1, hits(b, near.e).size(), "delay-between-shots: 10 ticks between stabs");
        b.ticks(10);
        b.guns().keys().input(b.ann.player, GunTrigger.Key.LEFT_CLICK);
        assertEquals(2, hits(b, near.e).size());
    }

    @Test
    void theKnifeReachesThreeBlocksOnly() {
        BlastWorld b = world();
        Mob far = new Mob(b, 0, 64, 4, 180);
        b.hold("knife", 1);
        b.guns().keys().input(b.ann.player, GunTrigger.Key.LEFT_CLICK);
        assertTrue(hits(b, far.e).isEmpty(), "melee.range: 3");
        assertEquals(1, b.w.platform.events(GunShootEvent.class).size(), "a swing at the air is still a use");
    }

    @Test
    void aStabFromBehindDoesTwiceTheDamage() {
        BlastWorld b = world();
        Mob facing = new Mob(b, 0, 64, 2, 180); // faces Ann
        b.hold("knife", 1);
        b.guns().keys().input(b.ann.player, GunTrigger.Key.LEFT_CLICK);
        double front = hits(b, facing.e).getLast().damage();
        facing.at.setYaw(0); // turned away from her, the way she looks
        b.ticks(10);
        b.guns().keys().input(b.ann.player, GunTrigger.Key.LEFT_CLICK);
        double back = hits(b, facing.e).getLast().damage();
        assertEquals(2 * front, back, 1e-9, "melee.backstab-multiplier: 2");
    }

    // ------------------------------------------------------------------ the stim

    @Test
    void aStimHealsGivesItsEffectsAndUsesOneUp() {
        BlastWorld b = world();
        b.ann.health = 10;
        b.hold("stim", 3);
        assertTrue(b.pull().handled());
        assertEquals(8, b.w.port().healed.get(b.ann.id), 1e-9, "injection.heal: 8");
        assertTrue(b.w.port().effects.contains("Ann minecraft:regeneration 100 0"), b.w.port().effects.toString());
        assertTrue(b.w.port().effects.contains("Ann minecraft:speed 80 0"));
        assertEquals(2, b.w.port().amountAt(b.ann.player, 0), "one injection is used up");
        assertTrue(b.guns().explosions().flying().isEmpty() && b.guns().firing().flights().flying() == 0,
                "nothing is fired");
    }

    @Test
    void atFullHealthAStimIsNotUsed() {
        BlastWorld b = world();
        b.ann.health = 20;
        b.hold("stim", 3);
        b.pull();
        assertEquals(3, b.w.port().amountAt(b.ann.player, 0), "only-when-hurt: nothing is used up");
        assertTrue(b.w.port().effects.isEmpty());
        assertTrue(b.w.platform.events(GunShootEvent.class).isEmpty());
    }

    @Test
    void aStimAnotherPluginStopsIsNotUsedUp() {
        BlastWorld b = world();
        b.ann.health = 10;
        b.w.platform.eventListeners.add(e -> {
            if (e instanceof GunShootEvent s) {
                s.setCancelled(true);
            }
        });
        b.hold("stim", 3);
        b.pull();
        assertEquals(3, b.w.port().amountAt(b.ann.player, 0));
        assertNull(b.w.port().healed.get(b.ann.id));
        assertTrue(b.w.port().effects.isEmpty());
    }

    // ------------------------------------------------------------------ the flashbang

    @Test
    void aFlashbangBlindsWhoSeesItDazesWhoItReachesAndHurtsNobody() {
        BlastWorld b = world();
        b.w.port().entities.add(b.ann.player);
        LivingEntity near = b.zombie(0, 64, 2);
        LivingEntity behindWall = b.zombie(0, 64, -6);
        b.stoneWall(-3); // between the blast at her feet and the second zombie
        b.hold("flashbang", 1);
        b.w.port().look(b.ann.player, 0, 90);
        b.pull();
        assertEquals(40, b.untilBlast(60), "detonation.on-spawn, delay-ticks: 40");
        GunExplosions.Report r = b.blasts().getLast();
        List<String> fx = b.w.port().effects;
        assertTrue(fx.stream().anyMatch(s -> s.startsWith("ZOMBIE minecraft:nausea")), fx.toString());
        assertTrue(fx.stream().anyMatch(s -> s.startsWith("Ann minecraft:blindness")), "owner-immune: false");
        assertTrue(b.w.platform.droneHits.isEmpty(), "damage 0: nobody is hurt");
        GunExplosions.Hurt wall = r.hurt().stream().filter(h -> h.target() == behindWall).findFirst().orElse(null);
        assertTrue(wall == null || wall.exposure() == 0, "behind the wall the flash isn't seen");
        assertEquals(1, fx.stream().filter(s -> s.contains("blindness")).count(), "only players are blinded: Ann");
        assertEquals(2, fx.stream().filter(s -> s.contains("nausea")).count(), "Ann and the near zombie; not the one behind the wall");
        GunExplosions.Hurt nearHurt = r.hurt().stream().filter(h -> h.target() == near).findFirst().orElseThrow();
        String line = fx.stream().filter(s -> s.startsWith("ZOMBIE minecraft:nausea")).findFirst().orElseThrow();
        int ticks = Integer.parseInt(line.split(" ")[2]);
        assertTrue(nearHurt.exposure() < 1);
        assertEquals(120, ticks, "effects-fade: false, all 6 seconds");
    }

    @Test
    void aFlashbangSparesPlayersWherePlayersMayNotFight() {
        BlastWorld b = world();
        Mocks.TestPlayer bob = b.w.join("Bob");
        bob.location = new Location(Mocks.WORLD, 1.5, 64, 0);
        b.w.port().entities.add(bob.player);
        b.w.platform.noPvpWorlds.add("world");
        b.hold("flashbang", 1);
        b.w.port().look(b.ann.player, 0, 90);
        b.pull();
        b.untilBlast(60);
        GunExplosions.Hurt h = b.blasts().getLast().hurt().stream().filter(x -> x.target() == bob.player).findFirst()
                .orElseThrow();
        assertNotNull(h.refusal(), "no PvP here");
        assertTrue(b.w.port().effects.stream().noneMatch(s -> s.startsWith("Bob ")), "Bob is not blinded");
    }

    // ------------------------------------------------------------------ the cluster grenade

    @Test
    void aClusterGrenadeThrowsOutEightBombletsThatEachGoOff() {
        BlastWorld b = world();
        b.hold("cluster-grenade", 1);
        b.w.port().look(b.ann.player, 0, 90);
        b.pull();
        assertEquals(50, b.untilBlast(70));
        assertEquals(8, b.guns().explosions().flying().size(), "cluster.count: 8");
        b.ticks(30);
        List<GunExplosions.Report> all = b.blasts();
        assertEquals(9, all.size(), "the grenade and its eight bomblets");
        assertTrue(b.guns().explosions().flying().isEmpty(), "bomblets throw out no bomblets of their own");
        GunType type = b.w.type("cluster-grenade");
        var bomblet = type.part(tw.sunlittown.ironroost.gun.explode.ExplosionSpec.class).bomblet();
        assertEquals(5, bomblet.damage(), 1e-9, "cluster.damage");
        assertFalse(bomblet.cluster().enabled());
    }

    @Test
    void bombletsFlyOffAllAroundAndLookLikeTheChargesInTheGrenade() {
        BlastWorld b = world();
        b.hold("cluster-grenade", 1);
        b.w.port().look(b.ann.player, 0, 90);
        b.pull();
        b.untilBlast(70);
        assertEquals(8, b.w.port().bulletEvents.stream().filter(e -> e.endsWith(" tnt as BOMBLET")).count());
        assertEquals(1, b.w.port().bulletEvents.stream().filter(e -> e.endsWith(" gun:cluster-grenade")).count(),
                "only the grenade itself looks like one");
        double[] ways = b.guns().explosions().flying().stream()
                .mapToDouble(e -> Math.toDegrees(Math.atan2(e.motion().getZ(), e.motion().getX()))).sorted().toArray();
        for (int i = 0; i < ways.length; i++) {
            double gap = i == 0 ? ways[0] + 360 - ways[ways.length - 1] : ways[i] - ways[i - 1];
            assertTrue(gap > 22 && gap < 68, "a gap of " + gap + " degrees");
        }
    }

    @Test
    void bombletsTheProjectileLimitHasNoRoomForAreNeverThrown() {
        BlastWorld b = world("max-projectiles-in-air: 3");
        b.hold("cluster-grenade", 1);
        b.w.port().look(b.ann.player, 0, 90);
        b.pull();
        b.untilBlast(70);
        assertEquals(3, b.guns().explosions().flying().size(), "fewer, never more");
    }

    // ------------------------------------------------------------------ the airstrike

    @Test
    void anAirstrikeMarkerCallsTwoWavesOfBombsAroundIt() {
        BlastWorld b = world();
        b.hold("airstrike", 1);
        b.w.port().look(b.ann.player, 0, 90);
        b.pull();
        b.ticks(41);
        assertTrue(b.blasts().isEmpty(), "the marker itself doesn't explode");
        assertEquals(2, b.guns().explosions().wavesWaiting(), "airstrike.layers: 2");
        assertTrue(b.w.platform.visuals.sounds.stream().anyMatch(s -> s.contains("goat_horn")), "the call");
        b.ticks(40);
        assertEquals(6, b.guns().explosions().flying().size(), "the first wave: 6 bombs on their way");
        assertEquals(6, b.w.port().bulletEvents.stream().filter(e -> e.endsWith(" tnt as AIRSTRIKE")).count(), "a pack can give them a model");
        for (var e : b.guns().explosions().flying()) {
            assertTrue(e.position().getY() > 100, "they start 40 blocks above the marker: " + e.position());
        }
        b.ticks(100);
        List<GunExplosions.Report> all = b.blasts();
        assertEquals(12, all.size(), "two waves of six");
        for (GunExplosions.Report r : all) {
            double flat = Math.hypot(r.at().getX(), r.at().getZ());
            assertTrue(flat <= 7.6, "within airstrike.radius of the marker: " + r.at());
            assertTrue(r.at().getY() >= 63.9 && r.at().getY() < 66, "where they land: " + r.at());
        }
    }

    @Test
    void anAirstrikeOfAPlayerWhoLeftNeverComes() {
        BlastWorld b = world();
        b.hold("airstrike", 1);
        b.w.port().look(b.ann.player, 0, 90);
        b.pull();
        b.ticks(41);
        assertEquals(2, b.guns().explosions().wavesWaiting());
        b.guns().playerLeft(b.ann.player);
        assertEquals(0, b.guns().explosions().wavesWaiting(), "nobody left to answer for it");
        b.ticks(150);
        assertTrue(b.blasts().isEmpty());
    }

    // ------------------------------------------------------------------ the sticky grenade

    @Test
    void aStickyGrenadeSticksToTheWallItHits() {
        BlastWorld b = world();
        b.stoneWall(5);
        b.hold("semtex", 1);
        b.pull();
        int t = b.untilBlast(80);
        assertEquals(50, t, "detonation.on-spawn, delay-ticks: 50");
        Location at = b.blasts().getLast().at();
        assertTrue(at.getZ() > 4.5 && at.getZ() < 5, "stuck on the wall's face, it didn't bounce back: " + at);
    }

    @Test
    void aStickyGrenadeMovesWithWhoeverItHitAndHurtsOnlyWithItsBlast() {
        BlastWorld b = world();
        Mob zombie = new Mob(b, 0, 64, 4, 180);
        b.hold("semtex", 1);
        b.pull();
        b.ticks(5);
        var e = b.guns().explosions().flying().getFirst();
        assertSame(zombie.e, e.stuckTo(), "stuck to the zombie");
        assertTrue(hits(b, zombie.e).isEmpty(), "damage.base 0: the hit itself does nothing");
        zombie.at = new Location(Mocks.WORLD, 10, 64, 4, 180, 0);
        b.ticks(2);
        assertEquals(10, b.guns().explosions().flying().getFirst().position().getX(), 0.5, "it went with the zombie");
        b.untilBlast(60);
        GunExplosions.Report r = b.blasts().getLast();
        assertEquals(10, r.at().getX(), 0.5);
        assertTrue(r.hurt().stream().anyMatch(h -> h.target() == zombie.e && h.damage() > 0), "the blast hurts it");
    }

    // ------------------------------------------------------------------ helpers kept honest

    @Test
    void effectsAreReadAsSecondsAndLevels() {
        java.util.List<String> problems = new java.util.ArrayList<>();
        org.bukkit.configuration.file.YamlConfiguration y = new org.bukkit.configuration.file.YamlConfiguration();
        y.set("e", java.util.List.of("blindness 5", "minecraft:speed 2.5 3", "bogus", "slowness -1", "nausea 1 0"));
        GunReader in = new GunReader("x.yml", y, problems);
        List<EffectSpec> fx = EffectSpec.read(in, "e");
        assertEquals(List.of(new EffectSpec("minecraft:blindness", 100, 0), new EffectSpec("minecraft:speed", 50, 2)), fx);
        assertEquals(3, problems.size(), problems.toString());
        assertEquals(1, new EffectSpec("minecraft:blindness", 100, 0).scaled(0).ticks(), "at least one tick");
        assertEquals(50, new EffectSpec("minecraft:blindness", 100, 0).scaled(0.5).ticks());
        assertEquals(new Vector(1, 2, -3), tw.sunlittown.ironroost.gun.projectile.Bullet.reflect(new Vector(1, 2, 3),
                new Vector(0, 0, -1)));
    }
}
