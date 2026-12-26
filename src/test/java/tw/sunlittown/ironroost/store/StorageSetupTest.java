package tw.sunlittown.ironroost.store;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Choosing the storage: SQLite works out of the box as server "standalone"; settings that would put
 * the data somewhere unexpected stop the plugin from starting instead of running on an empty database; a reload
 * never switches databases.
 */
class StorageSetupTest {

    @TempDir
    Path dir;

    void setStorage(String from, String to) throws Exception {
        if (!Files.exists(dir.resolve("config.yml"))) {
            new TestCore(dir).core.stop();
        }
        Path config = dir.resolve("config.yml");
        String text = Files.readString(config);
        assertTrue(text.contains(from), from);
        Files.writeString(config, text.replace(from, to));
    }

    IllegalStateException startFails() {
        FakePlatform platform = new FakePlatform(dir);
        IronroostCore core = new IronroostCore(platform, new SplittableRandom(1));
        IllegalStateException e = assertThrows(IllegalStateException.class, core::start);
        assertFalse(core.running());
        assertTrue(platform.repeating.isEmpty(), "nothing is left running: " + platform.repeating.size());
        return e;
    }

    @Test
    void outOfTheBoxDataGoesToASqliteFileAsServerStandalone() {
        TestCore t = new TestCore(dir);
        StorageService s = t.core.storage();
        assertEquals(StorageType.SQLITE, s.settings().type());
        assertEquals("standalone", s.serverId());
        assertFalse(s.shared());
        assertFalse(s.leases().enabled(), "no leases with one server");
        assertTrue(Files.exists(dir.resolve("data/ironroost.db")));
        assertTrue(t.core.problems().isEmpty(), t.core.problems().toString());
        assertTrue(s.status().connected());
    }

    @Test
    void sqliteWithAServerIdRefusesToStart() throws Exception {
        setStorage("server-id: standalone", "server-id: lobby");
        IllegalStateException e = startFails();
        assertTrue(e.getMessage().contains("can't be shared"), e.getMessage());
    }

    @Test
    void anUnknownStorageTypeRefusesToStart() throws Exception {
        setStorage("type: sqlite", "type: postgres");
        assertTrue(startFails().getMessage().contains("storage.type"));
    }

    @Test
    void mysqlNeedsEachServersOwnName() throws Exception {
        setStorage("type: sqlite", "type: mysql");
        assertTrue(startFails().getMessage().contains("its own name"));
    }

    @Test
    void aMysqlServerThatCantBeReachedRefusesToStart() throws Exception {
        setStorage("type: sqlite", "type: mysql");
        setStorage("server-id: standalone", "server-id: lobby");
        setStorage("port: 3306", "port: 1");
        setStorage("connect-timeout-seconds: 10", "connect-timeout-seconds: 1");
        IllegalStateException e = startFails();
        assertTrue(e.getMessage().contains("Could not connect"), e.getMessage());
        assertFalse(e.getMessage().contains("password"), "the message never shows settings like the password");
    }

    @Test
    void aSqliteFileOnANetworkDriveIsRefused() {
        for (String fs : new String[] {"nfs", "cifs", "smbfs", "fuse.sshfs"}) {
            assertTrue(Database.NETWORK_FILE_SYSTEMS.contains(fs), fs);
        }
        for (String fs : new String[] {"ext4", "xfs", "btrfs", "ntfs", "apfs", "zfs", "tmpfs", "overlay"}) {
            assertFalse(Database.NETWORK_FILE_SYSTEMS.contains(fs), fs);
        }
    }

    @Test
    void aReloadNeverSwitchesDatabases() throws Exception {
        TestCore t = new TestCore(dir);
        StorageService before = t.core.storage();
        Path config = dir.resolve("config.yml");
        Files.writeString(config, Files.readString(config).replace("table-prefix: ir_", "table-prefix: other_")
                .replace("server-id: standalone", "server-id: lobby"));
        var problems = t.core.reload();
        assertTrue(t.core.reloadErrors().isEmpty(), "the reload isn't refused because of storage settings");
        assertSame(before, t.core.storage(), "still the same database");
        assertEquals("ir_", t.core.storageSettings().tablePrefix());
        assertTrue(problems.stream().anyMatch(p -> p.contains("take effect after a restart")), problems.toString());
        assertTrue(problems.stream().anyMatch(p -> p.contains("only used at start")), problems.toString());
    }

    @Test
    void theStorageSettingsAreAddedToAnOlderConfig() throws Exception {
        new TestCore(dir).core.stop();
        Path config = dir.resolve("config.yml");
        String text = Files.readString(config);
        Files.writeString(config, text.substring(0, text.indexOf("# Where turret and drone data is kept")));
        TestCore t = new TestCore(dir);
        assertEquals(StorageType.SQLITE, t.core.storageSettings().type());
        assertTrue(Files.readString(config).contains("storage:"), "the missing section was added with its defaults");
    }

    @Test
    void aConfigFileThatCantBeReadRefusesToStart() throws Exception {
        setStorage("type: sqlite", "type: mysql");
        setStorage("scan-interval-ticks: 5", "scan-interval-ticks: [5");
        IllegalStateException e = startFails();
        assertTrue(e.getMessage().contains("config.yml has a format error"), e.getMessage());
    }
}
