package tw.sunlittown.ironroost.store;

import org.junit.jupiter.api.Tag;

import java.nio.file.Path;

/** {@link WriteSpoolTest} against a real MySQL or MariaDB server (mvn -Pmysql test). */
@Tag("mysql")
class MysqlWriteSpoolTest extends WriteSpoolTest {

    @Override
    StorageSettings settings(Path dir) {
        return Fixtures.mysql(Fixtures.uniquePrefix(), "test-server");
    }

    @Override
    void cleanUp(StorageSettings s) {
        Fixtures.dropAll(s);
    }
}
