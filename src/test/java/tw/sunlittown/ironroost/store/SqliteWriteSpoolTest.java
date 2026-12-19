package tw.sunlittown.ironroost.store;

import java.nio.file.Path;

class SqliteWriteSpoolTest extends WriteSpoolTest {

    @Override
    StorageSettings settings(Path dir) {
        return Fixtures.sqlite(dir);
    }
}
