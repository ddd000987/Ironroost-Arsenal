package tw.sunlittown.ironroost.store;

import org.junit.jupiter.api.Tag;

import java.nio.file.Path;

/** {@link ServerIdentityTest} against a real MySQL or MariaDB server. */
@Tag("mysql")
class MysqlServerIdentityTest extends ServerIdentityTest {

    @Override
    StorageSettings settings(Path dir) {
        return Fixtures.mysql(Fixtures.uniquePrefix(), "test-server");
    }

    @Override
    void cleanUp(StorageSettings s) {
        Fixtures.dropAll(s);
    }
}
