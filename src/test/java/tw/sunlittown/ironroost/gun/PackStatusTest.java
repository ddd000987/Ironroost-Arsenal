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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * G04R: each player's answer to the pack is kept (with {@code sounds: per-player}; G05's {@code both} is in
 * {@code PackSoundsBothTest}); players who declined or failed fall back to vanilla sounds (and are
 * told once), players who loaded it hear the pack's sounds, and guns work the same either way.
 */
class PackStatusTest {

    @TempDir
    Path dir;

    private final List<IronroostCore> started = new ArrayList<>();

    static final String URL = "https://files.example.com/Ironroost-Arsenal-pack.zip";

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

    GunWorld world() {
        return start("delivery: url", "url: " + URL, "send-delay-ticks: 0", "sounds: per-player");
    }

    @Test
    void theClientsAnswersSetEachPlayersState() {
        GunWorld w = world();
        GunPackService pack = w.guns().pack();
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        w.tick();
        assertEquals(PackState.SENT, pack.state(ann.id));
        pack.statusChanged(ann.player, GunPackService.PACK_ID, Status.ACCEPTED);
        pack.statusChanged(ann.player, GunPackService.PACK_ID, Status.DOWNLOADED);
        assertEquals(PackState.SENT, pack.state(ann.id), "steps on the way change nothing");
        pack.statusChanged(ann.player, GunPackService.PACK_ID, Status.SUCCESSFULLY_LOADED);
        assertEquals(PackState.LOADED, pack.state(ann.id));
        assertTrue(pack.usesPackSounds(ann.id));
        for (Status s : List.of(Status.FAILED_DOWNLOAD, Status.INVALID_URL, Status.FAILED_RELOAD)) {
            pack.statusChanged(ann.player, GunPackService.PACK_ID, s);
            assertEquals(PackState.FAILED, pack.state(ann.id), s.name());
            assertFalse(pack.usesPackSounds(ann.id));
        }
        pack.statusChanged(ann.player, GunPackService.PACK_ID, Status.DISCARDED);
        assertEquals(PackState.DISCARDED, pack.state(ann.id));
        assertFalse(pack.usesPackSounds(ann.id));
    }

    @Test
    void answersAboutOtherPacksAreIgnored() {
        GunWorld w = world();
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        w.tick();
        w.guns().pack().statusChanged(ann.player, UUID.randomUUID(), Status.SUCCESSFULLY_LOADED);
        assertEquals(PackState.SENT, w.guns().pack().state(ann.id), "the server.properties pack loading says nothing about ours");
        w.guns().pack().statusChanged(ann.player, UUID.randomUUID(), Status.DECLINED);
        assertEquals(List.of(), ann.messages);
    }

    @Test
    void decliningTellsThePlayerOnceThatGunsLookPlain() {
        GunWorld w = world();
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        w.tick();
        ann.messages.clear();
        w.guns().pack().statusChanged(ann.player, GunPackService.PACK_ID, Status.DECLINED);
        w.guns().pack().statusChanged(ann.player, GunPackService.PACK_ID, Status.FAILED_DOWNLOAD);
        assertEquals(1, ann.messages.size(), ann.messages.toString());
        assertTrue(ann.messages.get(0).contains("plain items"), ann.messages.get(0));
        assertEquals(PackState.FAILED, w.guns().pack().state(ann.id));
        verify(ann.player, never()).kick(any());
        verify(ann.player, never()).kick();
    }

    @Test
    void leavingForgetsTheState() {
        GunWorld w = world();
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        w.tick();
        w.guns().pack().statusChanged(ann.player, GunPackService.PACK_ID, Status.SUCCESSFULLY_LOADED);
        w.guns().playerLeft(ann.player);
        assertEquals(PackState.NOT_SENT, w.guns().pack().state(ann.id));
        assertFalse(w.guns().pack().usesPackSounds(ann.id));
    }

    @Test
    void eachPlayerHearsTheSoundsOfTheirOwnPackState() {
        GunWorld w = world();
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        Mocks.TestPlayer bob = PackWorld.join(w, "Bob", null);
        Mocks.TestPlayer far = PackWorld.join(w, "Far", null).at(500, 64, 0);
        w.tick();
        w.guns().pack().statusChanged(ann.player, GunPackService.PACK_ID, Status.SUCCESSFULLY_LOADED);
        w.guns().pack().statusChanged(bob.player, GunPackService.PACK_ID, Status.DECLINED);
        GunType rifle = w.type("rifle");
        Location at = new Location(Mocks.WORLD, 1, 64, 1);
        w.platform.visuals.sounds.clear();
        w.guns().sound(rifle, "shoot", at, rifle.part(ShotEffects.class).shoot());
        verify(ann.player).playSound(eq(at), eq("ironroost:gun.rifle.shoot"), anyFloat(), anyFloat());
        verify(ann.player, never()).playSound(eq(at), eq("minecraft:entity.zombie.attack_iron_door"), anyFloat(), anyFloat());
        verify(bob.player).playSound(eq(at), eq("minecraft:entity.zombie.attack_iron_door"), anyFloat(), anyFloat());
        verify(bob.player, never()).playSound(eq(at), eq("ironroost:gun.rifle.shoot"), anyFloat(), anyFloat());
        verify(far.player, never()).playSound(any(Location.class), anyString(), anyFloat(), anyFloat());
        assertEquals(List.of(), w.platform.visuals.sounds, "no world sound on top: everyone got their own");
    }

    @Test
    void whileNobodyHasThePackSoundsPlayAsBefore() {
        GunWorld w = world();
        Mocks.TestPlayer bob = PackWorld.join(w, "Bob", null);
        w.tick();
        w.guns().pack().statusChanged(bob.player, GunPackService.PACK_ID, Status.DECLINED);
        GunType rifle = w.type("rifle");
        w.platform.visuals.sounds.clear();
        w.guns().sound(rifle, "shoot", new Location(Mocks.WORLD, 1, 64, 1), rifle.part(ShotEffects.class).shoot());
        assertEquals(List.of("minecraft:entity.zombie.attack_iron_door"), w.platform.visuals.sounds);
        verify(bob.player, never()).playSound(any(Location.class), anyString(), anyFloat(), anyFloat());
    }

    @Test
    void anEffectWithoutPackSoundsPlaysItsVanillaSoundToEveryone() {
        // The bundled shotgun has a mechanism cue. A custom gun without pack entries must stay vanilla.
        GunWorld.write(dir, "plain-action.yml", """
                shoot:
                  mode: semi
                reload:
                  ammo: none
                effects:
                  action-open:
                    sounds: ["block.note_block.hat 0.5 0.8"]
                """);
        GunWorld w = world();
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        w.tick();
        w.guns().pack().statusChanged(ann.player, GunPackService.PACK_ID, Status.SUCCESSFULLY_LOADED);
        GunType custom = w.type("plain-action");
        w.platform.visuals.sounds.clear();
        w.guns().sound(custom, "action-open", new Location(Mocks.WORLD, 1, 64, 1), custom.part(ReloadEffects.class).open());
        assertEquals(List.of("minecraft:block.note_block.hat"), w.platform.visuals.sounds);
    }

    @Test
    void anEffectWithEmptyPackSoundsPlaysVanillaEvenForLoadedListeners() {
        GunWorld.write(dir, "empty-pack.yml", """
                shoot:
                  mode: semi
                reload:
                  ammo: none
                effects:
                  shoot:
                    sounds: ["entity.zombie.attack_iron_door 1 1"]
                    pack-sounds: []
                """);
        GunWorld w = world();
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        Mocks.TestPlayer bob = PackWorld.join(w, "Bob", null);
        w.tick();
        w.guns().pack().statusChanged(ann.player, GunPackService.PACK_ID, Status.SUCCESSFULLY_LOADED);
        w.guns().pack().statusChanged(bob.player, GunPackService.PACK_ID, Status.DECLINED);
        GunType gun = w.type("empty-pack");
        Location at = new Location(Mocks.WORLD, 1, 64, 1);
        w.platform.visuals.sounds.clear();
        w.guns().sound(gun, "shoot", at, gun.part(ShotEffects.class).shoot());
        assertEquals(List.of("minecraft:entity.zombie.attack_iron_door"), w.platform.visuals.sounds);
        verify(ann.player, never()).playSound(any(Location.class), anyString(), anyFloat(), anyFloat());
        verify(bob.player, never()).playSound(any(Location.class), anyString(), anyFloat(), anyFloat());

        w.platform.visuals.sounds.clear();
        w.guns().soundRouter().play(at,
                List.of(new PackSoundRouter.Cue("minecraft:entity.zombie.attack_iron_door", 1f, 1f)),
                List.of());
        assertEquals(List.of("minecraft:entity.zombie.attack_iron_door"), w.platform.visuals.sounds);
        verify(ann.player, never()).playSound(any(Location.class), anyString(), anyFloat(), anyFloat());
    }

    @Test
    void noneDeliveryWithAssumeLoadedPlaysPackSoundsToEveryone() {
        GunWorld w = start("delivery: none", "assume-loaded: true", "sounds: per-player");
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        assertTrue(w.guns().pack().usesPackSounds(ann.id));
        assertTrue(w.guns().pack().anyPackSounds());
        GunType rifle = w.type("rifle");
        Location at = new Location(Mocks.WORLD, 1, 64, 1);
        w.guns().sound(rifle, "shoot", at, rifle.part(ShotEffects.class).shoot());
        verify(ann.player).playSound(eq(at), eq("ironroost:gun.rifle.shoot"), anyFloat(), anyFloat());
    }

    @Test
    void noneDeliveryWithDefaultAssumeLoadedAndPerPlayerUsesVanillaSounds() {
        GunWorld w = start("delivery: none", "sounds: per-player");
        GunPackService pack = w.guns().pack();
        assertFalse(pack.settings().assumeLoaded());
        assertFalse(pack.bothSounds());
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        pack.statusChanged(ann.player, GunPackService.PACK_ID, Status.SUCCESSFULLY_LOADED);
        assertFalse(pack.usesPackSounds(ann.id));
        assertFalse(pack.anyPackSounds());
        GunType rifle = w.type("rifle");
        Location at = new Location(Mocks.WORLD, 1, 64, 1);
        w.platform.visuals.sounds.clear();
        w.guns().sound(rifle, "shoot", at, rifle.part(ShotEffects.class).shoot());
        assertEquals(List.of("minecraft:entity.zombie.attack_iron_door"), w.platform.visuals.sounds);
        verify(ann.player, never()).playSound(any(Location.class), anyString(), anyFloat(), anyFloat());
    }

    @Test
    void declinedStatusIsRecordedDistinctlyFromFailed() {
        GunWorld w = world();
        GunPackService pack = w.guns().pack();
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        w.tick();
        ann.messages.clear();
        pack.statusChanged(ann.player, GunPackService.PACK_ID, Status.DECLINED);
        assertEquals(PackState.DECLINED, pack.state(ann.id));
        assertFalse(pack.usesPackSounds(ann.id));
        assertFalse(pack.anyPackSounds());
        assertEquals(1, ann.messages.size(), ann.messages.toString());
    }

    @Test
    void pendingFailedAndDiscardedListenersHearVanillaWhileLoadedHearsPack() {
        GunWorld w = world();
        GunPackService pack = w.guns().pack();
        Mocks.TestPlayer loaded = PackWorld.join(w, "Ann", null);
        Mocks.TestPlayer pending = PackWorld.join(w, "Ben", null);
        Mocks.TestPlayer failed = PackWorld.join(w, "Cat", null);
        Mocks.TestPlayer discarded = PackWorld.join(w, "Dan", null);
        w.tick();
        assertFalse(PackWorld.sent(loaded).get(0).required(), "optional server delivery by default");
        pack.statusChanged(loaded.player, GunPackService.PACK_ID, Status.SUCCESSFULLY_LOADED);
        pack.statusChanged(pending.player, GunPackService.PACK_ID, Status.ACCEPTED);
        pack.statusChanged(pending.player, GunPackService.PACK_ID, Status.DOWNLOADED);
        pack.statusChanged(failed.player, GunPackService.PACK_ID, Status.FAILED_DOWNLOAD);
        pack.statusChanged(discarded.player, GunPackService.PACK_ID, Status.DISCARDED);

        assertEquals(PackState.LOADED, pack.state(loaded.id));
        assertEquals(PackState.SENT, pack.state(pending.id));
        assertEquals(PackState.FAILED, pack.state(failed.id));
        assertEquals(PackState.DISCARDED, pack.state(discarded.id));
        assertTrue(pack.usesPackSounds(loaded.id));
        assertFalse(pack.usesPackSounds(pending.id));
        assertFalse(pack.usesPackSounds(failed.id));
        assertFalse(pack.usesPackSounds(discarded.id));
        assertTrue(pack.anyPackSounds());

        GunType rifle = w.type("rifle");
        Location at = new Location(Mocks.WORLD, 1, 64, 1);
        w.platform.visuals.sounds.clear();
        w.guns().sound(rifle, "shoot", at, rifle.part(ShotEffects.class).shoot());
        verify(loaded.player).playSound(eq(at), eq("ironroost:gun.rifle.shoot"), anyFloat(), anyFloat());
        verify(loaded.player, never()).playSound(eq(at), eq("minecraft:entity.zombie.attack_iron_door"), anyFloat(), anyFloat());
        for (Mocks.TestPlayer p : List.of(pending, failed, discarded)) {
            verify(p.player).playSound(eq(at), eq("minecraft:entity.zombie.attack_iron_door"), anyFloat(), anyFloat());
            verify(p.player, never()).playSound(eq(at), eq("ironroost:gun.rifle.shoot"), anyFloat(), anyFloat());
        }
        assertEquals(List.of(), w.platform.visuals.sounds, "no world sound while a loaded listener is online");

        pack.statusChanged(loaded.player, GunPackService.PACK_ID, Status.DISCARDED);
        assertEquals(PackState.DISCARDED, pack.state(loaded.id));
        assertFalse(pack.usesPackSounds(loaded.id));
        assertFalse(pack.anyPackSounds());
        w.platform.visuals.sounds.clear();
        w.guns().sound(rifle, "shoot", at, rifle.part(ShotEffects.class).shoot());
        assertEquals(List.of("minecraft:entity.zombie.attack_iron_door"), w.platform.visuals.sounds);
        verify(loaded.player, times(1)).playSound(eq(at), eq("ironroost:gun.rifle.shoot"), anyFloat(), anyFloat());
        for (Mocks.TestPlayer p : List.of(pending, failed, discarded)) {
            verify(p.player, times(1)).playSound(eq(at), eq("minecraft:entity.zombie.attack_iron_door"), anyFloat(), anyFloat());
        }
    }

    @Test
    void pendingAndForeignPackAnswersDoNotChangeSoundRoutes() {
        GunWorld w = world();
        GunPackService pack = w.guns().pack();
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        assertEquals(PackState.NOT_SENT, pack.state(ann.id));
        assertFalse(pack.usesPackSounds(ann.id));
        assertFalse(pack.anyPackSounds());
        w.tick();
        assertEquals(PackState.SENT, pack.state(ann.id));
        assertFalse(pack.usesPackSounds(ann.id));
        assertFalse(pack.anyPackSounds());

        UUID foreign = UUID.randomUUID();
        pack.statusChanged(ann.player, foreign, Status.SUCCESSFULLY_LOADED);
        assertEquals(PackState.SENT, pack.state(ann.id));
        assertFalse(pack.usesPackSounds(ann.id));
        assertFalse(pack.anyPackSounds());
        GunType rifle = w.type("rifle");
        Location at = new Location(Mocks.WORLD, 1, 64, 1);
        w.platform.visuals.sounds.clear();
        w.guns().sound(rifle, "shoot", at, rifle.part(ShotEffects.class).shoot());
        assertEquals(List.of("minecraft:entity.zombie.attack_iron_door"), w.platform.visuals.sounds);
        verify(ann.player, never()).playSound(any(Location.class), anyString(), anyFloat(), anyFloat());

        pack.statusChanged(ann.player, GunPackService.PACK_ID, Status.SUCCESSFULLY_LOADED);
        ann.messages.clear();
        for (Status s : List.of(Status.DECLINED, Status.FAILED_DOWNLOAD, Status.DISCARDED)) {
            pack.statusChanged(ann.player, foreign, s);
            assertEquals(PackState.LOADED, pack.state(ann.id), s.name());
            assertTrue(pack.usesPackSounds(ann.id), s.name());
            assertTrue(pack.anyPackSounds(), s.name());
        }
        assertEquals(List.of(), ann.messages);
        w.platform.visuals.sounds.clear();
        w.guns().sound(rifle, "shoot", at, rifle.part(ShotEffects.class).shoot());
        verify(ann.player).playSound(eq(at), eq("ironroost:gun.rifle.shoot"), anyFloat(), anyFloat());
        verify(ann.player, never()).playSound(eq(at), eq("minecraft:entity.zombie.attack_iron_door"), anyFloat(), anyFloat());
    }

    @Test
    void rejoiningResetsStateAndResendsPackBeforePackSoundsResume() {
        GunWorld w = world();
        GunPackService pack = w.guns().pack();
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        w.tick();
        pack.statusChanged(ann.player, GunPackService.PACK_ID, Status.SUCCESSFULLY_LOADED);
        assertEquals(PackState.LOADED, pack.state(ann.id));
        assertTrue(pack.usesPackSounds(ann.id));
        assertTrue(pack.anyPackSounds());

        w.guns().playerLeft(ann.player);
        assertEquals(PackState.NOT_SENT, pack.state(ann.id));
        assertFalse(pack.usesPackSounds(ann.id));
        assertFalse(pack.anyPackSounds());

        w.core.playerJoined(ann.id);
        w.guns().playerJoined(ann.player);
        assertEquals(PackState.NOT_SENT, pack.state(ann.id));
        assertFalse(pack.usesPackSounds(ann.id));
        assertFalse(pack.anyPackSounds());
        w.tick();
        assertEquals(2, PackWorld.sent(ann).size(), "pack is sent again after rejoin");
        assertEquals(GunPackService.PACK_ID, PackWorld.sent(ann).get(1).packs().get(0).id());
        assertFalse(PackWorld.sent(ann).get(1).required());
        assertEquals(PackState.SENT, pack.state(ann.id));
        assertFalse(pack.usesPackSounds(ann.id));
        assertFalse(pack.anyPackSounds());

        GunType rifle = w.type("rifle");
        Location at = new Location(Mocks.WORLD, 1, 64, 1);
        w.platform.visuals.sounds.clear();
        w.guns().sound(rifle, "shoot", at, rifle.part(ShotEffects.class).shoot());
        assertEquals(List.of("minecraft:entity.zombie.attack_iron_door"), w.platform.visuals.sounds);
        verify(ann.player, never()).playSound(any(Location.class), eq("ironroost:gun.rifle.shoot"), anyFloat(), anyFloat());

        pack.statusChanged(ann.player, GunPackService.PACK_ID, Status.SUCCESSFULLY_LOADED);
        assertEquals(PackState.LOADED, pack.state(ann.id));
        assertTrue(pack.usesPackSounds(ann.id));
        assertTrue(pack.anyPackSounds());
        w.platform.visuals.sounds.clear();
        w.guns().sound(rifle, "shoot", at, rifle.part(ShotEffects.class).shoot());
        verify(ann.player).playSound(eq(at), eq("ironroost:gun.rifle.shoot"), anyFloat(), anyFloat());
    }

    @Test
    void theBundledGunsPackSoundsAreAllInTheSoundsFile() throws Exception {
        String sounds = Files.readString(Path.of("src/main/resources/resourcepack/assets/ironroost/sounds.json"));
        GunWorld w = world();
        int checked = 0;
        for (GunType t : w.guns().registry().types()) {
            PackSounds ps = t.part(PackSounds.class);
            assertNotNull(ps, t.id());
            for (String fx : PackSounds.EFFECTS) {
                for (ShotEffects.Sound s : ps.of(fx) == null ? List.<ShotEffects.Sound>of() : ps.of(fx)) {
                    assertTrue(s.name().startsWith("ironroost:"), s.name());
                    assertTrue(sounds.contains("\"" + s.name().substring("ironroost:".length()) + "\""), s.name());
                    checked++;
                }
            }
        }
        assertTrue(checked >= 14, "every bundled gun has pack sounds: " + checked);
    }

    @Test
    void aGunShootsTheSameWithOrWithoutThePack() {
        GunWorld w = world();
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        Mocks.TestPlayer bob = PackWorld.join(w, "Bob", null);
        w.tick();
        w.guns().pack().statusChanged(ann.player, GunPackService.PACK_ID, Status.SUCCESSFULLY_LOADED);
        w.guns().pack().statusChanged(bob.player, GunPackService.PACK_ID, Status.DECLINED);
        for (Mocks.TestPlayer p : List.of(ann, bob)) {
            w.hold(p, "pistol", 0);
            int before = w.inSlot(p, 0).magazine();
            assertTrue(w.guns().input(p.player, GunTrigger.Key.RIGHT_CLICK).handled(), p.player.getName());
            assertEquals(before - 1, w.guns().holder(p.player).current().magazine(), p.player.getName() + " fired one round");
            w.ticks(20);
        }
        verify(ann.player, atLeastOnce()).playSound(any(Location.class), eq("ironroost:gun.pistol.shoot"), anyFloat(), anyFloat());
        verify(bob.player, never()).playSound(any(Location.class), eq("ironroost:gun.pistol.shoot"), anyFloat(), anyFloat());
        verify(bob.player, atLeastOnce()).playSound(any(Location.class), startsWith("minecraft:"), anyFloat(), anyFloat());
    }
}
