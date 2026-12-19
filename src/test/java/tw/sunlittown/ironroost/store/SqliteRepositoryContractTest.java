package tw.sunlittown.ironroost.store;

import java.nio.file.Path;

class SqliteRepositoryContractTest extends RepositoryContractTest {

    @Override
    StorageSettings settings(Path dir) {
        return Fixtures.sqlite(dir);
    }
}
