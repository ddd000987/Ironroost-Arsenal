package tw.sunlittown.ironroost;

import net.kyori.adventure.text.Component;
import org.bukkit.command.Command;
import org.bukkit.command.ConsoleCommandSender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.command.IronroostCommand;
import tw.sunlittown.ironroost.store.Database;
import tw.sunlittown.ironroost.store.StorageSettings;
import tw.sunlittown.turrets.command.TurretCommand;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** A whole run of /ars migrate-storage, copying into a second SQLite file that stands in for MySQL. */
class MigrateCommandTest {

    @TempDir
    Path dir;
    @TempDir
    Path targetDir;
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
        cmd.migrationForTests((settings, folder) -> Database.open(StorageSettings.DEFAULTS, targetDir), 300);
        consoleSender = mock(ConsoleCommandSender.class);
        when(consoleSender.hasPermission(org.mockito.ArgumentMatchers.anyString())).thenReturn(true);
        doAnswer(i -> console.add(Lang.plain(i.getArgument(0)))).when(consoleSender).sendMessage(any(Component.class));
    }

    @AfterEach
    void tearDown() {
        core.turrets().storage().database().afterCommitForTests(null);
        core.turrets().storage().setShutdownWait(0);
        core.stop();
    }

    void migrate() {
        cmd.onCommand(consoleSender, command, "ars", new String[] {"migrate-storage", "sqlite", "mysql", "lobby"});
    }

    String output() {
        return String.join("\n", console);
    }

    String message(String key, Object... args) {
        List<String> got = new ArrayList<>();
        ConsoleCommandSender to = mock(ConsoleCommandSender.class);
        doAnswer(i -> got.add(Lang.plain(i.getArgument(0)))).when(to).sendMessage(any(Component.class));
        core.turrets().lang().send(to, key, args);
        return got.get(0);
    }

    void placeTurret() {
        Mocks.TestPlayer bob = Mocks.player(platform, "Bob");
        var type = core.turrets().types().get("burst");
        platform.putBlock(TestCore.pos(3, 64, 3), type.block());
        assertNotNull(core.turrets().service().place(bob.player, type, TestCore.pos(3, 64, 3)));
        platform.players.clear();
    }

    @Test
    void aCopySaysToRestartBeforeAnyonePlays() {
        placeTurret();
        migrate();
        assertTrue(output().contains("Copied"), output());
        assertTrue(console.contains(message("migrate.restart-now")), output());
        assertFalse(console.contains(message("migrate.players-joined", "count", 1)), output());
    }

    @Test
    void aPlayerWhoJoinedDuringTheCopyIsReported() {
        placeTurret();
        platform.holdAsync = true;
        migrate();
        Mocks.player(platform, "Late");
        platform.holdAsync = false;
        List.copyOf(platform.heldAsync).forEach(Runnable::run);
        assertTrue(console.contains(message("migrate.players-joined", "count", 1)), output());
    }

    /** What they did before leaving again is not in the copy either. */
    @Test
    void aPlayerWhoCameAndWentDuringTheCopyIsReported() {
        placeTurret();
        platform.holdAsync = true;
        migrate();
        Mocks.TestPlayer late = Mocks.player(platform, "Late");
        core.playerJoined(late.player.getUniqueId());
        core.playerLeft(late.player.getUniqueId());
        platform.players.clear();
        platform.holdAsync = false;
        List.copyOf(platform.heldAsync).forEach(Runnable::run);
        assertTrue(console.contains(message("migrate.joined-during")), output());
        assertFalse(console.contains(message("migrate.restart-now")), output());
    }

    @Test
    void anErrorWithoutAMessageIsStillAFailure() {
        placeTurret();
        core.turrets().storage().database().afterCommitForTests(() -> {
            throw new IllegalStateException();
        });
        migrate();
        assertFalse(output().contains("Copied"), output());
        assertTrue(output().contains("failed") && output().contains("IllegalStateException"), output());
    }

    @Test
    void changesThatCannotBeSavedStopTheCopy() throws Exception {
        core.turrets().storage().database().read(c -> {
            try (Statement st = c.createStatement()) {
                st.execute("CREATE TRIGGER ir_test_block BEFORE INSERT ON ir_units BEGIN SELECT RAISE(ABORT, 'blocked'); END");
            }
            return null;
        });
        placeTurret();
        migrate();
        assertFalse(output().contains("Copied"), output());
        assertTrue(console.contains(message("migrate.unsaved", "count", 1)), output());
        assertFalse(java.nio.file.Files.exists(targetDir.resolve("data/ironroost.db")), "the target isn't even opened");
    }

    @Test
    void onlyOneCopyRunsAtATime() {
        placeTurret();
        platform.holdAsync = true;
        migrate();
        console.clear();
        migrate();
        assertTrue(console.contains(message("migrate.running")), output());
        assertFalse(output().contains("Copying"), output());
        platform.holdAsync = false;
        console.clear();
        List.copyOf(platform.heldAsync).forEach(Runnable::run);
        assertEquals(1, console.stream().filter(m -> m.contains("Copied")).count(), output());
        console.clear();
        migrate();
        assertTrue(output().contains("already has Ironroost-Arsenal data"), "a new run is possible again: " + output());
    }
}
