package tw.sunlittown.ironroost.gun;

import org.bukkit.entity.Creeper;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Warden;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.ExplosionPrimeEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.gun.explode.ExplosionSpec;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** What a flashbang does to mobs, and the light it gives. */
class MobDazeTest {

    @TempDir
    Path dir;

    private static void flash(BlastWorld b) {
        b.hold("flashbang", 1);
        b.w.port().look(b.ann.player, 0, 90);
        b.pull();
        b.untilBlast(60);
    }

    private static boolean targets(BlastWorld b, LivingEntity mob) {
        EntityTargetEvent e = mock(EntityTargetEvent.class);
        when(e.getEntity()).thenReturn(mob);
        when(e.getTarget()).thenReturn(b.ann.player);
        b.guns().daze().onTarget(e);
        try {
            verify(e, never()).setCancelled(true);
            return true;
        } catch (org.mockito.exceptions.base.MockitoAssertionError cancelled) {
            return false;
        }
    }

    private static boolean strikes(BlastWorld b, LivingEntity mob, DamageCause cause) {
        EntityDamageByEntityEvent e = mock(EntityDamageByEntityEvent.class);
        when(e.getDamager()).thenReturn(mob);
        when(e.getCause()).thenReturn(cause);
        b.guns().daze().onHit(e);
        return mockingDetails(e).getInvocations().stream().noneMatch(i -> i.getMethod().getName().equals("setCancelled"));
    }

    @Test
    void aFlashedMobStandsStillForgetsItsTargetAndHurtsNobodyUntilItWearsOff() {
        BlastWorld b = new BlastWorld(dir, List.of());
        LivingEntity near = b.zombie(0, 64, 2), far = b.zombie(0, 64, 6), hidden = b.zombie(0, 64, -6);
        b.stoneWall(-3);
        flash(b);
        assertTrue(b.w.port().held.contains((Mob) near) && b.w.port().held.contains((Mob) far));
        assertFalse(b.w.port().held.contains((Mob) hidden), "behind the wall the flash isn't seen");
        verify((Mob) near).setTarget(null);
        assertFalse(targets(b, near));
        assertTrue(targets(b, hidden));
        assertFalse(strikes(b, near, DamageCause.ENTITY_ATTACK));
        assertTrue(strikes(b, near, DamageCause.THORNS));
        assertTrue(strikes(b, hidden, DamageCause.ENTITY_ATTACK));

        ProjectileLaunchEvent shot = mock(ProjectileLaunchEvent.class);
        Projectile arrow = mock(Projectile.class);
        when(arrow.getShooter()).thenReturn((Mob) near);
        when(shot.getEntity()).thenReturn(arrow);
        b.guns().daze().onShoot(shot);
        verify(shot).setCancelled(true);

        int nearTicks = 0, farTicks = 0;
        for (int i = 1; i <= 100; i++) {
            b.w.tick();
            nearTicks += b.w.port().held.contains((Mob) near) ? 1 : 0;
            farTicks += b.w.port().held.contains((Mob) far) ? 1 : 0;
        }
        assertTrue(farTicks > 0 && farTicks < nearTicks && nearTicks < 100, farTicks + " < " + nearTicks);
        assertTrue(b.w.port().held.isEmpty());
        assertTrue(targets(b, near), "itself again");
    }

    /** What Bob gets from a flash at Ann's feet, standing {@code z} blocks away and looking along {@code yaw}. */
    private List<String> bob(BlastWorld b, double z, float yaw) {
        Mocks.TestPlayer bob = b.w.join("Bob");
        bob.location = new org.bukkit.Location(Mocks.WORLD, 0, 64, z);
        b.w.port().entities.add(bob.player);
        b.w.port().look(bob.player, yaw, 0);
        flash(b);
        return b.w.port().effects.stream().filter(s -> s.startsWith("Bob ")).map(s -> s.split(" ")[1].replace("minecraft:", ""))
                .sorted().toList();
    }

    @Test
    void nearAndLookingAtItAPlayerGetsEverything() {
        assertEquals(List.of("blindness", "nausea", "slowness"), bob(new BlastWorld(dir, List.of()), 6, 180));
    }

    @Test
    void nearButTurnedAwayAPlayerIsNotBlinded() {
        assertEquals(List.of("nausea", "slowness"), bob(new BlastWorld(dir, List.of()), 6, 0));
    }

    @Test
    void farAwayAPlayerWhoSeesItIsOnlyBlinded() {
        assertEquals(List.of("blindness"), bob(new BlastWorld(dir, List.of()), 20, 180));
    }

    @Test
    void farAwayAndTurnedOrTooFarNothingHappens() {
        assertEquals(List.of(), bob(new BlastWorld(dir.resolve("a"), List.of()), 20, 0));
        assertEquals(List.of(), bob(new BlastWorld(dir.resolve("b"), List.of()), 27, 180));
    }

    @Test
    void aWallHelpsAgainstAllOfIt() {
        BlastWorld b = new BlastWorld(dir, List.of());
        b.stoneWall(3);
        assertEquals(List.of(), bob(b, 6, 180));
    }

    @Test
    void theGameLooksThroughGlassAndBarsButNotLeaves() {
        for (String m : List.of("GLASS", "TINTED_GLASS", "RED_STAINED_GLASS", "WHITE_STAINED_GLASS_PANE", "IRON_BARS", "COPPER_GRATE")) {
            assertTrue(BukkitExplosions.seeThrough(m), m);
        }
        for (String m : List.of("STONE", "OAK_LEAVES", "OAK_FENCE", "ICE")) {
            assertFalse(BukkitExplosions.seeThrough(m), m);
        }
    }

    @Test
    void bossesFeelNothing() {
        BlastWorld b = new BlastWorld(dir, List.of());
        LivingEntity warden = Mocks.mob(Warden.class, EntityType.WARDEN, 0, 64, 2, 500);
        b.w.port().entities.add(warden);
        flash(b);
        assertTrue(b.w.port().held.isEmpty());
        assertTrue(b.w.port().effects.isEmpty(), b.w.port().effects.toString());
        verify((Mob) warden, never()).setTarget(any());
        assertEquals(java.util.Set.of("ENDER_DRAGON", "WITHER", "WARDEN"),
                GunExplosions.explosion(b.w.type("flashbang")).daze().immune());
    }

    @Test
    void aDazedCreeperDoesNotGoOffAndASecondFlashOnlyMakesItLonger() {
        BlastWorld b = new BlastWorld(dir, List.of());
        Creeper creeper = (Creeper) Mocks.mob(Creeper.class, EntityType.CREEPER, 0, 64, 2, 20);
        b.guns().daze().daze(creeper, 40);
        b.guns().daze().daze(creeper, 10);
        b.ticks(20);
        assertEquals(List.of(creeper), b.w.port().held, "held once, for the longer time");
        ExplosionPrimeEvent prime = mock(ExplosionPrimeEvent.class);
        when(prime.getEntity()).thenReturn(creeper);
        b.guns().daze().onPrime(prime);
        verify(prime).setCancelled(true);
        b.ticks(20);
        assertTrue(b.w.port().held.isEmpty());
        b.guns().daze().daze(creeper, 40);
        b.guns().stop();
        assertTrue(b.w.port().held.isEmpty(), "let go when the plugin stops");
    }

    @Test
    void onlyTheFlashbangLightsUpWhatIsAroundAndAsBrightAsCanBe() {
        BlastWorld b = new BlastWorld(dir, List.of());
        ExplosionSpec flash = GunExplosions.explosion(b.w.type("flashbang"));
        ExplosionSpec grenade = GunExplosions.explosion(b.w.type("grenade"));
        assertEquals(15, flash.light());
        assertEquals(0, grenade.light());
        assertEquals(ExplosionSpec.Daze.NONE, grenade.daze());
        b.w.platform.visuals.lights.clear();
        flash(b);
        assertEquals(1, b.w.platform.visuals.lights.size());
        assertEquals(15, b.w.platform.visuals.lights.getFirst().size());
    }
}
