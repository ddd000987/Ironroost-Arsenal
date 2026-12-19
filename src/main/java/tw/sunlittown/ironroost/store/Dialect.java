package tw.sunlittown.ironroost.store;

/**
 * The few places where SQLite and MySQL/MariaDB SQL differ. Everything else is plain SQL that both accept.
 * Times are stored as milliseconds since 1970 (UTC) in BIGINT columns and, where they matter across servers,
 * always taken from the database's own clock ({@link #nowMillis()}), never from a server's.
 */
public enum Dialect {
    SQLITE {
        @Override public String nowMillis() {
            return "CAST((julianday('now') - 2440587.5) * 86400000 AS INTEGER)";
        }
        @Override public String bool() { return "INTEGER"; }
        @Override public String text() { return "TEXT"; }
        @Override public String tableOptions() { return ""; }
        @Override public String insertIgnore() { return "INSERT OR IGNORE"; }
    },
    MYSQL {
        @Override public String nowMillis() {
            // UNIX_TIMESTAMP is seconds since 1970 in UTC whatever the session's time zone is
            return "CAST(ROUND(UNIX_TIMESTAMP(CURRENT_TIMESTAMP(3)) * 1000) AS SIGNED)";
        }
        @Override public String bool() { return "TINYINT"; }
        @Override public String text() { return "TEXT"; }
        @Override public String tableOptions() { return " ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin"; }
        @Override public String insertIgnore() { return "INSERT IGNORE"; }
    };

    /** An SQL expression for the database's current time in milliseconds since 1970 (UTC). */
    public abstract String nowMillis();

    /** The column type for true/false (stored as 0 or 1). */
    public abstract String bool();

    /** The column type for text of any length. */
    public abstract String text();

    /** Added after {@code CREATE TABLE (...)}. */
    public abstract String tableOptions();

    /** {@code INSERT} that adds nothing (and reports 0 rows) when the key is taken. */
    public abstract String insertIgnore();

    public static Dialect of(StorageType type) {
        return type == StorageType.SQLITE ? SQLITE : MYSQL;
    }
}
