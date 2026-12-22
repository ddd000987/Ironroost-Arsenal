package tw.sunlittown.ironroost.store;

import org.junit.jupiter.api.Tag;

import java.nio.file.Path;

/** {@link SnapshotReadTest} on a real MySQL or MariaDB server. */
@Tag("mysql")
class MysqlSnapshotReadTest extends SnapshotReadTest {

    @Override
    StorageSettings settings(Path dir) {
        return Fixtures.mysql(Fixtures.uniquePrefix(), "lobby");
    }

    @Override
    void cleanUp(StorageSettings s) {
        Fixtures.dropAll(s);
    }
}
