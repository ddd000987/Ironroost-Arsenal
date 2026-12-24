package tw.sunlittown.ironroost.drone;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Skeleton;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Hits on drone bodies on a real server: the body is an invulnerable armour stand, which gets no damage event from a
 * survival player or an arrow, so hits come from the attack and projectile events (independent review of M07).
 */
class DroneHitEventsTest {

    private static org.bukkit.event.player.PlayerInteractAtEntityEvent rightClick(Mocks.TestPlayer p, org.bukkit.entity.Entity body,
                                                                                  org.bukkit.inventory.EquipmentSlot hand) {
        return new org.bukkit.event.player.PlayerInteractAtEntityEvent(p.player, body, new org.bukkit.util.Vector(), hand);
    }

    /** The server sends only the "at" event for a click on an armour stand once that one is cancelled. */
    @Test
    void aRightClickOnOnesOwnDroneOpensItsMenu(@TempDir Path folder) {
        DroneWorld w = new DroneWorld(folder);
        Mocks.TestPlayer owner = w.join("Owner");
        Mocks.TestPlayer other = w.join("Other");
        w.unlock(owner);
        w.summon(owner);
        ArmorStand body = mock(ArmorStand.class);
        java.util.UUID id = w.platform.bodies.spawned.getLast().id;
        when(body.getUniqueId()).thenReturn(id);
        boolean[] gun = {true};
        DroneListener listener = new DroneListener(w.drones(), null, () -> false, p -> gun[0]);
        var main = org.bukkit.inventory.EquipmentSlot.HAND;
        var shot = rightClick(owner, body, main);
        listener.onClickAtEntity(shot);
        assertTrue(shot.isCancelled());
        assertNull(w.platform.openMenus.get(owner.player), "with a gun it is a shot");
        gun[0] = false;
        listener.onClickAtEntity(rightClick(owner, body, org.bukkit.inventory.EquipmentSlot.OFF_HAND));
        assertNull(w.platform.openMenus.get(owner.player), "one click, one hand");
        listener.onClickAtEntity(rightClick(other, body, main));
        assertNull(w.platform.openMenus.get(other.player), "not somebody else's");
        listener.onClickAtEntity(rightClick(owner, body, main));
        assertEquals("drone", w.platform.openMenus.get(owner.player).page());
    }

    @TempDir
    Path dir;

    /** The armour stand of a body, as the server hands it to events. */
    private static ArmorStand standOf(FakePlatform.FakeBody body) {
        ArmorStand stand = mock(ArmorStand.class);
        UUID id = body.id;
        when(stand.getUniqueId()).thenReturn(id);
        return stand;
    }

    private static Arrow arrowFrom(Object shooter) {
        Arrow arrow = mock(Arrow.class);
        when(arrow.getShooter()).thenReturn((org.bukkit.projectiles.ProjectileSource) shooter);
        return arrow;
    }

    @Test
    void aSurvivalPlayersSwingAndArrowReachTheInvulnerableBodyThroughTheEventsTheServerStillSends() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Mocks.TestPlayer enemy = w.join("Enemy");
        Drone d = w.unlock(p);
        ActiveDrone a = w.summon(p);
        FakePlatform.FakeBody body = (FakePlatform.FakeBody) a.body();
        ArmorStand stand = standOf(body);
        DroneListener listener = new DroneListener(w.drones(), null);

        // the owner's own swing: cancelled (no swing at the stand) but no damage
        PrePlayerAttackEntityEvent own = new PrePlayerAttackEntityEvent(p.player, stand, true);
        listener.onAttack(own);
        assertTrue(own.isCancelled());
        assertEquals(0, d.damageTaken());

        // another player's swing counts once
        PrePlayerAttackEntityEvent swing = new PrePlayerAttackEntityEvent(enemy.player, stand, true);
        listener.onAttack(swing);
        assertTrue(swing.isCancelled());
        assertEquals(1, d.damageTaken());

        // after the cooldown, their arrow counts too and is used up
        w.ticks(10);
        Arrow arrow = arrowFrom(enemy.player);
        ProjectileHitEvent hit = new ProjectileHitEvent(arrow, stand, null, null);
        listener.onProjectileHit(hit);
        assertTrue(hit.isCancelled());
        verify(arrow).remove();
        assertEquals(2, d.damageTaken());

        // a projectile no player shot (a skeleton's) is left to the server; a swing at another entity is not ours
        w.ticks(10);
        Arrow mobArrow = arrowFrom(mock(Skeleton.class));
        ProjectileHitEvent mobHit = new ProjectileHitEvent(mobArrow, stand, null, null);
        listener.onProjectileHit(mobHit);
        assertFalse(mobHit.isCancelled());
        verify(mobArrow, never()).remove();
        ArmorStand other = mock(ArmorStand.class);
        when(other.getUniqueId()).thenReturn(UUID.randomUUID());
        PrePlayerAttackEntityEvent elsewhere = new PrePlayerAttackEntityEvent(enemy.player, other, true);
        listener.onAttack(elsewhere);
        assertFalse(elsewhere.isCancelled());
        assertEquals(2, d.damageTaken());
        w.core.stop();
    }

    /**
     * R3: a hit Ironroost-Arsenal deals in a player's name (a grenade that lands after they switched to the controller) is not
     * a left click with the controller; only the player's own melee swing is.
     */
    @Test
    void aGunHitThatLandsWhileTheShooterHoldsTheControllerIsNotAControllerClick() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        w.unlock(p);
        w.summon(p);
        w.platform.giveController(p.player, false);
        boolean[] pluginHit = {true};
        DroneListener listener = new DroneListener(w.drones(), null, () -> pluginHit[0], who -> false);
        org.bukkit.entity.Zombie victim = mock(org.bukkit.entity.Zombie.class);
        when(victim.getUniqueId()).thenReturn(UUID.randomUUID());
        org.bukkit.damage.DamageSource source = mock(org.bukkit.damage.DamageSource.class);

        var blast = new org.bukkit.event.entity.EntityDamageByEntityEvent(p.player, victim,
                org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_EXPLOSION, source, 8);
        listener.onDamage(blast);
        assertFalse(blast.isCancelled(), "the grenade's damage lands");

        var stab = new org.bukkit.event.entity.EntityDamageByEntityEvent(p.player, victim,
                org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK, source, 8);
        listener.onDamage(stab);
        assertFalse(stab.isCancelled(), "a plugin hit with player_attack (a knife) is not a click either");

        pluginHit[0] = false;
        var swing = new org.bukkit.event.entity.EntityDamageByEntityEvent(p.player, victim,
                org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK, source, 1);
        listener.onDamage(swing);
        assertTrue(swing.isCancelled(), "the player's own swing with the controller picks the mob");

        var late = new org.bukkit.event.entity.EntityDamageByEntityEvent(p.player, victim,
                org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_EXPLOSION, source, 8);
        listener.onDamage(late);
        assertFalse(late.isCancelled(), "an explosion is never a swing");
        w.core.stop();
    }
}
