package tw.sunlittown.ironroost.drone;

import tw.sunlittown.turrets.testkit.LegacyAmmo;
import org.bukkit.Location;
import org.bukkit.entity.Zombie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.combat.DamageOutcome;
import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.ironroost.store.UnitRecord;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.ironroost.weapon.ResolvedStats;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** The machine-gun drone (M07): ammo, the combat loop, wear, hits, the controller, its owner moving, and its data. */
class DroneTest {

    @TempDir
    Path dir;

    @BeforeEach
    void legacyAmmo() {
        LegacyAmmo.install(dir);
    }

    // ------------------------------------------------------------------ the type

    @Test
    void theBundledMachineGunHasTheOriginalNumbersAndSharesItsWeaponWithTheExampleTurret() {
        DroneWorld w = new DroneWorld(dir);
        ResolvedStats s = w.core.catalog().stats(UnitKind.DRONE, "machine_gun", "default", 1);
        assertEquals(10, s.range());
        assertEquals(3, s.scanIntervalTicks(5));
        assertEquals(128, s.maxAmmo(0));
        assertEquals(50, s.health(0));
        assertEquals(15, s.wearEveryRounds());
        assertEquals(2, s.cooldownTicks());
        assertEquals(3.5, s.values().damage());
        assertEquals(5.0, s.values().damageMax());
        assertEquals(0.45, s.values().bonusRollChance());
        assertEquals(1.0, s.values().accuracy(), "chance is a bonus roll, never a hit chance");
        DroneType type = w.drones().type("machine_gun");
        assertTrue(type.targeting().excludedEntityTypes().containsAll(List.of("VILLAGER", "IRON_GOLEM", "SILVERFISH")));
        assertEquals(List.of("light"), w.drones().ammoRules(w.unlock(w.join("P"))).order());
        assertEquals(List.of(), w.core.turrets().problems().stream().filter(p -> p.contains("drones/") || p.contains("machine_gun")).toList());
        // the example turret (switched off by default) names the same weapon
        String mg = new String(readBundled("turrets/mg_example.yml"));
        assertTrue(mg.contains("weapon: machine_gun") && mg.contains("enabled: false"));
    }

    static byte[] readBundled(String path) {
        try (var in = DroneTest.class.getClassLoader().getResourceAsStream(path)) {
            return in.readAllBytes();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------ A01: one stack, two units

    @Test
    void a01OneStackGoesIntoATurretAndADroneAndEachPaysForItsOwnShot() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Turret t = w.burst(p, TestCore.pos(1, 64, -2));
        Drone d = w.unlock(p);
        w.giveLight(p, 0, 3);
        assertEquals(2, w.core.turrets().ammo().deposit(p.player, t, w.light(), 2, -1));
        assertTrue(w.drones().load(p.player, null).ok());
        assertEquals(0, w.platform.carried(p.player, "IRON_NUGGET", "light"));
        w.summon(p);
        // two zombies that die from their first hit: each unit fires exactly once
        Zombie z1 = w.zombie(5, 64, 0);
        Zombie z2 = w.zombie(6, 64, 0);
        w.platform.onDamage = () -> {
            if (!w.platform.hits.isEmpty()) w.dead.add(w.platform.hits.getLast().target());
            if (!w.platform.droneHits.isEmpty()) w.dead.add(w.platform.droneHits.getLast().target());
        };
        w.ticks(40);
        assertEquals(1, w.platform.hits.size(), "the turret fired once");
        assertEquals(1, w.platform.droneHits.size(), "the drone fired once");
        assertEquals(63, t.ammo());
        assertEquals(31, d.ammo().total());
        // one box out of the turret: both hold 31
        assertEquals(1, w.core.turrets().ammo().withdraw(p.player, t, w.light(), 1));
        assertEquals(31, t.ammo());
        assertEquals(31, d.ammo().total());
        assertEquals(1, w.platform.receivedTotals(p).getOrDefault("ammo:light", 0));
        assertNotNull(z1);
        assertNotNull(z2);
        w.core.stop();
        DroneWorld again = new DroneWorld(w.platform.dataFolder);
        again.rejoin(p);
        assertEquals(31, again.core.turrets().turrets().byId(t.id()).ammo());
        assertEquals(31, again.drones().player(p.id).drone("machine_gun").ammo().total());
        again.core.stop();
    }

    @Test
    void aBoxOnlyGoesInWholeAndOnlyWhatTheDroneTakes() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p);
        w.platform.putItem(p.player, 1, "ARROW", null, 10);
        assertEquals("no-ammo-carried", w.drones().load(p.player, null).key(), "the machine gun takes light only");
        w.giveLight(p, 0, 5);
        DronesCore.Answer a = w.drones().load(p.player, null);
        assertTrue(a.ok());
        assertEquals(128, d.ammo().total(), "capacity 128: 4 boxes");
        assertEquals(1, w.platform.carried(p.player, "IRON_NUGGET", "light"), "the fifth box stays in the inventory");
        assertEquals(10, w.platform.carried(p.player, "ARROW", null));
        assertEquals("ammo-full", w.drones().load(p.player, null).key());
    }

    // ------------------------------------------------------------------ T05 for the drone

    @Test
    void t05TheMachineGunFiresTenTimesInTwentyTicksAndNeverCatchesUp() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.drone.ammo.infinite.machine_gun");
        w.unlock(p);
        ActiveDrone a = w.summon(p);
        Zombie z = w.zombie(6, 64, 0);
        // ready at once
        var rt = w.drones().runtimes().get(a.drone().id(), w.core.clock().now());
        rt.setNextScan(w.core.clock().now() + 1);
        rt.setNextAction(w.core.clock().now() + 1);
        w.ticks(20);
        assertEquals(10, w.droneShotsAt(z), "every 2 ticks, not slowed down by the 3-tick search");
        // a reload keeps the timers: no extra shot
        w.core.turrets().reload();
        w.tick();
        long afterReload = w.droneShotsAt(z);
        assertTrue(afterReload <= 11, "at most the one shot that was due: " + afterReload);
        // a lag spike of 40 ticks gives one shot, not twenty
        w.core.clock().advance(40);
        w.tick();
        assertTrue(w.droneShotsAt(z) - afterReload <= 1);
    }

    // ------------------------------------------------------------------ H01: wear

    @Test
    void h01WearTakesOneHealthEveryFifteenRoundsAndDestroysOnce() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p);
        d.ammo().load(List.of(new tw.sunlittown.ironroost.ammo.AmmoAccount.Entry("light", 128, true)));
        ActiveDrone a = w.summon(p);
        PlayerDrones s = w.drones().player(p.id);
        Zombie z = w.zombie(6, 64, 0);
        java.util.Map<Long, Double> healthAt = new java.util.HashMap<>();
        for (int i = 0; i < 200 && w.droneShotsAt(z) < 30; i++) {
            w.tick();
            healthAt.put(w.droneShotsAt(z), d.health(w.drones().maxHealth(s, d)));
        }
        assertEquals(50.0, healthAt.get(14L));
        assertEquals(49.0, healthAt.get(15L));
        assertEquals(49.0, healthAt.get(16L));
        assertEquals(48.0, healthAt.get(30L));
        assertEquals(128 - 30, d.ammo().total(), "every shot paid once");
        assertSame(a, s.active());

        // a drone at its last health point wears out on the next rounds: destroyed once
        d.setDamageTaken(49);
        d.setWear(14);
        p.messages.clear();
        long shots = w.droneShotsAt(z);
        w.ticks(10);
        assertEquals(shots + 1, w.droneShotsAt(z), "it fired once more and broke");
        assertNull(s.active(), "it is gone");
        assertEquals(1, p.messages.stream().filter(m -> m.contains("wore out")).count(), "told once");
        assertFalse(d.unlocked(), "dead.unlocked: false");
        assertEquals(0, d.ammo().total(), "dead.keep-ammo: false");
        assertEquals(0, d.damageTaken());
        assertEquals(0, w.platform.bodies.alive().size());
        assertEquals("locked", w.drones().summon(p.player, "machine_gun").key());
    }

    /** The bundled machine gun changed to hit two targets per volley. */
    static void twoTargets(DroneWorld w) throws Exception {
        java.nio.file.Path f = w.platform.dataFolder.resolve("drones/machine_gun.yml");
        java.nio.file.Files.writeString(f, java.nio.file.Files.readString(f).replace("targeting:\n  excluded-entity-types:",
                "targeting:\n  max-targets: 2\n  excluded-entity-types:"));
        assertEquals(List.of(), w.core.turrets().reload().stream().filter(x -> x.contains("drones")).toList());
        assertEquals(2, w.core.catalog().stats(UnitKind.DRONE, "machine_gun", null, 1).values().maxTargets());
    }

    @Test
    void h04AVolleyThatThrowsHalfwayPaysOnlyForTheShotsFiredAndCarriesOn() throws Exception {
        DroneWorld w = new DroneWorld(dir);
        twoTargets(w);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p);
        d.ammo().load(List.of(new tw.sunlittown.ironroost.ammo.AmmoAccount.Entry("light", 10, true)));
        w.summon(p);
        w.zombie(6, 64, 0);
        w.zombie(7, 64, 0);
        int[] calls = {0};
        w.platform.onDamage = () -> {
            if (calls[0]++ == 0) {
                throw new IllegalStateException("another plugin broke");
            }
        };
        for (int i = 0; i < 5 && calls[0] == 0; i++) {
            w.tick();
        }
        assertEquals(1, calls[0]);
        assertEquals(9, d.ammo().total(), "the first shot left the drone and is paid; the second never fired");
        assertFalse(d.ammo().busy(), "nothing is left set aside");
        assertTrue(w.platform.warnings.stream().anyMatch(x -> x.contains("another plugin broke")));
        w.ticks(6);
        assertTrue(d.ammo().total() < 9, "and the next volleys work");
    }

    @Test
    void aDronePutAwayInTheMiddleOfAVolleyHitsNothingMore() throws Exception {
        DroneWorld w = new DroneWorld(dir);
        twoTargets(w);
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.drone.ammo.infinite.machine_gun");
        w.unlock(p);
        w.summon(p);
        w.zombie(6, 64, 0);
        w.zombie(7, 64, 0);
        w.platform.onDamage = () -> w.drones().deactivate(p.player); // a hit's event puts the drone away
        w.ticks(3);
        assertEquals(1, w.platform.droneHits.size(), "its second shot finds its source gone and lands without effect");
    }

    @Test
    void destroyingADroneIsOneStepWhateverCallsIt() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p);
        d.setLevel(3);
        ActiveDrone a = w.summon(p);
        PlayerDrones s = w.drones().player(p.id);
        p.messages.clear();
        w.drones().destroy(s, a, "destroyed-hit");
        d.setUnlocked(true); // something unlocked it again in between
        d.setLevel(2);
        w.drones().destroy(s, a, "destroyed-wear");
        assertEquals(1, p.messages.size(), "told once: " + p.messages);
        assertTrue(d.unlocked(), "the second call changed nothing");
        assertEquals(2, d.level());
    }

    @Test
    void infiniteAmmoUsesNothingButStillWears() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.drone.ammo.infinite.machine_gun");
        Drone d = w.unlock(p);
        w.summon(p);
        Zombie z = w.zombie(6, 64, 0);
        w.ticks(40);
        assertTrue(w.droneShotsAt(z) >= 15);
        assertEquals(0, d.ammo().total());
        assertTrue(d.damageTaken() >= 1, "wear follows the rounds fired even when they cost nothing");
    }

    @Test
    void aShotAnotherPluginCancelsIsPaidButIsNoHit() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p);
        d.ammo().load(List.of(new tw.sunlittown.ironroost.ammo.AmmoAccount.Entry("light", 10, true)));
        w.summon(p);
        Zombie z = w.zombie(6, 64, 0);
        w.platform.damageOutcome = e -> DamageOutcome.CANCELLED;
        w.ticks(8);
        assertEquals(0, w.platform.droneHits.size());
        assertTrue(w.platform.refusedHits.size() >= 2);
        assertEquals(10 - w.platform.refusedHits.size(), d.ammo().total(), "a shot that left the drone is paid, never refunded");
        assertNotNull(z);
    }

    @Test
    void droneDamageIsMarkedAndDealtInTheOwnersName() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.drone.ammo.infinite.machine_gun");
        Drone d = w.unlock(p);
        w.summon(p);
        w.zombie(6, 64, 0);
        w.ticks(6);
        assertFalse(w.platform.droneHits.isEmpty());
        assertEquals(p.player, w.platform.droneHits.getFirst().attacker());
        assertEquals("minecraft:player_attack", w.platform.droneHits.getFirst().damageType());
        DroneDamage.Source src = w.platform.droneDamageSources.getFirst();
        assertEquals(d.id(), src.unitId());
        assertEquals(p.id, src.owner());
        assertNull(DroneDamage.current(), "only while the hit is dealt");
    }

    @Test
    void aDroneWithoutAmmoStopsLookingAndAmmoWakesItUp() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p);
        w.summon(p);
        Zombie z = w.zombie(6, 64, 0);
        w.ticks(20);
        assertEquals(0, w.droneShotsAt(z));
        w.giveLight(p, 0, 1);
        w.drones().load(p.player, null);
        w.ticks(20);
        assertTrue(w.droneShotsAt(z) > 0);
        assertEquals(32 - w.droneShotsAt(z), d.ammo().total());
    }

    // ------------------------------------------------------------------ hits on the drone

    @Test
    void hitsCountOncePerCooldownOnlyFromOtherPlayersWherePlayersMayFight() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Mocks.TestPlayer enemy = w.join("Enemy");
        Drone d = w.unlock(p);
        ActiveDrone a = w.summon(p);
        DroneBodies.Tag tag = ((FakePlatform.FakeBody) a.body()).tag;
        assertFalse(w.drones().bodyHit(tag, p.player), "the owner's own hits don't count");
        assertTrue(w.drones().bodyHit(tag, enemy.player));
        assertFalse(w.drones().bodyHit(tag, enemy.player), "a melee hit and an arrow in the same tick count once");
        w.ticks(5);
        assertFalse(w.drones().bodyHit(tag, enemy.player), "within the 10-tick cooldown");
        w.ticks(5);
        assertTrue(w.drones().bodyHit(tag, enemy.player));
        assertEquals(2, d.damageTaken());
        w.ticks(10);
        w.platform.noPvpWorlds.add("world");
        assertFalse(w.drones().bodyHit(tag, enemy.player), "where players can't fight, drones can't be shot down either");
        w.platform.noPvpWorlds.clear();
        DroneBodies.Tag old = new DroneBodies.Tag(tag.unitId(), tag.generation() - 1, tag.owner());
        assertFalse(w.drones().bodyHit(old, enemy.player), "a body of an older generation is not this drone");
    }

    @Test
    void theLastHitDestroysTheDroneOnceAndItsRulesApply() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Mocks.TestPlayer enemy = w.join("Enemy");
        Drone d = w.unlock(p);
        d.setLevel(1);
        d.ammo().load(List.of(new tw.sunlittown.ironroost.ammo.AmmoAccount.Entry("light", 64, true)));
        ActiveDrone a = w.summon(p);
        DroneBodies.Tag tag = ((FakePlatform.FakeBody) a.body()).tag;
        d.setDamageTaken(49);
        p.messages.clear();
        assertTrue(w.drones().bodyHit(tag, enemy.player));
        w.ticks(20);
        assertFalse(w.drones().bodyHit(tag, enemy.player), "a destroyed drone takes no more hits");
        assertNull(w.drones().activeOf(p.player));
        assertEquals(1, p.messages.stream().filter(m -> m.contains("destroyed")).count());
        assertFalse(d.unlocked());
        assertEquals(0, d.ammo().total());
        assertEquals(0, w.platform.bodies.alive().size());
    }

    // ------------------------------------------------------------------ D01: two players, one leaves

    @Test
    void d01OnePlayerLeavingNeverTouchesAnothersDrone() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer a = w.join("Alice").with("ironroost.drone.ammo.infinite.machine_gun");
        Mocks.TestPlayer b = w.join("Bob").with("ironroost.drone.ammo.infinite.machine_gun").at(0, 64, 20);
        w.unlock(a);
        w.unlock(b);
        w.summon(a);
        ActiveDrone bd = w.summon(b);
        Zombie za = w.zombie(6, 64, 0);
        Zombie zb = w.zombie(6, 64, 20);
        w.ticks(10);
        assertTrue(w.droneShotsAt(za) > 0 && w.droneShotsAt(zb) > 0);
        w.leave(a);
        long bShots = w.droneShotsAt(zb);
        long aShots = w.droneShotsAt(za);
        w.ticks(10);
        assertEquals(aShots, w.droneShotsAt(za), "Alice's drone is gone and fires nothing more");
        assertTrue(w.droneShotsAt(zb) > bShots, "Bob's drone carries on");
        assertSame(bd, w.drones().activeOf(b.player));
        assertEquals(1, w.platform.bodies.alive().size(), "only Bob's body is left");
        assertEquals(1, w.drones().runtimes().size());
    }

    @Test
    void aBigTeleportMakesOneNewBodyAndAWorldWithoutDronesPutsItAway() throws Exception {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        w.unlock(p);
        ActiveDrone first = w.summon(p);
        p.at(0, 64, 5);
        w.drones().ownerMoved(p.player);
        assertSame(first, w.drones().activeOf(p.player), "a short hop: it just flies after them");
        p.at(500, 70, 500);
        w.drones().ownerMoved(p.player);
        ActiveDrone moved = w.drones().activeOf(p.player);
        assertNotSame(first, moved);
        assertTrue(moved.generation() > first.generation(), "a new generation: the old lock and timers are gone");
        assertFalse(first.body().valid());
        assertEquals(1, w.platform.bodies.alive().size(), "exactly one body");
        assertTrue(moved.body().location().distance(DroneWorld.at(500, 70, 500)) < 4);

        java.nio.file.Path config = dir.resolve("config.yml");
        java.nio.file.Files.writeString(config, java.nio.file.Files.readString(config).replace("  worlds: []\n  # A drone that was out",
                "  worlds: [lobby]\n  # A drone that was out"));
        assertEquals(List.of(), w.core.turrets().reload().stream().filter(x -> x.contains("drones")).toList());
        w.drones().ownerMoved(p.player);
        assertNull(w.drones().activeOf(p.player), "this world doesn't allow drones");
        assertEquals("world-not-allowed", w.drones().summon(p.player, "machine_gun").key());
    }

    @Test
    void theOwnerDyingOrLeavingTheWorldWithoutAnEventPutsItAwayOrBringsItAlong() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        w.unlock(p);
        ActiveDrone a = w.summon(p);
        ((FakePlatform.FakeBody) a.body()).valid = false; // its chunk unloaded
        w.tick();
        ActiveDrone back = w.drones().activeOf(p.player);
        assertNotNull(back);
        assertNotSame(a, back);
        assertEquals(1, w.platform.bodies.alive().size());
        w.drones().ownerDied(p.player);
        assertNull(w.drones().activeOf(p.player));
        assertEquals(0, w.platform.bodies.alive().size());
    }

    // ------------------------------------------------------------------ following, parking, pursuing

    @Test
    void itFollowsBesideTheOwnerStaysWhenParkedAndPursuesATarget() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.drone.ammo.infinite.machine_gun");
        w.unlock(p);
        ActiveDrone a = w.summon(p);
        w.tick();
        Location beside = a.body().location();
        assertEquals(66, beside.getY(), 1e-9, "2 blocks above the owner's feet");
        assertTrue(beside.distance(p.location) < 3);
        p.at(30, 64, 0);
        w.tick();
        assertTrue(a.body().location().distance(DroneWorld.at(30, 66, 0)) < 2, "it keeps beside them");

        assertEquals("parked", w.drones().park(p.player).key());
        Location parked = a.body().location();
        p.at(40, 64, 0);
        w.ticks(5);
        assertEquals(parked, a.body().location(), "a parked drone stays");
        assertEquals("unparked", w.drones().park(p.player).key());
        w.tick();
        assertTrue(a.body().location().distance(DroneWorld.at(40, 66, 0)) < 2);

        // pursuit: it circles its target, moving at most its speed per tick, never through a wall
        Zombie z = w.zombie(46, 64, 0);
        w.ticks(4);
        assertFalse(w.drones().runtimes().find(a.drone().id()).lock().targets().isEmpty());
        w.platform.giveController(p.player, false);
        p.sneaking = true;
        assertEquals("controller.pursue-on", w.drones().controllerClick(p.player, false, DronesCore.Click.LEFT, true, null).key());
        Location before = a.body().location();
        w.tick();
        Location after = a.body().location();
        assertTrue(before.distance(after) <= 0.26, "close to its target it flies at close-speed: " + before.distance(after));
        w.platform.bodies.blocked = (from, to) -> true;
        a.setWaypoint(null);
        Location stuck = a.body().location();
        w.tick();
        assertEquals(stuck.getX(), a.body().location().getX(), 1e-9, "no clear path: it waits");
        assertFalse(Double.isNaN(a.body().location().getX()));
        assertNotNull(z);
    }

    @Test
    void flightNeverDividesByZeroOrMeasuresAcrossWorlds() {
        Location here = DroneWorld.at(1, 2, 3);
        assertEquals(here, Flight.step(here, here.clone(), 3, Flight.Params.DEFAULTS));
        org.bukkit.World other = org.mockito.Mockito.mock(org.bukkit.World.class);
        Location there = new Location(other, 1, 2, 3);
        assertEquals(here, Flight.step(here, there, 3, Flight.Params.DEFAULTS));
        assertNull(Flight.waypoint(here, there, DroneSettings.DEFAULT_RINGS, new java.util.SplittableRandom(1), (a, b) -> true));
        assertEquals(here, Flight.facing(here, here.clone()));
    }

    // ------------------------------------------------------------------ the controller

    @Test
    void theControllerSwitchesModesPicksAndLetsGoWithOneActionPerClick() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.drone.ammo.infinite.machine_gun");
        w.unlock(p);
        ActiveDrone a = w.summon(p);
        Zombie near = w.zombie(6, 64, 0);
        Zombie far = w.zombie(8, 64, 0);
        assertEquals("controller.not-held", w.drones().controllerClick(p.player, false, DronesCore.Click.RIGHT, true, null).key());
        w.platform.giveController(p.player, false);
        w.platform.giveController(p.player, true);
        assertEquals("controller.other-hand", w.drones().controllerClick(p.player, true, DronesCore.Click.RIGHT, true, null).key(),
                "the off hand does nothing while the main hand holds one too");
        assertEquals("controller.automatic-mode", w.drones().controllerClick(p.player, false, DronesCore.Click.LEFT, false, far).key());
        assertEquals(List.of(), w.platform.controllerWear, "nothing happened, nothing worn");
        assertEquals("controller.manual", w.drones().controllerClick(p.player, false, DronesCore.Click.RIGHT, true, null).key());
        assertTrue(a.manual());
        w.ticks(10);
        assertEquals(0, w.droneShotsAt(near) + w.droneShotsAt(far), "aimed by hand with nothing picked: it waits");
        assertEquals("controller.selected", w.drones().controllerClick(p.player, false, DronesCore.Click.LEFT, false, far).key());
        w.ticks(10);
        assertEquals(0, w.droneShotsAt(near), "only the target picked by hand");
        assertTrue(w.droneShotsAt(far) > 0);
        // out of the weapon's reach: refused, nothing changes
        Zombie away = w.zombie(25, 64, 0);
        DronesCore.Answer refused = w.drones().controllerClick(p.player, false, DronesCore.Click.LEFT, false, away);
        assertEquals("controller.refused", refused.key());
        assertEquals("range", refused.placeholders()[1]);
        assertEquals("controller.cleared", w.drones().controllerClick(p.player, false, DronesCore.Click.RIGHT, false, null).key());
        long farShots = w.droneShotsAt(far);
        w.ticks(10);
        assertEquals(farShots, w.droneShotsAt(far), "let go: it waits again");
        assertEquals(List.of("Pilot:main:1", "Pilot:main:2", "Pilot:main:1"), w.platform.controllerWear);
    }

    @Test
    void aTargetPickedByHandThatDiesStopsTheDroneAndIsNeverSwapped() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.drone.ammo.infinite.machine_gun");
        w.unlock(p);
        w.summon(p);
        Zombie picked = w.zombie(6, 64, 0);
        Zombie other = w.zombie(7, 64, 0);
        w.platform.giveController(p.player, false);
        w.drones().controllerClick(p.player, false, DronesCore.Click.RIGHT, true, null);
        w.drones().controllerClick(p.player, false, DronesCore.Click.LEFT, false, picked);
        w.ticks(6);
        w.dead.add(picked);
        p.messages.clear();
        w.ticks(20);
        assertEquals(0, w.droneShotsAt(other), "it doesn't turn to another target on its own");
        assertTrue(p.messages.stream().anyMatch(m -> m.contains("stopped")), p.messages.toString());
    }

    // ------------------------------------------------------------------ summoning

    @Test
    void summoningChecksEverythingAndAFailedNewBodyKeepsTheOldDrone() throws Exception {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        assertEquals("locked", w.drones().summon(p.player, "machine_gun").key());
        assertEquals("unknown-type", w.drones().summon(p.player, "plasma").key()); // laser is a bundled type since M08
        w.unlock(p);
        p.denied.add("ironroost.drone.type.machine_gun");
        assertEquals("no-permission", w.drones().summon(p.player, "machine_gun").key());
        p.denied.clear();
        w.platform.bodies.failSpawn = true;
        assertEquals("cant-spawn", w.drones().summon(p.player, "machine_gun").key());
        assertEquals(0, w.drones().runtimes().size(), "nothing left behind");
        w.platform.bodies.failSpawn = false;
        ActiveDrone a = w.summon(p);
        assertEquals("already-out", w.drones().summon(p.player, "machine_gun").key());
        assertSame(a, w.drones().activeOf(p.player));
        assertEquals("deactivated", w.drones().deactivate(p.player).key());
        assertEquals("none-out", w.drones().deactivate(p.player).key());

        java.nio.file.Path config = dir.resolve("config.yml");
        java.nio.file.Files.writeString(config, java.nio.file.Files.readString(config).replace("drones:\n  # false = drones can't be summoned on this server (players keep their drones, ammo and levels for other servers)\n  enabled: true",
                "drones:\n  enabled: false"));
        w.core.turrets().reload();
        assertFalse(w.drones().settings().enabled());
        assertEquals("disabled", w.drones().summon(p.player, "machine_gun").key());
        assertTrue(w.drones().player(p.id).drone("machine_gun").unlocked(), "the data stays as it is");
    }

    // ------------------------------------------------------------------ data

    @Test
    void aReadThatFinishesAfterARejoinIsThrownAway() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p);
        d.ammo().load(List.of(new tw.sunlittown.ironroost.ammo.AmmoAccount.Entry("light", 20, true)));
        w.leave(p);
        w.platform.holdAsync = true;
        w.rejoin(p);
        PlayerDrones first = w.drones().player(p.id);
        assertFalse(first.ready(), "LOADING until the read is back");
        assertEquals("syncing", w.drones().summon(p.player, "machine_gun").key());
        w.leave(p);
        w.rejoin(p);
        PlayerDrones second = w.drones().player(p.id);
        assertNotSame(first, second);
        w.platform.holdAsync = false;
        for (Runnable r : List.copyOf(w.platform.heldAsync)) {
            r.run();
        }
        w.platform.heldAsync.clear();
        assertFalse(first.ready(), "the first visit's read is out of date and thrown away");
        assertTrue(second.ready());
        assertEquals(20, second.drone("machine_gun").ammo().total());
    }

    @Test
    void ammoTakenOutIsSavedAsGoneBeforeTheItemsAreHandedOver() throws Exception {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p);
        w.giveLight(p, 0, 2);
        w.drones().load(p.player, null);
        w.tick();
        w.platform.holdAsync = true;
        assertEquals("unloading", w.drones().unload(p.player, null).key());
        assertEquals(0, d.ammo().total());
        assertEquals(0, w.platform.receivedTotals(p).getOrDefault("ammo:light", 0), "nothing handed over before the write");
        w.platform.holdAsync = false;
        for (Runnable r : List.copyOf(w.platform.heldAsync)) {
            r.run();
        }
        w.platform.heldAsync.clear();
        assertEquals(2, w.platform.receivedTotals(p).getOrDefault("ammo:light", 0));
        UnitRecord stored = w.core.storage().units().load(d.id()).orElseThrow();
        assertEquals(0, stored.totalAmmo(), "stored without them");
    }

    @Test
    void ammoWaitingForItsWriteIsHandedOverWhenTheServerStops() throws Exception {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p);
        w.giveLight(p, 0, 2);
        w.drones().load(p.player, null);
        w.tick();
        w.platform.holdAsync = true;
        assertEquals("unloading", w.drones().unload(p.player, null).key());
        w.platform.holdAsync = false; // the server drops the held task: it never runs
        w.platform.heldAsync.clear();
        w.core.stop();
        assertEquals(2, w.platform.receivedTotals(p).getOrDefault("ammo:light", 0), "handed over after the last writes");
        DroneWorld again = new DroneWorld(w.platform.dataFolder);
        again.rejoin(p);
        assertEquals(0, again.drones().player(p.id).drone("machine_gun").ammo().total(), "and saved as gone: never both");
        assertNotNull(d);
        again.core.stop();
    }

    @Test
    void aServerWithDronesOffKeepsTheRequestToBringTheDroneBack() throws Exception {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        w.unlock(p);
        w.summon(p);
        w.leave(p);
        java.nio.file.Path config = dir.resolve("config.yml");
        java.nio.file.Files.writeString(config, java.nio.file.Files.readString(config).replace("drones:\n  # false = drones can't be summoned on this server (players keep their drones, ammo and levels for other servers)\n  enabled: true",
                "drones:\n  enabled: false"));
        w.core.turrets().reload();
        w.rejoin(p);
        assertNull(w.drones().activeOf(p.player));
        w.ticks(3);
        assertTrue(w.core.storage().units().loadProfile(p.id).orElseThrow().resumeRequested(),
                "the next server with drones on still brings it back");
    }

    @Test
    void whenTheDatabaseHasANewerDroneNothingIsHandedOverAndTheDroneIsReadAgain() throws Exception {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p);
        w.giveLight(p, 0, 2);
        w.drones().load(p.player, null);
        w.tick();
        // someone else changed the stored drone meanwhile (an admin, another server)
        var units = w.core.storage().units();
        UnitRecord now = units.load(d.id()).orElseThrow();
        assertEquals(tw.sunlittown.ironroost.store.WriteResult.DONE, units.save(now.withRevision(now.revision() + 5), now.revision(), "other"));
        DronesCore.Answer a = w.drones().unload(p.player, null);
        assertEquals("unloading", a.key());
        assertEquals(0, w.platform.receivedTotals(p).getOrDefault("ammo:light", 0), "nothing handed over");
        assertTrue(p.messages.stream().anyMatch(m -> m.contains("changed elsewhere")), p.messages.toString());
        PlayerDrones s = w.drones().player(p.id);
        assertTrue(s.ready());
        assertEquals(64, s.drone("machine_gun").ammo().total(), "the stored rounds are back: nothing was lost or doubled");
    }

    @Test
    void friendsAndTargetGroupsAreSaved() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Mocks.TestPlayer q = w.join("Quinn");
        w.unlock(p);
        assertEquals("trust-self", w.drones().trust(p.player, "Pilot").key());
        assertTrue(w.drones().trust(p.player, "Quinn").ok());
        assertTrue(w.drones().setTarget(p.player, null, TargetCategory.ANIMALS, true).ok());
        p.denied.add("ironroost.drone.target.players");
        assertEquals("no-permission-players", w.drones().setTarget(p.player, null, TargetCategory.PLAYERS, true).key());
        w.leave(p);
        w.rejoin(p);
        PlayerDrones s = w.drones().player(p.id);
        assertTrue(s.isFriend(q.id));
        assertTrue(s.drone("machine_gun").targets(TargetCategory.ANIMALS));
        assertTrue(s.drone("machine_gun").targets(TargetCategory.MONSTERS), "monsters stay on");
        assertFalse(s.drone("machine_gun").targets(TargetCategory.PLAYERS));
        assertTrue(w.drones().untrust(p.player, "Quinn").ok());
        assertFalse(s.isFriend(q.id));
    }

    @Test
    void stoppingPutsEveryDroneAwayAndTheyComeBackAfterTheStart() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        w.unlock(p);
        w.summon(p);
        w.core.stop();
        assertEquals(0, w.platform.bodies.alive().size());
        assertEquals(List.of(), w.platform.repeating, "no task left");
        DroneWorld again = new DroneWorld(w.platform.dataFolder);
        again.rejoin(p);
        assertNotNull(again.drones().activeOf(p.player));
        again.core.stop();
    }

    @Test
    void anAdminLocksAndUnlocksDrones() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        assertTrue(w.drones().unlock(p.player, "machine_gun").ok());
        assertEquals("already-unlocked", w.drones().unlock(p.player, "machine_gun").key());
        w.summon(p);
        assertTrue(w.drones().lock(p.player, "machine_gun").ok());
        assertNull(w.drones().activeOf(p.player), "a locked drone goes away");
        assertEquals("locked", w.drones().summon(p.player, "machine_gun").key());
        UUID id = w.drones().player(p.id).drone("machine_gun").id();
        assertTrue(w.drones().unlock(p.player, "machine_gun").ok());
        assertEquals(id, w.drones().player(p.id).drone("machine_gun").id(), "the same drone, unlocked again");
    }

    @Test
    void aParkedDroneStaysParkedWhereItIsWhenItIsUpgraded() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p);
        w.summon(p);
        w.ticks(5);
        assertTrue(w.drones().park(p.player).ok());
        org.bukkit.Location spot = w.drones().activeOf(p.player).body().location();
        p.location = DroneWorld.at(10, 64, 10);

        w.drones().setLevel(w.drones().player(p.id), d, 2);
        w.ticks(5);

        ActiveDrone after = w.drones().activeOf(p.player);
        assertEquals(ActiveDrone.Mode.PARK, after.mode());
        assertEquals(spot.getX(), after.body().location().getX(), 0.001);
        assertEquals(spot.getZ(), after.body().location().getZ(), 0.001);
    }
}
