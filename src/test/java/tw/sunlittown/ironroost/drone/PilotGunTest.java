package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Zombie;
import org.bukkit.util.BoundingBox;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

/** The weapon of a drone flown by hand: it goes where the pilot looks (here always south), with or without a target. */
class PilotGunTest {

    @TempDir
    Path dir;

    DroneWorld w;
    Mocks.TestPlayer ann;
    ActiveDrone a;
    Location drone;

    private void fly(String type) {
        w = new DroneWorld(dir);
        ann = w.join("Ann").with("ironroost.arsenal.drone.ammo.infinite." + type);
        when(ann.player.isOnGround()).thenReturn(true);
        w.unlock(ann, type);
        w.platform.giveController(ann.player, false);
        a = w.summon(ann, type);
        assertEquals("pilot.started" + (type.equals("faf_missile") ? "-missile" : ""), w.drones().pilots().start(ann.player).key());
        drone = a.body().location();
        w.ticks(8); // the key is let go
    }

    /** Holds the use key for this many ticks. */
    private void hold(int ticks) {
        for (int i = 0; i < ticks; i++) {
            w.drones().pilots().use(ann.player);
            w.tick();
        }
    }

    private void attack() {
        w.drones().pilots().attack(ann.player);
        w.tick();
    }

    /** Somebody whose middle is this far ahead of the drone, and to its side. */
    private Zombie ahead(double far, double side) {
        Zombie z = w.zombie(drone.getX() + side, drone.getY() - 0.9, drone.getZ() + far);
        w.platform.guns.entities.add(z);
        return z;
    }

    private long shots() {
        return w.platform.effects.stream().filter(e -> e.startsWith("shoot ")).count();
    }

    @Test
    void itFiresAtNobodyAndPaysForItOnlyWhileTheKeyIsHeld() {
        fly("machine_gun");
        ann.permissions.remove("ironroost.arsenal.drone.ammo.infinite.machine_gun");
        w.give(a.drone(), "rifle-round", 64);
        long had = a.drone().ammo().total();
        w.ticks(20);
        assertEquals(0, shots());
        hold(12);
        assertEquals(3, shots(), "every four ticks");
        assertEquals(had - 3, a.drone().ammo().total());
        w.ticks(20);
        assertTrue(shots() <= 5, "it stops soon after the key is let go");
        a.drone().ammo().load(List.of());
        long before = shots();
        hold(30);
        assertEquals(before, shots(), "nothing left");
    }

    @Test
    void aKeyHeldFromBeforeDoesNothingUntilItIsLetGo() {
        fly("machine_gun");
        w.drones().pilots().stop(ann.player, null);
        w.drones().pilots().start(ann.player);
        hold(20);
        assertEquals(0, shots());
        w.ticks(8);
        hold(1);
        assertEquals(1, shots());
    }

    @Test
    void theFirstOnTheWayIsHitWhateverTheTargetSwitchesSay() {
        fly("machine_gun");
        a.drone().setTargets(tw.sunlittown.ironroost.target.TargetCategory.MONSTERS, false);
        Zombie near = ahead(5, 0), far = ahead(8, 0), aside = ahead(5, 3);
        hold(1);
        assertEquals(1, w.droneShotsAt(near));
        assertEquals(0, w.droneShotsAt(far) + w.droneShotsAt(aside));
        w.dead.add(near);
        w.platform.guns.walls.add(new BoundingBox(-50, 0, drone.getZ() + 6, 50, 200, drone.getZ() + 7));
        w.ticks(4);
        hold(1);
        assertEquals(0, w.droneShotsAt(far), "the wall stops it");
        assertEquals(2, shots());
    }

    @Test
    void whileItFliesSidewaysItHitsWhatThePilotSeesInTheCrosshair() {
        fly("machine_gun");
        w.platform.seats.keys = new DroneSeats.Keys(false, false, false, true, false, false);
        double seen = w.platform.seats.eyes.getX(), step = 0;
        for (int i = 0; i < 30; i++) { // as the player's game moves their view
            w.tick();
            step = (w.platform.seats.eyes.getX() - seen) / DroneSeats.GLIDE_TICKS;
            seen += step;
        }
        double behind = seen - w.platform.seats.eyes.getX();
        assertTrue(behind > 0.7, "the view is behind the drone: " + behind);
        Zombie z = ahead(5, seen + step - drone.getX());
        hold(1);
        assertEquals(1, w.droneShotsAt(z));
    }

    @Test
    void friendsAndForbiddenPlayersAreSpared() {
        fly("machine_gun");
        Mocks.TestPlayer bob = w.join("Bob");
        bob.at(drone.getX(), drone.getY() - 0.9, drone.getZ() + 5);
        when(bob.player.getType()).thenReturn(EntityType.PLAYER);
        w.platform.guns.entities.add(bob.player);
        ann.permissions.remove(DronesCore.PERM_TARGET_PLAYERS);
        hold(4);
        assertEquals(0, w.droneShotsAt(bob.player));
        ann.with(DronesCore.PERM_TARGET_PLAYERS);
        hold(4);
        assertEquals(1, w.droneShotsAt(bob.player));
        w.core.turrets().trust().add(ann.id, bob.id, "Bob");
        hold(8);
        assertEquals(1, w.droneShotsAt(bob.player));
        assertEquals(4, shots());
    }

    @Test
    void anothersTurretAndDroneAreHurtAndItsOwnAreNot() {
        fly("machine_gun");
        Mocks.TestPlayer bob = w.join("Bob");
        BlockPos pos = new BlockPos("world", drone.getBlockX(), drone.getBlockY(), drone.getBlockZ() + 6);
        Turret t = w.burst(bob, pos);
        w.platform.guns.stone(pos.x(), pos.y(), pos.z());
        hold(1);
        assertTrue(w.core.turrets().health().damageTaken(t) > 0);

        w.unlock(bob);
        ActiveDrone b = w.summon(bob);
        ArmorStand body = body(b, drone.clone().add(0, -0.9, 3));
        w.ticks(4);
        hold(1);
        assertTrue(b.drone().damageTaken() > 0);
        assertTrue(w.platform.droneHits.isEmpty(), "never as damage to the stand");
        body(a, drone.clone().add(0, -0.9, 2));
        double was = b.drone().damageTaken();
        w.ticks(30);
        hold(1);
        assertTrue(b.drone().damageTaken() > was, "it shoots through its own");
        assertEquals(0, a.drone().damageTaken());
        assertSame(EntityType.ARMOR_STAND, body.getType());
    }

    /** The entity of a drone's body, for what looks for entities. */
    private ArmorStand body(ActiveDrone of, Location at) {
        ArmorStand e = Mocks.mob(ArmorStand.class, EntityType.ARMOR_STAND, at.getX(), at.getY(), at.getZ(), 20);
        UUID id = ((FakePlatform.FakeBody) of.body()).id;
        when(e.getUniqueId()).thenReturn(id);
        w.platform.entities.add(e);
        w.platform.guns.entities.add(e);
        return e;
    }

    @Test
    void anotherPluginCanRefuseAHitOnADroneFlownAgainst() {
        fly("machine_gun");
        Mocks.TestPlayer bob = w.join("Bob");
        w.unlock(bob);
        ActiveDrone b = w.summon(bob);
        body(b, drone.clone().add(0, -0.9, 3));
        w.ticks(4);
        List<tw.sunlittown.ironroost.api.event.UnitDamageEvent> asked = new java.util.ArrayList<>();
        w.platform.eventListeners.add(e -> {
            if (e instanceof tw.sunlittown.ironroost.api.event.UnitDamageEvent d) {
                asked.add(d);
                d.setCancelled(true);
            }
        });
        hold(1);
        assertEquals(1, asked.size(), "asked once for the one bullet");
        assertEquals(a.drone().id(), asked.getFirst().unit().unitId());
        assertEquals(0, b.drone().damageTaken());
    }

    @Test
    void aMissileFliesStraightOrAfterWhomItIsLockedOnto() {
        fly("faf_missile");
        Zombie aside = ahead(8, 4);
        hold(1);
        assertEquals(1, w.drones().projectiles().size());
        w.ticks(60);
        assertEquals(0, w.drones().projectiles().size(), "it ends at the drone's range");
        assertEquals(0, w.droneShotsAt(aside));
        assertEquals(1, w.platform.visuals.blasts.size());
        w.dead.add(aside);

        Zombie[] target = {ahead(6, 0)};
        w.platform.visuals.seesMarks = true;
        attack();
        assertSame(target[0], a.chosen());
        assertEquals(tw.sunlittown.turrets.platform.OrderMark.HARM, w.platform.visuals.marks.getLast().kind(), "the pilot sees whom");
        Location[] at = {target[0].getLocation()};
        when(target[0].getLocation()).thenAnswer(i -> at[0].clone());
        at[0] = at[0].clone().add(4, 0, 0);
        w.ticks(60);
        assertSame(target[0], a.chosen(), "it stays locked while in reach and in sight");
        hold(1);
        w.ticks(40);
        assertEquals(1, w.droneShotsAt(target[0]));
        assertTrue(ann.bars.getLast().contains("Target Zombie"), ann.bars.getLast());
        at[0] = at[0].clone().add(0, 0, 100);
        w.ticks(6);
        assertNull(a.chosen(), "too far away");
        at[0] = at[0].clone().add(-4, 0, -100);
        attack();
        assertSame(target[0], a.chosen());
        w.platform.bodies.blocked = (x, y) -> true;
        w.ticks(50);
        assertNull(a.chosen(), "hidden for too long");
    }

    @Test
    void aMissileAndAShellHurtTheTurretsTheyReach() {
        fly("faf_missile");
        Turret t = w.burst(w.join("Bob"), new BlockPos("world", drone.getBlockX(), drone.getBlockY(), drone.getBlockZ() + 6));
        w.platform.bodies.blocked = (x, y) -> y.getZ() > t.pos().z() - 0.1;
        hold(1);
        w.ticks(30);
        assertEquals(1, w.platform.visuals.blasts.size());
        assertTrue(w.core.turrets().health().damageTaken(t) > 0);
    }

    @Test
    void aBlastSparesATurretInAnUnloadedChunk() {
        fly("faf_missile");
        Turret t = w.burst(w.join("Bob"), new BlockPos("world", drone.getBlockX(), drone.getBlockY(), 16));
        w.platform.bodies.blocked = (x, y) -> y.getZ() > 14.4;
        w.platform.unloadedChunks.add("world:" + t.pos().chunkX() + ":1");
        hold(1);
        w.ticks(40);
        assertEquals(1, w.platform.visuals.blasts.size(), "right in front of it");
        assertEquals(0, w.core.turrets().health().damageTaken(t));
        w.platform.unloadedChunks.clear();
        w.ticks(200); // loaded again
        hold(1);
        w.ticks(40);
        assertTrue(w.core.turrets().health().damageTaken(t) > 0);
    }

    @Test
    void aShellFallsWhereThePilotLooksOrAtTheEndOfItsRange() {
        fly("mortar");
        Zombie far = ahead(20, 2);
        hold(1);
        w.ticks(80);
        double range = 2 * w.drones().stats(w.drones().player(ann.id), a.drone()).range();
        Location end = w.platform.visuals.blasts.getFirst().at();
        assertEquals(drone.getZ() + range, end.getZ(), 1);
        assertEquals(drone.getY(), end.getY(), 1.5, "in the air");
        assertEquals(range > 18 && range < 22 ? 1 : 0, w.droneShotsAt(far));
        w.platform.guns.walls.add(new BoundingBox(-50, 0, drone.getZ() + 6, 50, 200, drone.getZ() + 7));
        w.ticks(100);
        hold(1);
        w.ticks(80);
        assertEquals(drone.getZ() + 6, w.platform.visuals.blasts.getLast().at().getZ(), 1);
    }

    @Test
    void aMissileThatChasesItsTargetEndsAtItsRange() {
        fly("faf_missile");
        double range = 2 * w.drones().stats(w.drones().player(ann.id), a.drone()).range();
        Zombie z = ahead(range - 2, 0);
        attack();
        assertSame(z, a.chosen());
        hold(1);
        Location out = z.getLocation().add(0, 0, 30);
        when(z.getLocation()).thenAnswer(i -> out.clone());
        w.ticks(60);
        assertEquals(1, w.platform.visuals.blasts.size());
        assertEquals(range, w.platform.visuals.blasts.getFirst().at().distance(a.body().middle()), 1);
    }

    @Test
    void thePilotIsToldHowFarTheyLookAndHowFarTheyReach() {
        fly("machine_gun");
        long reach = Math.round(2 * w.drones().stats(w.drones().player(ann.id), a.drone()).range());
        w.ticks(60);
        assertTrue(ann.bars.getLast().contains("Range " + reach), ann.bars.getLast());
        Zombie z = ahead(30, 0);
        w.ticks(5);
        assertTrue(ann.bars.getLast().matches(".*Aim 30 / range " + reach + ".*"), ann.bars.getLast());
        w.dead.add(z);
        w.platform.guns.entities.remove(z);
        ahead(6, 0);
        w.ticks(5);
        assertTrue(ann.bars.getLast().matches(".*Aim [56] / range " + reach + ".*"), ann.bars.getLast());
    }

    private void hurt(org.bukkit.entity.LivingEntity e) {
        when(e.getHealth()).thenReturn(5.0);
        w.platform.entities.add(e);
        if (!w.platform.guns.entities.contains(e)) {
            w.platform.guns.entities.add(e);
        }
    }

    private Mocks.TestPlayer bob(double far, double side) {
        Mocks.TestPlayer bob = w.join("Bob");
        when(bob.player.getType()).thenReturn(EntityType.PLAYER);
        bob.at(drone.getX() + side, drone.getY() - 0.9, drone.getZ() + far);
        hurt(bob.player);
        return bob;
    }

    @Test
    void theHealingBeamShinesAtNobodyTooAndIsPaidFor() {
        fly("healing");
        ann.permissions.remove("ironroost.arsenal.drone.ammo.infinite.healing");
        w.give(a.drone(), "energy-cell", 64);
        long had = a.drone().ammo().total();
        hold(20);
        assertEquals(1, shots(), "its sound, once");
        assertTrue(w.core.turrets().healBeams().on(a.drone().id()));
        assertEquals(had, a.drone().ammo().total(), "a round lasts for a whole cooldown");
        hold(75);
        int cooldown = w.drones().stats(w.drones().player(ann.id), a.drone()).cooldownTicks();
        assertEquals(95.0 / cooldown, had - a.drone().ammo().total(), 1);
        assertTrue(a.drone().ammo().total() < had);
        w.ticks(20);
        assertFalse(w.core.turrets().healBeams().on(a.drone().id()), "it goes out when the key is let go");
    }

    @Test
    void theBeamHealsWhomeverItMeetsButNoFoesAroundThem() {
        fly("healing");
        Mocks.TestPlayer bob = bob(5, 0); // a stranger
        Zombie z = ahead(5, 1.5);
        hurt(z);
        hold(20);
        assertTrue(w.platform.actions.healed.get(bob.player) > 0);
        assertFalse(w.platform.actions.healed.containsKey(z), "a monster next to them");
        w.platform.guns.entities.remove(bob.player);
        w.platform.guns.entities.remove(z);
        Zombie aimed = ahead(5, 0);
        hurt(aimed);
        double before = w.platform.actions.healed.get(bob.player);
        hold(20);
        assertTrue(w.platform.actions.healed.get(aimed) > 0, "a monster it meets itself");
        assertTrue(w.platform.actions.healed.get(bob.player) > before, "and the player next to it");
        double had = w.platform.actions.healed.get(bob.player);
        w.drones().guard().attacked(ann.id, bob.player);
        hold(20);
        assertEquals(had, w.platform.actions.healed.get(bob.player), "not while they fight the pilot");
    }

    @Test
    void aShieldGoesToEveryoneAroundTheDroneButFoes() {
        fly("shield_generator");
        w.ticks(60);
        hold(10);
        assertEquals(0, shots(), "nobody there");
        Mocks.TestPlayer near = bob(-2, 0);
        Zombie z = ahead(2, 0);
        hurt(z);
        w.ticks(6);
        assertTrue(ann.bars.getLast().contains("Shield ready targets 1"), ann.bars.getLast());
        hold(10);
        assertEquals(1, shots());
        assertTrue(w.drones().shields().shielded(near.player), "behind it, and a stranger");
        assertFalse(w.drones().shields().shielded(z));
        hold(20);
        assertEquals(1, shots(), "it rests");
        assertTrue(ann.bars.getLast().contains("Shield cooldown"), ann.bars.getLast());
    }

    @Test
    void aTypesFileSetsHowHardItHitsByHand() {
        fly("machine_gun");
        Zombie z = ahead(5, 0);
        hold(1);
        double plain = w.platform.droneHits.getLast().amount();
        w.edit("drones/machine_gun.yml", "id: machine_gun", "id: machine_gun\npilot: {damage: 0.5}");
        w.ticks(4);
        hold(1);
        assertEquals(2, w.droneShotsAt(z));
        assertEquals(plain / 2, w.platform.droneHits.getLast().amount(), 1e-9);
    }

    @Test
    void byHandItReachesAsFarAsItsFileSaysAndOtherwiseAsEver() {
        fly("machine_gun");
        double own = w.drones().stats(w.drones().player(ann.id), a.drone()).range();
        Zombie z = ahead(own * 2 - 1, 0);
        hold(1);
        assertEquals(1, w.droneShotsAt(z));
        w.edit("drones/machine_gun.yml", "id: machine_gun", "id: machine_gun\npilot: {range: 1}");
        w.ticks(4);
        hold(1);
        assertEquals(1, w.droneShotsAt(z));
        assertEquals(own, w.drones().stats(w.drones().player(ann.id), a.drone()).range());
    }

    @Test
    void thePilotSeesTheFireOnceAndInTheirOwnView() {
        fly("machine_gun");
        w.platform.seats.keys = new DroneSeats.Keys(false, false, false, true, false, false);
        w.ticks(20);
        hold(1);
        assertEquals(1, w.platform.seats.flashes.size());
        Location seen = w.platform.seats.flashes.getFirst();
        assertTrue(w.platform.seats.eyes.getX() < seen.getX() - 0.5, "where their view is, not where the drone is");
        assertEquals(1, w.platform.visuals.flashes.size(), "the others see it at the drone");
    }

    @Test
    void thePilotSeesTheirOwnHealingBeamAndNotTheOneTheOthersSee() {
        fly("healing");
        when(Mocks.WORLD.getPlayers()).thenReturn(List.of(ann.player));
        try {
            double range = 2 * w.drones().stats(w.drones().player(ann.id), a.drone()).range();
            hold(20);
            assertTrue(w.platform.seats.beams.size() >= 18, "on every tick: " + w.platform.seats.beams.size());
            assertEquals(range, w.platform.seats.beams.getLast(), 1e-6);
            assertTrue(w.platform.visuals.shots.isEmpty(), "no dots in front of their eyes");
            int seen = w.platform.seats.beams.size();
            w.ticks(20);
            assertTrue(w.platform.seats.beams.size() <= seen + 6, "it goes out");
        } finally {
            when(Mocks.WORLD.getPlayers()).thenReturn(List.of());
        }
    }
}
