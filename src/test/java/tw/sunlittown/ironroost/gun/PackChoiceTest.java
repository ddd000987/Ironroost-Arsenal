package tw.sunlittown.ironroost.gun;

import org.bukkit.Location;
import org.bukkit.event.player.PlayerResourcePackStatusEvent.Status;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.ironroost.gun.pack.GunPackService;
import tw.sunlittown.ironroost.gun.pack.PackSoundRouter;
import tw.sunlittown.ironroost.gun.pack.PackState;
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

    private static void loaded(GunWorld w, Mocks.TestPlayer p) {
        w.guns().pack().statusChanged(p.player, GunPackService.PACK_ID, Status.SUCCESSFULLY_LOADED);
    }

    @Test
    void aPlayerSwitchesTheServersPackOffForTheirOwnAndOnAgain() {
        GunWorld w = start("delivery: url", "url: " + URL, "send-delay-ticks: 0");
        var pack = w.guns().pack();
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        Mocks.TestPlayer bob = PackWorld.join(w, "Bob", null);
        w.tick();
        loaded(w, ann);
        assertEquals(1, PackWorld.sent(ann).size());

        pack.useServerPack(ann.player, false);
        verify(ann.player).removeResourcePacks(GunPackService.PACK_ID);
        verify(bob.player, never()).removeResourcePacks(any(UUID.class));
        assertTrue(ann.lastMessage().contains("is off"), ann.lastMessage());
        pack.statusChanged(ann.player, GunPackService.PACK_ID, Status.DISCARDED); // the client's answer to it
        assertEquals(PackState.NOT_SENT, pack.state(ann.id));
        assertTrue(pack.usesPackSounds(ann.id), "their own pack has the sounds");

        rejoin(w, ann);
        w.core.turrets().reload();
        w.ticks(5);
        assertEquals(1, PackWorld.sent(ann).size(), "not after a rejoin or a reload either");
        assertTrue(pack.ownPack(ann.id));

        pack.useServerPack(ann.player, true);
        w.tick();
        assertEquals(2, PackWorld.sent(ann).size());
        assertFalse(pack.ownPack(ann.id));
        assertFalse(pack.usesPackSounds(ann.id), "not loaded yet");
        rejoin(w, ann);
        w.tick();
        assertEquals(3, PackWorld.sent(ann).size(), "that is saved too");
    }

    @Test
    void switchingItOffBeforeItIsSentSendsNothing() {
        GunWorld w = start("delivery: url", "url: " + URL, "send-delay-ticks: 20");
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        w.guns().pack().useServerPack(ann.player, false);
        w.ticks(30);
        assertEquals(List.of(), PackWorld.sent(ann));
        verify(ann.player, never()).removeResourcePacks(any(UUID.class));
    }

    @Test
    void whoDeclinesIsToldOnceHowToHearAPackOfTheirOwn() {
        GunWorld w = start("delivery: url", "url: " + URL, "send-delay-ticks: 0");
        var pack = w.guns().pack();
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        Mocks.TestPlayer bob = PackWorld.join(w, "Bob", null);
        w.tick();
        for (int i = 0; i < 2; i++) {
            pack.statusChanged(ann.player, GunPackService.PACK_ID, Status.DECLINED);
        }
        pack.statusChanged(bob.player, GunPackService.PACK_ID, Status.FAILED_DOWNLOAD);
        assertEquals(1, ann.messages.stream().filter(m -> m.contains("pack of your own")).count(), ann.messages.toString());
        assertTrue(bob.messages.stream().noneMatch(m -> m.contains("pack of your own")), bob.messages.toString());
        assertFalse(pack.usesPackSounds(ann.id));

        pack.useServerPack(ann.player, false);
        assertTrue(pack.usesPackSounds(ann.id));
        verify(ann.player, never()).removeResourcePacks(any(UUID.class));
    }

    @Test
    void aRequiredPackCantBeSwitchedOff() {
        GunWorld w = start("delivery: url", "url: " + URL, "send-delay-ticks: 0");
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        var pack = w.guns().pack();
        pack.useServerPack(ann.player, false);
        assertTrue(pack.ownPack(ann.id));

        reload(w, "required: false", "required: true");
        w.tick();
        assertEquals(1, PackWorld.sent(ann).size(), "what they said before doesn't count now");
        assertFalse(pack.maySwitchOff(ann.id));
        assertFalse(pack.ownPack(ann.id));
        pack.useServerPack(ann.player, false);
        verify(ann.player, never()).removeResourcePacks(any(UUID.class));

        reload(w, "required: true", "required: false");
        verify(ann.player).removeResourcePacks(GunPackService.PACK_ID);
        assertTrue(pack.ownPack(ann.id));
    }

    @Test
    void whoUsesTheirOwnPackHasOneWhereNothingIsSentToo() {
        GunWorld w = start("delivery: url", "url: " + URL);
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        w.guns().pack().useServerPack(ann.player, false);
        reload(w, "delivery: url", "delivery: none");
        assertTrue(w.guns().pack().usesPackSounds(ann.id));
        assertFalse(w.guns().pack().maySwitchOff(ann.id));
    }

    private void reload(GunWorld w, String was, String is) {
        try {
            Path config = dir.resolve("config.yml");
            String text = java.nio.file.Files.readString(config);
            assertTrue(text.contains(was), text);
            java.nio.file.Files.writeString(config, text.replace(was, is));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        w.core.turrets().reload();
    }

    @Test
    void thePackWaitsAWhileForThePlayersData() {
        GunWorld w = start("delivery: url", "url: " + URL, "send-delay-ticks: 0");
        Mocks.TestPlayer ann = Mocks.player(w.platform, "Ann");
        w.guns().playerJoined(ann.player);
        w.ticks(50);
        assertEquals(List.of(), PackWorld.sent(ann), "they may have switched it off");
        w.guns().pack().useServerPack(ann.player, false);
        assertTrue(ann.lastMessage().contains("still loading"), ann.lastMessage());
        w.ticks(60);
        assertEquals(1, PackWorld.sent(ann).size(), "sent when their data doesn't come");
    }

    @Test
    void thePackWaitsForTheModToSayHello() {
        GunWorld w = start("delivery: url", "url: " + URL, "send-delay-ticks: 0");
        var pack = w.guns().pack();
        Mocks.TestPlayer plain = PackWorld.join(w, "Plain", null);
        Mocks.TestPlayer modded = PackWorld.join(w, "Modded", null);
        when(modded.player.getClientBrandName()).thenReturn("fabric");
        Mocks.TestPlayer other = PackWorld.join(w, "Other", null); // Fabric without the mod
        when(other.player.getClientBrandName()).thenReturn("Fabric (Velocity)");
        Mocks.TestPlayer old = PackWorld.join(w, "Old", null); // names the channel, but is never understood
        when(old.player.getListeningPluginChannels()).thenReturn(
                java.util.Set.of(tw.sunlittown.ironroost.companion.CompanionProtocol.CHANNEL));
        w.tick();
        assertEquals(1, PackWorld.sent(plain).size(), "a plain game doesn't wait");
        w.ticks(40);
        assertTrue(pack.companionJoined(modded.player, "vanilla", pack.built().sha1Hex()));
        w.ticks(100);
        assertEquals(List.of(), PackWorld.sent(modded), "never sent, so never taken back");
        verify(modded.player, never()).removeResourcePacks(any(UUID.class));
        assertEquals(1, PackWorld.sent(other).size(), "sent once no mod turned up");
        assertEquals(1, PackWorld.sent(old).size());

        pack.companionJoined(modded.player, "", "");
        w.ticks(2);
        assertEquals(1, PackWorld.sent(modded).size(), "the mod was switched off: at once");
    }

    @Test
    void theModsOtherStyleTakesTheServersPackOff() {
        GunWorld w = start("delivery: url", "url: " + URL, "send-delay-ticks: 0");
        var pack = w.guns().pack();
        assertEquals("vanilla", pack.settings().theme());
        Mocks.TestPlayer p = PackWorld.join(w, "Modded", null);
        assertFalse(pack.companionJoined(p.player, "vanilla", "0000"));
        w.tick();
        loaded(w, p);
        assertTrue(pack.maySwitchOff(p.id));
        String modern = sha1(dir.resolve("resourcepack").resolve(tw.sunlittown.ironroost.gun.pack.PackBuilder.zipName("modern")));
        assertTrue(pack.companionJoined(p.player, "modern", modern));
        verify(p.player).removeResourcePacks(GunPackService.PACK_ID);
        pack.statusChanged(p.player, GunPackService.PACK_ID, Status.DISCARDED);
        assertEquals(PackState.LOADED, pack.state(p.id));
        assertFalse(pack.maySwitchOff(p.id), "the server's pack isn't on");
        assertTrue(pack.companionJoined(p.player, "modern", modern));
        verify(p.player, times(1)).removeResourcePacks(any(UUID.class));
        w.ticks(5);
        assertEquals(1, PackWorld.sent(p).size());
    }

    private static String sha1(Path file) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-1")
                    .digest(java.nio.file.Files.readAllBytes(file)));
        } catch (java.io.IOException | java.security.NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }
}
