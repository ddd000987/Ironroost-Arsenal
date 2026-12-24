package tw.sunlittown.ironroost.drone;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Skeleton;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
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
        DroneListener listener = new DroneListener(w.drones(), null, p -> gun[0]);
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

    private static EntityDamageByEntityEvent damage(org.bukkit.entity.Entity by, ArmorStand body, double amount) {
        EntityDamageByEntityEvent e = mock(EntityDamageByEntityEvent.class);
        when(e.getDamager()).thenReturn(by);
        when(e.getEntity()).thenReturn(body);
        when(e.getDamage()).thenReturn(amount);
        when(e.getDamageSource()).thenReturn(mock(org.bukkit.damage.DamageSource.class));
        return e;
    }

    @Test
    void whatHitsABodyCountsByItsDamageAndNeverHurtsTheStand() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Mocks.TestPlayer enemy = w.join("Enemy");
        Drone d = w.unlock(p);
        ActiveDrone a = w.summon(p);
        ArmorStand stand = standOf((FakePlatform.FakeBody) a.body());
        DroneListener listener = new DroneListener(w.drones(), null);

        // the owner's own swing never gets as far as the damage
        PrePlayerAttackEntityEvent own = new PrePlayerAttackEntityEvent(p.player, stand, true);
        listener.onAttack(own);
        assertTrue(own.isCancelled());
        PrePlayerAttackEntityEvent swing = new PrePlayerAttackEntityEvent(enemy.player, stand, true);
        listener.onAttack(swing);
        assertFalse(swing.isCancelled());
        var hit = damage(enemy.player, stand, 7);
        listener.onDamage(hit);
        verify(hit).setCancelled(true);
        assertEquals(7, d.damageTaken());

        w.ticks(10);
        Arrow arrow = arrowFrom(enemy.player);
        listener.onDamage(damage(arrow, stand, 6));
        verify(arrow).remove();
        assertEquals(13, d.damageTaken());

        w.ticks(10);
        Skeleton skeleton = Mocks.mob(Skeleton.class, org.bukkit.entity.EntityType.SKELETON, 5, 64, 0, 20);
        Arrow mobArrow = arrowFrom(skeleton);
        ProjectileHitEvent flies = new ProjectileHitEvent(mobArrow, stand, null, null);
        listener.onProjectileHit(flies);
        assertFalse(flies.isCancelled());
        listener.onDamage(damage(mobArrow, stand, 4));
        assertEquals(17, d.damageTaken());

        // the owner's arrow flies past; so does a mob's where mobs are to leave drones alone
        ProjectileHitEvent past = new ProjectileHitEvent(arrowFrom(p.player), stand, null, null);
        listener.onProjectileHit(past);
        assertTrue(past.isCancelled());
        w.edit("config.yml", "  mobs: neutral", "  mobs: ignore");
        ProjectileHitEvent ignored = new ProjectileHitEvent(mobArrow, stand, null, null);
        listener.onProjectileHit(ignored);
        assertTrue(ignored.isCancelled());
        assertEquals(17, d.damageTaken());
        w.core.stop();
    }

    /** A left click on somebody with the controller locks the drone onto them instead of hitting them. */
    @Test
    void aSwingWithTheControllerPicksWhoeverItHits() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        w.unlock(p);
        ActiveDrone a = w.summon(p);
        org.bukkit.entity.Zombie victim = w.zombie(6, 64, 0);
        DroneListener listener = new DroneListener(w.drones(), null);
        var bare = new io.papermc.paper.event.player.PrePlayerAttackEntityEvent(p.player, victim, true);
        listener.onControllerHit(bare);
        assertFalse(bare.isCancelled(), "without the controller it is a hit");
        w.platform.giveController(p.player, false);
        var swing = new io.papermc.paper.event.player.PrePlayerAttackEntityEvent(p.player, victim, true);
        listener.onControllerHit(swing);
        assertTrue(swing.isCancelled());
        assertEquals(victim, a.chosen());
        w.core.stop();
    }
}
