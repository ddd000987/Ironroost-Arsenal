package tw.sunlittown.ironroost.drone;

import tw.sunlittown.turrets.testkit.LegacyAmmo;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Zombie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.ironroost.drone.weapon.DroneWeapon;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.ironroost.weapon.ResolvedStats;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The drone weapons: laser, healing, mortar, homing missile and shield. Each one pays, wears and dies only through the
 * shared path.
 */
class DroneWeaponsTest {

    @TempDir
    Path dir;

    @BeforeEach
    void legacyAmmo() {
        LegacyAmmo.install(dir);
    }

    private static final List<String> TYPES = List.of("machine_gun", "laser", "healing", "mortar", "faf_missile",
            "shield_generator");

    // ------------------------------------------------------------------ the types

    @Test
    void everyDroneTypeLoadsWithItsWeaponAndItsAmmo() {
        DroneWorld w = new DroneWorld(dir);
        assertEquals(List.of(), w.core.turrets().problems().stream()
                .filter(p -> p.contains("drones/") || p.contains("weapons/") || p.contains("ammo.yml")).toList());
        assertEquals(Set.copyOf(TYPES), w.drones().types().keySet());
        Map<String, String> ammo = Map.of("machine_gun", "light", "laser", "energy", "healing", "medical", "mortar", "warhead",
                "faf_missile", "guided", "shield_generator", "shield_cell");
        Mocks.TestPlayer p = w.join("Pilot");
        for (String type : TYPES) {
            ResolvedStats s = w.core.catalog().stats(UnitKind.DRONE, type, "default", 1);
            Drone d = w.unlock(p, type);
            assertEquals(1, w.drones().ammoRules(d).roundsPerShot(), type + " rounds per shot");
            assertEquals(List.of(ammo.get(type)), w.drones().ammoRules(d).order(), type + " ammo");
            assertNotNull(w.drones().weapon(s), type + " has a drone weapon");
        }
        // the healing drone shares the healing turret's weapon (and behavior), with its own numbers
        assertEquals("healing", w.core.catalog().stats(UnitKind.DRONE, "healing", "default", 1).weaponId());
        assertEquals("healing", w.core.catalog().stats(UnitKind.TURRET, "healing", "default", 1).weaponId());
    }

    /** Ticks until no projectile is in the air. */
    private static void land(DroneWorld w) {
        for (int i = 0; i < 75 && w.drones().projectiles().size() > 0; i++) {
            w.tick();
        }
        assertEquals(0, w.drones().projectiles().size(), "it came down");
    }

    @Test
    void aTurretCantCarryADroneOnlyWeapon() throws Exception {
        DroneWorld w = new DroneWorld(dir);
        List<String> problems = w.edit("turrets/burst.yml", "weapon: burst", "weapon: mortar");
        assertTrue(problems.stream().anyMatch(p -> p.contains("only drones can carry")), problems.toString());
    }

    @Test
    void theMachineGunThrowsOutACaseAndShowsABulletForEveryShotAndTheLaserNothing() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Zombie z = w.zombie(6, 64, 0);
        for (String type : List.of("laser", "machine_gun")) {
            Drone d = w.unlock(p, type);
            long before = w.give(d, type.equals("laser") ? "energy" : "light", 10);
            w.summon(p, type);
            w.ticks(30);
            long used = before - d.ammo().total();
            assertTrue(used > 0, type + " fires");
            assertEquals(type.equals("laser") ? 0 : used, w.platform.visuals.cases.size(), type);
            assertEquals(type.equals("laser") ? 0 : used, w.platform.visuals.bullets.size(), type);
        }
        assertSame(z, w.platform.visuals.bullets.getFirst().target());
    }

    // ------------------------------------------------------------------ laser

    @Test
    void theLaserBurnsItsTargetOnceACooldownAndPaysOneRoundEach() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p, "laser");
        w.give(d, "energy", 10);
        w.summon(p, "laser");
        Zombie z = w.zombie(6, 64, 0);
        w.ticks(70);
        long shots = w.droneShotsAt(z);
        assertTrue(shots >= 3 && shots <= 4, "every 20 ticks: " + shots);
        assertEquals(10 - shots, d.ammo().total());
        w.platform.droneHits.forEach(h -> assertTrue(h.amount() >= 2 && h.amount() <= 4, "2 to 4: " + h.amount()));
    }

    // ------------------------------------------------------------------ healing (T04)

    @Test
    void t04TheHealingDroneHealsTheMostHurtFriendFirstNeverAnEnemyAndPaysOnlyForRealHeals() {
        DroneWorld w = new DroneWorld(dir);
        w.edit("drones/healing.yml", "        max-ammo: 160\n", "        max-ammo: 160\n        heal: 30\n");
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
        w.ticks(30);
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
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.arsenal.drone.ammo.infinite.healing");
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

    // ------------------------------------------------------------------ what every projectile shares (with the missile)

    @Test
    void aMissileIsPaidWhenLaunchedAndItsBlastHurtsEveryValidTargetOnceButNotFriendsOrTheOwner() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Mocks.TestPlayer q = w.join("Quinn").at(6, 64, 1.5);
        Drone d = w.unlock(p, "faf_missile");
        assertTrue(w.drones().trust(p.player, "Quinn").ok());
        assertTrue(w.drones().setTarget(p.player, "faf_missile", TargetCategory.PLAYERS, true).ok());
        w.platform.entities.add(q.player);
        w.platform.entities.add(p.player);
        w.give(d, "guided", 1);
        w.summon(p, "faf_missile");
        Zombie z = w.zombie(6, 64, 0);
        Zombie close = w.zombie(7, 64, -1);
        w.tick();
        assertEquals(0, d.ammo().total(), "paid at launch");
        assertEquals(1, w.drones().projectiles().size());
        assertEquals(0, w.droneShotsAt(z));
        land(w);
        assertEquals(1, w.droneShotsAt(z), "once");
        assertEquals(1, w.droneShotsAt(close), "in the blast");
        assertEquals(0, w.platform.droneHits.stream().filter(h -> h.target() == q.player || h.target() == p.player).count(),
                "friends and the owner are spared");
        assertEquals(1, w.platform.visuals.blasts.size());
        assertTrue(w.platform.visuals.explosions.isEmpty(), "R05: no server explosion, no extra damage or knockback");
    }

    @Test
    void r08TheAimedAtTargetIsCheckedAgainWhereTheShotExplodes() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.arsenal.drone.ammo.infinite.mortar");
        w.unlock(p, "mortar");
        w.summon(p, "mortar");
        Zombie z = w.zombie(6, 64, 0);
        w.tick();
        assertEquals(1, w.drones().projectiles().size());
        // while it flies the owner stops the drone shooting monsters: the blast spares it
        assertTrue(w.drones().setTarget(p.player, "mortar", TargetCategory.MONSTERS, false).ok());
        land(w);
        assertEquals(0, w.droneShotsAt(z));
        assertEquals(1, w.platform.visuals.blasts.size(), "it still explodes");
    }

    @Test
    void aMissileExplodesInFrontOfAWallAndBlocksBreakOnlyWhenAsked() {
        DroneWorld w = new DroneWorld(dir);
        w.edit("weapons/faf_missile.yml", "  break-blocks: false", "  break-blocks: true");
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.arsenal.drone.ammo.infinite.faf_missile");
        w.unlock(p, "faf_missile");
        w.summon(p, "faf_missile");
        Zombie z = w.zombie(9, 64, 0);
        w.platform.bodies.blocked = (a, b) -> b.getX() > 4.5 && a.getX() > 1;
        w.tick();
        land(w);
        assertEquals(1, w.platform.visuals.blasts.size());
        assertTrue(w.platform.visuals.blasts.getFirst().at().getX() <= 4.5, "in front of the wall");
        assertEquals(0, w.droneShotsAt(z), "the wall took it");
        assertEquals(1, w.platform.visuals.explosions.size(), "break-blocks makes a real explosion");
        assertTrue(w.platform.visuals.explosions.getFirst().whileActive(), "marked, so its entity damage is cancelled");
    }

    @Test
    void h04AMissileThatCantBeLaunchedIsNotPaidFor() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p, "faf_missile");
        w.give(d, "guided", 3);
        ActiveDrone a = w.summon(p, "faf_missile");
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

    @Test
    void aDronePutAwayTakesWhatItFiredWithIt() {
        for (String type : List.of("mortar", "faf_missile")) {
            DroneWorld w = new DroneWorld(dir.resolve(type));
            Mocks.TestPlayer p = w.join("Pilot").with("ironroost.arsenal.drone.ammo.infinite." + type);
            w.unlock(p, type);
            w.summon(p, type);
            Zombie z = w.zombie(10, 64, 0);
            w.ticks(3);
            assertEquals(1, w.drones().projectiles().size(), type);
            w.drones().retract(w.drones().player(p.id), null);
            w.ticks(100);
            assertEquals(0, w.drones().projectiles().size(), type);
            assertEquals(0, w.droneShotsAt(z), type + ": no damage");
            assertTrue(w.platform.visuals.blasts.isEmpty(), type + ": no blast");
        }
    }

    // ------------------------------------------------------------------ mortar

    @Test
    void aMortarShellComesDownWhereTheTargetStoodAndMayShellShockPlayers() {
        DroneWorld w = new DroneWorld(dir);
        w.edit("weapons/mortar.yml", "    chance: 0.5", "    chance: 1");
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.arsenal.drone.ammo.infinite.mortar");
        Mocks.TestPlayer foe = w.join("Foe").at(12, 64, 0);
        w.unlock(p, "mortar");
        assertTrue(w.drones().setTarget(p.player, "mortar", TargetCategory.PLAYERS, true).ok());
        assertTrue(w.drones().setTarget(p.player, "mortar", TargetCategory.MONSTERS, false).ok());
        w.platform.entities.add(foe.player);
        w.summon(p, "mortar");
        w.ticks(2);
        assertEquals(1, w.drones().projectiles().size());
        w.ticks(5);
        assertEquals(1, w.drones().projectiles().size(), "still in the air: it is lobbed");
        land(w);
        assertEquals(1, w.platform.droneHits.stream().filter(h -> h.target() == foe.player).count());
        assertEquals(List.of("NAUSEA"), w.platform.actions.potions.stream().map(x -> x.effect()).toList(), "shell-shocked");
        Location blast = w.platform.visuals.blasts.getFirst().at();
        assertEquals(12, blast.getX(), 1.5, "where the target stood");
    }

    @Test
    void aMortarAtPointBlankRangeNeverDividesByZero() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.arsenal.drone.ammo.infinite.mortar");
        w.unlock(p, "mortar");
        ActiveDrone a = w.summon(p, "mortar");
        Location head = a.body().location();
        Zombie z = Mocks.mob(Zombie.class, EntityType.ZOMBIE, head.getX(), head.getY(), head.getZ(), 20);
        when(z.getHeight()).thenReturn(0.0);
        w.platform.entities.add(z);
        w.ticks(5);
        land(w);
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
        land(w);
        assertEquals(1, w.droneShotsAt(z));
        double hit = w.platform.droneHits.getFirst().amount();
        assertTrue(hit >= 3 && hit <= 5, "3 to 5 from the plugin's own blast: " + hit);
        assertTrue(w.platform.visuals.explosions.isEmpty());
    }

    @Test
    void aHomingMissileFallsAwayQuietlyWhenItsTargetMayNoLongerBeHurt() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.arsenal.drone.ammo.infinite.faf_missile");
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
    void aHomingMissileWhoseTargetWentToAnotherWorldIsCleared() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.arsenal.drone.ammo.infinite.faf_missile");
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
    }

    // ------------------------------------------------------------------ shield (D03)

    @Test
    void d03TheShieldTakesPartOfAHitThenRestsForItsCooldownAndACancelledHitCostsNothing() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p, "shield_generator");
        w.give(d, "shield_cell", 5);
        w.summon(p, "shield_generator");
        Zombie z = w.zombie(3, 64, 0);
        // a hit another plugin cancels: the shield took part, but nothing is paid and it stays ready
        double first = w.drones().shieldHit(p.player, z, 10);
        assertTrue(first >= 4 && first <= 6, "40 to 60 % off: " + first);
        w.drones().shieldDone(p.player, true);
        assertEquals(5, d.ammo().total());
        assertFalse(d.ammo().busy());
        // a real hit: paid once, then it rests
        double second = w.drones().shieldHit(p.player, z, 10);
        assertTrue(second < 10);
        w.drones().shieldDone(p.player, false);
        assertEquals(4, d.ammo().total());
        assertTrue(p.lastMessage().contains("%"), p.lastMessage());
        w.ticks(49);
        assertEquals(10, w.drones().shieldHit(p.player, z, 10), "tick 49: still resting");
        w.drones().shieldDone(p.player, false);
        assertEquals(4, d.ammo().total());
        w.tick();
        assertTrue(w.drones().shieldHit(p.player, z, 10) < 10, "tick 50: ready");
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

    // ------------------------------------------------------------------ one shared path

    @Test
    void wearAndDeathAreTheSharedOnesForEveryWeapon() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        w.edit("drones/laser.yml", "wear-every-rounds: 10", "wear-every-rounds: 1");
        Drone d = w.unlock(p, "laser");
        w.give(d, "energy", 10);
        d.setDamageTaken(38);
        w.summon(p, "laser");
        w.zombie(6, 64, 0);
        w.ticks(5);
        assertEquals(39, d.damageTaken(), "one shot, one health");
        w.ticks(40);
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
        assertNull(w.core.turrets().weapons().behavior("mortar", tw.sunlittown.turrets.combat.AttackBehavior.class));
    }
}
