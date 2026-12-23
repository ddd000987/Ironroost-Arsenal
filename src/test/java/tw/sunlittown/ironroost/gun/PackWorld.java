package tw.sunlittown.ironroost.gun;

import net.kyori.adventure.resource.ResourcePackRequest;
import org.mockito.ArgumentCaptor;
import tw.sunlittown.turrets.testkit.Mocks;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.mockito.Mockito.*;

/** A {@link GunWorld} with the bundled guns and a {@code guns.resource-pack} section written before it starts. */
final class PackWorld {

    /** The rare vanilla events the bundled units play; {@code mirror_move} is only there for an owner's own units. */
    static java.util.TreeSet<String> bundledFallbacks() {
        java.util.TreeSet<String> rare = new java.util.TreeSet<>(tw.sunlittown.ironroost.gun.pack.PackBuilder.RARE_FALLBACKS);
        rare.remove("minecraft:entity.illusioner.mirror_move");
        return rare;
    }

    static GunWorld start(Path dir, String... resourcePack) {
        return start(dir, false, resourcePack);
    }

    static GunWorld start(Path dir, boolean opensPorts, String... resourcePack) {
        StringBuilder sb = new StringBuilder("config-version: 1\nguns:\n  resource-pack:\n");
        for (String line : resourcePack) {
            sb.append("    ").append(line).append('\n');
        }
        try {
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("config.yml"), sb.toString());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (opensPorts) {
            OPEN_PORTS.set(true);
        }
        try {
            return new GunWorld(dir, List.of(), true);
        } finally {
            OPEN_PORTS.remove();
        }
    }

    /** Read by GunWorld's platform before the core starts (a self-host test lets the web server listen). */
    static final ThreadLocal<Boolean> OPEN_PORTS = new ThreadLocal<>();

    static Mocks.TestPlayer join(GunWorld w, String name, String joinedWith) {
        Mocks.TestPlayer p = Mocks.player(w.platform, name);
        if (joinedWith != null) {
            when(p.player.getVirtualHost()).thenReturn(InetSocketAddress.createUnresolved(joinedWith, 25565));
        }
        w.core.playerJoined(p.id);
        w.guns().playerJoined(p.player);
        return p;
    }

    /** The resource pack requests sent to this player so far. */
    static List<ResourcePackRequest> sent(Mocks.TestPlayer p) {
        ArgumentCaptor<ResourcePackRequest> c = ArgumentCaptor.forClass(ResourcePackRequest.class);
        verify(p.player, atLeast(0)).sendResourcePacks(c.capture());
        return c.getAllValues();
    }
}
