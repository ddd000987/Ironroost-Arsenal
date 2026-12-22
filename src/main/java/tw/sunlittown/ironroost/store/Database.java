package tw.sunlittown.ironroost.store;

import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Connections to the database, through JDBC. SQLite uses one connection that one thread at a time borrows
 * (SQLite writes one thing at a time anyway); MySQL/MariaDB keeps a small pool. Neither driver is packed in the
 * plugin: Paper ships both (sqlite-jdbc and mysql-connector-j), and they are looked up by class name.
 *
 * <p>Never call this on the server's main thread except at start and stop: queries can wait on the network.
 */
public final class Database implements AutoCloseable {

    /** Work done with one connection; may throw SQLException. */
    @FunctionalInterface
    public interface Work<T> {
        T run(Connection c) throws SQLException;
    }

    /** Marks a failure of the commit itself: the database may have saved the work and only the answer got lost. */
    private static final class CommitUnanswered extends Exception {
        CommitUnanswered() {
            super("the commit got no answer", null, false, false);
        }
    }

    /** True if this failure of {@link #transaction} happened at the commit, so the work may be in the database. */
    public static boolean maybeCommitted(SQLException e) {
        for (Throwable t : e.getSuppressed()) {
            if (t instanceof CommitUnanswered) {
                return true;
            }
        }
        return false;
    }

    /** For tests: runs after each commit, and may fail as a lost connection would. */
    @FunctionalInterface
    public interface AfterCommit {
        void run() throws SQLException;
    }

    private volatile AfterCommit afterCommit;

    public void afterCommitForTests(AfterCommit hook) {
        this.afterCommit = hook;
    }

    static final String SQLITE_DRIVER = "org.sqlite.JDBC";
    static final String MYSQL_DRIVER = "com.mysql.cj.jdbc.Driver";
    /** File systems a SQLite file must not be on: they are usually shared by several machines. */
    static final Set<String> NETWORK_FILE_SYSTEMS = Set.of("nfs", "nfs4", "cifs", "smb", "smbfs", "smb2", "smb3",
            "fuse.sshfs", "sshfs", "afpfs", "webdav", "davfs", "fuse.davfs2", "9p", "ceph", "glusterfs", "fuse.glusterfs");

    private final Dialect dialect;
    private final String prefix;
    private final Driver driver;
    private final String url;
    private final Properties props;
    private final int poolSize;
    private final int timeoutSeconds;
    private final String description;

    private final ReentrantLock lock = new ReentrantLock(true);
    private final Condition returned = lock.newCondition();
    private final Deque<Connection> idle = new ArrayDeque<>();
    private int open;
    private boolean closed;

    private Database(Dialect dialect, String prefix, Driver driver, String url, Properties props, int poolSize,
                     int timeoutSeconds, String description) {
        this.dialect = dialect;
        this.prefix = prefix;
        this.driver = driver;
        this.url = url;
        this.props = props;
        this.poolSize = poolSize;
        this.timeoutSeconds = timeoutSeconds;
        this.description = description;
    }

    /** Connects (and checks the connection works). The message of the exception says what to fix. */
    public static Database open(StorageSettings s, Path dataFolder) throws StorageException {
        Database db;
        if (s.type() == StorageType.SQLITE) {
            Path file = s.sqlitePath(dataFolder);
            try {
                Files.createDirectories(file.getParent());
                String fs = fileSystemType(file.getParent());
                if (fs != null && NETWORK_FILE_SYSTEMS.contains(fs.toLowerCase(Locale.ROOT))) {
                    throw new StorageException("The SQLite file " + file + " is on a network drive (" + fs + "). A SQLite file"
                            + " can't be shared or used safely over a network; keep it on the server's own disk, or use"
                            + " storage.type: mysql to share data between servers.");
                }
            } catch (java.io.IOException e) {
                throw new StorageException("The folder for " + file + " could not be made: " + e.getMessage(), e);
            }
            Properties p = new Properties();
            p.setProperty("busy_timeout", "10000");
            p.setProperty("foreign_keys", "false");
            db = new Database(Dialect.SQLITE, s.tablePrefix(), driver(SQLITE_DRIVER, "SQLite"), "jdbc:sqlite:" + file.toAbsolutePath(),
                    p, 1, s.connectTimeoutSeconds(), "SQLite " + file);
        } else {
            Properties p = new Properties();
            p.setProperty("user", s.username());
            p.setProperty("password", s.password());
            p.setProperty("connectTimeout", Integer.toString(s.connectTimeoutSeconds() * 1000));
            p.setProperty("socketTimeout", Integer.toString(Math.max(30, s.connectTimeoutSeconds() * 3) * 1000));
            p.setProperty("characterEncoding", "UTF-8");
            p.setProperty("connectionTimeZone", "UTC");
            p.setProperty("rewriteBatchedStatements", "true");
            p.setProperty("tcpKeepAlive", "true");
            p.putAll(s.properties());
            db = new Database(Dialect.MYSQL, s.tablePrefix(), driver(MYSQL_DRIVER, "MySQL"),
                    "jdbc:mysql://" + s.host() + ":" + s.port() + "/" + s.database(), p, s.poolSize(), s.connectTimeoutSeconds(),
                    "MySQL/MariaDB " + s.host() + ":" + s.port() + "/" + s.database());
        }
        try {
            db.read(c -> {
                if (db.dialect == Dialect.SQLITE) {
                    try (Statement st = c.createStatement()) {
                        st.execute("PRAGMA journal_mode=WAL");
                        st.execute("PRAGMA synchronous=NORMAL");
                    }
                }
                return null;
            });
        } catch (SQLException e) {
            db.close();
            throw new StorageException("Could not connect to " + db.description + ": " + e.getMessage(), e);
        } catch (RuntimeException | Error e) {
            db.close();
            throw e;
        }
        return db;
    }

    private static Driver driver(String className, String what) throws StorageException {
        try {
            Class<?> c = Class.forName(className, true, Database.class.getClassLoader());
            return (Driver) c.getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException | LinkageError e) {
            throw new StorageException("The " + what + " database driver (" + className + ") is missing. Paper includes it;"
                    + " this server software may not. Use Paper 26.4 or a fork of it.", e);
        }
    }

    private static String fileSystemType(Path dir) {
        try {
            FileStore store = Files.getFileStore(dir);
            return store.type();
        } catch (java.io.IOException | RuntimeException e) {
            return null;
        }
    }

    public Dialect dialect() {
        return dialect;
    }

    /** A table's real name (with the configured prefix). */
    public String table(String name) {
        return prefix + name;
    }

    public String prefix() {
        return prefix;
    }

    public String description() {
        return description;
    }

    /** Runs work with a connection in auto-commit mode. */
    public <T> T read(Work<T> work) throws SQLException {
        Connection c = borrow();
        boolean broken = false;
        try {
            return work.run(c);
        } catch (SQLException e) {
            broken = isConnectionError(e);
            throw e;
        } finally {
            giveBack(c, broken);
        }
    }

    /** Runs work in one transaction: all of it is saved, or (on any exception) none of it. */
    public <T> T transaction(Work<T> work) throws SQLException {
        return inTransaction(work, false);
    }

    /**
     * Runs several queries that must see one moment's data: a server writing between them doesn't show up half way.
     * For reading only.
     */
    public <T> T snapshot(Work<T> work) throws SQLException {
        return inTransaction(work, true);
    }

    private <T> T inTransaction(Work<T> work, boolean snapshot) throws SQLException {
        Connection c = borrow();
        boolean broken = false;
        try {
            if (snapshot && dialect == Dialect.MYSQL) {
                // for this one transaction: a server set to READ COMMITTED would let each query see newer data
                try (Statement st = c.createStatement()) {
                    st.execute("SET TRANSACTION ISOLATION LEVEL REPEATABLE READ");
                }
            }
            c.setAutoCommit(false);
            try {
                T result = work.run(c);
                try {
                    c.commit();
                    AfterCommit hook = snapshot ? null : afterCommit;
                    if (hook != null) {
                        hook.run();
                    }
                } catch (SQLException e) {
                    e.addSuppressed(new CommitUnanswered());
                    throw e;
                }
                return result;
            } catch (Throwable e) {
                // any failure (an Error too) is rolled back: switching auto-commit back on below would otherwise
                // commit the half-done work
                try {
                    c.rollback();
                } catch (SQLException rollback) {
                    broken = true;
                    e.addSuppressed(rollback);
                }
                throw e;
            } finally {
                try {
                    c.setAutoCommit(true);
                } catch (SQLException e) {
                    broken = true;
                }
            }
        } catch (SQLException e) {
            broken = broken || isConnectionError(e);
            throw e;
        } finally {
            giveBack(c, broken);
        }
    }

    private Connection borrow() throws SQLException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(Math.max(1, timeoutSeconds));
        lock.lock();
        try {
            while (true) {
                if (closed) {
                    throw new SQLException("The database connection is closed", "08003");
                }
                Connection c = idle.pollFirst();
                if (c != null) {
                    if (dialect == Dialect.SQLITE || c.isValid(2)) {
                        return c;
                    }
                    open--;
                    quietClose(c);
                    continue;
                }
                if (open < poolSize) {
                    open++;
                    try {
                        Connection made = driver.connect(url, props);
                        if (made == null) {
                            throw new SQLException("The driver did not accept " + url, "08001");
                        }
                        if (dialect == Dialect.MYSQL) {
                            // the database clock is read as UNIX_TIMESTAMP(CURRENT_TIMESTAMP(3)); in a session time zone
                            // with daylight saving that is an hour off once a year, so every session runs in UTC
                            try (Statement st = made.createStatement()) {
                                st.execute("SET time_zone = '+00:00'");
                            } catch (SQLException e) {
                                quietClose(made);
                                throw e;
                            }
                        }
                        return made;
                    } catch (SQLException | RuntimeException e) {
                        open--;
                        throw e;
                    }
                }
                long left = deadline - System.nanoTime();
                if (left <= 0) {
                    throw new SQLException("Timed out waiting for a free database connection (pool size " + poolSize + ")", "08001");
                }
                returned.awaitNanos(left);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SQLException("Interrupted while waiting for a database connection", "08001", e);
        } finally {
            lock.unlock();
        }
    }

    private void giveBack(Connection c, boolean broken) {
        lock.lock();
        try {
            if (broken || closed) {
                open--;
                quietClose(c);
            } else {
                idle.addFirst(c);
            }
            returned.signal();
        } finally {
            lock.unlock();
        }
    }

    /** True for errors that mean the connection itself is lost (it is then not reused). */
    static boolean isConnectionError(SQLException e) {
        String state = e.getSQLState();
        return state != null && state.startsWith("08");
    }

    private static void quietClose(Connection c) {
        try {
            c.close();
        } catch (SQLException ignored) {
            // already gone
        }
    }

    /** True when the database answers right now. */
    public boolean ping() {
        try {
            return read(c -> c.isValid(2));
        } catch (SQLException e) {
            return false;
        }
    }

    @Override
    public void close() {
        lock.lock();
        try {
            closed = true;
            for (Connection c : idle) {
                quietClose(c);
            }
            open -= idle.size();
            idle.clear();
            returned.signalAll();
        } finally {
            lock.unlock();
        }
    }

    public boolean closed() {
        lock.lock();
        try {
            return closed;
        } finally {
            lock.unlock();
        }
    }
}
