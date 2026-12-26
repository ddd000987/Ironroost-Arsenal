package tw.sunlittown.ironroost.gun;

import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Interaction;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.gun.projectile.BulletHit;
import tw.sunlittown.turrets.TurretsCore;
import tw.sunlittown.turrets.health.Towers;
import tw.sunlittown.turrets.listener.CombatListener;
import tw.sunlittown.turrets.listener.TowerShots;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.*;

/** The upper half of a large turret has no block, but is hit like one. */
class TurretTowerTest {

    private static final Vector SOUTH = new Vector(0, 0, 1);

    @TempDir
    Path dir;

    /** Bob's turret of a bundled type, with only its own block in the bullets' world. */
    static Turret turret(BlastWorld b, Mocks.TestPlayer owner, String id, int y) {
        var type = b.w.core.turrets().types().get(id);
        assertNotNull(type, id);
        BlockPos pos = new BlockPos("world", 0, y, 10);
        b.w.platform.putBlock(pos, type.block());
        b.w.port().stone(0, y, 10);
        Turret t = b.w.core.turrets().service().place(owner.player, type, pos);
        assertNotNull(t);
        return t;
    }

    static double taken(BlastWorld b, Turret t) {
        return b.w.core.turrets().health().damageTaken(t);
    }

    @Test
    void aBulletHitsTheUpperHalfAsItHitsTheBlock() {
        BlastWorld b = new BlastWorld(dir, List.of());
        Turret t = turret(b, b.w.join("Bob"), "rapid", 64); // Ann's eyes are at 65.6, above its block
        b.hold("rifle", 1);
        b.pull();
        b.ticks(2);
        assertTrue(taken(b, t) > 0);
    }

    @Test
    void theOwnersBulletsDoNoHarmThereEither() {
        BlastWorld b = new BlastWorld(dir, List.of());
        Turret t = turret(b, b.ann, "rapid", 64);
        b.hold("rifle", 1);
        b.pull();
        b.ticks(2);
        assertEquals(0, taken(b, t));
    }

    @Test
    void theBoxStandsOnTheBlockAndIsLargerForTheAntiAirTurret() {
        BlastWorld b = new BlastWorld(dir, List.of());
        Turret t = turret(b, b.ann, "rapid", 64);
        TurretsCore core = b.w.core.turrets();
        var world = b.guns().bulletWorld();
        World w = Mocks.WORLD;
        BulletHit hit = world.traceBlocks(w, new Vector(0.5, 65.6, 0), SOUTH, 50);
        assertEquals(t.pos(), hit.turret());
        assertEquals(10, hit.along(), 1e-6);
        assertEquals(new Vector(0, 0, -1), hit.face());
        assertFalse(hit.isEntity());
        assertNull(world.traceBlocks(w, new Vector(0.5, 65.6, 0), SOUTH, 9.9), "too short");
        assertNull(world.traceBlocks(w, new Vector(0.5, 66.2, 0), SOUTH, 50), "over it");
        assertNull(world.traceBlocks(w, new Vector(1.1, 65.6, 0), SOUTH, 50), "past it");
        assertNull(world.traceBlocks(w, new Vector(0.5, 65.6, 10.5), SOUTH, 50), "from inside it");
        assertNull(core.towers().hit("other", new Vector(0.5, 65.6, 0), SOUTH, 50));

        BlastWorld c = new BlastWorld(dir.resolve("air"), List.of());
        turret(c, c.ann, "anti_air", 64);
        assertNotNull(c.guns().bulletWorld().traceBlocks(w, new Vector(1.1, 66.4, 0), SOUTH, 50));
    }

    @Test
    void aBlockInFrontTakesTheBulletFirst() {
        BlastWorld b = new BlastWorld(dir, List.of());
        turret(b, b.ann, "rapid", 64);
        b.w.port().stone(0, 65, 5);
        assertNull(b.guns().bulletWorld().traceBlocks(Mocks.WORLD, new Vector(0.5, 65.6, 0), SOUTH, 50).turret());
    }

    @Test
    void aSmallTurretHasNoUpperHalf() {
        BlastWorld b = new BlastWorld(dir, List.of());
        Turret t = GunTurretInteractionTest.turret(b, b.ann, 0, 64, 10);
        assertNull(b.w.core.turrets().towers().box(t));
    }

    @Test
    void aBlastCountsFromTheNearerHalf() {
        BlastWorld b = new BlastWorld(dir, List.of());
        Turret t = turret(b, b.ann, "rapid", 64);
        Towers towers = b.w.core.turrets().towers();
        assertEquals(0.5, towers.distance(t, 0.5, 66.05, 10.5), 1e-6);
        assertEquals(1, towers.distance(t, 0.5, 63.5, 10.5), 1e-6);
    }

    @Test
    void anArrowIsMadeToHitTheUpperHalf() {
        BlastWorld b = new BlastWorld(dir, List.of());
        Mocks.TestPlayer bob = b.w.join("Bob");
        Turret t = turret(b, bob, "rapid", 64);
        TurretsCore core = b.w.core.turrets();
        Interaction upper = mock(Interaction.class);
        b.w.platform.visuals.upperHalves.put(upper, t.id());
        World w = mock(World.class);
        when(w.getName()).thenReturn("world");
        TowerShots shots = new TowerShots(core);

        Arrow arrow = arrow(shots, w, 5, b);
        shots.tick();
        verify(arrow, never()).hitEntity(any(), any()); // still three blocks short of it
        when(arrow.getLocation()).thenReturn(new Location(w, 0.5, 65.5, 8));
        shots.tick();
        verify(arrow).hitEntity(upper, new Vector(0.5, 65.5, 10));
        shots.tick();
        verify(arrow, times(1)).hitEntity(any(), any());

        ProjectileHitEvent e = mock(ProjectileHitEvent.class);
        when(e.getEntity()).thenReturn(arrow);
        when(e.getHitEntity()).thenReturn(upper);
        new CombatListener(core).onShot(e);
        assertTrue(taken(b, t) > 0);

        when(w.rayTraceBlocks(any(Location.class), any(Vector.class), anyDouble(), any(FluidCollisionMode.class), anyBoolean()))
                .thenReturn(mock(RayTraceResult.class));
        Arrow behindWall = arrow(shots, w, 8, b);
        shots.tick();
        verify(behindWall, never()).hitEntity(any(), any());
    }

    private static Arrow arrow(TowerShots shots, World w, double z, BlastWorld b) {
        Arrow a = mock(Arrow.class);
        when(a.isValid()).thenReturn(true);
        when(a.getLocation()).thenReturn(new Location(w, 0.5, 65.5, z));
        when(a.getVelocity()).thenReturn(new Vector(0, 0, 3));
        when(a.getDamage()).thenReturn(2.0);
        when(a.getShooter()).thenReturn(b.ann.player);
        ProjectileLaunchEvent e = mock(ProjectileLaunchEvent.class);
        when(e.getEntity()).thenReturn(a);
        shots.onLaunch(e);
        return a;
    }
}
