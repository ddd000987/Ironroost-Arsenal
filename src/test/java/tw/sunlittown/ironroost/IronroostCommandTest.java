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
        assertFalse(cmd.onTabComplete(bob.player, command, "ir", new String[] {""}).contains("gun"), "no gun permission, no gun command");
        bob.denied.clear();
        assertEquals(List.of("help", "list", "shop", "repair"), cmd.onTabComplete(bob.player, command, "ir", new String[] {"gun", ""}),
                "give and ammo are for admins");
        assertEquals(List.of("help", "give", "list", "shop", "repair"), cmd.onTabComplete(admin.player, command, "ir", new String[] {"gun", ""}));
        bob.denied.addAll(List.of("ironroost.gun.shop", "ironroost.gun.repair"));
        assertEquals(List.of("help", "list"), cmd.onTabComplete(bob.player, command, "ir", new String[] {"gun", ""}));
        bob.denied.clear();
        assertTrue(cmd.onTabComplete(bob.player, command, "ir", new String[] {"turret", ""}).contains("list"));
        assertFalse(cmd.onTabComplete(bob.player, command, "ir", new String[] {"turret", ""}).contains("give"));
    }
}
