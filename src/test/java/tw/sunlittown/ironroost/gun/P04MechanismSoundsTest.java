package tw.sunlittown.ironroost.gun;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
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
import tw.sunlittown.ironroost.gun.pack.PackBuilder;
import tw.sunlittown.turrets.testkit.Mocks;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * P04 mechanism sounds: subtle one-time private firearm equip sound for confirmed packed listeners only
 * ({@code ironroost:mechanism.equip}), and unmuted packed action-open / action-close cues
 * ({@code ironroost:mechanism.open}, {@code ironroost:mechanism.close}) for bundled firearms that configure vanilla
 * action sounds without explicit {@code pack-sounds}.
 */
class P04MechanismSoundsTest {

    @TempDir
    Path dir;

    private final List<IronroostCore> started = new ArrayList<>();
    private static final String URL = "https://files.example.com/Ironroost-pack.zip";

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
        // Automatic delivery (url, sounds: both): LOADED hears equip once, DECLINED and SENT hear nothing
        GunWorld urlWorld = start(dir.resolve("url"), "delivery: url", "url: " + URL, "send-delay-ticks: 0", "sounds: both");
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
        verify(loaded.player, times(1)).playSound(any(Location.class), eq(GunsCore.EQUIP_CUE.name()),
                eq(GunsCore.EQUIP_CUE.volume()), eq(GunsCore.EQUIP_CUE.pitch()));
        verify(declined.player, never()).playSound(any(Location.class), eq(GunsCore.EQUIP_CUE.name()), anyFloat(), anyFloat());
        verify(pending.player, never()).playSound(any(Location.class), eq(GunsCore.EQUIP_CUE.name()), anyFloat(), anyFloat());

        // Manual delivery with assume-loaded: true in per-player mode: still requires confirmed manual on, respects manual off
        GunWorld manualWorld = start(dir.resolve("manual"), "delivery: none", "assume-loaded: true", "sounds: per-player");
        GunCommand cmd = new GunCommand(manualWorld.guns());
        Mocks.TestPlayer ann = PackWorld.join(manualWorld, "Ann", null);
        manualWorld.port().put(ann.player, 1, manualWorld.guns().newItem(manualWorld.type("pistol")));

        // Undeclared -> no equip sound even with assume-loaded: true
        switchHotbar(manualWorld, ann, 0, 1);
        verify(ann.player, never()).playSound(any(Location.class), eq(GunsCore.EQUIP_CUE.name()), anyFloat(), anyFloat());

        // Manual on -> confirmed -> plays once when switching onto the firearm
        switchHotbar(manualWorld, ann, 1, 0);
        cmd.onCommand(ann.player, null, "ir gun", new String[] {"pack", "manual", "on"});
        switchHotbar(manualWorld, ann, 0, 1);
        verify(ann.player, times(1)).playSound(any(Location.class), eq(GunsCore.EQUIP_CUE.name()),
                eq(GunsCore.EQUIP_CUE.volume()), eq(GunsCore.EQUIP_CUE.pitch()));

        // Manual off -> respects player preference -> silent on subsequent equip
        switchHotbar(manualWorld, ann, 1, 0);
        cmd.onCommand(ann.player, null, "ir gun", new String[] {"pack", "manual", "off"});
        switchHotbar(manualWorld, ann, 0, 1);
        verify(ann.player, times(1)).playSound(any(Location.class), eq(GunsCore.EQUIP_CUE.name()), anyFloat(), anyFloat());
    }

    @Test
    void equipSoundDoesNotRepeatOnTickReloadJoinWriteBackOrSameSlotAndSkipsNonFirearmsAndCustomIds() {
        tw.sunlittown.turrets.testkit.RetiredUnits.guns(dir.resolve("norepeat"));
        GunWorld w = startWithGuns(dir.resolve("norepeat"), List.<String[]>of(new String[] {"custom-rifle.yml", """
                config-version: 2
                shoot:
                  mode: semi
                reload:
                  magazine: 10
                  ammo: none
                """}), true, "delivery: url", "url: " + URL, "send-delay-ticks: 0", "sounds: both");

        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        w.tick();
        w.guns().pack().statusChanged(ann.player, GunPackService.PACK_ID, Status.SUCCESSFULLY_LOADED);

        // Put bundled rifle in slot 0 BEFORE join/tick: join and periodic 10-tick scan must not play equip
        ItemStack rifle = w.guns().newItem(w.type("rifle"));
        GunStack initialStack = w.port().data.get(rifle);
        w.port().put(ann.player, 0, rifle);
        w.port().select(ann.player, 0);
        w.ticks(25);
        verify(ann.player, never()).playSound(any(Location.class), eq(GunsCore.EQUIP_CUE.name()), anyFloat(), anyFloat());

        // Same-slot hotbar event must not play equip
        switchHotbar(w, ann, 0, 0);
        verify(ann.player, never()).playSound(any(Location.class), eq(GunsCore.EQUIP_CUE.name()), anyFloat(), anyFloat());

        // Genuine switch away to empty slot 1 and back to rifle in slot 0 plays equip once without touching inventory item
        switchHotbar(w, ann, 0, 1);
        int writesBeforeEquip = w.port().writes.size();
        switchHotbar(w, ann, 1, 0);
        assertEquals(writesBeforeEquip, w.port().writes.size(), "equip sound must not write to inventory");
        assertEquals(initialStack, w.inSlot(ann, 0), "equip sound must preserve item data");
        verify(ann.player, times(1)).playSound(any(Location.class), eq(GunsCore.EQUIP_CUE.name()), anyFloat(), anyFloat());

        // Ticks, firing, idle write-back, reload, and config reload must not repeat equip
        giveAmmo(w, ann, "rifle-round", 64);
        w.guns().input(ann.player, GunTrigger.Key.RIGHT_CLICK);
        w.ticks(60); // covers idle write-back and multiple 10-tick scans
        w.guns().input(ann.player, GunTrigger.Key.DROP);
        w.ticks(80); // completes reload + write-back
        w.core.turrets().reload();
        w.ticks(15);
        verify(ann.player, times(1)).playSound(any(Location.class), eq(GunsCore.EQUIP_CUE.name()), anyFloat(), anyFloat());

        // Non-firearms (knife, grenade, stim) and custom gun id must not play equip
        w.port().put(ann.player, 2, w.guns().newItem(w.type("knife")));
        w.port().put(ann.player, 3, w.guns().newItem(w.type("grenade")));
        w.port().put(ann.player, 4, w.guns().newItem(w.type("stim")));
        w.port().put(ann.player, 5, w.guns().newItem(w.type("custom-rifle")));
        switchHotbar(w, ann, 0, 2);
        switchHotbar(w, ann, 2, 3);
        switchHotbar(w, ann, 3, 4);
        switchHotbar(w, ann, 4, 5);
        verify(ann.player, times(1)).playSound(any(Location.class), eq(GunsCore.EQUIP_CUE.name()), anyFloat(), anyFloat());

        // Spectator mode must not play equip
        when(ann.player.getGameMode()).thenReturn(GameMode.SPECTATOR);
        switchHotbar(w, ann, 5, 0);
        verify(ann.player, times(1)).playSound(any(Location.class), eq(GunsCore.EQUIP_CUE.name()), anyFloat(), anyFloat());
    }

    @Test
    void actionOpenAndCloseUsePlayUnmutedForBundledShotgunAndSniperAndCancelCleanlyOnInterrupt() {
        GunWorld w = start(dir.resolve("actions"), "delivery: url", "url: " + URL, "send-delay-ticks: 0", "sounds: both");
        Mocks.TestPlayer loaded = PackWorld.join(w, "Loaded", null);
        Mocks.TestPlayer declined = PackWorld.join(w, "Declined", null);
        w.tick();

        w.guns().pack().statusChanged(loaded.player, GunPackService.PACK_ID, Status.SUCCESSFULLY_LOADED);
        w.guns().pack().statusChanged(declined.player, GunPackService.PACK_ID, Status.DECLINED);

        // Sniper lever cycles after 1 shot (open-ticks: 10, close-ticks: 10)
        w.hold(loaded, "sniper", 0);
        w.platform.visuals.sounds.clear();
        w.guns().input(loaded.player, GunTrigger.Key.RIGHT_CLICK);
        // Immediately starts OPEN phase; advance 10 ticks to enter CLOSE phase
        w.ticks(10);

        assertFalse(w.platform.visuals.sounds.contains("minecraft:block.piston.contract"),
                "unmuted action-open must not play world vanilla when a confirmed listener is online");
        assertFalse(w.platform.visuals.sounds.contains("minecraft:block.piston.extend"),
                "unmuted action-close must not play world vanilla when a confirmed listener is online");
        verify(loaded.player, times(1)).playSound(any(Location.class), eq(GunsCore.ACTION_OPEN_CUE.name()),
                eq(GunsCore.ACTION_OPEN_CUE.volume()), eq(GunsCore.ACTION_OPEN_CUE.pitch()));
        verify(loaded.player, times(1)).playSound(any(Location.class), eq(GunsCore.ACTION_CLOSE_CUE.name()),
                eq(GunsCore.ACTION_CLOSE_CUE.volume()), eq(GunsCore.ACTION_CLOSE_CUE.pitch()));
        verify(loaded.player, never()).playSound(any(Location.class), eq("minecraft:block.piston.contract"), anyFloat(), anyFloat());
        verify(loaded.player, never()).playSound(any(Location.class), eq("minecraft:block.piston.extend"), anyFloat(), anyFloat());

        verify(declined.player, times(1)).playSound(any(Location.class), eq("minecraft:block.piston.contract"), anyFloat(), anyFloat());
        verify(declined.player, times(1)).playSound(any(Location.class), eq("minecraft:block.piston.extend"), anyFloat(), anyFloat());
        verify(declined.player, never()).playSound(any(Location.class), eq(GunsCore.ACTION_OPEN_CUE.name()), anyFloat(), anyFloat());
        verify(declined.player, never()).playSound(any(Location.class), eq(GunsCore.ACTION_CLOSE_CUE.name()), anyFloat(), anyFloat());

        // Interrupting a shotgun pump cycle mid-open must not play a late action-close
        w.hold(loaded, "shotgun", 1);
        // Shotgun pumps after 2 shots (frequency: 2, delay-between-shots: 7)
        w.guns().input(loaded.player, GunTrigger.Key.RIGHT_CLICK);
        w.ticks(7);
        w.guns().input(loaded.player, GunTrigger.Key.RIGHT_CLICK); // triggers OPEN (7 ticks)
        verify(loaded.player, times(2)).playSound(any(Location.class), eq(GunsCore.ACTION_OPEN_CUE.name()), anyFloat(), anyFloat());

        // Switch away after 3 ticks (before CLOSE starts at tick 7)
        w.ticks(3);
        switchHotbar(w, loaded, 1, 2);
        w.ticks(20);
        // Still only the 1 action-close from the sniper earlier
        verify(loaded.player, times(1)).playSound(any(Location.class), eq(GunsCore.ACTION_CLOSE_CUE.name()), anyFloat(), anyFloat());
    }

    @Test
    void preservesExplicitEmptyCustomOverridesUnconfiguredBundledVanillaAndBothMuting() {
        GunWorld w = startWithGuns(dir.resolve("preserve"), List.of(
                new String[] {"shotgun.yml", """
                        config-version: 2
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
                        config-version: 2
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
                        config-version: 2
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
        ), true, "delivery: url", "url: " + URL, "send-delay-ticks: 0", "sounds: both");

        Mocks.TestPlayer loaded = PackWorld.join(w, "Loaded", null);
        w.tick();
        w.guns().pack().statusChanged(loaded.player, GunPackService.PACK_ID, Status.SUCCESSFULLY_LOADED);
        Location at = new Location(Mocks.WORLD, 0, 64, 0);

        // 1. Explicit empty pack-sounds on bundled shotgun -> vanilla world sound only, no mechanism.open
        GunType shotgun = w.type("shotgun");
        w.platform.visuals.sounds.clear();
        w.guns().sound(shotgun, "action-open", at, shotgun.part(ReloadEffects.class).open());
        assertEquals(List.of("minecraft:block.note_block.hat"), w.platform.visuals.sounds);
        verify(loaded.player, never()).playSound(any(Location.class), eq(GunsCore.ACTION_OPEN_CUE.name()), anyFloat(), anyFloat());

        // 2. Explicit empty vanilla sounds on bundled shotgun -> silent (neither vanilla nor mechanism.close)
        w.platform.visuals.sounds.clear();
        w.guns().sound(shotgun, "action-close", at, shotgun.part(ReloadEffects.class).close());
        assertEquals(List.of(), w.platform.visuals.sounds);
        verify(loaded.player, never()).playSound(any(Location.class), eq(GunsCore.ACTION_CLOSE_CUE.name()), anyFloat(), anyFloat());

        // 3. Explicit custom pack-sounds on bundled sniper action-open -> custom pack sound preserved;
        //    missing pack-sounds on action-close -> unmuted mechanism.close
        GunType sniper = w.type("sniper");
        w.platform.visuals.sounds.clear();
        w.guns().sound(sniper, "action-open", at, sniper.part(ReloadEffects.class).open());
        assertTrue(w.platform.visuals.sounds.contains("custom:bolt.open"), w.platform.visuals.sounds.toString());
        verify(loaded.player, never()).playSound(any(Location.class), eq(GunsCore.ACTION_OPEN_CUE.name()), anyFloat(), anyFloat());

        w.platform.visuals.sounds.clear();
        w.guns().sound(sniper, "action-close", at, sniper.part(ReloadEffects.class).close());
        assertEquals(List.of(), w.platform.visuals.sounds);
        verify(loaded.player, times(1)).playSound(any(Location.class), eq(GunsCore.ACTION_CLOSE_CUE.name()),
                eq(GunsCore.ACTION_CLOSE_CUE.volume()), eq(GunsCore.ACTION_CLOSE_CUE.pitch()));

        // 4. Custom gun id with configured vanilla action effects -> vanilla only (bundled IDs only)
        GunType custom = w.type("custom-shotgun");
        w.platform.visuals.sounds.clear();
        w.guns().sound(custom, "action-open", at, custom.part(ReloadEffects.class).open());
        assertEquals(List.of("minecraft:block.note_block.hat"), w.platform.visuals.sounds);
        verify(loaded.player, never()).playSound(any(Location.class), eq(GunsCore.ACTION_OPEN_CUE.name()), anyFloat(), anyFloat());

        // 5. Bundled rifle without configured effects.action-open.sounds in YAML -> default vanilla only
        GunType rifle = w.type("rifle");
        w.platform.visuals.sounds.clear();
        w.guns().sound(rifle, "action-open", at, rifle.part(ReloadEffects.class).open());
        assertEquals(List.of("minecraft:block.note_block.hat"), w.platform.visuals.sounds);
        verify(loaded.player, never()).playSound(any(Location.class), eq(GunsCore.ACTION_OPEN_CUE.name()), anyFloat(), anyFloat());

        // 6. Regular gun shoot and BOTH muting are completely unchanged
        GunWorld defaultWorld = start(dir.resolve("defaults"), "delivery: none", "sounds: both");
        assertEquals(PackWorld.bundledFallbacks(),
                GunsCore.fallbackSounds(defaultWorld.guns().registry().all(), defaultWorld.core.catalog()));
        byte[] mute = defaultWorld.guns().pack().built().entries().get(PackBuilder.MUTE_FILE);
        assertNotNull(mute);
        JsonObject muteJson = JsonParser.parseString(new String(mute, StandardCharsets.UTF_8)).getAsJsonObject();
        assertFalse(muteJson.has("block.note_block.hat"));
        assertFalse(muteJson.has("block.piston.contract"));
        assertFalse(muteJson.has("block.piston.extend"));

        Mocks.TestPlayer shooter = PackWorld.join(defaultWorld, "Shooter", null);
        defaultWorld.hold(shooter, "rifle", 0);
        defaultWorld.platform.visuals.sounds.clear();
        defaultWorld.guns().input(shooter.player, GunTrigger.Key.RIGHT_CLICK);
        assertTrue(defaultWorld.platform.visuals.sounds.contains("minecraft:entity.zombie.attack_iron_door"),
                defaultWorld.platform.visuals.sounds.toString());
        assertTrue(defaultWorld.platform.visuals.sounds.contains("ironroost:gun.rifle.shoot"),
                defaultWorld.platform.visuals.sounds.toString());
    }
}
