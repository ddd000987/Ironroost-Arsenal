package tw.sunlittown.turrets.platform;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

/** Who is sent a particle that is seen from far away. */
class FarParticlesTest {

    private final World world = mock(World.class);

    private Player at(double x) {
        Player p = mock(Player.class);
        when(p.getLocation()).thenReturn(new Location(world, x, 64, 0.5));
        return p;
    }

    @Test
    void theServerShowsItNearbyAndOnlyThoseFartherOffGetTheirOwn() {
        Player near = at(31.5), justOutside = at(32.5), far = at(200.5), tooFar = at(300.5);
        when(world.getPlayers()).thenReturn(List.of(near, justOutside, far, tooFar));
        Location blast = new Location(world, 0.5, 64.5, 0.5);
        FarParticles.show(world, Particle.EXPLOSION, blast, 2, 1, 0.5, 1, 0, null, FarParticles.FAR);
        verify(world).spawnParticle(Particle.EXPLOSION, blast, 2, 1, 0.5, 1, 0);
        for (Player p : List.of(justOutside, far)) {
            verify(p).spawnParticle(Particle.EXPLOSION, blast, 2, 1, 0.5, 1, 0, (Object) null, true);
        }
        for (Player p : List.of(near, tooFar)) {
            verify(p, never()).spawnParticle(any(Particle.class), any(Location.class), anyInt(), anyDouble(), anyDouble(),
                    anyDouble(), anyDouble(), any(), anyBoolean());
        }
    }
}
