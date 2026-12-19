package tw.sunlittown.ironroost.store;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

/** {@link LeaseTest} against a real MySQL or MariaDB server, plus many servers asking at the same moment. */
@Tag("mysql")
class MysqlLeaseTest extends LeaseTest {

    @Override
    StorageSettings settings(Path dir) {
        return Fixtures.mysql(Fixtures.uniquePrefix(), "test-server");
    }

    @Override
    void cleanUp(StorageSettings s) {
        Fixtures.dropAll(s);
    }

    @Test
    void manyServersAskingAtOnceGiveExactlyOneHolder() throws Exception {
        for (int round = 0; round < 5; round++) {
            UUID p = UUID.randomUUID();
            int servers = 8;
            CountDownLatch go = new CountDownLatch(1);
            ExecutorService pool = Executors.newFixedThreadPool(servers);
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < servers; i++) {
                String id = "server-" + i;
                Callable<Boolean> c = () -> {
                    go.await();
                    return new LeaseRepository(db).acquire(p, id, UUID.randomUUID().toString(), LEASE);
                };
                results.add(pool.submit(c));
            }
            go.countDown();
            int winners = 0;
            for (Future<Boolean> f : results) {
                if (f.get()) {
                    winners++;
                }
            }
            pool.shutdown();
            assertEquals(1, winners, "exactly one of " + servers + " servers got the lease");
        }
    }
}
