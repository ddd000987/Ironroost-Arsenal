package tw.sunlittown.ironroost.gun;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent.Status;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.ironroost.ammo.AmmoItem;
import tw.sunlittown.ironroost.gun.pack.GunPackService;
import tw.sunlittown.turrets.testkit.Mocks;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Mechanism sounds: a subtle one-time private firearm equip sound for confirmed packed listeners only
 * ({@code ironroost:mechanism.equip}), and packed action-open / action-close cues
 * ({@code ironroost:mechanism.open}, {@code ironroost:mechanism.close}) for bundled firearms that configure vanilla
 * action sounds without explicit {@code pack-sounds}.
 */
class MechanismSoundsTest {

    @TempDir
    Path dir;

    private final List<IronroostCore> started = new ArrayList<>();
    private static final String URL = "https://files.example.com/Ironroost-Arsenal-pack.zip";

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

    private GunWorld start(Path root, String... resourcePack) {
        GunWorld w = PackWorld.start(root, resourcePack);
        started.add(w.core);
        return w;
    }

    private GunWorld startWithGuns(Path root, List<String[]> guns, boolean bundled, String... resourcePack) {
        StringBuilder sb = new StringBuilder("config-version: 1\nguns:\n  resource-pack:\n");
        for (String line : resourcePack) {
            sb.append("    ").append(line).append('\n');
        }
        try {
            Files.createDirectories(root);
            Files.writeString(root.resolve("config.yml"), sb.toString());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        GunWorld w = new GunWorld(root, guns, bundled);
        started.add(w.core);
        return w;
    }

    private static void switchHotbar(GunWorld w, Mocks.TestPlayer p, int fromSlot, int toSlot) {
        w.port().select(p.player, toSlot);
        new GunListener(w.guns()).onSlotChange(new PlayerItemHeldEvent(p.player, fromSlot, toSlot));
    }

    private static void giveAmmo(GunWorld w, Mocks.TestPlayer p, String ammoId, int amount) {
        AmmoItem kind = w.core.turrets().ammo().catalog().get(ammoId);
        assertNotNull(kind, "missing ammo kind " + ammoId);
        w.platform.putItem(p.player, 9, kind.material(), kind.id(), amount);
    }

    @Test
    void equipSoundPlaysPrivatelyOnceForConfirmedPackedListenersAndRespectsPreference() {
        // Automatic delivery (url): LOADED hears equip once, DECLINED and SENT hear nothing
        GunWorld urlWorld = start(dir.resolve("url"), "delivery: url", "url: " + URL, "send-delay-ticks: 0");
        Mocks.TestPlayer loaded = PackWorld.join(urlWorld, "Loaded", null);
        Mocks.TestPlayer declined = PackWorld.join(urlWorld, "Declined", null);
        Mocks.TestPlayer pending = PackWorld.join(urlWorld, "Pending", null);
        urlWorld.tick();

        urlWorld.guns().pack().statusChanged(loaded.player, GunPackService.PACK_ID, Status.SUCCESSFULLY_LOADED);
        urlWorld.guns().pack().statusChanged(declined.player, GunPackService.PACK_ID, Status.DECLINED);
        // pending stays SENT

        ItemStack loadedRifle = urlWorld.guns().newItem(urlWorld.type("rifle"));
        ItemStack declinedRifle = urlWorld.guns().newItem(urlWorld.type("rifle"));
        ItemStack pendingRifle = urlWorld.guns().newItem(urlWorld.type("rifle"));
        urlWorld.port().put(loaded.player, 1, loadedRifle);
        urlWorld.port().put(declined.player, 1, declinedRifle);
        urlWorld.port().put(pending.player, 1, pendingRifle);
        urlWorld.platform.visuals.sounds.clear();

        switchHotbar(urlWorld, loaded, 0, 1);
        switchHotbar(urlWorld, declined, 0, 1);
        switchHotbar(urlWorld, pending, 0, 1);

        assertEquals(List.of(), urlWorld.platform.visuals.sounds, "equip sound must be private, not a world sound");
        verify(loaded.player, times(1)).playSound(any(Location.class), eq(GunSounds.EQUIP_CUE.name()),
                eq(GunSounds.EQUIP_CUE.volume()), eq(GunSounds.EQUIP_CUE.pitch()));
        verify(declined.player, never()).playSound(any(Location.class), eq(GunSounds.EQUIP_CUE.name()), anyFloat(), anyFloat());
        verify(pending.player, never()).playSound(any(Location.class), eq(GunSounds.EQUIP_CUE.name()), anyFloat(), anyFloat());

        // delivery: none: whoever is taken to have the pack hears it, until they say they don't
        GunWorld own = start(dir.resolve("own"), "delivery: none", "assume-loaded: true");
        Mocks.TestPlayer ann = PackWorld.join(own, "Ann", null);
        own.port().put(ann.player, 1, own.guns().newItem(own.type("pistol")));
        switchHotbar(own, ann, 0, 1);
        verify(ann.player, times(1)).playSound(any(Location.class), eq(GunSounds.EQUIP_CUE.name()),
                eq(GunSounds.EQUIP_CUE.volume()), eq(GunSounds.EQUIP_CUE.pitch()));

        switchHotbar(own, ann, 1, 0);
        own.guns().pack().answered(ann.player, false);
        switchHotbar(own, ann, 0, 1);
        verify(ann.player, times(1)).playSound(any(Location.class), eq(GunSounds.EQUIP_CUE.name()), anyFloat(), anyFloat());
    }

    @Test
    void equipSoundDoesNotRepeatOnTickReloadJoinWriteBackOrSameSlotAndSkipsNonFirearmsAndCustomIds() {
        tw.sunlittown.turrets.testkit.RetiredUnits.guns(dir.resolve("norepeat"));
        GunWorld w = startWithGuns(dir.resolve("norepeat"), List.<String[]>of(new String[] {"custom-rifle.yml", """
                config-version: 1
                shoot:
                  mode: semi
                reload:
                  magazine: 10
                  ammo: none
                """}), true, "delivery: url", "url: " + URL, "send-delay-ticks: 0");

        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        w.tick();
        w.guns().pack().statusChanged(ann.player, GunPackService.PACK_ID, Status.SUCCESSFULLY_LOADED);

        // Put bundled rifle in slot 0 BEFORE join/tick: join and periodic 10-tick scan must not play equip
        ItemStack rifle = w.guns().newItem(w.type("rifle"));
        GunStack initialStack = w.port().data.get(rifle);
        w.port().put(ann.player, 0, rifle);
        w.port().select(ann.player, 0);
        w.ticks(25);
        verify(ann.player, never()).playSound(any(Location.class), eq(GunSounds.EQUIP_CUE.name()), anyFloat(), anyFloat());

        // Same-slot hotbar event must not play equip
        switchHotbar(w, ann, 0, 0);
        verify(ann.player, never()).playSound(any(Location.class), eq(GunSounds.EQUIP_CUE.name()), anyFloat(), anyFloat());

        // Genuine switch away to empty slot 1 and back to rifle in slot 0 plays equip once without touching inventory item
        switchHotbar(w, ann, 0, 1);
        int writesBeforeEquip = w.port().writes.size();
        switchHotbar(w, ann, 1, 0);
        assertEquals(writesBeforeEquip, w.port().writes.size(), "equip sound must not write to inventory");
        assertEquals(initialStack, w.inSlot(ann, 0), "equip sound must preserve item data");
        verify(ann.player, times(1)).playSound(any(Location.class), eq(GunSounds.EQUIP_CUE.name()), anyFloat(), anyFloat());

        // Ticks, firing, idle write-back, reload, and config reload must not repeat equip
        giveAmmo(w, ann, "rifle-round", 64);
        w.guns().keys().input(ann.player, GunTrigger.Key.RIGHT_CLICK);
        w.ticks(60); // covers idle write-back and multiple 10-tick scans
        w.guns().keys().input(ann.player, GunTrigger.Key.DROP);
        w.ticks(80); // completes reload + write-back
        w.core.turrets().reload();
        w.ticks(15);
        verify(ann.player, times(1)).playSound(any(Location.class), eq(GunSounds.EQUIP_CUE.name()), anyFloat(), anyFloat());

        // Non-firearms (knife, grenade, stim) and custom gun id must not play equip
        w.port().put(ann.player, 2, w.guns().newItem(w.type("knife")));
        w.port().put(ann.player, 3, w.guns().newItem(w.type("grenade")));
        w.port().put(ann.player, 4, w.guns().newItem(w.type("stim")));
        w.port().put(ann.player, 5, w.guns().newItem(w.type("custom-rifle")));
        switchHotbar(w, ann, 0, 2);
        switchHotbar(w, ann, 2, 3);
        switchHotbar(w, ann, 3, 4);
        switchHotbar(w, ann, 4, 5);
        verify(ann.player, times(1)).playSound(any(Location.class), eq(GunSounds.EQUIP_CUE.name()), anyFloat(), anyFloat());

        // Spectator mode must not play equip
        when(ann.player.getGameMode()).thenReturn(GameMode.SPECTATOR);
        switchHotbar(w, ann, 5, 0);
        verify(ann.player, times(1)).playSound(any(Location.class), eq(GunSounds.EQUIP_CUE.name()), anyFloat(), anyFloat());
    }

    @Test
    void actionOpenAndCloseUseThePackForBundledShotgunAndSniperAndCancelCleanlyOnInterrupt() {
        GunWorld w = start(dir.resolve("actions"), "delivery: url", "url: " + URL, "send-delay-ticks: 0");
        Mocks.TestPlayer loaded = PackWorld.join(w, "Loaded", null);
        Mocks.TestPlayer declined = PackWorld.join(w, "Declined", null);
        w.tick();

        w.guns().pack().statusChanged(loaded.player, GunPackService.PACK_ID, Status.SUCCESSFULLY_LOADED);
        w.guns().pack().statusChanged(declined.player, GunPackService.PACK_ID, Status.DECLINED);

        // Sniper lever cycles after 1 shot (open-ticks: 10, close-ticks: 10)
        w.hold(loaded, "sniper", 0);
        w.platform.visuals.sounds.clear();
        w.guns().keys().input(loaded.player, GunTrigger.Key.RIGHT_CLICK);
        // Immediately starts OPEN phase; advance 10 ticks to enter CLOSE phase
        w.ticks(10);

        assertFalse(w.platform.visuals.sounds.contains("minecraft:block.piston.contract"),
                "action-open must not play world vanilla when a confirmed listener is online");
        assertFalse(w.platform.visuals.sounds.contains("minecraft:block.piston.extend"),
                "action-close must not play world vanilla when a confirmed listener is online");
        verify(loaded.player, times(1)).playSound(any(Location.class), eq(GunSounds.ACTION_OPEN_CUE.name()),
                eq(GunSounds.ACTION_OPEN_CUE.volume()), eq(GunSounds.ACTION_OPEN_CUE.pitch()));
        verify(loaded.player, times(1)).playSound(any(Location.class), eq(GunSounds.ACTION_CLOSE_CUE.name()),
                eq(GunSounds.ACTION_CLOSE_CUE.volume()), eq(GunSounds.ACTION_CLOSE_CUE.pitch()));
        verify(loaded.player, never()).playSound(any(Location.class), eq("minecraft:block.piston.contract"), anyFloat(), anyFloat());
        verify(loaded.player, never()).playSound(any(Location.class), eq("minecraft:block.piston.extend"), anyFloat(), anyFloat());

        verify(declined.player, times(1)).playSound(any(Location.class), eq("minecraft:block.piston.contract"), anyFloat(), anyFloat());
        verify(declined.player, times(1)).playSound(any(Location.class), eq("minecraft:block.piston.extend"), anyFloat(), anyFloat());
        verify(declined.player, never()).playSound(any(Location.class), eq(GunSounds.ACTION_OPEN_CUE.name()), anyFloat(), anyFloat());
        verify(declined.player, never()).playSound(any(Location.class), eq(GunSounds.ACTION_CLOSE_CUE.name()), anyFloat(), anyFloat());

        // Interrupting a shotgun pump cycle mid-open must not play a late action-close
        w.hold(loaded, "shotgun", 1);
        // the shotgun is pumped after every shot (once the sniper rifle's lever is done)
        w.ticks(10);
        w.guns().keys().input(loaded.player, GunTrigger.Key.RIGHT_CLICK); // triggers OPEN (7 ticks)
        verify(loaded.player, times(2)).playSound(any(Location.class), eq(GunSounds.ACTION_OPEN_CUE.name()), anyFloat(), anyFloat());

        // Switch away after 3 ticks (before CLOSE starts at tick 7)
        w.ticks(3);
        switchHotbar(w, loaded, 1, 2);
        w.ticks(20);
        // Still only the 1 action-close from the sniper earlier
        verify(loaded.player, times(1)).playSound(any(Location.class), eq(GunSounds.ACTION_CLOSE_CUE.name()), anyFloat(), anyFloat());
    }

    @Test
    void preservesExplicitEmptyCustomOverridesUnconfiguredBundledVanillaAndBothMuting() {
        GunWorld w = startWithGuns(dir.resolve("preserve"), List.of(
                new String[] {"shotgun.yml", """
                        config-version: 1
                        shoot:
                          mode: semi
                        reload:
                          magazine: 8
                          ammo: none
                        action:
                          type: pump
                          open-ticks: 4
                          close-ticks: 4
                          frequency: 1
                        effects:
                          action-open:
                            sounds: ["block.note_block.hat 0.5 0.8"]
                            pack-sounds: []
                          action-close:
                            sounds: []
                        """},
                new String[] {"sniper.yml", """
                        config-version: 1
                        shoot:
                          mode: semi
                        reload:
                          magazine: 5
                          ammo: none
                        action:
                          type: lever
                          open-ticks: 4
                          close-ticks: 4
                        effects:
                          action-open:
                            sounds: ["block.piston.contract 0.5 1.4"]
                            pack-sounds: ["custom:bolt.open 0.7 1.1"]
                          action-close:
                            sounds: ["block.piston.extend 0.5 1.4"]
                        """},
                new String[] {"custom-shotgun.yml", """
                        config-version: 1
                        shoot:
                          mode: semi
                        reload:
                          magazine: 8
                          ammo: none
                        action:
                          type: pump
                          open-ticks: 4
                          close-ticks: 4
                          frequency: 1
                        effects:
                          action-open:
                            sounds: ["block.note_block.hat 0.5 0.8"]
                          action-close:
                            sounds: ["block.note_block.hat 0.5 1.2"]
                        """}
        ), true, "delivery: url", "url: " + URL, "send-delay-ticks: 0");

        Mocks.TestPlayer loaded = PackWorld.join(w, "Loaded", null);
        w.tick();
        w.guns().pack().statusChanged(loaded.player, GunPackService.PACK_ID, Status.SUCCESSFULLY_LOADED);
        Location at = new Location(Mocks.WORLD, 0, 64, 0);

        // 1. Explicit empty pack-sounds on bundled shotgun -> vanilla world sound only, no mechanism.open
        GunType shotgun = w.type("shotgun");
        w.platform.visuals.sounds.clear();
        w.guns().sounds().sound(shotgun, "action-open", at, shotgun.part(ReloadEffects.class).open());
        assertEquals(List.of("minecraft:block.note_block.hat"), w.platform.visuals.sounds);
        verify(loaded.player, never()).playSound(any(Location.class), eq(GunSounds.ACTION_OPEN_CUE.name()), anyFloat(), anyFloat());

        // 2. Explicit empty vanilla sounds on bundled shotgun -> silent (neither vanilla nor mechanism.close)
        w.platform.visuals.sounds.clear();
        w.guns().sounds().sound(shotgun, "action-close", at, shotgun.part(ReloadEffects.class).close());
        assertEquals(List.of(), w.platform.visuals.sounds);
        verify(loaded.player, never()).playSound(any(Location.class), eq(GunSounds.ACTION_CLOSE_CUE.name()), anyFloat(), anyFloat());

        // 3. Explicit custom pack-sounds on bundled sniper action-open -> custom pack sound preserved;
        //    missing pack-sounds on action-close -> mechanism.close
        GunType sniper = w.type("sniper");
        w.platform.visuals.sounds.clear();
        w.guns().sounds().sound(sniper, "action-open", at, sniper.part(ReloadEffects.class).open());
        verify(loaded.player, times(1)).playSound(any(Location.class), eq("custom:bolt.open"), anyFloat(), anyFloat());
        verify(loaded.player, never()).playSound(any(Location.class), eq(GunSounds.ACTION_OPEN_CUE.name()), anyFloat(), anyFloat());

        w.platform.visuals.sounds.clear();
        w.guns().sounds().sound(sniper, "action-close", at, sniper.part(ReloadEffects.class).close());
        assertEquals(List.of(), w.platform.visuals.sounds);
        verify(loaded.player, times(1)).playSound(any(Location.class), eq(GunSounds.ACTION_CLOSE_CUE.name()),
                eq(GunSounds.ACTION_CLOSE_CUE.volume()), eq(GunSounds.ACTION_CLOSE_CUE.pitch()));

        // 4. Custom gun id with configured vanilla action effects -> vanilla only (bundled IDs only)
        GunType custom = w.type("custom-shotgun");
        w.platform.visuals.sounds.clear();
        w.guns().sounds().sound(custom, "action-open", at, custom.part(ReloadEffects.class).open());
        assertEquals(List.of("minecraft:block.note_block.hat"), w.platform.visuals.sounds);
        verify(loaded.player, never()).playSound(any(Location.class), eq(GunSounds.ACTION_OPEN_CUE.name()), anyFloat(), anyFloat());

        // 5. Bundled rifle without configured effects.action-open.sounds in YAML -> default vanilla only
        GunType rifle = w.type("rifle");
        w.platform.visuals.sounds.clear();
        w.guns().sounds().sound(rifle, "action-open", at, rifle.part(ReloadEffects.class).open());
        assertEquals(List.of("minecraft:block.note_block.hat"), w.platform.visuals.sounds);
        verify(loaded.player, never()).playSound(any(Location.class), eq(GunSounds.ACTION_OPEN_CUE.name()), anyFloat(), anyFloat());
    }
}
