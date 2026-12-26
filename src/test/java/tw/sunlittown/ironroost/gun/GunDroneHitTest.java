package tw.sunlittown.ironroost.gun;

import org.bukkit.Location;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.api.event.GunHitEvent;
import tw.sunlittown.ironroost.drone.ActiveDrone;
import tw.sunlittown.ironroost.drone.Drone;
import tw.sunlittown.ironroost.drone.DronesCore;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

/**
 * Guns can shoot Ironroost-Arsenal's drones down. A bullet or a blast that reaches a drone body
 * counts as a hit on the drone (every bullet, for a share of its damage; blasts outside the hit cooldown),
 * never on the shooter's own drone and, with friendly fire off, never on a friend's.
 */
class GunDroneHitTest {

    @TempDir
    Path dir;

    ShotWorld s;
    Mocks.TestPlayer bob;
    Drone drone;
    FakePlatform.FakeBody body;
    LivingEntity stand;

    @BeforeEach
    void setUp() {
        s = new ShotWorld(dir);
        bob = s.w.join("Bob");
        bob.location = new Location(Mocks.WORLD, 0, 64, 12);
        DronesCore drones = s.w.core.drones();
        assertTrue(drones.unlock(bob.player, "machine_gun").ok());
        drone = drones.player(bob.id).drone("machine_gun");
        assertTrue(drones.summon(bob.player, "machine_gun").ok());
        ActiveDrone a = drones.activeOf(bob.player);
        body = (FakePlatform.FakeBody) a.body();
        // what the server would have: the body is an armour stand in the world, with the body's id and place
        stand = Mocks.mob(ArmorStand.class, EntityType.ARMOR_STAND, 0, 0, 0, 20);
        when(stand.getUniqueId()).thenReturn(body.id);
        when(stand.getLocation()).thenAnswer(i -> body.location());
        when(stand.getName()).thenReturn("drone");
        s.w.port().entities.add(stand);
        s.hold("aim");
    }

    /** Ann aims at the body where it is now (its hit box set around it) and fires. */
    void shootAtDrone() {
        Location at = body.location();
        s.w.port().boxes.put(body.id, new BoundingBox(at.getX() - 0.3, at.getY(), at.getZ() - 0.3, at.getX() + 0.3,
                at.getY() + 0.6, at.getZ() + 0.3));
        Vector eye = s.ann.player.getLocation().toVector().add(new Vector(0, 1.62, 0));
        Vector to = at.toVector().add(new Vector(0, 0.3, 0)).subtract(eye);
        float yaw = (float) Math.toDegrees(Math.atan2(-to.getX(), to.getZ()));
        float pitch = (float) Math.toDegrees(-Math.asin(to.getY() / to.length()));
        s.w.port().look(s.ann.player, yaw, pitch);
        s.pull();
    }

    GunFiring.HitReport lastHitOnDrone() {
        return s.w.guns().firing().recentHits().stream().filter(h -> h.target() == stand).reduce((a, b) -> b)
                .orElseThrow(() -> new AssertionError("the bullet never reached the drone"));
    }

    @Test
    void everyBulletCountsForAShareOfItsDamage() {
        assertTrue(s.w.port().alsoHit.test(stand), "bullets on a real server reach drone bodies");
        shootAtDrone();
        GunFiring.HitReport h = lastHitOnDrone();
        assertNull(h.refusal(), "counted");
        assertEquals(3.5, drone.damageTaken(), 1e-9, "drones.bullet-damage of what the bullet does");
        assertTrue(s.hits().stream().noneMatch(x -> x.target() == stand), "never damage dealt to the armour stand");
        GunHitEvent e = s.w.platform.events(GunHitEvent.class).getLast();
        assertEquals("drone", e.zone());
        s.ticks(2);
        shootAtDrone();
        assertNull(lastHitOnDrone().refusal());
        assertEquals(7, drone.damageTaken(), 1e-9, "no hit cooldown for bullets");
    }

    @Test
    void aRocketsDirectHitAndItsBlastBothCountInFullButNotTwoBlasts() {
        Location at = body.location();
        GunType rocket = s.w.type("rocket-launcher");
        var spec = rocket.part(tw.sunlittown.ironroost.gun.explode.ExplosionSpec.class);
        var shot = new GunFiring.Shot(s.ann.id, "rocket-launcher", rocket.part(tw.sunlittown.ironroost.gun.damage.DamageSpec.class),
                at.getWorld(), s.ann.location.toVector());
        s.w.guns().firing().land(shot, tw.sunlittown.ironroost.gun.projectile.BulletHit.entity(at.toVector(), 5, stand,
                new BoundingBox(0, 0, 0, 1, 1, 1)), 5, new Vector(0, 0, 1));
        assertEquals(20, drone.damageTaken(), 1e-9);
        Vector beside = at.toVector().add(new Vector(1, 0, 0));
        s.w.guns().explosions().explode(shot, spec, at.getWorld(), beside);
        double both = drone.damageTaken();
        assertTrue(both > 20, "the blast too: " + both);
        int events = s.w.platform.events(GunHitEvent.class).size();
        s.w.guns().explosions().explode(shot, spec, at.getWorld(), beside);
        assertEquals(both, drone.damageTaken(), 1e-9, "the drone's hit cooldown");
        assertEquals(events, s.w.platform.events(GunHitEvent.class).size(),
                "no GunHitEvent for a hit the drone doesn't count");
    }

    @Test
    void theOwnersOwnBulletsFlyThroughTheirDrone() {
        // review: the drone flies beside its owner, so it must not take the owner's bullets meant for what is behind it
        s.w.hold(bob, "aim", 0);
        Location at = body.location();
        s.w.port().boxes.put(body.id, new BoundingBox(at.getX() - 0.3, at.getY(), at.getZ() - 0.3, at.getX() + 0.3,
                at.getY() + 0.6, at.getZ() + 0.3));
        Vector eye = bob.player.getLocation().toVector().add(new Vector(0, 1.62, 0));
        Vector to = at.toVector().add(new Vector(0, 0.3, 0)).subtract(eye);
        Vector behind = eye.clone().add(to.clone().multiply(3));
        LivingEntity zombie = s.zombie(behind.getX(), behind.getY() - 0.9, behind.getZ());
        s.w.port().look(bob.player, (float) Math.toDegrees(Math.atan2(-to.getX(), to.getZ())),
                (float) Math.toDegrees(-Math.asin(to.getY() / to.length())));
        s.w.guns().keys().input(bob.player, GunTrigger.Key.RIGHT_CLICK);
        assertTrue(s.w.guns().firing().recentHits().stream().noneMatch(h -> h.target() == stand),
                "the owner's bullet doesn't stop at their own drone");
        assertTrue(s.w.guns().firing().recentHits().stream().anyMatch(h -> h.target() == zombie),
                "it goes on to what the owner aimed at");
        assertEquals(0, drone.damageTaken());
        assertTrue(s.w.port().passThrough.test(stand, bob.id), "on a real server too");
        assertFalse(s.w.port().passThrough.test(stand, s.ann.id), "other players' bullets still reach it");
    }

    @Test
    void theOwnersOwnBlastDoesntCount() {
        Location at = body.location();
        GunType rocket = s.w.type("rocket-launcher");
        GunExplosions.Report r = s.w.guns().explosions().explode(new GunFiring.Shot(bob.id, "rocket-launcher",
                        rocket.part(tw.sunlittown.ironroost.gun.damage.DamageSpec.class), at.getWorld(), at.toVector()),
                rocket.part(tw.sunlittown.ironroost.gun.explode.ExplosionSpec.class), at.getWorld(),
                at.toVector().add(new Vector(1, 0, 0)));
        GunExplosions.Hurt h = r.hurt().stream().filter(x -> x.target() == stand).findFirst().orElseThrow();
        assertEquals("own-drone", h.refusal());
        assertEquals(0, drone.damageTaken());
    }

    @Test
    void aFlashbangKnocksNoDroneDown() {
        // review: a blast with no damage (only effects) counted as one hit on every drone it reached
        Location at = body.location();
        GunType flash = s.w.type("flashbang");
        GunExplosions.Report r = s.w.guns().explosions().explode(new GunFiring.Shot(s.ann.id, "flashbang",
                        flash.part(tw.sunlittown.ironroost.gun.damage.DamageSpec.class), at.getWorld(), at.toVector()),
                flash.part(tw.sunlittown.ironroost.gun.explode.ExplosionSpec.class), at.getWorld(),
                at.toVector().add(new Vector(1, 0, 0)));
        GunExplosions.Hurt h = r.hurt().stream().filter(x -> x.target() == stand).findFirst().orElseThrow();
        assertEquals("no-damage", h.refusal());
        assertEquals(0, drone.damageTaken());
        assertTrue(s.w.platform.events(GunHitEvent.class).isEmpty(), "and no hit event for it");
    }

    /** A flash one block from the drone, thrown by this player. */
    private void flash(Mocks.TestPlayer by) {
        Location at = body.location();
        GunType flash = s.w.type("flashbang");
        s.w.guns().explosions().explode(new GunFiring.Shot(by.id, "flashbang",
                        flash.part(tw.sunlittown.ironroost.gun.damage.DamageSpec.class), at.getWorld(), at.toVector()),
                flash.part(tw.sunlittown.ironroost.gun.explode.ExplosionSpec.class), at.getWorld(),
                at.toVector().add(new Vector(1, 0, 0)));
    }

    /** A zombie the drone goes for, with rounds to do it. */
    private LivingEntity prey() {
        drone.ammo().load(java.util.List.of(new tw.sunlittown.ironroost.ammo.AmmoAccount.Entry("rifle-round", 200, true)));
        Location at = body.location();
        LivingEntity zombie = s.zombie(at.getX(), 64, at.getZ() + 4);
        s.w.platform.entities.add(zombie);
        return zombie;
    }

    private tw.sunlittown.ironroost.target.LockState lock() {
        DronesCore drones = s.w.core.drones();
        return drones.runtimes().get(drone.id(), s.w.core.clock().now()).lock();
    }

    @Test
    void aFlashbangMakesAnEnemysDroneLoseItsTargetForAWhile() {
        LivingEntity zombie = prey();
        s.ticks(60);
        assertTrue(lock().holds(zombie), "it is after the zombie");

        flash(bob);
        assertTrue(lock().holds(zombie), "its owner's own flash does nothing to it");
        flash(s.ann);
        assertTrue(lock().isEmpty());
        s.ticks(60);
        assertTrue(lock().isEmpty(), "still dazed after 3 seconds");
        s.ticks(80);
        assertTrue(lock().holds(zombie), "it finds it again");
    }

    @Test
    void aFlashbangSparesAFriendsDrone() {
        LivingEntity zombie = prey();
        s.ticks(60);
        s.w.core.turrets().trust().add(bob.id, s.ann.id, "Ann");
        flash(s.ann);
        assertTrue(lock().holds(zombie));
    }

    @Test
    void aFriendsBulletsDontCountWithFriendlyFireOff() {
        s.w.core.turrets().trust().add(bob.id, s.ann.id, "Ann");
        shootAtDrone();
        assertEquals("friend", lastHitOnDrone().refusal(), "Bob trusts Ann");
        assertEquals(0, drone.damageTaken());
    }

    @Test
    void aDroneOfSomeoneTheShooterTrustsIsSparedToo() {
        s.w.core.turrets().trust().add(s.ann.id, bob.id, "Bob");
        shootAtDrone();
        assertEquals("friend", lastHitOnDrone().refusal(), "Ann trusts Bob");
        assertEquals(0, drone.damageTaken());
    }

    @Test
    void whereNobodyMayFightDronesCantBeShotDown() {
        s.w.platform.noPvpWorlds.add("world");
        shootAtDrone();
        assertNotNull(lastHitOnDrone().refusal());
        assertEquals(0, drone.damageTaken());
    }

    @Test
    void anotherPluginCanCancelTheHit() {
        s.w.platform.eventListeners.add(e -> {
            if (e instanceof GunHitEvent h && "drone".equals(h.zone())) {
                h.setCancelled(true);
            }
        });
        shootAtDrone();
        assertEquals("cancelled", lastHitOnDrone().refusal());
        assertEquals(0, drone.damageTaken());
    }

    @Test
    void aBlastThatReachesTheDroneCountsAsAHit() {
        Location at = body.location();
        GunType grenade = s.w.type("rocket-launcher");
        GunExplosions.Report r = s.w.guns().explosions().explode(new GunFiring.Shot(s.ann.id, "rocket-launcher",
                        grenade.part(tw.sunlittown.ironroost.gun.damage.DamageSpec.class), at.getWorld(), at.toVector()),
                grenade.part(tw.sunlittown.ironroost.gun.explode.ExplosionSpec.class), at.getWorld(),
                at.toVector().add(new Vector(1, 0, 0)));
        GunExplosions.Hurt h = r.hurt().stream().filter(x -> x.target() == stand).findFirst().orElseThrow();
        assertNull(h.refusal());
        assertTrue(drone.damageTaken() > 1, "what the blast does there: " + drone.damageTaken());
        assertTrue(s.hits().stream().noneMatch(x -> x.target() == stand), "no damage dealt to the armour stand");
    }
}
