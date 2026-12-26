package tw.sunlittown.turrets.platform;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tw.sunlittown.turrets.combat.TargetSelector;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.type.TurretType;

import java.io.File;
import java.util.List;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** The machine guns' shots are streaks of light from the barrel to the target, for the players near the line. */
class TracerTest {

    private final org.bukkit.World world = mock(org.bukkit.World.class);
    private final Location barrel = new Location(world, 0, 65, 0);
    private BukkitPlatform platform;
    private Zombie target;

    @BeforeEach
    void setUp() {
        JavaPlugin plugin = mock(JavaPlugin.class);
        when(plugin.namespace()).thenReturn("ironroost");
        when(plugin.getName()).thenReturn("Ironroost-Arsenal");
        when(plugin.getLogger()).thenReturn(Logger.getLogger("test"));
        platform = new BukkitPlatform(plugin);
        target = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 0, 64, 15, 20);
    }

    private Player player(double x) {
        Player p = mock(Player.class);
        when(p.getLocation()).thenAnswer(i -> new Location(world, x, 64, 0));
        when(p.getWorld()).thenReturn(world);
        when(p.isOnline()).thenReturn(true);
        return p;
    }

    private static TurretType.Effects machineGun() {
        return TurretType.Effects.read(YamlConfiguration.loadConfiguration(
                new File("src/main/resources/weapons/machine_gun.yml")).getConfigurationSection("effects"));
    }

    @Test
    void theBundledMachineGunsDrawAStreakToTheTarget() {
        Player near = player(5);
        Player side = player(40);
        Player away = player(60);
        when(world.getPlayers()).thenReturn(List.of(near, side, away));
        platform.beam(machineGun(), "turrets/machine_gun", barrel, target, true);

        ArgumentCaptor<Location> from = ArgumentCaptor.forClass(Location.class);
        ArgumentCaptor<Particle.Trail> to = ArgumentCaptor.forClass(Particle.Trail.class);
        verify(near, times(Tracer.DOTS)).spawnParticle(eq(Particle.TRAIL), from.capture(), eq(1), eq(0.0), eq(0.0),
                eq(0.0), eq(0.0), to.capture(), eq(false));
        assertEquals(barrel, from.getAllValues().getFirst());
        Vector hit = TargetSelector.aimPoint(target).toVector();
        assertTrue(to.getAllValues().getLast().getTarget().toVector().distance(hit) < 1e-6);
        assertEquals(Color.fromRGB(Tracer.COLOR), to.getValue().getColor());
        assertEquals(Tracer.ticks(hit.distance(barrel.toVector())) + 1, to.getValue().getDuration());
        verify(side, times(Tracer.DOTS)).spawnParticle(eq(Particle.TRAIL), any(Location.class), eq(1), eq(0.0), eq(0.0),
                eq(0.0), eq(0.0), any(Particle.Trail.class), eq(true)); // starts farther off than a game shows by itself
        verify(away, never()).spawnParticle(any(Particle.class), any(Location.class), anyInt(), anyDouble(), anyDouble(),
                anyDouble(), anyDouble(), any(), anyBoolean());
        verify(world, never()).spawnParticle(any(Particle.class), any(Location.class), anyInt(), anyDouble(), anyDouble(),
                anyDouble(), anyDouble()); // no line of particles besides
    }

    @Test
    void aMissFliesBesideTheTarget() {
        Player near = player(5);
        when(world.getPlayers()).thenReturn(List.of(near));
        platform.beam(machineGun(), "drones/machine_gun.yml", barrel, target, false);
        ArgumentCaptor<Particle.Trail> to = ArgumentCaptor.forClass(Particle.Trail.class);
        verify(near, times(Tracer.DOTS)).spawnParticle(eq(Particle.TRAIL), any(Location.class), eq(1), eq(0.0), eq(0.0),
                eq(0.0), eq(0.0), to.capture(), eq(false));
        assertEquals(0.9, to.getAllValues().getLast().getTarget().toVector()
                .distance(TargetSelector.aimPoint(target).toVector()), 0.001);
    }

    @Test
    void otherWeaponsKeepTheirLineOfParticles() {
        Player near = player(5);
        when(world.getPlayers()).thenReturn(List.of(near));
        platform.beam(new TurretType.Effects("CRIT", 0.5, "", 1, 1, "", 1, 1), "drones/laser.yml", barrel, target, true);
        verify(world, atLeast(20)).spawnParticle(eq(Particle.CRIT), any(Location.class), eq(1), eq(0.0), eq(0.0), eq(0.0),
                eq(0.0));
        verify(near, never()).spawnParticle(any(Particle.class), any(Location.class), anyInt(), anyDouble(), anyDouble(),
                anyDouble(), anyDouble(), any(), anyBoolean()); // the server shows it to those nearby
    }
}
