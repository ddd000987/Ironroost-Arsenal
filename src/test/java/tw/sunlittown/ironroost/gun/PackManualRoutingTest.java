package tw.sunlittown.ironroost.gun;

import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.event.player.PlayerResourcePackStatusEvent.Status;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.ironroost.gun.pack.GunPackService;
import tw.sunlittown.ironroost.gun.pack.PackSoundRouter;
import tw.sunlittown.turrets.config.Lang;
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
 * Optional manual per-session resource pack declaration ({@code /ars gun pack manual on|off}) for P05/P06:
 * self-only for ordinary gun users under {@code delivery: none}, no admin access to status/rebuild,
 * reset on logout and delivery switch, honored in {@code both} (unmuted/private only) and {@code per-player}.
 */
class PackManualRoutingTest {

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

    private static void switchToChinese(GunWorld w, Path folder) throws Exception {
        var file = folder.resolve("config.yml").toFile();
        var yaml = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
        yaml.set("language", "zh_tw");
        yaml.save(file);
        w.core.turrets().reload();
    }

    @Test
    void ordinaryGunUserCanToggleManualSelfOnlyWithoutAdminPackAccess() throws Exception {
        GunWorld w = start("delivery: none", "sounds: both");
        GunCommand cmd = new GunCommand(w.guns());
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        Mocks.TestPlayer bob = PackWorld.join(w, "Bob", null);
        Mocks.TestPlayer noGun = PackWorld.join(w, "NoGun", null);
        noGun.denied.add(GunsCore.PERM_USE);

        // No admin access to status or rebuild
        ann.messages.clear();
        cmd.onCommand(ann.player, null, "ars gun", new String[] {"pack", "status"});
        assertTrue(ann.lastMessage().contains("permission"), ann.lastMessage());
        ann.messages.clear();
        cmd.onCommand(ann.player, null, "ars gun", new String[] {"pack", "rebuild"});
        assertTrue(ann.lastMessage().contains("permission"), ann.lastMessage());

        // Self-only: extra target argument rejected with usage, bob unaffected
        ann.messages.clear();
        cmd.onCommand(ann.player, null, "ars gun", new String[] {"pack", "manual", "on", "Bob"});
        assertTrue(ann.lastMessage().contains("/ars gun pack manual <on|off>"), ann.lastMessage());
        assertFalse(w.guns().pack().hasConfirmedPack(ann.id));
        assertFalse(w.guns().pack().hasConfirmedPack(bob.id));

        // Player without gun.use cannot use manual
        noGun.messages.clear();
        cmd.onCommand(noGun.player, null, "ars gun", new String[] {"pack", "manual", "on"});
        assertTrue(noGun.lastMessage().contains("permission"), noGun.lastMessage());
        assertFalse(w.guns().pack().hasConfirmedPack(noGun.id));

        // Console rejected as players-only
        ConsoleCommandSender console = mock(ConsoleCommandSender.class);
        when(console.hasPermission(anyString())).thenReturn(true);
        cmd.onCommand(console, null, "ars gun", new String[] {"pack", "manual", "on"});
        ArgumentCaptor<Component> captor = ArgumentCaptor.forClass(Component.class);
        verify(console).sendMessage(captor.capture());
        assertTrue(Lang.plain(captor.getValue()).contains("Only players"), Lang.plain(captor.getValue()));

        // English messages for on / off
        ann.messages.clear();
        cmd.onCommand(ann.player, null, "ars gun", new String[] {"pack", "manual", "on"});
        assertTrue(w.guns().pack().hasConfirmedPack(ann.id));
        assertTrue(ann.lastMessage().contains("Manual resource pack mode on"), ann.lastMessage());

        ann.messages.clear();
        cmd.onCommand(ann.player, null, "ars gun", new String[] {"pack", "manual", "off"});
        assertFalse(w.guns().pack().hasConfirmedPack(ann.id));
        assertTrue(ann.lastMessage().contains("Manual resource pack mode off"), ann.lastMessage());

        // Traditional Chinese messages for on / off / usage
        switchToChinese(w, dir);
        bob.messages.clear();
        cmd.onCommand(bob.player, null, "ars gun", new String[] {"pack", "manual", "on"});
        assertTrue(w.guns().pack().hasConfirmedPack(bob.id));
        assertTrue(bob.lastMessage().contains("開啟手動資源包模式"), bob.lastMessage());

        bob.messages.clear();
        cmd.onCommand(bob.player, null, "ars gun", new String[] {"pack", "manual", "off"});
        assertFalse(w.guns().pack().hasConfirmedPack(bob.id));
        assertTrue(bob.lastMessage().contains("關閉手動資源包模式"), bob.lastMessage());

        bob.messages.clear();
        cmd.onCommand(bob.player, null, "ars gun", new String[] {"pack", "manual"});
        assertTrue(bob.lastMessage().contains("用法：/ars gun pack manual <on|off>"), bob.lastMessage());
    }

    @Test
    void manualCommandAndCompletionOnlyAvailableWhenDeliveryNone() throws Exception {
        GunWorld noneWorld = startIn(dir.resolve("none"), "delivery: none", "sounds: both");
        GunCommand noneCmd = new GunCommand(noneWorld.guns());
        Mocks.TestPlayer ann = PackWorld.join(noneWorld, "Ann", null);
        Mocks.TestPlayer admin = Mocks.admin(noneWorld.platform, "Ada").with(GunCommand.PERM_PACK);
        Mocks.TestPlayer noGun = PackWorld.join(noneWorld, "NoGun", null);
        noGun.denied.add(GunsCore.PERM_USE);

        assertTrue(noneCmd.onTabComplete(ann.player, new String[] {""}).contains("pack"));
        assertEquals(List.of("manual"), noneCmd.onTabComplete(ann.player, new String[] {"pack", ""}));
        assertEquals(List.of("on", "off"), noneCmd.onTabComplete(ann.player, new String[] {"pack", "manual", ""}));
        assertEquals(List.of("off"), noneCmd.onTabComplete(ann.player, new String[] {"pack", "manual", "of"}));
        assertEquals(List.of("status", "rebuild", "manual"), noneCmd.onTabComplete(admin.player, new String[] {"pack", ""}));
        assertFalse(noneCmd.onTabComplete(noGun.player, new String[] {""}).contains("pack"));
        assertEquals(List.of(), noneCmd.onTabComplete(noGun.player, new String[] {"pack", ""}));

        ConsoleCommandSender console = mock(ConsoleCommandSender.class);
        when(console.hasPermission(anyString())).thenReturn(true);
        assertEquals(List.of("status", "rebuild"), noneCmd.onTabComplete(console, new String[] {"pack", ""}));

        // Under delivery: url, manual is rejected and not offered in completion
        GunWorld urlWorld = startIn(dir.resolve("url"), "delivery: url", "url: " + URL, "send-delay-ticks: 0", "sounds: both");
        GunCommand urlCmd = new GunCommand(urlWorld.guns());
        Mocks.TestPlayer ben = PackWorld.join(urlWorld, "Ben", null);
        Mocks.TestPlayer tw = PackWorld.join(urlWorld, "Tw", null).speaking("zh_TW");
        Mocks.TestPlayer urlAdmin = Mocks.admin(urlWorld.platform, "UrlAda").with(GunCommand.PERM_PACK);

        assertFalse(urlCmd.onTabComplete(ben.player, new String[] {""}).contains("pack"));
        assertEquals(List.of(), urlCmd.onTabComplete(ben.player, new String[] {"pack", ""}));
        assertEquals(List.of("status", "rebuild"), urlCmd.onTabComplete(urlAdmin.player, new String[] {"pack", ""}));

        ben.messages.clear();
        urlCmd.onCommand(ben.player, null, "ars gun", new String[] {"pack", "manual", "on"});
        assertTrue(ben.lastMessage().contains("delivery: none"), ben.lastMessage());
        assertFalse(urlWorld.guns().pack().hasConfirmedPack(ben.id));

        switchToChinese(urlWorld, dir.resolve("url"));
        tw.messages.clear();
        urlCmd.onCommand(tw.player, null, "ars gun", new String[] {"pack", "manual", "on"});
        assertTrue(tw.lastMessage().contains("delivery: none"), tw.lastMessage());
        assertTrue(tw.lastMessage().contains("手動設定"), tw.lastMessage());
    }

    @Test
    void bothModeUsesManualConfirmationForUnitAndFeedbackWhileKeepingRifleBothBehavior() {
        GunWorld w = start("delivery: none", "sounds: both");
        GunCommand cmd = new GunCommand(w.guns());
        Mocks.TestPlayer manual = PackWorld.join(w, "Manual", null);
        Mocks.TestPlayer plain = PackWorld.join(w, "Plain", null);

        cmd.onCommand(manual.player, null, "ars gun", new String[] {"pack", "manual", "on"});
        assertTrue(w.guns().pack().hasConfirmedPack(manual.id));
        assertTrue(w.guns().pack().anyConfirmedPack());
        assertFalse(w.guns().pack().hasConfirmedPack(plain.id));

        // Unit sound (playUnmuted): manual gets pack only, plain gets vanilla only, no world sound
        Location at = new Location(Mocks.WORLD, 0, 64, 0);
        w.platform.visuals.sounds.clear();
        w.guns().soundRouter().playUnmuted(at, UNIT_VANILLA, UNIT_PACKED);
        assertEquals(List.of(), w.platform.visuals.sounds, "no extra world vanilla sound");
        verify(manual.player).playSound(at, UNIT_PACKED.name(), UNIT_PACKED.volume(), UNIT_PACKED.pitch());
        verify(manual.player, never()).playSound(any(Location.class), eq(UNIT_VANILLA.name()), anyFloat(), anyFloat());
        verify(plain.player).playSound(at, UNIT_VANILLA.name(), UNIT_VANILLA.volume(), UNIT_VANILLA.pitch());
        verify(plain.player, never()).playSound(any(Location.class), eq(UNIT_PACKED.name()), anyFloat(), anyFloat());

        // Feedback sound (playPrivate): manual gets pack hit, plain gets vanilla hit
        w.guns().soundRouter().playPrivate(manual.player, GunHitFeedback.VANILLA_HIT, GunHitFeedback.PACK_HIT);
        w.guns().soundRouter().playPrivate(plain.player, GunHitFeedback.VANILLA_HIT, GunHitFeedback.PACK_HIT);
        Location manualAt = manual.player.getLocation();
        verify(manual.player).playSound(manualAt, GunHitFeedback.PACK_HIT.name(),
                GunHitFeedback.PACK_HIT.volume(), GunHitFeedback.PACK_HIT.pitch());
        verify(manual.player, never()).playSound(any(Location.class), eq(GunHitFeedback.VANILLA_HIT.name()), anyFloat(), anyFloat());
        Location plainAt = plain.player.getLocation();
        verify(plain.player).playSound(plainAt, GunHitFeedback.VANILLA_HIT.name(),
                GunHitFeedback.VANILLA_HIT.volume(), GunHitFeedback.VANILLA_HIT.pitch());
        verify(plain.player, never()).playSound(any(Location.class), eq(GunHitFeedback.PACK_HIT.name()), anyFloat(), anyFloat());

        // Rifle shot in BOTH mode still plays both world sounds
        w.hold(manual, "rifle", 0);
        w.platform.visuals.sounds.clear();
        w.guns().input(manual.player, GunTrigger.Key.RIGHT_CLICK);
        assertTrue(w.platform.visuals.sounds.contains("minecraft:entity.zombie.attack_iron_door"), w.platform.visuals.sounds.toString());
        assertTrue(w.platform.visuals.sounds.contains("ironroost:gun.rifle.shoot"), w.platform.visuals.sounds.toString());

        // Switching manual off reverts unit sound back to world vanilla
        cmd.onCommand(manual.player, null, "ars gun", new String[] {"pack", "manual", "off"});
        assertFalse(w.guns().pack().hasConfirmedPack(manual.id));
        assertFalse(w.guns().pack().anyConfirmedPack());
        w.platform.visuals.sounds.clear();
        w.guns().soundRouter().playUnmuted(at, UNIT_VANILLA, UNIT_PACKED);
        assertEquals(List.of(UNIT_VANILLA.name()), w.platform.visuals.sounds);
    }

    @Test
    void perPlayerHonorsManualDeclarationsWhileKeepingAssumeLoadedDefault() {
        // assume-loaded: false (default) + manual on
        GunWorld offDefault = startIn(dir.resolve("assume-off"), "delivery: none", "assume-loaded: false", "sounds: per-player");
        GunCommand offCmd = new GunCommand(offDefault.guns());
        Mocks.TestPlayer ann = PackWorld.join(offDefault, "Ann", null);
        Mocks.TestPlayer bob = PackWorld.join(offDefault, "Bob", null);

        assertFalse(offDefault.guns().pack().usesPackSounds(ann.id));
        assertFalse(offDefault.guns().pack().usesPackSounds(bob.id));

        offCmd.onCommand(ann.player, null, "ars gun", new String[] {"pack", "manual", "on"});
        assertTrue(offDefault.guns().pack().usesPackSounds(ann.id));
        assertFalse(offDefault.guns().pack().usesPackSounds(bob.id));
        assertTrue(offDefault.guns().pack().anyPackSounds());

        Location at = new Location(Mocks.WORLD, 0, 64, 0);
        offDefault.platform.visuals.sounds.clear();
        offDefault.guns().soundRouter().playUnmuted(at, UNIT_VANILLA, UNIT_PACKED);
        verify(ann.player).playSound(at, UNIT_PACKED.name(), UNIT_PACKED.volume(), UNIT_PACKED.pitch());
        verify(bob.player).playSound(at, UNIT_VANILLA.name(), UNIT_VANILLA.volume(), UNIT_VANILLA.pitch());
        assertEquals(List.of(), offDefault.platform.visuals.sounds);

        // assume-loaded: true + manual off overrides default for that player only
        GunWorld onDefault = startIn(dir.resolve("assume-on"), "delivery: none", "assume-loaded: true", "sounds: per-player");
        GunCommand onCmd = new GunCommand(onDefault.guns());
        Mocks.TestPlayer cat = PackWorld.join(onDefault, "Cat", null);
        Mocks.TestPlayer dan = PackWorld.join(onDefault, "Dan", null);

        assertTrue(onDefault.guns().pack().usesPackSounds(cat.id));
        assertTrue(onDefault.guns().pack().usesPackSounds(dan.id));

        onCmd.onCommand(cat.player, null, "ars gun", new String[] {"pack", "manual", "off"});
        assertFalse(onDefault.guns().pack().usesPackSounds(cat.id));
        assertTrue(onDefault.guns().pack().usesPackSounds(dan.id));

        onDefault.platform.visuals.sounds.clear();
        onDefault.guns().soundRouter().playUnmuted(at, UNIT_VANILLA, UNIT_PACKED);
        verify(cat.player).playSound(at, UNIT_VANILLA.name(), UNIT_VANILLA.volume(), UNIT_VANILLA.pitch());
        verify(cat.player, never()).playSound(any(Location.class), eq(UNIT_PACKED.name()), anyFloat(), anyFloat());
        verify(dan.player).playSound(at, UNIT_PACKED.name(), UNIT_PACKED.volume(), UNIT_PACKED.pitch());
        verify(dan.player, never()).playSound(any(Location.class), eq(UNIT_VANILLA.name()), anyFloat(), anyFloat());
    }

    @Test
    void manualDeclarationResetsOnLogoutAndOnDeliverySwitchAndIgnoresForeignUuids() throws Exception {
        GunWorld w = start("delivery: none", "sounds: both");
        GunCommand cmd = new GunCommand(w.guns());
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        Mocks.TestPlayer bob = PackWorld.join(w, "Bob", null);

        // Foreign UUID status event never confirms pack
        w.guns().pack().statusChanged(ann.player, UUID.randomUUID(), Status.SUCCESSFULLY_LOADED);
        assertFalse(w.guns().pack().hasConfirmedPack(ann.id));
        assertFalse(w.guns().pack().anyConfirmedPack());

        // Logout resets manual declaration
        cmd.onCommand(ann.player, null, "ars gun", new String[] {"pack", "manual", "on"});
        assertTrue(w.guns().pack().hasConfirmedPack(ann.id));
        w.guns().playerLeft(ann.player);
        assertFalse(w.guns().pack().hasConfirmedPack(ann.id));
        assertFalse(w.guns().pack().anyConfirmedPack());

        // Rejoin stays undeclared
        w.core.playerJoined(ann.id);
        w.guns().playerJoined(ann.player);
        assertFalse(w.guns().pack().hasConfirmedPack(ann.id));

        // Delivery switch none -> url clears manual declaration and auto-delivery works normally
        cmd.onCommand(bob.player, null, "ars gun", new String[] {"pack", "manual", "on"});
        assertTrue(w.guns().pack().hasConfirmedPack(bob.id));

        Files.writeString(dir.resolve("config.yml"), """
                config-version: 1
                guns:
                  resource-pack:
                    delivery: url
                    url: %s
                    send-delay-ticks: 0
                    sounds: both
                """.formatted(URL));
        w.core.turrets().reload();

        assertFalse(w.guns().pack().hasConfirmedPack(bob.id), "delivery switch resets manual confirmation");
        assertFalse(w.guns().pack().anyConfirmedPack());

        // Auto-delivery still ignores foreign UUIDs and honors Ironroost-Arsenal PACK_ID
        w.tick();
        w.guns().pack().statusChanged(bob.player, UUID.randomUUID(), Status.SUCCESSFULLY_LOADED);
        assertFalse(w.guns().pack().hasConfirmedPack(bob.id));
        w.guns().pack().statusChanged(bob.player, GunPackService.PACK_ID, Status.SUCCESSFULLY_LOADED);
        assertTrue(w.guns().pack().hasConfirmedPack(bob.id));
        assertTrue(w.guns().pack().anyConfirmedPack());

        // Switching back url -> none does not resurrect old manual declaration
        Files.writeString(dir.resolve("config.yml"), """
                config-version: 1
                guns:
                  resource-pack:
                    delivery: none
                    sounds: both
                """);
        w.core.turrets().reload();
        assertFalse(w.guns().pack().hasConfirmedPack(bob.id));
        assertFalse(w.guns().pack().anyConfirmedPack());
    }
}
