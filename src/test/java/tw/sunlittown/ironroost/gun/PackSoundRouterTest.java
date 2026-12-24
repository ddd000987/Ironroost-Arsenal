package tw.sunlittown.ironroost.gun;

import org.bukkit.Location;
import org.bukkit.event.player.PlayerResourcePackStatusEvent.Status;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.ironroost.gun.pack.GunPackService;
import tw.sunlittown.ironroost.gun.pack.PackSoundRouter;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** {@link PackSoundRouter}: each player hears the pack's sound or the vanilla one, never both. */
class PackSoundRouterTest {

    @TempDir
    Path dir;

    private final List<IronroostCore> started = new ArrayList<>();

    private static final String URL = "https://files.example.com/Ironroost-Arsenal-pack.zip";
    private static final PackSoundRouter.Cue VANILLA = new PackSoundRouter.Cue("minecraft:entity.arrow.shoot", 0.8f, 1.4f);
    private static final PackSoundRouter.Cue PACKED = new PackSoundRouter.Cue("ironroost:unit.burst.shoot", 0.8f, 1.0f);

    @AfterEach
    void stopCores() {
        Throwable failure = null;
        for (int i = started.size() - 1; i >= 0; i--) {
            try {
                started.get(i).stop();
            } catch (Throwable t) {
                if (failure == null) {
                    failure = t;
                } else {
                    failure.addSuppressed(t);
                }
            }
        }
        started.clear();
        if (failure instanceof RuntimeException e) {
            throw e;
        }
        if (failure instanceof Error e) {
            throw e;
        }
    }

    private GunWorld start(String... resourcePack) {
        GunWorld w = PackWorld.start(dir, resourcePack);
        started.add(w.core);
        return w;
    }

    @Test
    void onlyConfirmedLoadedListenersHearThePackAndNobodyHearsBoth() {
        GunWorld w = start("delivery: url", "url: " + URL, "send-delay-ticks: 0");
        Mocks.TestPlayer loaded = PackWorld.join(w, "Loaded", null);
        Mocks.TestPlayer declined = PackWorld.join(w, "Declined", null);
        Mocks.TestPlayer pending = PackWorld.join(w, "Pending", null);
        w.tick();

        w.guns().pack().statusChanged(loaded.player, GunPackService.PACK_ID, Status.SUCCESSFULLY_LOADED);
        w.guns().pack().statusChanged(declined.player, GunPackService.PACK_ID, Status.DECLINED);
        // pending stays SENT (not confirmed loaded)

        Location at = new Location(Mocks.WORLD, 0, 64, 0);
        w.platform.visuals.sounds.clear();
        w.guns().soundRouter().play(at, VANILLA, PACKED);

        assertEquals(List.of(), w.platform.visuals.sounds, "per-listener delivery must not also play world sound");
        verify(loaded.player).playSound(at, PACKED.name(), PACKED.volume(), PACKED.pitch());
        verify(loaded.player, never()).playSound(any(Location.class), eq(VANILLA.name()), anyFloat(), anyFloat());
        verify(declined.player).playSound(at, VANILLA.name(), VANILLA.volume(), VANILLA.pitch());
        verify(declined.player, never()).playSound(any(Location.class), eq(PACKED.name()), anyFloat(), anyFloat());
        verify(pending.player).playSound(at, VANILLA.name(), VANILLA.volume(), VANILLA.pitch());
        verify(pending.player, never()).playSound(any(Location.class), eq(PACKED.name()), anyFloat(), anyFloat());
    }

    @Test
    void assumeLoadedUsesPackCue() {
        GunWorld w = start("delivery: none", "assume-loaded: true");
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        Location at = new Location(Mocks.WORLD, 0, 64, 0);
        w.platform.visuals.sounds.clear();

        w.guns().soundRouter().play(at, VANILLA, PACKED);

        assertEquals(List.of(), w.platform.visuals.sounds);
        verify(ann.player).playSound(at, PACKED.name(), PACKED.volume(), PACKED.pitch());
    }

    @Test
    void playRespectsHearingRange() {
        GunWorld w = start("delivery: url", "url: " + URL, "send-delay-ticks: 0");
        Mocks.TestPlayer near = PackWorld.join(w, "Near", null);
        Mocks.TestPlayer far = PackWorld.join(w, "Far", null);
        when(far.player.getLocation()).thenReturn(new Location(Mocks.WORLD, 50, 64, 0));
        w.tick();

        w.guns().pack().statusChanged(near.player, GunPackService.PACK_ID, Status.SUCCESSFULLY_LOADED);
        w.guns().pack().statusChanged(far.player, GunPackService.PACK_ID, Status.SUCCESSFULLY_LOADED);

        Location at = new Location(Mocks.WORLD, 0, 64, 0);
        w.guns().soundRouter().play(at, VANILLA, PACKED);

        verify(near.player).playSound(at, PACKED.name(), PACKED.volume(), PACKED.pitch());
        verify(far.player, never()).playSound(any(Location.class), anyString(), anyFloat(), anyFloat());
    }

    @Test
    void playPrivateRoutesPerListener() {
        GunWorld w = start("delivery: url", "url: " + URL, "send-delay-ticks: 0");
        Mocks.TestPlayer loaded = PackWorld.join(w, "Loaded", null);
        Mocks.TestPlayer declined = PackWorld.join(w, "Declined", null);
        w.tick();

        w.guns().pack().statusChanged(loaded.player, GunPackService.PACK_ID, Status.SUCCESSFULLY_LOADED);
        w.guns().pack().statusChanged(declined.player, GunPackService.PACK_ID, Status.DECLINED);

        w.guns().soundRouter().playPrivate(loaded.player, GunHitFeedback.VANILLA_HIT, GunHitFeedback.PACK_HIT);
        w.guns().soundRouter().playPrivate(declined.player, GunHitFeedback.VANILLA_HIT, GunHitFeedback.PACK_HIT);

        verify(loaded.player).playSound(loaded.player.getLocation(), GunHitFeedback.PACK_HIT.name(),
                GunHitFeedback.PACK_HIT.volume(), GunHitFeedback.PACK_HIT.pitch());
        verify(declined.player).playSound(declined.player.getLocation(), GunHitFeedback.VANILLA_HIT.name(),
                GunHitFeedback.VANILLA_HIT.volume(), GunHitFeedback.VANILLA_HIT.pitch());
        assertEquals(List.of(), w.platform.visuals.sounds);
    }
}
