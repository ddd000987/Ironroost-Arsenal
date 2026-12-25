package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Zombie;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.drone.weapon.ShieldRules.Priority;
import tw.sunlittown.ironroost.target.HealTargets.Option;
import tw.sunlittown.turrets.testkit.LegacyAmmo;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Whom a shield drone flies to, who gets its shield, and who goes first. */
class ShieldDutyTest {

    @TempDir
    Path dir;
    private DroneWorld w;
    private Mocks.TestPlayer owner, friend, other;
    private Drone d;
    private ActiveDrone out;
    private Zombie foe;

    @BeforeEach
    void setUp() {
        LegacyAmmo.install(dir);
        w = new DroneWorld(dir);
        w.edit("weapons/shield_generator.yml", "cooldown-ticks: 50", "cooldown-ticks: 300");
        owner = player("Owner", 0);
        friend = player("Friend", 10);
        other = player("Other", 11);
        w.core.turrets().trustEdits().add(owner.player, "Friend");
        d = w.unlock(owner, "shield_generator");
        w.give(d, "shield_cell", 10);
        out = w.summon(owner, "shield_generator");
        foe = w.zombie(10, 64, 4);
    }

    private Mocks.TestPlayer player(String name, double x) {
        Mocks.TestPlayer p = w.join(name).at(x, 64, 0);
        w.platform.entities.add(p.player);
        return p;
    }

    private void hit(LivingEntity victim, LivingEntity by) {
        w.drones().shields().struck(victim, by, by.getLocation(), 2);
    }

    private boolean shielded(Mocks.TestPlayer p) {
        return w.drones().shields().shielded(p.player);
    }

    @Test
    void itFliesToAFriendWhoIsHitShieldsWhomItProtectsThereAndComesBack() {
        hit(friend.player, foe);
        assertFalse(shielded(friend), "it isn't there yet");
        w.ticks(30);
        assertTrue(shielded(friend));
        assertFalse(shielded(other), "a stranger beside them gets none");
        assertFalse(shielded(owner), "too far away");
        assertEquals(9, d.ammo().total());
        w.ticks(60);
        assertTrue(out.body().location().distance(owner.location) < 4, "back with its owner: " + out.body().location());
        w.ticks(60);
        assertFalse(shielded(friend), "it wears off");
    }

    @Test
    void itOnlyComesForThoseItProtectsNearItsOwnerWhoAreHitByOthers() {
        hit(other.player, foe);
        hit(friend.player, owner.player);
        hit(friend.player, friend.player);
        w.ticks(30);
        assertEquals(10, d.ammo().total(), "a stranger, a friend's hit, their own");
        friend.at(20, 64, 0);
        hit(friend.player, foe);
        w.ticks(30);
        assertEquals(10, d.ammo().total(), "too far from the owner");
        friend.at(10, 64, 0);
        assertTrue(w.drones().orders().flipProtect(w.drones().player(owner.id), d, Option.TRUSTED));
        hit(friend.player, foe);
        w.ticks(30);
        assertEquals(10, d.ammo().total(), "switched off");
    }

    @Test
    void anOwnerWhoIsHitMakesItTurnBack() {
        hit(friend.player, foe);
        w.ticks(2);
        hit(owner.player, foe);
        w.ticks(30);
        assertTrue(shielded(owner));
        assertFalse(shielded(friend));
    }

    @Test
    void anOwnerTheLastShieldMissedNeedNotWaitButOnlyOnce() {
        hit(friend.player, foe);
        w.ticks(30);
        assertTrue(shielded(friend));
        hit(owner.player, foe);
        w.ticks(30);
        assertTrue(shielded(owner));
        assertEquals(8, d.ammo().total());
        w.ticks(110);
        assertFalse(shielded(owner));
        hit(owner.player, foe);
        w.ticks(30);
        assertEquals(8, d.ammo().total(), "now it rests");
    }

    @Test
    void anOwnerItCoveredWaitsLikeEveryoneElse() {
        hit(owner.player, foe);
        w.ticks(110);
        hit(owner.player, foe);
        w.ticks(30);
        assertEquals(9, d.ammo().total());
    }

    @Test
    void withAnotherOrderTheOwnerIsNobodySpecial() {
        assertTrue(w.drones().orders().setShieldPriority(w.drones().player(owner.id), d, Priority.FIRST));
        hit(friend.player, foe);
        w.ticks(2);
        hit(owner.player, foe);
        w.ticks(30);
        assertTrue(shielded(friend));
        assertFalse(shielded(owner));
        hit(owner.player, foe);
        w.ticks(30);
        assertEquals(9, d.ammo().total(), "no interrupting either");
    }

    @Test
    void theMostHurtGoesFirstWhenChosen() {
        assertTrue(w.drones().orders().setShieldPriority(w.drones().player(owner.id), d, Priority.HURT));
        friend.health = 5;
        hit(owner.player, foe);
        hit(friend.player, foe);
        w.ticks(30);
        assertTrue(shielded(friend));
    }

    @Test
    void lockedOntoSomebodyItStaysWithThemAndShieldsThemAgainWhenTheyAreHit() {
        assertEquals("controller.shielding", w.drones().control().lock(owner.player, foe).key(), "even a monster");
        assertEquals("controller.recalled", w.drones().control().recall(owner.player).key());
        assertEquals("controller.shielding", w.drones().control().lock(owner.player, other.player).key(), "even a stranger");
        w.ticks(40);
        assertTrue(shielded(other), "one at once");
        assertEquals(9, d.ammo().total());
        w.ticks(320);
        assertFalse(shielded(other));
        assertEquals(9, d.ammo().total(), "no other until they are hit");
        assertTrue(out.body().location().distance(other.location) < 4, "it stays with them");
        hit(friend.player, foe);
        w.ticks(5);
        assertEquals(9, d.ammo().total(), "it is there for them alone");
        hit(other.player, foe);
        w.ticks(5);
        assertTrue(shielded(other));
        assertEquals(8, d.ammo().total());
    }

    @Test
    void aParkedDroneStaysAndOnlyShieldsWhereItIs() {
        w.drones().park(owner.player);
        Location was = out.body().location();
        hit(friend.player, foe);
        w.ticks(30);
        assertEquals(10, d.ammo().total());
        hit(owner.player, foe);
        w.ticks(5);
        assertTrue(shielded(owner));
        assertEquals(0, was.distance(out.body().location()), 1e-9);
    }

    @Test
    void aHitOnAShieldIsSeenOnTheSideItComesFrom() {
        hit(friend.player, foe);
        w.ticks(30);
        assertTrue(w.platform.visuals.barriers.isEmpty(), "the hit that called it isn't");
        hit(friend.player, foe);
        hit(friend.player, foe);
        var seen = w.platform.visuals.barriers.get(friend.id);
        assertEquals(1, seen.size(), "not twice at once");
        assertTrue(seen.getFirst().getZ() > 0.4, "towards the zombie: " + seen.getFirst());
        assertTrue(seen.getFirst().getDirection().getZ() > 0.99);
    }

    @Test
    void withoutAmmoItStays() {
        w.drones().unlock(friend.player, "shield_generator");
        ActiveDrone empty = w.summon(friend, "shield_generator");
        w.drones().deactivate(owner.player);
        hit(friend.player, foe);
        w.ticks(30);
        assertFalse(shielded(friend));
        assertEquals(0, empty.drone().ammo().total());
    }

    @Test
    void aBlockedHitCallsNobody() {
        EntityDamageByEntityEvent e = mock(EntityDamageByEntityEvent.class);
        when(e.getEntity()).thenReturn(owner.player);
        when(e.getDamager()).thenReturn(foe);
        when(e.getFinalDamage()).thenReturn(0.0);
        new DroneListener(w.drones(), null).onFriendHurt(e);
        w.ticks(5);
        assertEquals(10, d.ammo().total());
    }
}
