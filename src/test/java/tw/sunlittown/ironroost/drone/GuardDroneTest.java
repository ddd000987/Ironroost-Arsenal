package tw.sunlittown.ironroost.drone;

import org.bukkit.damage.DamageSource;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Skeleton;
import org.bukkit.entity.Villager;
import org.bukkit.entity.Zombie;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.entity.EntityDeathEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.turrets.platform.TownBridge;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The guard attack mode: a drone that only strikes back and helps its owner's attacks. */
class GuardDroneTest {

    @TempDir
    Path dir;

    private DroneWorld w;
    private Mocks.TestPlayer owner;
    private Drone drone;

    /** An owner with a loaded machine-gun drone in guard mode, out. */
    private void setUp() {
        w = new DroneWorld(dir);
        owner = w.join("Owner");
        drone = w.unlock(owner);
        w.give(drone, "rifle-round", 500);
        assertEquals("attack-mode.set-guard", w.drones().setMode(owner.player, null, AttackMode.GUARD).key());
        w.summon(owner);
    }

    private Mocks.TestPlayer other(String name, double x) {
        Mocks.TestPlayer p = w.join(name).at(x, 64, 0);
        w.platform.entities.add(p.player);
        return p;
    }

    private static EntityDamageByEntityEvent event(Entity damager, LivingEntity cause, LivingEntity victim, DamageCause how) {
        EntityDamageByEntityEvent e = mock(EntityDamageByEntityEvent.class);
        DamageSource source = mock(DamageSource.class);
        when(source.getCausingEntity()).thenReturn(cause);
        when(e.getDamageSource()).thenReturn(source);
        when(e.getDamager()).thenReturn(damager);
        when(e.getEntity()).thenReturn(victim);
        when(e.getCause()).thenReturn(how);
        return e;
    }

    /** A melee hit, as the server reports it (also how a gun's bullet arrives: the shooter is damager and cause). */
    private void hit(LivingEntity attacker, LivingEntity victim) {
        w.drones().guard().onHit(event(attacker, attacker, victim, DamageCause.ENTITY_ATTACK));
    }

    private void die(LivingEntity e) {
        EntityDeathEvent death = mock(EntityDeathEvent.class);
        when(death.getEntity()).thenReturn(e);
        w.drones().guard().onDeath(death);
    }

    private long shots(LivingEntity target) {
        w.platform.droneHits.clear();
        w.ticks(40);
        return w.droneShotsAt(target);
    }

    @Test
    void attacksNothingUntilTheOwnerAttacksIt() {
        setUp();
        Zombie z = w.zombie(5, 64, 0);
        assertEquals(0, shots(z));
        hit(owner.player, z);
        assertTrue(shots(z) > 0);
    }

    @Test
    void strikesBackAtAMobArrowAndAPlayerWhateverTheSwitchesSay() {
        setUp();
        w.drones().setTarget(owner.player, null, TargetCategory.MONSTERS, false);
        Skeleton skeleton = Mocks.mob(Skeleton.class, EntityType.SKELETON, 6, 64, 0, 20);
        w.platform.entities.add(skeleton);
        Arrow arrow = mock(Arrow.class);
        when(arrow.getShooter()).thenReturn(skeleton);
        w.drones().guard().onHit(event(arrow, null, owner.player, DamageCause.PROJECTILE));
        assertTrue(shots(skeleton) > 0);
        die(skeleton);
        Mocks.TestPlayer bad = other("Bad", 5);
        hit(bad.player, owner.player);
        assertTrue(shots(bad.player) > 0, "attack players is off");
    }

    @Test
    void whoeverAttacksTheOwnerComesFirstAndADeadFoeIsForgotten() {
        setUp();
        Zombie first = w.zombie(5, 64, 0);
        Zombie second = w.zombie(0, 64, 5);
        hit(owner.player, second);
        w.ticks(25);
        assertTrue(shots(second) > 0);
        hit(first, owner.player);
        hit(owner.player, second);
        w.ticks(20); // the next scan
        assertTrue(shots(first) > 0, "it leaves the one it has for an attacker");
        assertEquals(0, w.droneShotsAt(second));
        die(first); // the mock stays alive: only the memory goes
        w.ticks(20);
        assertTrue(shots(second) > 0);
        assertEquals(0, w.droneShotsAt(first));
    }

    @Test
    void itFollowsItsOwnersFireToAnotherFoeButKeepsOneOfSeveralAttackers() {
        setUp();
        Zombie one = w.zombie(5, 64, 0);
        Zombie two = w.zombie(0, 64, 5);
        hit(owner.player, one);
        w.ticks(25);
        hit(owner.player, two);
        w.ticks(10);
        assertTrue(shots(two) > 0);
        assertEquals(0, w.droneShotsAt(one));
        hit(one, owner.player);
        w.ticks(10);
        for (int i = 0; i < 6; i++) { // both hit the owner in turn
            hit(i % 2 == 0 ? two : one, owner.player);
            w.platform.droneHits.clear();
            w.ticks(10);
            assertEquals(0, w.droneShotsAt(two), "it stays with the first one");
        }
        assertTrue(shots(one) > 0);
    }

    // ------------------------------------------------------------------ alert, hold, and calm mobs

    @Test
    void anAlertDroneKeepsItsTargetUntilSomeoneAttacksItsOwner() {
        setUp();
        w.drones().setMode(owner.player, null, AttackMode.ALERT);
        Zombie far = w.zombie(6, 64, 0);
        assertTrue(shots(far) > 0);
        Zombie near = w.zombie(0, 64, 3);
        assertTrue(shots(far) > 0, "a nearer one doesn't distract it");
        assertEquals(0, w.droneShotsAt(near));
        hit(near, owner.player);
        w.ticks(10);
        assertTrue(shots(near) > 0, "one that attacks the owner does");
        assertEquals(0, w.droneShotsAt(far));
    }

    @Test
    void aDroneHoldingItsFireAttacksNobodyButCanBeAimed() {
        setUp();
        Zombie z = w.zombie(5, 64, 0);
        hit(z, owner.player);
        assertTrue(shots(z) > 0);
        assertEquals("attack-mode.set-hold", w.drones().setMode(owner.player, null, AttackMode.HOLD).key());
        assertEquals(0, shots(z));
        ActiveDrone a = w.drones().activeOf(owner.player);
        a.setManual(true);
        assertTrue(w.drones().aim(w.drones().player(owner.id), a, z).allowed());
        assertTrue(shots(z) > 0);
    }

    @Test
    void calmMobsAreSparedUntilTheyAreAfterSomeone() {
        setUp();
        w.drones().setMode(owner.player, null, AttackMode.ALERT);
        Zombie piglin = Mocks.mob(Zombie.class, EntityType.ZOMBIFIED_PIGLIN, 5, 64, 0, 20);
        w.platform.entities.add(piglin);
        assertEquals(0, shots(piglin));
        LivingEntity[] after = {owner.player};
        when(piglin.getTarget()).thenAnswer(i -> after[0]);
        assertTrue(shots(piglin) > 0);
        after[0] = null;
        w.ticks(10);
        assertEquals(0, shots(piglin), "it calmed down");
        hit(owner.player, piglin);
        assertTrue(shots(piglin) > 0, "its owner fights it");
        w.edit("config.yml", "  spare-calm: [ENDERMAN, ZOMBIFIED_PIGLIN, PIGLIN]", "  spare-calm: []");
        w.ticks(400);
        assertTrue(shots(piglin) > 0, "none spared: a monster like any other");
    }

    @Test
    void aFightIsForgottenAfterFifteenSecondsEvenWhileTheDroneShoots() {
        setUp();
        Zombie z = w.zombie(5, 64, 0);
        hit(owner.player, z);
        w.ticks(200);
        assertTrue(shots(z) > 0, "not yet 15 s");
        w.ticks(100);
        assertEquals(0, shots(z));
    }

    @Test
    void cancelledHitsSweepBystandersAndDroneDamageDontCount() {
        setUp();
        Zombie z = w.zombie(5, 64, 0);
        // the listener asks for no cancelled events at all
        for (var m : GuardDuty.class.getDeclaredMethods()) {
            if (m.getName().equals("onHit")) {
                assertTrue(m.getAnnotation(org.bukkit.event.EventHandler.class).ignoreCancelled());
            }
        }
        w.drones().guard().onHit(event(owner.player, owner.player, z, DamageCause.ENTITY_SWEEP_ATTACK));
        var source = new DroneDamage.Source(UUID.randomUUID(), owner.id, "machine_gun");
        DroneDamage.run(source, () -> {
            hit(owner.player, z);
            return null;
        });
        assertEquals(0, shots(z));
    }

    @Test
    void aHitOnTheOwnersDroneCounts() {
        setUp();
        Mocks.TestPlayer bad = other("Bad", 5);
        DroneBodies.Tag tag = w.platform.bodies.spawned.getLast().tag;
        assertTrue(w.drones().bodyHit(tag, bad.player));
        assertTrue(shots(bad.player) > 0);
    }

    @Test
    void friendsTownMatesAndNoPvpAreStillSpared() {
        setUp();
        Mocks.TestPlayer friend = other("Friend", 5);
        Mocks.TestPlayer mate = other("Mate", 6);
        Mocks.TestPlayer stranger = other("Stranger", 7);
        w.drones().trust(owner.player, "Friend");
        w.platform.townyInstalled = true;
        w.platform.towns.townOf.put(owner.id, "home");
        w.platform.towns.townOf.put(mate.id, "home");
        assertEquals(TownBridge.Relation.SAME_TOWN, w.platform.towns.relation(owner.id, mate.id));
        hit(owner.player, friend.player);
        hit(owner.player, mate.player);
        assertEquals(0, shots(friend.player) + w.droneShotsAt(mate.player));
        w.platform.noPvpWorlds.add("world");
        hit(stranger.player, owner.player);
        assertEquals(0, shots(stranger.player));
        w.platform.noPvpWorlds.clear();
        assertTrue(shots(stranger.player) > 0);
    }

    @Test
    void villagersStayExcludedOtherExclusionsDont() {
        setUp();
        w.edit("drones/" + drone.typeId() + ".yml", "stationary: false\n",
                "stationary: false\ntargeting:\n  excluded-entity-types: [VILLAGER, SPIDER]\n");
        Villager villager = Mocks.mob(Villager.class, EntityType.VILLAGER, 5, 64, 0, 20);
        Zombie spider = Mocks.mob(Zombie.class, EntityType.SPIDER, 0, 64, 5, 20);
        w.platform.entities.addAll(List.of(villager, spider));
        hit(owner.player, villager);
        assertEquals(0, shots(villager));
        hit(owner.player, spider);
        assertTrue(shots(spider) > 0);
    }

    @Test
    void splashWeaponsOnlyPickFoesAndAHandPickStillWins() {
        setUp();
        ActiveDrone a = w.drones().activeOf(owner.player);
        Zombie foe = w.zombie(5, 64, 0);
        Zombie bystander = w.zombie(0, 64, 5);
        hit(owner.player, foe);
        assertTrue(w.drones().guard().holdsBack(drone, owner.id, bystander));
        assertTrue(!w.drones().guard().holdsBack(drone, owner.id, foe));
        a.setManual(true);
        assertTrue(w.drones().aim(w.drones().player(owner.id), a, bystander).allowed());
        assertTrue(shots(bystander) > 0);
    }

    @Test
    void theModeIsSetByCommandCycledInTheMenuAndKept() {
        setUp();
        var cmd = new DroneCommand(w.drones());
        var bukkit = mock(org.bukkit.command.Command.class);
        cmd.onCommand(owner.player, bukkit, "drone", new String[] {"mode", "alert"});
        assertEquals(AttackMode.ALERT, w.drones().mode(drone));
        cmd.onCommand(owner.player, bukkit, "drone", new String[] {"mode", "machine_gun", "guard"});
        assertEquals(AttackMode.GUARD, w.drones().mode(drone));
        assertEquals(List.of("guard"), cmd.onTabComplete(owner.player, bukkit, "drone", new String[] {"mode", "machine_gun", "g"}));
        assertEquals(AttackMode.HOLD, AttackMode.GUARD.next(false));
        assertEquals(AttackMode.ALERT, AttackMode.GUARD.next(true));
        w.leave(owner);
        w.rejoin(owner);
        assertEquals(AttackMode.GUARD, w.drones().mode(w.drones().player(owner.id).drone("machine_gun")));
        w.unlock(owner, "healing");
        assertEquals("attack-mode.no-attack", w.drones().setMode(owner.player, "healing", AttackMode.GUARD).key());
    }
}
