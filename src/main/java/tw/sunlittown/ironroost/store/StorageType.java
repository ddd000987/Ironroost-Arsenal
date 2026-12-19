package tw.sunlittown.ironroost.store;

import java.util.Locale;

/** Where the data is kept. */
public enum StorageType {
    /** One file next to the plugin: works with nothing else installed, for one server. */
    SQLITE,
    /** A MySQL or MariaDB server that several servers can share. */
    MYSQL;

    /** "sqlite", "mysql" or "mariadb" (any case); null for anything else. */
    public static StorageType parse(String text) {
        if (text == null) {
            return null;
        }
        return switch (text.trim().toLowerCase(Locale.ROOT)) {
            case "sqlite" -> SQLITE;
            case "mysql", "mariadb" -> MYSQL;
            default -> null;
        };
    }

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }
}
