package tw.sunlittown.ironroost;

import net.kyori.adventure.text.Component;
import org.bukkit.command.Command;
import org.bukkit.command.ConsoleCommandSender;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.command.IronroostCommand;
import tw.sunlittown.turrets.command.TurretCommand;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** /ars status and /ars migrate-storage (plan sections 7.1 and 8.1). */
class StorageCommandTest {

    @TempDir
    Path dir;
    FakePlatform platform;
    IronroostCore core;
    IronroostCommand cmd;
    final Command command = mock(Command.class);
    final List<String> console = new ArrayList<>();
    ConsoleCommandSender consoleSender;

    @BeforeEach
    void setUp() {
        platform = new FakePlatform(dir);
        core = new IronroostCore(platform, new SplittableRandom(1));
        core.start();
        cmd = new IronroostCommand(core, new TurretCommand(core.turrets()));
        consoleSender = mock(ConsoleCommandSender.class);
        when(consoleSender.hasPermission(org.mockito.ArgumentMatchers.anyString())).thenReturn(true);
        doAnswer(i -> console.add(Lang.plain(i.getArgument(0)))).when(consoleSender).sendMessage(any(Component.class));
    }

    String consoleRun(String line) {
        console.clear();
        cmd.onCommand(consoleSender, command, "ars", line.split(" "));
        return String.join("\n", console);
    }

    @Test
    void theNetworkListReadsTheDatabaseAndShowsTheServer() {
        Mocks.TestPlayer bob = Mocks.player(platform, "Bob");
        var type = core.turrets().types().get("burst");
        platform.putBlock(tw.sunlittown.turrets.testkit.TestCore.pos(3, 64, 3), type.block());
        assertNotNull(core.turrets().service().place(bob.player, type, tw.sunlittown.turrets.testkit.TestCore.pos(3, 64, 3)));
        String out = consoleRun("turret list network");
        assertTrue(out.contains("standalone") && out.contains("Bob"), out);
        cmd.onCommand(bob.player, command, "ars", new String[] {"turret", "list", "network"});
        assertFalse(bob.messages.stream().anyMatch(m -> m.contains("standalone")), "players may not list everyone's");
    }

    @Test
    void statusTellsWhenARequiredProtectionPluginIsMissing() throws Exception {
        java.nio.file.Path c = dir.resolve("config.yml");
        java.nio.file.Files.writeString(c, java.nio.file.Files.readString(c).replace("  required-plugins: []", "  required-plugins: [WorldGuard]"));
        core.turrets().reload();
        String out = consoleRun("status");
        assertTrue(out.contains("Required protection plugins missing: worldguard"), out);
    }

    @Test
    void statusShowsTheStorageAndWhichOptionalPluginsAreThere() {
        String out = consoleRun("status");
        assertTrue(out.contains("SQLite"), out);
        assertTrue(out.contains("standalone"), out);
        assertTrue(out.contains(Lang.plain(core.turrets().lang().get("status.database-ok"))), out);
        for (String p : IronroostCommand.OPTIONAL_PLUGINS) {
            assertTrue(out.contains(p + " (not found)"), "with nothing installed every optional plugin is reported missing (X09): " + out);
        }
        assertFalse(out.contains("Other servers"), "nothing about other servers with SQLite");
        assertFalse(out.contains("Required protection plugins"), "none required by default");
        Mocks.TestPlayer bob = Mocks.player(platform, "Bob");
        cmd.onCommand(bob.player, command, "ars", new String[] {"status"});
        assertEquals(Lang.plain(core.turrets().lang().get("command.no-permission")),
                bob.lastMessage().substring(bob.lastMessage().length() - Lang.plain(core.turrets().lang().get("command.no-permission")).length()));
    }

    @Test
    void migrateStorageIsForTheConsoleWithNobodyOnline() {
        Mocks.TestPlayer admin = Mocks.admin(platform, "Admin");
        cmd.onCommand(admin.player, command, "ars", new String[] {"migrate-storage", "sqlite", "mysql", "lobby"});
        assertTrue(admin.lastMessage().contains("console"), admin.lastMessage());
        assertTrue(consoleRun("migrate-storage sqlite mysql lobby").contains("Players are online"));
        platform.players.clear();
        assertTrue(consoleRun("migrate-storage mysql sqlite lobby").contains("Usage"));
        assertTrue(consoleRun("migrate-storage sqlite mysql").contains("Usage"));
        assertTrue(consoleRun("migrate-storage sqlite mysql standalone").contains("can't be a server id"));
        assertTrue(consoleRun("migrate-storage sqlite mysql bad/name").contains("can't be a server id"));
    }

    @Test
    void migrateStorageReportsAFailureAndLeavesTheSourceAsItIs() {
        platform.players.clear();
        // config.yml's mysql section points at localhost:3306 with no server there (in this test)
        String out = consoleRun("migrate-storage sqlite mysql lobby");
        assertTrue(out.contains("Copying") || out.contains("failed"), out);
        assertTrue(core.turrets().storage().status().connected(), "this server keeps working on its SQLite file");
    }

    @Test
    void tabCompletionOffersTheStorageCommandsToWhoMayUseThem() {
        assertTrue(cmd.onTabComplete(consoleSender, command, "ars", new String[] {""}).containsAll(List.of("status", "migrate-storage")));
        assertEquals(List.of("sqlite"), cmd.onTabComplete(consoleSender, command, "ars", new String[] {"migrate-storage", ""}));
        Mocks.TestPlayer bob = Mocks.player(platform, "Bob");
        assertFalse(cmd.onTabComplete(bob.player, command, "ars", new String[] {""}).contains("migrate-storage"));
    }
}
