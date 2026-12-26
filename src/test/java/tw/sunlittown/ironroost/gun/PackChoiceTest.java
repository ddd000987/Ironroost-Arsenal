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
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Players who install the pack themselves ({@code delivery: none}) say so once: asked with their first gun in hand, or
 * in the settings menu. What they said is saved, and decides whose sounds they hear.
 */
class PackChoiceTest {

    @TempDir
    Path dir;

    private final List<IronroostCore> started = new ArrayList<>();

    private static final String URL = "https://files.example.com/Ironroost-Arsenal-pack.zip";
    private static final PackSoundRouter.Cue UNIT_VANILLA = new PackSoundRouter.Cue("minecraft:entity.arrow.shoot", 0.8f, 1.4f);
    private static final PackSoundRouter.Cue UNIT_PACKED = new PackSoundRouter.Cue("ironroost:unit.burst.shoot", 0.8f, 1.0f);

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
        return startIn(dir, resourcePack);
    }

    private GunWorld startIn(Path root, String... resourcePack) {
        GunWorld w = PackWorld.start(root, resourcePack);
        started.add(w.core);
        return w;
    }

    private static void rejoin(GunWorld w, Mocks.TestPlayer p) {
        w.guns().playerLeft(p.player);
        w.core.playerLeft(p.id);
        w.core.playerJoined(p.id);
        w.guns().playerJoined(p.player);
    }

    private static long asked(Mocks.TestPlayer p) {
        return p.messages.stream().filter(m -> m.contains("Do you have the weapon resource pack")).count();
    }

    @Test
    void theAnswerIsStillThereAfterRejoiningAndRestarting() {
        GunWorld w = start("delivery: none");
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        assertFalse(w.guns().pack().usesPackSounds(ann.id));

        w.guns().pack().answered(ann.player, true);
        assertTrue(ann.lastMessage().contains("resource pack installed"), ann.lastMessage());
        assertTrue(w.guns().pack().usesPackSounds(ann.id));
        rejoin(w, ann);
        assertTrue(w.guns().pack().usesPackSounds(ann.id));

        w.core.stop();
        w.core.start();
        w.core.playerJoined(ann.id);
        w.guns().playerJoined(ann.player);
        assertTrue(w.guns().pack().usesPackSounds(ann.id));
    }

    @Test
    void aPlayerIsAskedOnceWithTheirFirstGunInHand() {
        GunWorld w = start("delivery: none");
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        w.ticks(20);
        assertEquals(0, asked(ann), "not before they hold a gun");
        w.hold(ann, "rifle", 0);
        w.ticks(20);
        assertEquals(1, asked(ann), ann.messages.toString());
        assertTrue(ann.messages.stream().anyMatch(m -> m.contains("[Installed]") && m.contains("[Not installed]")), ann.messages.toString());
        rejoin(w, ann);
        w.hold(ann, "rifle", 0);
        w.ticks(20);
        assertEquals(1, asked(ann), "never again, even unanswered");
        assertFalse(w.guns().pack().usesPackSounds(ann.id), "no answer: as assume-loaded says");
    }

    @Test
    void nobodyIsAskedWhatTheServerKnowsOrTheySaidAlready() {
        for (String[] config : new String[][] {{"delivery: none", "assume-loaded: true"}, {"delivery: url", "url: " + URL},
                {"delivery: none", "enabled: false"}}) {
            GunWorld w = startIn(dir.resolve(config[1].replaceAll("\\W", "")), config);
            Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
            w.hold(ann, "rifle", 0);
            w.ticks(20);
            assertEquals(0, asked(ann), config[0] + " " + config[1]);
        }
        GunWorld w = start("delivery: none");
        Mocks.TestPlayer bob = PackWorld.join(w, "Bob", null);
        w.guns().pack().answered(bob.player, false);
        w.hold(bob, "rifle", 0);
        w.ticks(20);
        assertEquals(0, asked(bob));
    }

    @Test
    void eachPlayerHearsGunsUnitsAndHitsTheirOwnWayAndNobodyHearsBoth() {
        GunWorld w = start("delivery: none");
        Mocks.TestPlayer has = PackWorld.join(w, "Has", null);
        Mocks.TestPlayer plain = PackWorld.join(w, "Plain", null);
        w.guns().pack().answered(has.player, true);

        w.hold(has, "rifle", 0);
        w.platform.visuals.sounds.clear();
        w.guns().keys().input(has.player, GunTrigger.Key.RIGHT_CLICK);
        assertEquals(List.of(), w.platform.visuals.sounds);
        only(has, "ironroost:gun.rifle.shoot", "minecraft:entity.zombie.attack_iron_door");
        only(plain, "minecraft:entity.zombie.attack_iron_door", "ironroost:gun.rifle.shoot");

        w.guns().soundRouter().play(new Location(Mocks.WORLD, 0, 64, 0), UNIT_VANILLA, UNIT_PACKED);
        only(has, UNIT_PACKED.name(), UNIT_VANILLA.name());
        only(plain, UNIT_VANILLA.name(), UNIT_PACKED.name());

        w.guns().soundRouter().playPrivate(has.player, GunHitFeedback.VANILLA_HIT, GunHitFeedback.PACK_HIT);
        w.guns().soundRouter().playPrivate(plain.player, GunHitFeedback.VANILLA_HIT, GunHitFeedback.PACK_HIT);
        only(has, GunHitFeedback.PACK_HIT.name(), GunHitFeedback.VANILLA_HIT.name());
        only(plain, GunHitFeedback.VANILLA_HIT.name(), GunHitFeedback.PACK_HIT.name());
    }

    private static void only(Mocks.TestPlayer p, String heard, String notHeard) {
        verify(p.player, times(1)).playSound(any(Location.class), eq(heard), anyFloat(), anyFloat());
        verify(p.player, never()).playSound(any(Location.class), eq(notHeard), anyFloat(), anyFloat());
    }

    @Test
    void whatAPlayerSaidWinsOverAssumeLoaded() {
        GunWorld w = start("delivery: none", "assume-loaded: true");
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        Mocks.TestPlayer bob = PackWorld.join(w, "Bob", null);
        w.guns().pack().answered(ann.player, false);
        assertFalse(w.guns().pack().usesPackSounds(ann.id));
        assertTrue(w.guns().pack().usesPackSounds(bob.id));
    }

    @Test
    void aPackTheServerSendsIsNotThePlayersToAnswerFor() {
        GunWorld w = start("delivery: url", "url: " + URL, "send-delay-ticks: 0");
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        w.tick();
        assertFalse(w.guns().pack().choose(ann.id, true));
        assertFalse(w.guns().pack().usesPackSounds(ann.id));
        w.guns().pack().statusChanged(ann.player, UUID.randomUUID(), Status.SUCCESSFULLY_LOADED);
        assertFalse(w.guns().pack().usesPackSounds(ann.id), "another pack");
        w.guns().pack().statusChanged(ann.player, GunPackService.PACK_ID, Status.SUCCESSFULLY_LOADED);
        assertTrue(w.guns().pack().usesPackSounds(ann.id));
    }

    @Test
    void anAnswerBeforeTheirDataIsHereIsNotSavedAndSaysSo() {
        GunWorld w = start("delivery: none");
        Mocks.TestPlayer ann = Mocks.player(w.platform, "Ann");
        w.guns().pack().answered(ann.player, true);
        assertTrue(ann.lastMessage().contains("still loading"), ann.lastMessage());
        assertFalse(w.guns().pack().usesPackSounds(ann.id));
    }

    @Test
    void thereIsNoCommandForItAnyMore() {
        GunWorld w = start("delivery: none");
        GunCommand cmd = new GunCommand(w.guns());
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        Mocks.TestPlayer admin = Mocks.admin(w.platform, "Ada").with(GunCommand.PERM_PACK);
        assertEquals(List.of(), cmd.onTabComplete(ann.player, new String[] {""}));
        assertEquals(List.of(), cmd.onTabComplete(ann.player, new String[] {"pack", ""}));
        assertEquals(List.of("status", "rebuild"), cmd.onTabComplete(admin.player, new String[] {"pack", ""}));
        cmd.onCommand(ann.player, null, "ars gun", new String[] {"pack", "manual", "on"});
        assertTrue(ann.lastMessage().contains("permission"), ann.lastMessage());
        assertFalse(w.guns().pack().usesPackSounds(ann.id));
    }

    @Test
    void theServersPackComesWhenTheModsOwnNoLongerCoversIt() {
        GunWorld w = start("delivery: url", "url: https://example.com/pack.zip", "send-delay-ticks: 0");
        Mocks.TestPlayer p = w.join("Modded");
        var pack = w.guns().pack();
        assertTrue(pack.companionJoined(p.player, "modern", pack.built().sha1Hex()));
        w.ticks(2);
        assertEquals(tw.sunlittown.ironroost.gun.pack.PackState.LOADED, pack.state(p.id));
        assertFalse(pack.companionJoined(p.player, "vanilla", "0000"));
        w.ticks(2);
        assertEquals(tw.sunlittown.ironroost.gun.pack.PackState.SENT, pack.state(p.id));
    }
}
