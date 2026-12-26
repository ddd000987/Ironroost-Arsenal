package tw.sunlittown.turrets.combat;

import org.bukkit.Location;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Phantom;
import org.bukkit.entity.Zombie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.target.AirThreat;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

/** The anti-air turret: what it takes for airborne, its gun and missiles, its launch tubes, and shooting down shells. */
class AntiAirTest {

    @TempDir
    Path dir;
    TestCore t;
    Mocks.TestPlayer owner;
    Turret turret;

    @BeforeEach
    void setUp() {
        t = new TestCore(dir, () -> 0L); // every bullet hits
        owner = Mocks.player(t.platform, "Owner");
        turret = t.placeType(owner, "anti_air", TestCore.pos(0, 64, 0));
        t.core.heads().upkeep();
    }

    private <T extends LivingEntity> T mob(Class<T> kind, EntityType type, double x, double y) {
        T e = Mocks.mob(kind, type, x, y, 0.5, 2000);
        when(e.hasGravity()).thenReturn(true);
        t.platform.entities.add(e);
        return e;
    }

    private Phantom phantom(double x, double y) {
        return mob(Phantom.class, EntityType.PHANTOM, x, y);
    }

    private static void move(LivingEntity e, double x, double y) {
        when(e.getLocation()).thenAnswer(i -> new Location(Mocks.WORLD, x, y, 0.5));
    }

    private void ticks(int n) {
        for (int i = 0; i < n; i++) {
            t.platform.runRepeating();
        }
    }

    private long ammo() {
        return t.core.ammo().usable(turret, t.core.types().get("anti_air"));
    }

    private int loaded() {
        return t.core.antiAir().loaded(turret.id());
    }

    @Test
    void itLeavesWhatIsOnTheGroundAlone() {
        mob(Zombie.class, EntityType.ZOMBIE, 5, 64);
        phantom(6, 64); // a flier that sits
        ticks(60);
        assertTrue(t.platform.hits.isEmpty());
    }

    @Test
    void aFlierIsShotCloseToTheGroundAndWithRoundsForEachBullet() {
        long before = ammo();
        phantom(6, 65.5);
        ticks(41);
        assertTrue(t.platform.hits.size() >= 10, "" + t.platform.hits.size());
        assertEquals(0.75, t.platform.hits.getFirst().amount(), 1e-9);
        assertEquals(before - t.platform.hits.size(), ammo());
        assertEquals(0, t.core.antiAir().flying());
    }

    @Test
    void aJumpDoesNotCountButStayingUpDoes() {
        Zombie z = mob(Zombie.class, EntityType.ZOMBIE, 6, 64);
        for (int jump = 0; jump < 10; jump++) {
            move(z, 6, 65.2);
            ticks(7);
            move(z, 6, 64);
            ticks(5);
        }
        assertTrue(t.platform.hits.isEmpty());
        move(z, 6, 70);
        ticks(60);
        assertFalse(t.platform.hits.isEmpty());
    }

    @Test
    void aRiderIsWhereItsMountIs() {
        Zombie rider = mob(Zombie.class, EntityType.ZOMBIE, 6, 70);
        Zombie mount = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 6, 64, 0.5, 20);
        when(rider.getVehicle()).thenReturn(mount);
        ticks(60);
        assertTrue(t.platform.hits.isEmpty(), "on a mount that stands");
        move(mount, 6, 69);
        ticks(60);
        assertFalse(t.platform.hits.isEmpty());
    }

    @Test
    void farTargetsGetMissilesOneTubeAtATimeAndTheTubesAreLoadedAgain() {
        long before = ammo();
        phantom(26, 75);
        int most = 0, last = loaded(), launched = 0;
        assertEquals(AntiAirAttack.ALL_LOADED, last);
        long firstEmpty = -1, nextLaunch = -1, now = 0;
        for (; now < 600 && nextLaunch < 0; now++) {
            ticks(1);
            most = Math.max(most, t.core.antiAir().flying());
            if (Integer.bitCount(loaded()) < Integer.bitCount(last)) {
                launched++;
                if (firstEmpty >= 0) {
                    nextLaunch = now;
                }
            }
            last = loaded();
            if (last == 0 && firstEmpty < 0) {
                firstEmpty = now;
                assertEquals(0, t.platform.visuals.tubes.getOrDefault(turret.id(), -1) & 0b0111, "the empty tubes are seen");
            }
        }
        assertEquals(5, launched);
        assertTrue(most <= 2, "at most two follow one target");
        assertTrue(nextLaunch - firstEmpty >= 180 && nextLaunch - firstEmpty <= 200, "reload " + (nextLaunch - firstEmpty));
        assertEquals(before - 5 * 30, ammo());
        assertEquals(12, t.platform.hits.getFirst().amount(), 1e-9);
        assertTrue(t.platform.visuals.explosions.isEmpty(), "no blocks are broken");
        assertTrue(t.platform.visuals.radars.get(turret.id()) > 10, "the radar turns");
        assertTrue(t.platform.visuals.seen.stream().allMatch(s -> s.burning), "their motors burn");
    }

    @Test
    void aGliderWithRocketsDoesNotOutrunTheMissiles() {
        double[] x = {18};
        Phantom p = phantom(18, 80);
        when(p.getLocation()).thenAnswer(i -> new Location(Mocks.WORLD, x[0], 80, 0.5));
        for (int i = 0; i < 100; i++) {
            ticks(1);
            x[0] += 1.68; // straight away from it
        }
        assertTrue(t.platform.hits.stream().anyMatch(h -> h.amount() == 12));
    }

    @Test
    void aMissileThatComesToAnUnloadedChunkIsGoneWithoutABlast() {
        phantom(40, 90);
        t.platform.unloadedChunks.add("world:1:0");
        for (int i = 0; i < 100 && t.core.antiAir().flying() == 0; i++) {
            ticks(1);
        }
        assertTrue(t.core.antiAir().flying() > 0, "it left its tube");
        ticks(60);
        assertTrue(t.platform.visuals.seen.getFirst().gone, "the first one; more may follow it");
        assertTrue(t.platform.visuals.blasts.isEmpty());
        assertTrue(t.platform.hits.isEmpty());
    }

    /** Runs until a missile leaves its tube, and has its target die in the same tick. */
    private Phantom diesAtLaunch() {
        Phantom p = phantom(40, 90);
        when(p.isDead()).thenAnswer(i -> loaded() != AntiAirAttack.ALL_LOADED);
        when(p.isValid()).thenAnswer(i -> loaded() == AntiAirAttack.ALL_LOADED);
        return p;
    }

    @Test
    void aMissileWhoseTargetIsGoneBlowsUpAwayFromTheTurretAndHurtsNobody() {
        diesAtLaunch();
        for (int i = 0; i < 100 && loaded() == AntiAirAttack.ALL_LOADED; i++) {
            ticks(1);
        }
        assertEquals(1, t.core.antiAir().flying(), "it left its tube");
        ticks(20);
        assertEquals(0, t.core.antiAir().flying());
        assertEquals(1, t.platform.visuals.blasts.size());
        double away = t.platform.visuals.blasts.getFirst().at().distance(new Location(Mocks.WORLD, 0.5, 65.65, 0.5));
        assertTrue(away >= AntiAirAttack.SAFE_DISTANCE, "" + away);
        assertTrue(t.platform.hits.isEmpty());
    }

    @Test
    void aMissileWhoseTargetIsGoneTakesAnotherOneNearIt() {
        diesAtLaunch();
        for (int i = 0; i < 100 && loaded() == AntiAirAttack.ALL_LOADED; i++) {
            ticks(1);
        }
        Phantom next = phantom(12, 78);
        ticks(10);
        assertTrue(t.platform.hits.stream().anyMatch(h -> h.target() == next && h.amount() == 12), "" + t.platform.hits);
    }

    @Test
    void noMissileIsWastedOnATargetThatOthersWillKill() {
        turret.setLevel(3); // one missile does 22
        Phantom p = Mocks.mob(Phantom.class, EntityType.PHANTOM, 55, 80, 0.5, 20);
        when(p.hasGravity()).thenReturn(true);
        t.platform.entities.add(p);
        t.placeType(owner, "anti_air", TestCore.pos(0, 64, 3)).setLevel(3);
        int most = 0;
        for (int i = 0; i < 200; i++) {
            ticks(1);
            most = Math.max(most, t.core.antiAir().flying());
        }
        assertEquals(1, most);
        Teamwork.set(turret, false);
        for (int i = 0; i < 300; i++) {
            ticks(1);
            most = Math.max(most, t.core.antiAir().flying());
        }
        assertTrue(most > 1, "switched off it fires as before");
    }

    @Test
    void withoutATargetTheTubesFillUpButThatIsNoShortcut() {
        Phantom p = phantom(26, 75);
        while (Integer.bitCount(loaded()) > 2) {
            ticks(1);
        }
        t.platform.entities.clear();
        when(p.isDead()).thenReturn(true);
        when(p.isValid()).thenReturn(false);
        ticks(65);
        assertEquals(AntiAirAttack.ALL_LOADED, loaded(), "full again soon after the target is gone");
        phantom(26, 75);
        ticks(15);
        assertEquals(AntiAirAttack.ALL_LOADED, loaded(), "two missiles take half the reload time, 90 ticks");
        ticks(60);
        assertNotEquals(AntiAirAttack.ALL_LOADED, loaded());
    }

    @Test
    void withTooLittleAmmoForAMissileTheTubesStayEmptyAndTheGunStillFires() {
        t.core.ammo().setByCommand(turret, 60);
        Phantom p = phantom(26, 75);
        ticks(400);
        assertEquals(0, ammo());
        assertEquals(2, Integer.bitCount(loaded()));
        t.core.ammo().setByCommand(turret, 29);
        ticks(300);
        assertEquals(29, ammo());
        assertEquals(2, Integer.bitCount(loaded()));
        t.platform.hits.clear();
        move(p, 8, 70);
        ticks(100);
        assertEquals(0, ammo());
        assertEquals(29, t.platform.hits.size());
    }

    @Test
    void theGunTakesOverNearAndKeepsATargetAtTheEdge() {
        Phantom p = phantom(12, 70);
        ticks(41);
        assertFalse(t.platform.hits.isEmpty());
        move(p, 25.5, 70); // about 25.5 blocks: beyond 24, within the 2 it may drift out
        int before = t.platform.hits.size();
        ticks(20);
        assertTrue(t.platform.hits.size() > before + 5);
        assertEquals(0, t.core.antiAir().flying());
        move(p, 32, 70);
        ticks(5);
        assertEquals(1, t.core.antiAir().flying());
    }

    @Test
    void theGunTellsHowLongItHasBeenFiringAndWhenItStops() {
        Phantom p = phantom(12, 70);
        ticks(41);
        List<Integer> told = t.platform.firingFors;
        assertTrue(told.size() > 20, "" + told);
        for (int i = 0; i < told.size(); i++) {
            assertEquals(i, told.get(i), "a shot every tick, counted from the first");
        }
        assertFalse(t.platform.effects.contains("stopped anti_air"));
        t.platform.entities.remove(p);
        when(p.isDead()).thenReturn(true);
        when(p.isValid()).thenReturn(false);
        ticks(10);
        assertEquals(1, t.platform.effects.stream().filter("stopped anti_air"::equals).count(), "it tells once");
        told.clear();
        phantom(12, 70);
        ticks(41);
        assertEquals(0, told.getFirst(), "it starts over");
    }

    @Test
    void itFiresEveryTickAndThrowsACaseToItsRightWithEverySecondShot() {
        phantom(12, 70);
        ticks(41);
        t.platform.hits.clear();
        t.platform.visuals.cases.clear();
        ticks(20);
        assertEquals(20, t.platform.hits.size());
        assertEquals(10, t.platform.visuals.cases.size());
        var seen = t.platform.visuals.cases.getFirst();
        assertEquals(tw.sunlittown.turrets.platform.Casing.ANTI_AIR, seen.kind());
        assertEquals(1, seen.at().getDirection().getZ(), 1e-6, "it faces east, so its right is the south");
        assertTrue(seen.at().getZ() > 0.5 && seen.at().getX() < 0.5 && seen.at().getY() < 65.65, "" + seen.at());
    }

    @Test
    void aNearTargetComesBeforeAFarOneItWaitsToReloadFor() {
        t.core.ammo().setByCommand(turret, 1000);
        turret.settings().setPriority(tw.sunlittown.ironroost.target.Priority.FARTHEST);
        phantom(26, 75);
        ticks(100);
        Phantom near = phantom(6, 68);
        ticks(30);
        assertTrue(t.platform.hits.stream().anyMatch(h -> h.target() == near));
    }

    // ------------------------------------------------------------------ shooting down

    private static final class Rocket implements AirThreat {
        Kind kind = Kind.ROCKET;
        UUID owner = UUID.randomUUID();
        double x = 12;
        boolean near = true;
        boolean down;

        public Kind kind() { return kind; }
        public Object key() { return this; }
        public UUID owner() { return owner; }
        public Location at() { return new Location(Mocks.WORLD, x, 68, 0.5); }
        public boolean comesNear(Location place, double radius) { return near; }
        public void shotDown() { down = true; }
    }

    private Rocket rocket() {
        Rocket r = new Rocket();
        t.core.threats().add(to -> {
            if (!r.down) {
                to.accept(r);
            }
        });
        return r;
    }

    @Test
    void aRocketIsShotDownBeforeAnythingElse() {
        phantom(6, 70);
        ticks(41);
        long before = ammo();
        int hits = t.platform.hits.size();
        Rocket r = rocket();
        for (int i = 0; i < 20 && !r.down; i++) {
            ticks(1); // it turns there first
        }
        assertTrue(r.down);
        assertEquals(before - 3 - (t.platform.hits.size() - hits), ammo(), "three bullets");
        assertTrue(t.platform.hits.size() - hits <= 2, "it leaves the phantom until then");
        assertTrue(t.platform.visuals.explosions.isEmpty());
    }

    @Test
    void anEmpGrenadeTakesSixBullets() {
        long before = ammo();
        Rocket r = rocket();
        r.kind = AirThreat.Kind.EMP;
        for (int i = 0; i < 40 && !r.down; i++) {
            ticks(1);
        }
        assertTrue(r.down);
        assertEquals(before - 6, ammo());
    }

    @Test
    void whatIsFarOffOrMissesOrIsAFriendsIsLeftAlone() {
        Rocket far = rocket(), aside = rocket(), own = rocket(), trusted = rocket();
        far.x = 45;
        aside.near = false;
        own.owner = owner.id;
        trusted.owner = UUID.randomUUID();
        t.core.trust().add(turret.owner(), trusted.owner, "Friend");
        long before = ammo();
        ticks(40);
        assertEquals(before, ammo());
        far.x = 14;
        far.owner = null; // nobody's
        ticks(10);
        assertTrue(far.down);
        assertFalse(aside.down || own.down || trusted.down);
    }

    @Test
    void anotherPlayersSiegeShellNeverLands() {
        Mocks.TestPlayer other = Mocks.player(t.platform, "Other");
        t.placeType(other, "siege", TestCore.pos(12, 64, 0));
        Zombie z = mob(Zombie.class, EntityType.ZOMBIE, 3, 64);
        t.fire();
        assertEquals(1, t.platform.visuals.lobs.size());
        ticks(12);
        assertTrue(t.platform.visuals.lobs.isEmpty(), "it is out of the air");
        t.platform.visuals.landAll();
        assertTrue(t.platform.hits.stream().noneMatch(h -> h.target() == z));
    }

    @Test
    void theOwnersOwnShellFliesOn() {
        t.placeType(owner, "siege", TestCore.pos(12, 64, 0));
        mob(Zombie.class, EntityType.ZOMBIE, 3, 64);
        t.fire();
        ticks(12);
        assertEquals(1, t.platform.visuals.lobs.size());
    }

    @Test
    void dronesAreShotUnlessTheFileSaysNo() {
        Drone drone = drone(8);
        t.edit("weapons/anti_air.yml", "enemy-drones: true", "enemy-drones: false");
        ticks(20);
        assertEquals(0, drone.taken);
        t.edit("weapons/anti_air.yml", "enemy-drones: false", "enemy-drones: true");
        ticks(20);
        assertTrue(drone.taken > 10);
        assertEquals(0, t.core.antiAir().flying(), "near, the gun is enough");
    }

    private static final class Drone implements AntiAirAttack.AirDrone {
        UUID player = UUID.randomUUID();
        double x, taken;
        boolean open = true;

        public void hit(Turret by, double damage) { taken += damage; }
        public boolean open(Turret by) { return open; }
        public Object key() { return this; }
        public UUID owner() { return player; }
        public Location at() { return new Location(Mocks.WORLD, x, 68, 0.5); }
    }

    private Drone drone(double x) {
        Drone d = new Drone();
        d.x = x;
        t.core.threats().add(to -> to.accept(d));
        return d;
    }

    @Test
    void farDronesGetMissilesAsFarAsThoseReach() {
        Drone drone = drone(50);
        long before = ammo();
        ticks(60);
        assertEquals(0, drone.taken, "out of reach");
        drone.x = 45;
        int most = 0;
        for (int i = 0; i < 120; i++) {
            ticks(1);
            most = Math.max(most, t.core.antiAir().flying());
        }
        assertEquals(0, drone.taken % 12, 1e-9);
        assertEquals(4 * 12, drone.taken, 1e-9, "all four tubes");
        assertTrue(most <= 2, "" + most);
        assertEquals(before - 4 * 30, ammo());
        Phantom p = phantom(6, 70);
        ticks(30);
        assertTrue(t.platform.hits.stream().anyMatch(h -> h.target() == p), "it doesn't wait for its missiles");
        ticks(200);
        assertTrue(drone.taken > 4 * 12, "loaded again");
    }

    @Test
    void aMissileLeavesADroneThatMayNoLongerBeShot() {
        Drone drone = drone(45), friend = drone(30);
        friend.player = owner.id;
        while (t.core.antiAir().flying() == 0) {
            ticks(1);
        }
        drone.open = false;
        ticks(60);
        assertEquals(0, t.core.antiAir().flying());
        assertEquals(0, drone.taken + friend.taken);
    }

    @Test
    void theWayOfSomethingThatFallsIsWorkedOut() {
        Location at = new Location(Mocks.WORLD, 0, 100, 0);
        Location below = new Location(Mocks.WORLD, 20, 64, 0);
        var ahead = new org.bukkit.util.Vector(0.6, 0, 0);
        assertTrue(AirThreat.passes(at, ahead, 0.04, 0.98, below, 8));
        assertFalse(AirThreat.passes(at, ahead, 0, 1, below, 8));
        assertFalse(AirThreat.passes(at, ahead.multiply(-1), 0.04, 0.98, below, 8));
    }

    @Test
    void takingTheTurretDownEndsItsMissiles() {
        phantom(26, 75);
        while (t.core.antiAir().flying() == 0) {
            ticks(1);
        }
        t.platform.blocks.clear();
        t.core.service().forget(turret);
        assertEquals(0, t.core.antiAir().flying());
        assertTrue(t.platform.visuals.seen.stream().allMatch(s -> s.gone));
    }
}
