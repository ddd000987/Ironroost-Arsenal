package tw.sunlittown.ironroost.store;

import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.ironroost.store.UnitRecord.AmmoBalance;
import tw.sunlittown.ironroost.store.UnitRecord.TrustEntry;
import tw.sunlittown.ironroost.store.UnitRecord.TurretLocation;

import java.nio.file.Path;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Databases and records for the storage tests. SQLite runs everywhere; the MySQL/MariaDB variants (tag "mysql",
 * run with {@code mvn -Pmysql test}) use the server named by IR_TEST_MYSQL_HOST, IR_TEST_MYSQL_PORT,
 * IR_TEST_MYSQL_DATABASE, IR_TEST_MYSQL_USER and IR_TEST_MYSQL_PASSWORD. Each MySQL test uses its own table
 * prefix and drops its tables afterwards.
 */
final class Fixtures {

    private Fixtures() {
    }

    static StorageSettings sqlite(Path dir) {
        return StorageSettings.DEFAULTS;
    }

    static StorageSettings mysql(String prefix, String serverId) {
        String host = System.getenv("IR_TEST_MYSQL_HOST");
        if (host == null || host.isBlank()) {
            throw new IllegalStateException("The MySQL tests need IR_TEST_MYSQL_HOST (and _PORT, _DATABASE, _USER, _PASSWORD); see CONTRIBUTING.md");
        }
        String port = System.getenv().getOrDefault("IR_TEST_MYSQL_PORT", "3306");
        return new StorageSettings(StorageType.MYSQL, serverId, "data/ironroost.db", host, Integer.parseInt(port),
                System.getenv().getOrDefault("IR_TEST_MYSQL_DATABASE", "irtest"), System.getenv().getOrDefault("IR_TEST_MYSQL_USER", "root"),
                System.getenv().getOrDefault("IR_TEST_MYSQL_PASSWORD", ""), Map.of("allowPublicKeyRetrieval", "true", "sslMode", "DISABLED"),
                prefix, 4, 10, 30, 10, 10, 10_000);
    }

    static String uniquePrefix() {
        return "t" + UUID.randomUUID().toString().replace("-", "").substring(0, 8) + "_";
    }

    /** Drops every table with the prefix (MySQL tests clean up after themselves). */
    static void dropAll(StorageSettings s) {
        try (Database db = Database.open(s, Path.of("."))) {
            db.read(c -> {
                try (Statement st = c.createStatement()) {
                    for (String t : List.of("schema_history", "servers", "profiles", "player_leases", "units", "turret_locations",
                            "drone_ownership", "target_settings", "trust", "player_trust", "ammo_balances", "unit_extras", "ammo_rates")) {
                        st.execute("DROP TABLE IF EXISTS " + s.tablePrefix() + t);
                    }
                }
                return null;
            });
        } catch (StorageException | SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    static UnitRecord turret(String serverId, int x, long revision) {
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put("category.players", "true");
        settings.put("category.monsters", "false");
        settings.put("priority", "FARTHEST");
        settings.put("peacekeeping", "on");
        Map<String, String> extras = new LinkedHashMap<>();
        extras.put("ammo-infinite", "true");
        extras.put("odd-feature", "long text ".repeat(200) + "中文 ✓");
        return new UnitRecord(UUID.randomUUID(), UnitKind.TURRET, "burst", UUID.randomUUID(), "測試玩家", 3, true, 12.5, 7,
                settings, List.of(new TrustEntry(UUID.randomUUID(), "Alice", ""), new TrustEntry(UUID.randomUUID(), "Bob", "repair")),
                List.of(new AmmoBalance("_free", 32, false), new AmmoBalance("arrow", 4, true), new AmmoBalance("shell", 64, true)),
                extras, new TurretLocation(serverId, "world", x, 64, -5, 123_456L), revision);
    }

    static UnitRecord drone(UUID owner, long revision) {
        return new UnitRecord(UUID.randomUUID(), UnitKind.DRONE, "machine_gun", owner, "Pilot", 1, true, 0, 0, Map.of(),
                List.of(), List.of(new AmmoBalance("light", 10, true)), Map.of(), null, revision);
    }

    /** The same record with other values (as a later save would have). */
    static UnitRecord changed(UnitRecord r, long revision) {
        return new UnitRecord(r.unitId(), r.kind(), r.typeId(), r.owner(), r.ownerName(), r.level() + 1, !r.enabled(),
                r.damageTaken() + 1, r.wear() + 1, Map.of("priority", "CLOSEST"), List.of(), List.of(new AmmoBalance("arrow", 1, true)),
                Map.of("note", "changed"), r.location(), revision);
    }
}
