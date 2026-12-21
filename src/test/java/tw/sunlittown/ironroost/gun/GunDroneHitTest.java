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
 * G07 (left by the G02 review): guns can shoot Ironroost's drones down. A bullet or a blast that reaches a drone body
 * counts as one hit on the drone, through the drones' own hit counting (hit damage, cooldown, PvP where the drone is),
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
    void aBulletCountsAsOneHitOnTheDrone() {
        assertTrue(s.w.port().alsoHit.test(stand), "bullets on a real server reach drone bodies");
        shootAtDrone();
        GunFiring.HitReport h = lastHitOnDrone();
        assertNull(h.refusal(), "counted");
        assertEquals(1, drone.damageTaken(), "the drone type's hit damage, as for any hit");
        assertTrue(s.hits().stream().noneMatch(x -> x.target() == stand), "never damage dealt to the armour stand");
        GunHitEvent e = s.w.platform.events(GunHitEvent.class).getLast();
        assertEquals("drone", e.zone());
        s.ticks(2);
        shootAtDrone();
        assertEquals("not-counted", lastHitOnDrone().refusal(), "the drone's hit cooldown");
        assertEquals(1, drone.damageTaken());
    }

    @Test
    void theOwnersOwnBulletsDontCount() {
        s.w.hold(bob, "aim", 0);
        Location at = body.location();
        s.w.port().boxes.put(body.id, new BoundingBox(at.getX() - 0.3, at.getY(), at.getZ() - 0.3, at.getX() + 0.3,
                at.getY() + 0.6, at.getZ() + 0.3));
        Vector eye = bob.player.getLocation().toVector().add(new Vector(0, 1.62, 0));
        Vector to = at.toVector().add(new Vector(0, 0.3, 0)).subtract(eye);
        s.w.port().look(bob.player, (float) Math.toDegrees(Math.atan2(-to.getX(), to.getZ())),
                (float) Math.toDegrees(-Math.asin(to.getY() / to.length())));
        s.w.guns().input(bob.player, GunTrigger.Key.RIGHT_CLICK);
        assertEquals("own-drone", lastHitOnDrone().refusal());
        assertEquals(0, drone.damageTaken());
    }

    @Test
    void aFriendsBulletsDontCountWithFriendlyFireOff() {
        s.w.core.drones().player(bob.id).friends().put(s.ann.id, "Ann");
        shootAtDrone();
        assertEquals("friend", lastHitOnDrone().refusal(), "Bob trusts Ann");
        assertEquals(0, drone.damageTaken());
    }

    @Test
    void aDroneOfSomeoneTheShooterTrustsIsSparedToo() {
        s.w.core.drones().player(s.ann.id).friends().put(bob.id, "Bob");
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
        assertEquals(1, drone.damageTaken());
        assertTrue(s.hits().stream().noneMatch(x -> x.target() == stand), "no damage dealt to the armour stand");
    }
}
