package tw.sunlittown.ironroost.store;

import java.math.BigInteger;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What one item of each ammo kind was worth the last time a server started (table {@code ammo_rates}), so a change
 * of ammo.yml made while the servers were off can't hand out more items than were put in (M05 review, decided in M09).
 * Units hold rounds; an item is worth {@code rounds} of them. When a kind's rounds per item changed, every stored
 * balance of that kind is changed to the same number of items at the new rate (rounded down, so a part item that no
 * longer makes a round is lost rather than turned into a whole one) and the unit's revision moves on, so a server
 * still running with the old numbers in memory can't write them back. A changed material only changes what comes out.
 */
public final class AmmoRates {

    /** One item of a kind: how many rounds it is worth and what it is made of. */
    public record Rate(long rounds, String material) {
    }

    /** A kind whose rate changed, and how many stored balances were changed for it. */
    public record Change(String source, Rate before, Rate now, int balances) {
    }

    private AmmoRates() {
    }

    /** Records the current rates and changes stored balances of every kind whose rounds per item changed. */
    public static List<Change> reconcile(Database db, Map<String, Rate> current, long now) throws SQLException {
        return db.transaction(c -> {
            Map<String, Rate> stored = read(c, db);
            List<Change> out = new ArrayList<>();
            for (Map.Entry<String, Rate> e : new LinkedHashMap<>(current).entrySet()) {
                String id = e.getKey();
                Rate rate = e.getValue();
                Rate before = stored.get(id);
                if (before == null) {
                    write(c, db, id, rate, now, true);
                    continue;
                }
                if (before.equals(rate)) {
                    continue;
                }
                int changed = before.rounds() == rate.rounds() ? 0 : rescale(c, db, id, before.rounds(), rate.rounds(), now);
                write(c, db, id, rate, now, false);
                out.add(new Change(id, before, rate, changed));
            }
            return out;
        });
    }

    /** The same number of whole and part items at the new rate, rounded down. */
    static long rescale(long rounds, long oldRate, long newRate) {
        return BigInteger.valueOf(rounds).multiply(BigInteger.valueOf(newRate)).divide(BigInteger.valueOf(oldRate))
                .min(BigInteger.valueOf(Long.MAX_VALUE / 4)).longValueExact();
    }

    private static Map<String, Rate> read(Connection c, Database db) throws SQLException {
        Map<String, Rate> out = new HashMap<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT source_id, rounds, material FROM " + db.table("ammo_rates"));
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.put(rs.getString(1), new Rate(rs.getLong(2), rs.getString(3)));
            }
        }
        return out;
    }

    private static void write(Connection c, Database db, String id, Rate rate, long now, boolean insert) throws SQLException {
        String sql = insert
                ? "INSERT INTO " + db.table("ammo_rates") + " (rounds, material, updated_at, source_id) VALUES (?, ?, ?, ?)"
                : "UPDATE " + db.table("ammo_rates") + " SET rounds = ?, material = ?, updated_at = ? WHERE source_id = ?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, rate.rounds());
            ps.setString(2, UnitRepository.cut(rate.material(), 64));
            ps.setLong(3, now);
            ps.setString(4, id);
            ps.executeUpdate();
        }
    }

    private static int rescale(Connection c, Database db, String id, long oldRate, long newRate, long now) throws SQLException {
        Map<String, Long> balances = new LinkedHashMap<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT unit_uuid, rounds FROM " + db.table("ammo_balances")
                + " WHERE source_id = ?")) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    balances.put(rs.getString(1), rs.getLong(2));
                }
            }
        }
        for (Map.Entry<String, Long> b : balances.entrySet()) {
            long rounds = rescale(b.getValue(), oldRate, newRate);
            try (PreparedStatement ps = c.prepareStatement(rounds > 0
                    ? "UPDATE " + db.table("ammo_balances") + " SET rounds = ? WHERE unit_uuid = ? AND source_id = ?"
                    : "DELETE FROM " + db.table("ammo_balances") + " WHERE unit_uuid = ? AND source_id = ?")) {
                int i = 1;
                if (rounds > 0) {
                    ps.setLong(i++, rounds);
                }
                ps.setString(i++, b.getKey());
                ps.setString(i, id);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = c.prepareStatement("UPDATE " + db.table("units")
                    + " SET revision = revision + 1, updated_at = ? WHERE unit_uuid = ?")) {
                ps.setLong(1, now);
                ps.setString(2, b.getKey());
                ps.executeUpdate();
            }
        }
        return balances.size();
    }
}
