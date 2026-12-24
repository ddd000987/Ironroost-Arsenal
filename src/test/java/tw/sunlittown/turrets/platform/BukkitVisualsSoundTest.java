package tw.sunlittown.turrets.platform;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.Test;

import java.util.logging.Logger;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.matches;
import static org.mockito.Mockito.*;

/** A sound named wrongly in a config file must not stop a turret or drone from being destroyed. */
class BukkitVisualsSoundTest {

    @Test
    void aNameTheServerCannotReadIsNotPlayedAndNothingIsThrown() {
        JavaPlugin plugin = mock(JavaPlugin.class);
        when(plugin.namespace()).thenReturn("ironroost");
        when(plugin.getName()).thenReturn("Ironroost-Arsenal");
        when(plugin.getLogger()).thenReturn(Logger.getLogger("test"));
        World world = mock(World.class);
        // as the server: it reads the name as a key and throws on anything else
        doThrow(new IllegalArgumentException("Non [a-z0-9/._-] character"))
                .when(world).playSound(any(Location.class), matches("(?s).*[^a-z0-9_.:/-].*"), anyFloat(), anyFloat());
        BukkitVisuals visuals = new BukkitVisuals(plugin);
        Location at = new Location(world, 0, 64, 0);

        for (String bad : new String[]{"ENTITY_GENERIC_EXPLODE", "block anvil land", "a:b:c", "", "  "}) {
            visuals.sound(at, bad, 1f, 1f);
            visuals.blast(at, 1.5, new Visuals.BlastStyle("none", 0, bad, 1f, 1f));
        }
        visuals.sound(at, null, 1f, 1f);
        verify(world, never()).playSound(any(Location.class), anyString(), anyFloat(), anyFloat());

        visuals.sound(at, "minecraft:entity.generic.explode", 1f, 1f);
        visuals.blast(at, 1.5, new Visuals.BlastStyle("none", 0, "entity.generic.explode", 1f, 1f));
        verify(world).playSound(at, "minecraft:entity.generic.explode", 1f, 1f);
        verify(world).playSound(at, "entity.generic.explode", 1f, 1f);
    }
}
