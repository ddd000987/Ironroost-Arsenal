package tw.sunlittown.ironroost.gun;

import org.bukkit.entity.LivingEntity;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.gun.explode.ExplosionSpec;
import tw.sunlittown.ironroost.gun.explode.Explosive;
import tw.sunlittown.ironroost.gun.explode.ThrowSpec;
import tw.sunlittown.ironroost.gun.projectile.ProjectileSpec;
import tw.sunlittown.ironroost.testkit.FakeGunPort;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Throwing (the bundled grenade from WeaponMechanics' Grenade): a throw uses up one grenade from the
 * stack in hand, the fuse burns from the throw, the grenade bounces off blocks, rolls and lies still, flies past
 * people; and the rocket launcher (WeaponMechanics' RPG-7): a rocket flies, hurts what it hits and explodes there.
 */
class ThrowableTest {

    @TempDir
    Path dir;

    BlastWorld world(String... gunsConfig) {
        return new BlastWorld(dir, List.of(gunsConfig));
    }

    // ------------------------------------------------------------------ grenades

    @Test
    void grenadesStackAndEachThrowUsesOneUp() {
        BlastWorld b = world();
        GunType grenade = b.w.type("grenade");
        assertTrue(GunsCore.consumed(grenade));
        assertEquals(16, b.guns().look(grenade).stackSize(), "item.stack-size");
        assertEquals(1, b.guns().look(b.w.type("rifle")).stackSize(), "guns that keep a magazine never stack");
        var item = b.hold("grenade", 3);
        GunStack held = b.w.inSlot(b.ann, 0);
        assertEquals(GunsCore.stackId(grenade), held.gunId(), "every grenade of the type has the same id, so they stack");
        assertEquals(GunsCore.stackId(grenade), b.guns().port().read(b.guns().newItem(grenade)).orElseThrow().stack().gunId());
        assertTrue(b.pull().handled());
        assertEquals(2, b.w.port().amountAt(b.ann.player, 0), "one grenade is gone from the stack");
        assertEquals(1, b.guns().explosions().flying().size());
        assertEquals(held, b.w.inSlot(b.ann, 0), "nothing is written on the grenades left");
        assertFalse(b.guns().holder(b.ann.player).hasUnwritten(), "a grenade keeps no magazine to write back");
        b.pull();
        assertEquals(2, b.w.port().amountAt(b.ann.player, 0), "delay-between-shots: 20 ticks between throws");
        b.ticks(20);
        b.pull();
        assertEquals(1, b.w.port().amountAt(b.ann.player, 0));
        assertFalse(b.guns().hands().creativeItem(b.ann.player, item), "a creative copy keeps the shared id");
    }

    @Test
    void theLastGrenadeLeavesTheHandEmpty() {
        BlastWorld b = world();
        b.hold("grenade", 1);
        b.pull();
        assertEquals(0, b.w.port().amountAt(b.ann.player, 0));
        b.ticks(25);
        assertFalse(b.pull().handled(), "nothing in hand any more");
        assertEquals(1, b.guns().explosions().flying().size() + b.blasts().size());
    }

    @Test
    void theFuseGoesOffSixtyTicksAfterTheThrowAndTheThrowerIsSpared() {
        BlastWorld b = world();
        b.hold("grenade", 1);
        b.w.port().entities.add(b.ann.player); // explosions can reach her
        b.w.port().look(b.ann.player, 0, 90); // dropped straight down at the feet
        b.pull();
        assertEquals(60, b.untilBlast(80), "detonation.on-spawn with delay-ticks: 60");
        GunExplosions.Report r = b.blasts().getLast();
        assertEquals("grenade", r.gunType());
        assertTrue(r.at().getY() >= 64 - 0.1, "never under the ground: " + r.at());
        assertTrue(Math.abs(r.at().getZ()) < 1, "dropped straight down, it only bounced up and down: " + r.at());
        assertTrue(r.hurt().stream().anyMatch(h -> h.target() == b.ann.player && "owner-immune".equals(h.refusal())),
                "the thrower is in the blast but owner-immune");
        assertTrue(b.w.platform.droneHits.stream().noneMatch(h -> h.target() == b.ann.player));
    }

    @Test
    void theBlastHurtsByExposureInTheThrowersName() {
        BlastWorld b = world();
        b.hold("grenade", 1);
        b.w.port().look(b.ann.player, 0, 90);
        b.pull();
        b.untilBlast(80);
        // place a zombie right next to where it went off, then set off another one in the same place
        GunExplosions.Report first = b.blasts().getLast();
        LivingEntity zombie = b.zombie(first.at().getX() + 1.5, 64, first.at().getZ());
        GunExplosions.Report r = b.guns().explosions().explode(new GunFiring.Shot(b.ann.id, "grenade",
                        b.w.type("grenade").part(tw.sunlittown.ironroost.gun.damage.DamageSpec.class), first.at().getWorld(),
                        first.at().toVector()),
                b.w.type("grenade").part(ExplosionSpec.class), first.at().getWorld(), first.at().toVector());
        GunExplosions.Hurt hurt = r.hurt().stream().filter(h -> h.target() == zombie).findFirst().orElseThrow();
        assertNull(hurt.refusal());
        assertTrue(hurt.exposure() > 0.5 && hurt.exposure() <= 1, "close and in the open: " + hurt.exposure());
        assertEquals(19 * hurt.exposure(), hurt.damage(), 1e-9, "explosion.damage x exposure");
        FakePlatform.DroneHit hit = b.w.platform.droneHits.stream().filter(h -> h.target() == zombie).findFirst().orElseThrow();
        assertSame(b.ann.player, hit.attacker(), "in the thrower's name (kill messages, protection plugins)");
        assertEquals("minecraft:player_explosion", hit.damageType());
        assertEquals(60, b.w.port().fire.get(zombie.getUniqueId()), "fire-ticks");
        assertFalse(b.w.port().pushes.isEmpty(), "knocked back");
    }

    @Test
    void aGrenadeFliesPastPeople() {
        BlastWorld b = world();
        LivingEntity zombie = b.zombie(0, 64, 3);
        b.hold("grenade", 1);
        b.pull();
        b.ticks(5);
        assertTrue(b.w.platform.droneHits.stream().noneMatch(h -> h.target() == zombie),
                "entity-collisions: false, so no direct hit");
        assertEquals(1, b.guns().explosions().flying().size());
    }

    @Test
    void aGrenadeBouncesOffAWallThenRollsAndLiesStill() {
        FakeGunPort port = new FakeGunPort();
        port.walls.add(new BoundingBox(-10, 60, -10, 10, 64, 10)); // ground, top at 64
        port.walls.add(new BoundingBox(-10, 64, 4, 10, 70, 5));     // a wall at z = 4
        ThrowSpec flight = new ThrowSpec(true, 16, false, new ThrowSpec.Bounce(true, -1, 0.6, 0.6, 0.9, 6 / 20.0));
        ProjectileSpec spec = new ProjectileSpec(36, 10, 0.99, 0.1, 128, 600, "", ProjectileSpec.Look.NONE, "");
        Explosive<String> e = new Explosive<>(1, Mocks.WORLD, UUID.randomUUID(), new Vector(0.5, 65.6, 0.5),
                new Vector(0, 0, 1), spec, flight, "throw");
        boolean bounced = false;
        for (int i = 0; i < 10 && !bounced; i++) {
            Explosive.Event ev = e.tick(port.bulletWorld());
            if (ev == Explosive.Event.BLOCK) {
                bounced = true;
            }
        }
        assertTrue(bounced, "it reached the wall");
        assertEquals(1, e.bounces());
        assertTrue(e.motion().getZ() < 0, "it comes back off the wall: " + e.motion());
        assertTrue(e.position().getZ() < 4, "and stays on this side of it");
        boolean rolled = false;
        for (int i = 0; i < 200 && !e.resting(); i++) {
            e.tick(port.bulletWorld());
            rolled |= e.rolling();
        }
        assertTrue(rolled, "it rolls once it lands slowly");
        assertTrue(e.resting(), "and lies still in the end");
        assertEquals(64, e.position().getY(), 0.1, "on the ground");
        assertEquals(-1, e.fuse());
        e.light(5);
        for (int i = 0; i < 4; i++) {
            assertEquals(Explosive.Event.NONE, e.tick(port.bulletWorld()));
        }
        assertEquals(Explosive.Event.BLAST, e.tick(port.bulletWorld()), "the fuse runs out where it lies");
    }

    @Test
    void everyThrownWeaponBarelyBouncesAndSoonLiesStill() {
        BlastWorld b = world();
        for (String id : List.of("grenade", "flashbang", "emp-grenade", "cluster-grenade", "airstrike")) {
            ThrowSpec flight = GunExplosions.flight(b.guns().registry().get(id));
            FakeGunPort port = new FakeGunPort();
            port.walls.add(new BoundingBox(-10, 60, -10, 10, 64, 100)); // ground, top at 64
            ProjectileSpec spec = new ProjectileSpec(36, 10, 0.99, 0.1, 128, 600, "", ProjectileSpec.Look.NONE, "");
            Explosive<String> e = new Explosive<>(1, Mocks.WORLD, UUID.randomUUID(), new Vector(0.5, 65.6, 0.5),
                    new Vector(0, -0.5, Math.sqrt(0.75)), spec, flight, id);
            double landed = 0;
            double highest = 0;
            for (int i = 0; i < 40 && !e.resting(); i++) {
                Explosive.Event ev = e.tick(port.bulletWorld());
                if (landed == 0 && ev == Explosive.Event.BLOCK) {
                    landed = e.position().getZ();
                } else if (landed > 0) {
                    highest = Math.max(highest, e.position().getY() - 64);
                }
            }
            assertTrue(e.resting(), id + " lies still within 2 seconds");
            assertTrue(highest > 0.2 && highest < 0.8, id + " comes up " + highest);
            assertTrue(e.position().getZ() - landed > 2 && e.position().getZ() - landed < 9,
                    id + " goes on for " + (e.position().getZ() - landed));
        }
    }

    @Test
    void oneThatLandsFlatRollsInsteadOfHopping() {
        FakeGunPort port = new FakeGunPort();
        port.walls.add(new BoundingBox(-10, 60, -10, 10, 64, 100));
        ThrowSpec flight = new ThrowSpec(true, 16, false, new ThrowSpec.Bounce(true, -1, 0.45, 0.25, 0.8, 6 / 20.0));
        ProjectileSpec spec = new ProjectileSpec(36, 10, 0.99, 0.1, 128, 600, "", ProjectileSpec.Look.NONE, "");
        Explosive<String> e = new Explosive<>(1, Mocks.WORLD, UUID.randomUUID(), new Vector(0.5, 64.5, 0.5),
                new Vector(0, 0, 1), spec, flight, "throw");
        while (e.tick(port.bulletWorld()) != Explosive.Event.BLOCK) {
            assertTrue(e.ticks() < 40, "it lands");
        }
        assertTrue(e.rolling(), "fast, but too flat to come up again");
        assertEquals(0, e.bounces());
    }

    @Test
    void oneThatBarelyTouchesAWallFallsDown() {
        FakeGunPort port = new FakeGunPort();
        port.walls.add(new BoundingBox(-10, 60, -10, 10, 64, 10));
        port.walls.add(new BoundingBox(-10, 64, 1, 10, 70, 5));
        ThrowSpec flight = new ThrowSpec(true, 16, false, new ThrowSpec.Bounce(true, -1, 0.45, 0.25, 0.8, 6 / 20.0));
        ProjectileSpec spec = new ProjectileSpec(3, 10, 0.99, 0.1, 128, 600, "", ProjectileSpec.Look.NONE, "");
        Explosive<String> e = new Explosive<>(1, Mocks.WORLD, UUID.randomUUID(), new Vector(0.5, 67, 0.95),
                new Vector(0, 0, 1), spec, flight, "throw");
        assertEquals(Explosive.Event.BLOCK, e.tick(port.bulletWorld()));
        assertFalse(e.resting(), "it doesn't hang on the wall");
        for (int i = 0; i < 100 && !e.resting(); i++) {
            e.tick(port.bulletWorld());
        }
        assertEquals(64, e.position().getY(), 0.1, "it lies on the ground");
    }

    @Test
    void withoutBounceItStopsWhereItHits() {
        FakeGunPort port = new FakeGunPort();
        port.walls.add(new BoundingBox(-10, 60, 3, 10, 70, 4));
        ProjectileSpec spec = new ProjectileSpec(40, 0, 1, 0.1, 128, 600, "", ProjectileSpec.Look.NONE, "");
        Explosive<String> e = new Explosive<>(1, Mocks.WORLD, UUID.randomUUID(), new Vector(0.5, 65, 0.5),
                new Vector(0, 0, 1), spec, ThrowSpec.NONE, "rocket");
        Explosive.Event ev;
        do {
            ev = e.tick(port.bulletWorld());
        } while (ev == Explosive.Event.NONE && e.ticks() < 10);
        assertEquals(Explosive.Event.BLOCK, ev);
        assertTrue(e.resting());
        assertEquals(3 - 0.05, e.position().getZ(), 1e-6, "backed off the face it hit");
    }

    @Test
    void aShooterWhoLeavesTakesTheirGrenadesWithThem() {
        BlastWorld b = world();
        b.hold("grenade", 2);
        b.pull();
        assertEquals(1, b.guns().explosions().flying().size());
        b.w.core.playerLeft(b.ann.id);
        b.guns().playerLeft(b.ann.player);
        assertEquals(0, b.guns().explosions().flying().size());
        b.ticks(80);
        assertTrue(b.blasts().isEmpty(), "nothing goes off in the name of someone who isn't there");
    }

    @Test
    void theProjectileLimitHoldsAndUsesNothingUp() {
        BlastWorld b = world("max-projectiles-in-air: 1");
        b.hold("grenade", 3);
        b.pull();
        b.ticks(20);
        b.pull();
        assertEquals(2, b.w.port().amountAt(b.ann.player, 0), "the second throw waits: nothing is used up");
        assertEquals(1, b.guns().explosions().flying().size());
    }

    // ------------------------------------------------------------------ rockets

    @Test
    void aRocketHitsSomeoneThenExplodesThere() {
        BlastWorld b = world();
        LivingEntity zombie = b.zombie(0, 64, 5);
        b.hold("rocket-launcher", 1);
        b.w.port().look(b.ann.player, 0, 8);
        assertEquals(1, b.w.inSlot(b.ann, 0).magazine(), "a new launcher comes with one rocket");
        assertTrue(b.pull().handled());
        assertEquals(0, b.guns().holder(b.ann.player).current().magazine(), "the rocket left the magazine");
        assertEquals(1, b.guns().explosions().flying().size(), "projectile-speed under 60: it flies");
        int t = b.untilBlast(40);
        assertTrue(t > 0, "it went off");
        List<FakePlatform.DroneHit> hits = b.w.platform.droneHits.stream().filter(h -> h.target() == zombie).toList();
        assertEquals(2, hits.size(), "the direct hit, then the blast: " + hits);
        assertEquals(20.0, hits.getFirst().amount(), 1e-9, "damage.base for the direct hit");
        assertTrue(hits.get(1).amount() > 0 && hits.get(1).amount() <= 30, "explosion.damage x exposure");
        assertSame(b.ann.player, hits.get(1).attacker());
        assertEquals("rocket-launcher", b.blasts().getLast().gunType());
        assertTrue(b.w.port().bulletEvents.stream().anyMatch(e -> e.endsWith(" lightning_rod as ROCKET")), "a pack can give it a model");
        b.ticks(25);
        b.pull();
        assertEquals(0, b.guns().explosions().flying().size(), "an empty launcher fires nothing");
    }

    @Test
    void aRocketExplodesWhereItHitsAWallAndSparesPlayersWhereTheRulesSaySo() {
        BlastWorld b = world();
        b.stoneWall(10);
        Mocks.TestPlayer bob = Mocks.player(b.w.platform, "Bob").at(1, 64, 8);
        b.w.core.playerJoined(bob.id);
        b.w.port().entities.add(bob.player);
        LivingEntity zombie = b.zombie(-1, 64, 8);
        b.w.platform.regions.installed = true;
        b.w.platform.regions.denyPvp(1, 8);
        b.w.core.turrets().reload();
        b.hold("rocket-launcher", 1);
        b.w.port().look(b.ann.player, 0, 3);
        b.pull();
        assertTrue(b.untilBlast(40) > 0);
        GunExplosions.Report r = b.blasts().getLast();
        assertEquals(10, r.at().getZ(), 0.2, "at the wall");
        GunExplosions.Hurt onBob = r.hurt().stream().filter(h -> h.target() == bob.player).findFirst().orElseThrow();
        assertEquals("worldguard", onBob.refusal(), "no PvP where Bob stands: a blast is no way around it");
        assertTrue(r.hurt().stream().anyMatch(h -> h.target() == zombie && h.refusal() == null), "mobs are hurt");
        assertTrue(b.w.platform.droneHits.stream().noneMatch(h -> h.target() == bob.player));
        assertTrue(b.w.port().pushes.stream().noneMatch(p -> p.startsWith("Bob")), "a spared player isn't pushed either");
    }

    @Test
    void aShooterWhoDiedOrLeftDealsNothing() {
        BlastWorld b = world();
        LivingEntity zombie = b.zombie(0, 64, 3);
        GunExplosions.Report r = b.guns().explosions().explode(new GunFiring.Shot(UUID.randomUUID(), "rocket-launcher",
                        tw.sunlittown.ironroost.gun.damage.DamageSpec.DEFAULTS, Mocks.WORLD, new Vector()),
                b.w.type("rocket-launcher").part(ExplosionSpec.class), Mocks.WORLD, new Vector(0, 64.1, 2));
        assertEquals("no-shooter", r.blocksRefusal());
        assertTrue(r.hurt().isEmpty());
        assertTrue(b.w.platform.droneHits.stream().noneMatch(h -> h.target() == zombie));
        assertFalse(b.w.platform.visuals.sounds.isEmpty(), "it is still seen and heard");
    }

    @Test
    void everyThrownWeaponEndsOnItsSideAndIsLeftAloneThen() {
        for (String type : List.of("grenade", "cluster-grenade", "flashbang", "emp-grenade", "airstrike")) {
            BlastWorld b = new BlastWorld(dir.resolve(type), List.of());
            b.hold(type, 1);
            b.pull();
            Explosive<?> e = b.guns().explosions().flying().getFirst();
            for (int i = 0; i < 58 && !e.resting(); i++) {
                b.ticks(1);
            }
            assertTrue(e.resting(), type + " came to rest");
            b.ticks(6);
            var turns = b.w.port().bulletTurns;
            assertTrue(turns.size() > 10, type + " tumbled");
            assertEquals(0, turns.getLast().transform(new org.joml.Vector3f(0, 1, 0)).y, 1e-3, type + " lies on its side");
            if (b.guns().explosions().flying().contains(e) && e.fuse() > 3) {
                int turned = turns.size(), events = b.w.port().bulletEvents.size();
                b.ticks(2);
                assertEquals(turned, turns.size());
                assertEquals(events, b.w.port().bulletEvents.size(), "nothing is sent for one that lies still");
            }
        }
    }
}
