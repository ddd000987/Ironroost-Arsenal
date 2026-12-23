package tw.sunlittown.ironroost;

import org.bukkit.command.Command;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.command.IronroostCommand;
import tw.sunlittown.turrets.command.TurretCommand;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.List;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class IronroostCommandTest {

    @TempDir
    Path dir;
    FakePlatform platform;
    IronroostCore core;
    IronroostCommand cmd;
    Mocks.TestPlayer bob;
    Mocks.TestPlayer admin;
    final Command command = mock(Command.class);

    @org.junit.jupiter.api.AfterEach
    void stopCore() {
        if (core != null) core.stop();
    }

    @BeforeEach
    void setUp() {
        platform = new FakePlatform(dir);
        core = new IronroostCore(platform, new SplittableRandom(1));
        core.start();
        cmd = new IronroostCommand(core, new TurretCommand(core.turrets()));
        bob = Mocks.player(platform, "Bob");
        admin = Mocks.admin(platform, "Admin");
    }

    void run(Mocks.TestPlayer p, String line) {
        cmd.onCommand(p.player, command, "ir", line.isEmpty() ? new String[0] : line.split(" "));
    }

    @Test
    void helpShowsTheRootCommandsAndHidesReloadFromPlayers() {
        run(bob, "help");
        String all = String.join("\n", bob.messages);
        assertTrue(all.contains("/ir turret help"), all);
        assertTrue(all.contains("/ir shop"), all);
        assertFalse(all.contains("/ir reload"), all);
        run(admin, "help");
        assertTrue(String.join("\n", admin.messages).contains("/ir reload"));
    }

    @Test
    void turretCommandsRunUnderIrTurretWithThatLabelInTheirHelp() {
        run(bob, "turret help");
        String all = String.join("\n", bob.messages);
        assertTrue(all.contains("/ir turret list"), all);
    }

    @Test
    void reloadNeedsThePermission() {
        run(bob, "reload");
        assertTrue(bob.lastMessage().contains(tw.sunlittown.turrets.config.Lang.plain(core.turrets().lang().get("command.no-permission"))), bob.lastMessage());
        run(admin, "reload");
        assertFalse(admin.lastMessage().contains(tw.sunlittown.turrets.config.Lang.plain(core.turrets().lang().get("command.no-permission"))));
    }

    @Test
    void anUnknownSubcommandPointsToHelp() {
        run(bob, "dance");
        assertTrue(bob.lastMessage().contains("/ir help"), bob.lastMessage());
    }

    @Test
    void tabCompletionOffersOnlyWhatTheSenderMayUse() {
        assertEquals(List.of("help", "menu", "turret", "drone", "gun", "shop", "ammo"), cmd.onTabComplete(bob.player, command, "ir", new String[] {""}));
        assertEquals(List.of("help", "menu", "turret", "drone", "gun", "shop", "ammo", "reload"),
                cmd.onTabComplete(admin.player, command, "ir", new String[] {""}));
        assertEquals(List.of("turret"), cmd.onTabComplete(bob.player, command, "ir", new String[] {"tu"}));
        bob.denied.addAll(List.of("ironroost.gun.use", "ironroost.gun.command.list"));
        assertTrue(cmd.onTabComplete(bob.player, command, "ir", new String[] {""}).contains("gun"), "the shop is still theirs");
        bob.denied.addAll(List.of("ironroost.gun.shop", "ironroost.gun.repair"));
        assertFalse(cmd.onTabComplete(bob.player, command, "ir", new String[] {""}).contains("gun"), "no gun permission, no gun command");
        bob.denied.clear();
        assertEquals(List.of("help", "list", "shop", "repair", "pack"), cmd.onTabComplete(bob.player, command, "ir", new String[] {"gun", ""}),
                "give and ammo are for admins; pack manual is available under delivery: none");
        assertEquals(List.of("help", "give", "list", "shop", "repair", "pack"), cmd.onTabComplete(admin.player, command, "ir", new String[] {"gun", ""}));
        bob.denied.addAll(List.of("ironroost.gun.shop", "ironroost.gun.repair"));
        assertEquals(List.of("help", "list", "pack"), cmd.onTabComplete(bob.player, command, "ir", new String[] {"gun", ""}));
        bob.denied.clear();
        assertTrue(cmd.onTabComplete(bob.player, command, "ir", new String[] {"turret", ""}).contains("list"));
        assertFalse(cmd.onTabComplete(bob.player, command, "ir", new String[] {"turret", ""}).contains("give"));
    }

    @Test
    void helpShowsTheGunAndDroneLinesByTheSameRuleAsTabCompletion() {
        bob.denied.addAll(List.of("ironroost.gun.use", "ironroost.gun.command.list", "ironroost.gun.shop", "ironroost.gun.repair",
                "ironroost.drone.use"));
        run(bob, "help");
        String all = String.join("\n", bob.messages);
        assertFalse(all.contains("/ir gun help"), all);
        assertFalse(all.contains("/ir drone help"), all);
        assertFalse(all.contains("/ir shop"), all);
        assertTrue(all.contains("/ir turret help"), all);
        bob.messages.clear();
        bob.with("ironroost.gun.command.pack");
        run(bob, "help");
        assertTrue(String.join("\n", bob.messages).contains("/ir gun help"), "a pack admin without gun.use still gets the gun commands");
        assertTrue(cmd.onTabComplete(bob.player, command, "ir", new String[] {""}).contains("gun"));
    }

    @Test
    void anUnknownGunSubcommandPointsToGunHelp() {
        run(bob, "gun dance");
        assertTrue(bob.lastMessage().contains("/ir gun help"), bob.lastMessage());
    }

    @Test
    void theAmmoListTellsGunAdminsHowToGiveGunAmmo() {
        admin.with(tw.sunlittown.ironroost.gun.GunCommand.PERM_GIVE_AMMO);
        run(admin, "ammo");
        String all = String.join("\n", admin.messages);
        assertTrue(all.contains("/ir turret giveammo"), all);
        assertTrue(all.contains("/ir gun ammo"), all);
        run(bob, "ammo");
        assertFalse(String.join("\n", bob.messages).contains("giveammo"));
        assertFalse(String.join("\n", bob.messages).contains("/ir gun ammo"));
    }

    @Test
    void droneHelpShowsPlayerLinesOnlyToThoseWhoMayUseDrones() {
        run(bob, "drone help");
        String all = String.join("\n", bob.messages);
        assertTrue(all.contains("/ir drone activate"), all);
        assertTrue(all.contains("/ir drone list"), "everyone may list their own drones: " + all);
        bob.messages.clear();
        bob.denied.add("ironroost.drone.use");
        run(bob, "drone help");
        all = String.join("\n", bob.messages);
        assertFalse(all.contains("/ir drone activate"), all);
        assertFalse(all.contains("/ir drone list"), all);
    }

    @Test
    void listingYourOwnDronesNeedsDroneUse() {
        bob.denied.add("ironroost.drone.use");
        run(bob, "drone list");
        assertTrue(bob.lastMessage().contains(tw.sunlittown.turrets.config.Lang.plain(
                core.turrets().lang().get("drone.no-permission", "type", ""))), bob.lastMessage());
    }

    @Test
    void untrustSuggestsPlayerNames() {
        assertTrue(cmd.onTabComplete(bob.player, command, "ir", new String[] {"turret", "untrust", ""}).contains("Admin"));
    }

    @Test
    void aControllerFromTheConsoleWithoutAPlayerShowsTheUsage() {
        org.bukkit.command.ConsoleCommandSender console = mock(org.bukkit.command.ConsoleCommandSender.class);
        org.mockito.Mockito.when(console.hasPermission(org.mockito.ArgumentMatchers.anyString())).thenReturn(true);
        cmd.onCommand(console, command, "ir", new String[] {"drone", "controller"});
        var said = org.mockito.ArgumentCaptor.forClass(net.kyori.adventure.text.Component.class);
        org.mockito.Mockito.verify(console).sendMessage(said.capture());
        String text = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(said.getValue());
        assertTrue(text.contains("/ir drone controller [player]"), text);
    }
}
