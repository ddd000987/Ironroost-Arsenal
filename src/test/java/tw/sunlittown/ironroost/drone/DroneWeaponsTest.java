package tw.sunlittown.ironroost.drone;

import tw.sunlittown.turrets.testkit.LegacyAmmo;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Zombie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.combat.DamageOutcome;
import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.ironroost.drone.weapon.DroneWeapon;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.ironroost.weapon.ResolvedStats;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The drone weapons of M08, in the order they were brought in: laser, healing, flamethrower, lightning, rocket,
 * mortar, homing missile, shield and teleport. Each one pays, wears and dies only through the shared path.
 */
class DroneWeaponsTest {

    @TempDir
    Path dir;

    @BeforeEach
    void legacyAmmo() {
        LegacyAmmo.install(dir);
    }

    private static final List<String> TYPES = List.of("machine_gun", "laser", "healing", "flamethrower", "lightning",
            "rocket", "mortar", "faf_missile", "shield_generator", "teleport");

    // ------------------------------------------------------------------ the bundled types

    @Test
    void everyBundledDroneTypeLoadsWithTheOriginalNumbers() {
        DroneWorld w = new DroneWorld(dir);
        assertEquals(List.of(), w.core.turrets().problems().stream()
                .filter(p -> p.contains("drones/") || p.contains("weapons/") || p.contains("ammo.yml")).toList());
        assertEquals(Set.copyOf(TYPES), w.drones().types().keySet());
        // {type: {cooldown, range, scan, wear, max-ammo, rounds-per-shot, ammo kind}}
        Map<String, Object[]> original = Map.of(
                "laser", new Object[]{23, 10.0, 3, 12, 128L, 1L, "energy"},
                "healing", new Object[]{100, 10.0, 3, 15, 128L, 1L, "medical"},
                "flamethrower", new Object[]{25, 10.0, 3, 12, 128L, 1L, "fuel"},
                "lightning", new Object[]{100, 14.0, 5, 1, 128L, 1L, "energy"},
                "rocket", new Object[]{60, 10.0, 20, 2, 128L, 1L, "warhead"},
                "mortar", new Object[]{80, 18.0, 60, 2, 128L, 1L, "warhead"},
                "faf_missile", new Object[]{70, 15.0, 20, 2, 128L, 1L, "guided"},
                "shield_generator", new Object[]{160, 10.0, 60, 15, 128L, 1L, "shield_cell"},
                "teleport", new Object[]{1, 48.0, 1, 0, 64L, 2L, "phase_cell"});
        Mocks.TestPlayer p = w.join("Pilot");
        for (var e : original.entrySet()) {
            ResolvedStats s = w.core.catalog().stats(UnitKind.DRONE, e.getKey(), "default", 1);
            Object[] v = e.getValue();
            assertEquals(v[0], s.cooldownTicks(), e.getKey() + " cooldown");
            assertEquals(v[1], s.range(), e.getKey() + " range");
            assertEquals(v[2], s.scanIntervalTicks(5), e.getKey() + " scan");
            assertEquals(v[3], s.wearEveryRounds(), e.getKey() + " wear");
            assertEquals(v[4], s.maxAmmo(0), e.getKey() + " max ammo");
            assertEquals(50, s.health(0), e.getKey() + " health");
            Drone d = w.unlock(p, e.getKey());
            assertEquals(v[5], w.drones().ammoRules(d).roundsPerShot(), e.getKey() + " rounds per shot");
            assertEquals(List.of(v[6]), w.drones().ammoRules(d).order(), e.getKey() + " ammo");
            assertNotNull(w.drones().weapon(s), e.getKey() + " has a drone weapon");
        }
        // the healing drone shares the healing turret's weapon (and behavior), with its own numbers
        assertEquals("healing", w.core.catalog().stats(UnitKind.DRONE, "healing", "default", 1).weaponId());
        assertEquals("healing", w.core.catalog().stats(UnitKind.TURRET, "healing", "default", 1).weaponId());
        assertEquals(3.0, w.core.catalog().stats(UnitKind.DRONE, "faf_missile", "default", 1).values().extra()
                .getOrDefault("splash-radius", 3.0));
    }

    @Test
    void aTurretCantCarryADroneOnlyWeapon() throws Exception {
        DroneWorld w = new DroneWorld(dir);
        List<String> problems = w.edit("turrets/burst.yml", "weapon: burst", "weapon: rocket");
        assertTrue(problems.stream().anyMatch(p -> p.contains("only drones can carry")), problems.toString());
    }

    // ------------------------------------------------------------------ laser

    @Test
    void theLaserBurnsItsTargetOnceEveryTwentyThreeTicksAndPaysOneRoundEach() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p, "laser");
        w.give(d, "energy", 10);
        w.summon(p, "laser");
        Zombie z = w.zombie(6, 64, 0);
        w.ticks(70);
        long shots = w.droneShotsAt(z);
        assertTrue(shots >= 3 && shots <= 4, "every 23 ticks: " + shots);
        assertEquals(10 - shots, d.ammo().total());
        w.platform.droneHits.forEach(h -> assertTrue(h.amount() >= 0.5 && h.amount() <= 3.0, "0.5 to 3: " + h.amount()));
        assertTrue(w.platform.actions.pushes.isEmpty(), "no knockback by default");
    }

    @Test
    void laserKnockbackOnlyFollowsAHitTheServerDealt() {
        DroneWorld w = new DroneWorld(dir);
        w.edit("weapons/laser.yml", "  knockback: 0", "  knockback: 0.8");
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.drone.ammo.infinite.laser");
        w.unlock(p, "laser");
        w.summon(p, "laser");
        Zombie z = w.zombie(6, 64, 0);
        w.platform.damageOutcome = e -> DamageOutcome.CANCELLED;
        w.ticks(30);
        assertTrue(w.platform.actions.pushes.isEmpty(), "a cancelled hit pushes nothing");
        w.platform.damageOutcome = e -> DamageOutcome.DEALT;
        w.ticks(30);
        assertFalse(w.platform.actions.pushes.isEmpty());
        assertEquals(z, w.platform.actions.pushes.getFirst().target());
    }

    // ------------------------------------------------------------------ healing (T04)

    @Test
    void t04TheHealingDroneHealsTheMostHurtFriendFirstNeverAnEnemyAndPaysOnlyForRealHeals() {
        DroneWorld w = new DroneWorld(dir);
        w.edit("drones/healing.yml", "        max-ammo: 128\n", "        max-ammo: 128\n        heal: 30\n");
        Mocks.TestPlayer p = w.join("Pilot");
        Mocks.TestPlayer a = w.join("Ann").at(3, 64, 1);
        Mocks.TestPlayer b = w.join("Ben").at(3, 64, -1);
        Mocks.TestPlayer enemy = w.join("Eve").at(2, 64, 2);
        Drone d = w.unlock(p, "healing");
        assertTrue(w.drones().trust(p.player, "Ann").ok());
        assertTrue(w.drones().trust(p.player, "Ben").ok());
        a.health = 4;          // 4 of 20
        b.health = 6;          // 6 of 40: the most hurt by share
        w.platform.actions.maxHealth.put(b.player, 40.0);
        enemy.health = 1;
        for (Mocks.TestPlayer t : List.of(p, a, b, enemy)) {
            w.platform.entities.add(t.player);
        }
        w.give(d, "medical", 10);
        w.summon(p, "healing");
        w.ticks(5);
        assertEquals(36.0, w.platform.actions.healed.get(b.player), "6/40 first (6 + 30)");
        assertNull(w.platform.actions.healed.get(a.player), "one friend a heal");
        assertEquals(9, d.ammo().total());
        b.health = 40;
        w.ticks(100);
        assertEquals(20.0, w.platform.actions.healed.get(a.player), "then 4/20");
        assertNull(w.platform.actions.healed.get(enemy.player), "never an enemy");
        assertEquals(8, d.ammo().total());
        a.health = 20;
        w.ticks(300);
        assertEquals(8, d.ammo().total(), "nobody hurt: nothing paid");
        assertTrue(w.platform.droneHits.isEmpty(), "healing never hurts");
    }

    @Test
    void aHealingDroneAimedByHandRefusesAnEnemy() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.drone.ammo.infinite.healing");
        w.unlock(p, "healing");
        w.summon(p, "healing");
        Zombie z = w.zombie(4, 64, 0);
        w.platform.giveController(p.player, false);
        assertEquals("controller.manual", w.drones().controllerClick(p.player, false, DronesCore.Click.RIGHT, true, null).key());
        DronesCore.Answer refused = w.drones().controllerClick(p.player, false, DronesCore.Click.LEFT, false, z);
        assertEquals("controller.refused", refused.key());
        assertEquals("not-friend", refused.placeholders()[1]);
    }

    @Test
    void aFullHealthFriendPickedByHandIsNotHealedAndCostsNothing() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Mocks.TestPlayer q = w.join("Quinn").at(4, 64, 0);
        Drone d = w.unlock(p, "healing");
        assertTrue(w.drones().trust(p.player, "Quinn").ok());
        w.platform.entities.add(q.player);
        w.give(d, "medical", 5);
        w.summon(p, "healing");
        w.platform.giveController(p.player, false);
        assertEquals("controller.manual", w.drones().controllerClick(p.player, false, DronesCore.Click.RIGHT, true, null).key());
        assertEquals("controller.selected", w.drones().controllerClick(p.player, false, DronesCore.Click.LEFT, false, q.player).key(),
                "a friend may be picked by hand");
        w.ticks(250);
        assertEquals(5, d.ammo().total(), "full health: nothing healed, nothing paid");
        q.health = 12;
        w.platform.actions.healed.clear(); // the fake keeps its own health after a heal
        w.ticks(101);
        assertTrue(d.ammo().total() < 5, "hurt now: healed and paid");
    }

    // ------------------------------------------------------------------ flamethrower

    @Test
    void aFlameJetIsPaidOnceAndHitsItsTargetOnceLightingItOnlyWhenReallyHit() {
        DroneWorld w = new DroneWorld(dir);
        w.edit("weapons/flamethrower.yml", "  ignite-chance: 0.45", "  ignite-chance: 1");
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p, "flamethrower");
        w.give(d, "fuel", 1);
        w.summon(p, "flamethrower");
        Zombie z = w.zombie(6, 64, 0);
        w.tick();
        assertEquals(0, d.ammo().total(), "paid when the jet starts");
        assertEquals(1, w.drones().projectiles().size());
        assertEquals(0, w.droneShotsAt(z), "not there yet");
        w.ticks(30);
        assertEquals(1, w.droneShotsAt(z));
        assertEquals(60, w.platform.actions.fire.get(z));
        assertEquals(0, w.drones().projectiles().size());

        // a hit another plugin cancelled lights nothing
        w.platform.actions.fire.clear();
        w.platform.damageOutcome = e -> DamageOutcome.CANCELLED;
        w.give(d, "fuel", 1);
        w.ticks(40);
        assertEquals(0, d.ammo().total(), "still paid: the jet started");
        assertTrue(w.platform.actions.fire.isEmpty());
    }

    @Test
    void aJetStopsAtAWallAndLeavesNoDamageOnceTheDroneIsPutAway() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.drone.ammo.infinite.flamethrower");
        w.unlock(p, "flamethrower");
        w.summon(p, "flamethrower");
        Zombie z = w.zombie(6, 64, 0);
        w.tick();
        assertEquals(1, w.drones().projectiles().size());
        assertTrue(w.drones().deactivate(p.player).ok());
        w.ticks(40);
        assertEquals(0, w.droneShotsAt(z), "put away: the jet in the air is gone");
        assertEquals(0, w.drones().projectiles().size());

        w.platform.bodies.blocked = (a, b) -> b.getX() > 3; // a wall at x = 3
        w.summon(p, "flamethrower");
        w.ticks(60);
        assertEquals(0, w.droneShotsAt(z), "flames stop at walls");
    }

    // ------------------------------------------------------------------ lightning

    @Test
    void lightningHitsTheTargetAndThoseNextToItOnceEachWithOneRollAndSparesFriends() {
        DroneWorld w = new DroneWorld(dir);
        w.edit("weapons/lightning.yml", "  blast-chance: 0.20", "  blast-chance: 0");
        Mocks.TestPlayer p = w.join("Pilot");
        Mocks.TestPlayer q = w.join("Quinn").at(6.5, 64, -0.5);
        Drone d = w.unlock(p, "lightning");
        assertTrue(w.drones().trust(p.player, "Quinn").ok());
        assertTrue(w.drones().setTarget(p.player, "lightning", TargetCategory.PLAYERS, true).ok());
        w.platform.entities.add(q.player);
        w.give(d, "energy", 1);
        w.summon(p, "lightning");
        Zombie z = w.zombie(6, 64, 0);
        Zombie next = w.zombie(6.6, 64, 0.6);
        Zombie away = w.zombie(9, 64, 0);
        w.ticks(10);
        assertEquals(1, w.platform.visuals.lightning.size(), "one bolt (a picture only)");
        assertEquals(0, d.ammo().total(), "one round per discharge");
        assertEquals(1, w.droneShotsAt(z));
        assertEquals(1, w.droneShotsAt(next), "next to it");
        assertEquals(0, w.droneShotsAt(away), "too far from the bolt");
        assertEquals(0, w.platform.droneHits.stream().filter(h -> h.target() == q.player).count(), "a friend next to it is spared");
        Set<Double> amounts = w.platform.droneHits.stream().map(FakePlatform.DroneHit::amount).collect(Collectors.toSet());
        assertEquals(1, amounts.size(), "one roll for the discharge");
        double hit = amounts.iterator().next();
        assertTrue(hit >= 3 && hit <= 8, "3 to 8: " + hit);
        assertTrue(w.platform.visuals.explosions.isEmpty(), "the server's explosion never deals the damage");
    }

    @Test
    void lightningGivesItsEffectsOnlyToAPlayerTargetReallyHit() {
        DroneWorld w = new DroneWorld(dir);
        w.edit("weapons/lightning.yml", "    chance: 0.28", "    chance: 1");
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.drone.ammo.infinite.lightning");
        Mocks.TestPlayer foe = w.join("Foe").at(6, 64, 0);
        w.unlock(p, "lightning");
        assertTrue(w.drones().setTarget(p.player, "lightning", TargetCategory.PLAYERS, true).ok());
        assertTrue(w.drones().setTarget(p.player, "lightning", TargetCategory.MONSTERS, false).ok());
        w.platform.entities.add(foe.player);
        w.platform.damageOutcome = e -> DamageOutcome.CANCELLED;
        w.summon(p, "lightning");
        w.ticks(10);
        assertTrue(w.platform.actions.potions.isEmpty(), "a cancelled hit gives no effect");
        w.platform.damageOutcome = e -> DamageOutcome.DEALT;
        w.ticks(100);
        assertEquals(Set.of("NAUSEA", "WITHER"), w.platform.actions.potions.stream().map(x -> x.effect()).collect(Collectors.toSet()));
    }

    // ------------------------------------------------------------------ rocket

    @Test
    void aRocketIsPaidWhenLaunchedAndItsBlastHurtsEveryValidTargetOnceButNotFriendsOrTheOwner() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Mocks.TestPlayer q = w.join("Quinn").at(6, 64, 1.5);
        Drone d = w.unlock(p, "rocket");
        assertTrue(w.drones().trust(p.player, "Quinn").ok());
        assertTrue(w.drones().setTarget(p.player, "rocket", TargetCategory.PLAYERS, true).ok());
        w.platform.entities.add(q.player);
        w.platform.entities.add(p.player);
        w.give(d, "warhead", 1);
        w.summon(p, "rocket");
        Zombie z = w.zombie(6, 64, 0);
        Zombie close = w.zombie(7, 64, -1);
        w.tick();
        assertEquals(0, d.ammo().total(), "paid at launch");
        assertEquals(1, w.drones().projectiles().size());
        assertEquals(0, w.droneShotsAt(z));
        w.ticks(40);
        assertEquals(0, w.drones().projectiles().size(), "it exploded");
        assertEquals(1, w.droneShotsAt(z), "once");
        assertEquals(1, w.droneShotsAt(close), "in the blast");
        assertEquals(0, w.platform.droneHits.stream().filter(h -> h.target() == q.player || h.target() == p.player).count(),
                "friends and the owner are spared");
        assertEquals(1, w.platform.visuals.blasts.size());
        assertTrue(w.platform.visuals.explosions.isEmpty(), "R05: no server explosion, no extra damage or knockback");
    }

    @Test
    void r08TheAimedAtTargetIsCheckedAgainWhereTheRocketExplodes() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.drone.ammo.infinite.rocket");
        w.unlock(p, "rocket");
        w.summon(p, "rocket");
        Zombie z = w.zombie(6, 64, 0);
        w.tick();
        assertEquals(1, w.drones().projectiles().size());
        // while it flies the owner stops the drone shooting monsters: the blast spares it
        assertTrue(w.drones().setTarget(p.player, "rocket", TargetCategory.MONSTERS, false).ok());
        w.ticks(40);
        assertEquals(0, w.droneShotsAt(z));
        assertEquals(1, w.platform.visuals.blasts.size(), "it still explodes");
    }

    @Test
    void aRocketExplodesInFrontOfAWallAndBlocksBreakOnlyWhenAsked() {
        DroneWorld w = new DroneWorld(dir);
        w.edit("weapons/rocket.yml", "  break-blocks: false\n  set-fire: false\n  block-power: 1\n  trail-particle: SMOKE",
                "  break-blocks: true\n  set-fire: false\n  block-power: 1\n  trail-particle: SMOKE");
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.drone.ammo.infinite.rocket");
        w.unlock(p, "rocket");
        w.summon(p, "rocket");
        Zombie z = w.zombie(9, 64, 0);
        w.platform.bodies.blocked = (a, b) -> b.getX() > 4.5;
        w.ticks(40);
        assertEquals(1, w.platform.visuals.blasts.size());
        assertTrue(w.platform.visuals.blasts.getFirst().at().getX() <= 4.5, "in front of the wall");
        assertEquals(0, w.droneShotsAt(z), "the wall took it");
        assertEquals(1, w.platform.visuals.explosions.size(), "break-blocks makes a real explosion");
        assertTrue(w.platform.visuals.explosions.getFirst().whileActive(), "marked, so its entity damage is cancelled");
    }

    @Test
    void h04ARocketThatCantBeLaunchedIsNotPaidFor() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p, "rocket");
        w.give(d, "warhead", 3);
        ActiveDrone a = w.summon(p, "rocket");
        // the drone already has as many projectiles in the air as it may
        for (int i = 0; i < DroneProjectiles.MAX_PER_DRONE; i++) {
            assertTrue(w.drones().projectiles().launch(a.drone().id(), a.generation(), new tw.sunlittown.ironroost.drone.weapon.DroneShot.Projectile() {
                public boolean step() { return false; }
                public Location location() { return DroneWorld.at(0, 64, 0); }
            }));
        }
        w.zombie(6, 64, 0);
        w.ticks(5);
        assertEquals(3, d.ammo().total(), "nothing launched, nothing paid");
        assertFalse(d.ammo().busy(), "no rounds left set aside");
    }

    // ------------------------------------------------------------------ mortar

    @Test
    void aMortarShellComesDownWhereTheTargetStoodAndMayShellShockPlayers() {
        DroneWorld w = new DroneWorld(dir);
        w.edit("weapons/mortar.yml", "    chance: 0.35", "    chance: 1");
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.drone.ammo.infinite.mortar");
        Mocks.TestPlayer foe = w.join("Foe").at(12, 64, 0);
        w.unlock(p, "mortar");
        assertTrue(w.drones().setTarget(p.player, "mortar", TargetCategory.PLAYERS, true).ok());
        assertTrue(w.drones().setTarget(p.player, "mortar", TargetCategory.MONSTERS, false).ok());
        w.platform.entities.add(foe.player);
        w.summon(p, "mortar");
        w.ticks(2);
        assertEquals(1, w.drones().projectiles().size());
        w.ticks(30);
        assertEquals(1, w.drones().projectiles().size(), "still in the air (50 ticks)");
        w.ticks(30);
        assertEquals(0, w.drones().projectiles().size());
        assertEquals(1, w.platform.droneHits.stream().filter(h -> h.target() == foe.player).count());
        assertEquals(List.of("NAUSEA"), w.platform.actions.potions.stream().map(x -> x.effect()).toList(), "shell-shocked");
        Location blast = w.platform.visuals.blasts.getFirst().at();
        assertEquals(12, blast.getX(), 1.0, "where the target stood");
    }

    @Test
    void aMortarAtPointBlankRangeNeverDividesByZero() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.drone.ammo.infinite.mortar");
        w.unlock(p, "mortar");
        ActiveDrone a = w.summon(p, "mortar");
        Location head = a.body().location();
        Zombie z = Mocks.mob(Zombie.class, EntityType.ZOMBIE, head.getX(), head.getY(), head.getZ(), 20);
        when(z.getHeight()).thenReturn(0.0);
        w.platform.entities.add(z);
        w.ticks(5);
        assertTrue(w.platform.warnings.stream().noneMatch(s -> s.contains("Error")), w.platform.warnings.toString());
        assertEquals(1, w.platform.visuals.blasts.size());
    }

    // ------------------------------------------------------------------ homing missile

    @Test
    void aHomingMissileFollowsItsTargetAndDealsItsOwnControlledBlast() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p, "faf_missile");
        w.give(d, "guided", 1);
        w.summon(p, "faf_missile");
        double[] x = {10};
        Zombie z = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 0, 64, 0, 20);
        when(z.getLocation()).thenAnswer(i -> new Location(Mocks.WORLD, x[0], 64, 0));
        when(z.isDead()).thenAnswer(i -> w.dead.contains(z));
        when(z.isValid()).thenAnswer(i -> !w.dead.contains(z));
        w.platform.entities.add(z);
        w.tick();
        assertEquals(1, w.drones().projectiles().size());
        x[0] = 6; // it moves: the missile turns after it
        w.ticks(60);
        assertEquals(1, w.droneShotsAt(z));
        double hit = w.platform.droneHits.getFirst().amount();
        assertTrue(hit >= 1 && hit <= 6, "1 to 6 from the plugin's own blast: " + hit);
        assertTrue(w.platform.visuals.explosions.isEmpty());
    }

    @Test
    void aHomingMissileFallsAwayQuietlyWhenItsTargetMayNoLongerBeHurt() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.drone.ammo.infinite.faf_missile");
        w.unlock(p, "faf_missile");
        w.summon(p, "faf_missile");
        Zombie z = w.zombie(12, 64, 0);
        Zombie other = w.zombie(8, 64, 3);
        w.tick();
        assertEquals(1, w.drones().projectiles().size());
        assertTrue(w.drones().setTarget(p.player, "faf_missile", TargetCategory.MONSTERS, false).ok());
        w.tick();
        assertEquals(0, w.drones().projectiles().size(), "it fell away");
        w.ticks(80);
        assertTrue(w.platform.droneHits.isEmpty(), "no damage, and it never turned towards anyone else");
        assertTrue(w.platform.visuals.blasts.isEmpty(), "no blast either");
        assertNotNull(other);
        assertNotNull(z);
    }

    @Test
    void aHomingMissileIntoAnotherWorldIsClearedAndWithoutExplosionItDoesNoDamage() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.drone.ammo.infinite.faf_missile");
        w.unlock(p, "faf_missile");
        w.summon(p, "faf_missile");
        World nether = mock(World.class);
        when(nether.getName()).thenReturn("nether");
        boolean[] gone = {false};
        Zombie z = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 0, 64, 0, 20);
        when(z.getLocation()).thenAnswer(i -> new Location(gone[0] ? nether : Mocks.WORLD, 10, 64, 0));
        w.platform.entities.add(z);
        w.tick();
        assertEquals(1, w.drones().projectiles().size());
        gone[0] = true;
        w.tick();
        assertEquals(0, w.drones().projectiles().size(), "cleared, no error");
        assertTrue(w.platform.warnings.stream().noneMatch(s -> s.contains("Error")), w.platform.warnings.toString());

        w.platform.entities.clear();
        w.edit("weapons/faf_missile.yml", "  explosion: true", "  explosion: false");
        Zombie near = w.zombie(6, 64, 0);
        w.ticks(140); // the 70-tick cooldown, then about 25 ticks of flight
        assertEquals(0, w.droneShotsAt(near), "explosion off: no damage, as the original");
        assertFalse(w.platform.visuals.blasts.isEmpty(), "it still blows up");
    }

    // ------------------------------------------------------------------ shield (D03)

    @Test
    void d03TheShieldTakesPartOfAHitThenRestsFor160TicksAndACancelledHitCostsNothing() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p, "shield_generator");
        w.give(d, "shield_cell", 5);
        w.summon(p, "shield_generator");
        Zombie z = w.zombie(3, 64, 0);
        // a hit another plugin cancels: the shield took part, but nothing is paid and it stays ready
        double first = w.drones().shieldHit(p.player, z, 10);
        assertTrue(first >= 7 && first <= 8, "20 to 30 % off: " + first);
        w.drones().shieldDone(p.player, true);
        assertEquals(5, d.ammo().total());
        assertFalse(d.ammo().busy());
        // a real hit: paid once, then it rests
        double second = w.drones().shieldHit(p.player, z, 10);
        assertTrue(second < 10);
        w.drones().shieldDone(p.player, false);
        assertEquals(4, d.ammo().total());
        assertTrue(p.lastMessage().contains("%"), p.lastMessage());
        w.ticks(159);
        assertEquals(10, w.drones().shieldHit(p.player, z, 10), "tick 159: still resting");
        w.drones().shieldDone(p.player, false);
        assertEquals(4, d.ammo().total());
        w.tick();
        assertTrue(w.drones().shieldHit(p.player, z, 10) < 10, "tick 160: ready");
        w.drones().shieldDone(p.player, false);
        assertEquals(3, d.ammo().total());
        assertTrue(w.platform.droneHits.isEmpty(), "a shield never shoots");
    }

    @Test
    void theShieldNeedsAmmoAndIgnoresTheOwnersOwnHits() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        w.unlock(p, "shield_generator");
        w.summon(p, "shield_generator");
        Zombie z = w.zombie(3, 64, 0);
        assertEquals(10, w.drones().shieldHit(p.player, z, 10), "no ammo: no shield");
        w.drones().shieldDone(p.player, false);
        assertEquals(10, w.drones().shieldHit(p.player, p.player, 10), "their own hit");
    }

    // ------------------------------------------------------------------ teleport (D03)

    @Test
    void d03TheTeleportDroneFliesToThePickedTargetAndMovesItsOwnerThereForTwoRounds() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p, "teleport");
        w.give(d, "phase_cell", 5);
        ActiveDrone a = w.summon(p, "teleport");
        Zombie z = w.zombie(12, 64, 0);
        w.ticks(40);
        assertTrue(w.platform.bodies.teleports.isEmpty(), "it never picks a target itself");
        w.platform.giveController(p.player, false);
        assertEquals("controller.selected", w.drones().controllerClick(p.player, false, DronesCore.Click.LEFT, false, z).key(),
                "no need to switch to aiming by hand");
        double before = a.body().location().distance(z.getLocation());
        w.ticks(5);
        assertTrue(a.body().location().distance(z.getLocation()) < before, "it flies at the target");
        w.ticks(80);
        assertEquals(1, w.platform.bodies.teleports.size());
        Location to = w.platform.bodies.teleports.getFirst().to();
        assertTrue(to.distance(z.getLocation()) < 8.5, "beside the target: " + to);
        assertEquals(3, d.ammo().total(), "2 rounds for a teleport");
        w.ticks(40);
        assertEquals(1, w.platform.bodies.teleports.size(), "the target is let go");
        assertNull(w.drones().runtimes().get(d.id(), 0).lock().manual());
    }

    @Test
    void d03ABlockedOrCancelledTeleportCostsNothingAndTooFewRoundsLetsTheTargetGo() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p, "teleport");
        w.give(d, "phase_cell", 5);
        w.summon(p, "teleport");
        Zombie z = w.zombie(9, 64, 0);
        w.platform.giveController(p.player, false);
        // no room above the drone
        w.platform.bodies.solidAt = l -> true;
        w.drones().controllerClick(p.player, false, DronesCore.Click.LEFT, false, z);
        w.ticks(60);
        assertTrue(w.platform.bodies.teleports.isEmpty());
        assertEquals(5, d.ammo().total());
        assertEquals(w.platform.bodies.teleports.size(), 0);
        // another plugin cancels the teleport
        w.platform.bodies.solidAt = l -> false;
        w.platform.bodies.refuseTeleports = true;
        w.drones().controllerClick(p.player, false, DronesCore.Click.LEFT, false, z);
        w.ticks(60);
        assertEquals(5, d.ammo().total(), "cancelled: nothing paid");
        // one round only: it lets go at once
        w.platform.bodies.refuseTeleports = false;
        tw.sunlittown.ironroost.ammo.AmmoLedger.setTotal(d.ammo(), 1, w.drones().ammoRules(d), w.core.turrets().ammo().catalog());
        w.drones().controllerClick(p.player, false, DronesCore.Click.LEFT, false, z);
        w.tick();
        assertNull(w.drones().runtimes().get(d.id(), 0).lock().manual());
        assertTrue(p.messages.stream().anyMatch(m -> m.contains("2")), p.messages.toString());
        w.ticks(60);
        assertTrue(w.platform.bodies.teleports.isEmpty());
    }

    @Test
    void aTeleportTargetInAnotherWorldIsLetGoWithoutAnError() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.drone.ammo.infinite.teleport");
        w.unlock(p, "teleport");
        ActiveDrone a = w.summon(p, "teleport");
        World nether = mock(World.class);
        boolean[] gone = {false};
        Zombie z = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 0, 64, 0, 20);
        when(z.getLocation()).thenAnswer(i -> new Location(gone[0] ? nether : Mocks.WORLD, 12, 64, 0));
        w.platform.entities.add(z);
        w.platform.giveController(p.player, false);
        assertEquals("controller.selected", w.drones().controllerClick(p.player, false, DronesCore.Click.LEFT, false, z).key());
        gone[0] = true;
        w.ticks(10);
        assertNull(w.drones().runtimes().get(a.drone().id(), 0).lock().manual());
        assertTrue(w.platform.warnings.stream().noneMatch(s -> s.contains("Error")), w.platform.warnings.toString());
        assertTrue(w.platform.bodies.teleports.isEmpty());
    }

    // ------------------------------------------------------------------ one shared path

    @Test
    void wearAndDeathAreTheSharedOnesForEveryWeapon() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p, "lightning"); // wears 1 health per round
        w.give(d, "energy", 10);
        d.setDamageTaken(48);
        w.summon(p, "lightning");
        w.zombie(6, 64, 0);
        w.ticks(50);
        assertEquals(49, d.damageTaken(), "one discharge, one health");
        w.ticks(60);
        assertNull(w.drones().activeOf(p.player), "worn out on the second");
        assertFalse(d.unlocked(), "the type's dead rules: locked again");
        assertEquals(0, d.ammo().total(), "and its rounds are gone");
        assertEquals(1, p.messages.stream().filter(m -> m.contains("wore out")).count(), "told once");
    }

    @Test
    void everyDroneWeaponIsFoundByItsBehaviorInTheOneRegistry() {
        DroneWorld w = new DroneWorld(dir);
        for (String t : TYPES) {
            ResolvedStats s = w.core.catalog().stats(UnitKind.DRONE, t, "default", 1);
            DroneWeapon weapon = w.core.turrets().weapons().behavior(s.behavior(), DroneWeapon.class);
            assertNotNull(weapon, t);
            assertEquals(s.behavior(), weapon.id(), t);
        }
        // the turret side of the shared behaviors is untouched
        assertNotNull(w.core.turrets().weapons().behavior("hitscan", tw.sunlittown.turrets.combat.AttackBehavior.class));
        assertNotNull(w.core.turrets().weapons().behavior("healing", tw.sunlittown.turrets.combat.AttackBehavior.class));
        assertNull(w.core.turrets().weapons().behavior("rocket", tw.sunlittown.turrets.combat.AttackBehavior.class));
    }
}
