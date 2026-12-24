package tw.sunlittown.ironroost.store;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Copies all of Ironroost-Arsenal's data from one database to another (for {@code /ars migrate-storage}, when a single
 * server with SQLite grows into several servers sharing MySQL/MariaDB). The source is only read, never changed or
 * deleted. The target must be empty, apart from the ammo rates a server started on it has recorded, which are
 * replaced by the source's (the copied rounds were counted at those). A turret's server becomes {@code serverId}
 * when it was {@code standalone}.
 */
public final class StorageMigrator {

    /** Rows copied per table. */
    public record Result(Map<String, Integer> rows) {
        public int total() {
            return rows.values().stream().mapToInt(Integer::intValue).sum();
        }
    }

    private StorageMigrator() {
    }

    public static Result copy(Database from, Database to, String serverId, String pluginVersion) throws StorageException {
        Schema.upgrade(from, pluginVersion);
        Schema.upgrade(to, pluginVersion);
        try {
            Map<String, Integer> copied = new LinkedHashMap<>();
            // every source table is read in one transaction, so the copy is one moment's data even if a turret is
            // saved while it runs (writes on this server wait for the copy)
            to.transaction(target -> {
                if (to.dialect() == Dialect.MYSQL) {
                    // the locks requireEmpty relies on; a server set to READ COMMITTED wouldn't take them
                    target.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
                }
                requireEmpty(target, to);
                return from.transaction(source -> {
                    try (PreparedStatement ps = target.prepareStatement("DELETE FROM " + to.table("ammo_rates"))) {
                        ps.executeUpdate();
                    }
                    for (String table : Schema.TABLES) {
                        copied.put(table, copyTable(source, from, target, to, table, serverId));
                    }
                    verify(target, to, copied);
                    return null;
                });
            });
            return new Result(copied);
        } catch (SQLException e) {
            throw new StorageException("Copying the data failed: " + e.getMessage() + ". The source is unchanged.", e);
        }
    }

    /**
     * Refuses a target that holds anything but ammo rates. In MySQL/MariaDB the count locks what it looks at until
     * the copy is committed, so a second server copying into the same database, or one already running on it, can't
     * fill it in between: the count waits for theirs to commit and sees it, or theirs waits for the copy.
     */
    private static void requireEmpty(Connection target, Database to) throws SQLException {
        String lock = to.dialect() == Dialect.MYSQL ? " FOR UPDATE" : "";
        for (String table : Schema.TABLES) {
            if (!table.equals("ammo_rates") && count(target, to, table, lock) > 0) {
                throw new SQLException("the target database (" + to.description() + ") already has Ironroost-Arsenal data (table "
                        + to.table(table) + "). Moving data only goes into an empty database, so nothing is overwritten");
            }
        }
    }

    /** Before the commit: every table holds exactly what was read, or the whole copy is rolled back. */
    private static void verify(Connection target, Database to, Map<String, Integer> copied) throws SQLException {
        for (String table : Schema.TABLES) {
            int a = copied.get(table);
            int b = count(target, to, table, "");
            if (a != b) {
                throw new SQLException("after copying, " + table + " has " + b + " rows in the target but " + a
                        + " were read from the source");
            }
        }
    }

    private static int count(Connection c, Database db, String table, String suffix) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM " + db.table(table) + suffix);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    private static int copyTable(Connection src, Database from, Connection target, Database to, String table, String serverId)
            throws SQLException {
        int n = 0;
        try (PreparedStatement read = src.prepareStatement("SELECT * FROM " + from.table(table));
             ResultSet rs = read.executeQuery()) {
            ResultSetMetaData md = rs.getMetaData();
            List<String> columns = new ArrayList<>();
            for (int i = 1; i <= md.getColumnCount(); i++) {
                columns.add(md.getColumnName(i).toLowerCase(java.util.Locale.ROOT));
            }
            int serverColumn = table.equals("turret_locations") ? columns.indexOf("server_id") : -1;
            String sql = "INSERT INTO " + to.table(table) + " (" + String.join(", ", columns) + ") VALUES ("
                    + String.join(", ", java.util.Collections.nCopies(columns.size(), "?")) + ")";
            try (PreparedStatement write = target.prepareStatement(sql)) {
                while (rs.next()) {
                    for (int i = 0; i < columns.size(); i++) {
                        Object v = rs.getObject(i + 1);
                        if (i == serverColumn && StorageSettings.STANDALONE.equals(v)) {
                            v = serverId;
                        }
                        write.setObject(i + 1, v);
                    }
                    write.addBatch();
                    if (++n % 500 == 0) {
                        write.executeBatch();
                    }
                }
                write.executeBatch();
            }
        }
        return n;
    }

    static int count(Database db, String table) throws SQLException {
        return db.read(c -> count(c, db, table, ""));
    }
}
