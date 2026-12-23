package tw.sunlittown.ironroost.store;

import tw.sunlittown.ironroost.core.UnitKind;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Everything stored about one unit (a turret or a drone), as one unchangeable value. Made on the main thread from
 * the unit, written by the write queue on another. Two records with the same content are equal whatever their
 * revision ({@link #sameContent}).
 *
 * @param targetSettings target switches and choices by key (for example {@code category.players → true},
 *                       {@code priority → CLOSEST}, {@code attack-mode → guard})
 * @param trust          the unit's own trusted players, in the order they were added
 * @param ammo           rounds per ammo source, in use order
 * @param extras         other saved values by key, kept as text
 * @param location       where a turret stands and which server it belongs to; null for drones
 * @param revision       the stored version: 0 for a unit not stored yet
 */
public record UnitRecord(UUID unitId, UnitKind kind, String typeId, UUID owner, String ownerName, int level,
                         boolean enabled, double damageTaken, long wear, Map<String, String> targetSettings,
                         List<TrustEntry> trust, List<AmmoBalance> ammo, Map<String, String> extras,
                         TurretLocation location, long revision) {

    /** One trusted player of a unit. {@code permissions} is empty for "everything a trusted player may do". */
    public record TrustEntry(UUID member, String name, String permissions) {
        public TrustEntry {
            Objects.requireNonNull(member);
            name = name == null ? "?" : name;
            permissions = permissions == null ? "" : permissions;
        }
    }

    /** Rounds of one ammo source. Free rounds (starting ammo, admin top-ups) can't be taken out. */
    public record AmmoBalance(String sourceId, long rounds, boolean withdrawable) {
        public AmmoBalance {
            Objects.requireNonNull(sourceId);
            if (rounds < 0) {
                throw new IllegalArgumentException("negative rounds for " + sourceId);
            }
        }
    }

    /** A turret's block and the server it belongs to. */
    public record TurretLocation(String serverId, String world, int x, int y, int z, long placedAt) {
        public TurretLocation {
            Objects.requireNonNull(serverId);
            Objects.requireNonNull(world);
        }
    }

    public UnitRecord {
        Objects.requireNonNull(unitId);
        Objects.requireNonNull(kind);
        Objects.requireNonNull(typeId);
        Objects.requireNonNull(owner);
        ownerName = ownerName == null ? "?" : ownerName;
        targetSettings = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(targetSettings));
        trust = List.copyOf(trust);
        ammo = List.copyOf(ammo);
        extras = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(extras));
        if (kind == UnitKind.TURRET && location == null) {
            throw new IllegalArgumentException("a turret needs a location");
        }
        if (revision < 0) {
            throw new IllegalArgumentException("negative revision");
        }
    }

    public UnitRecord withRevision(long r) {
        return new UnitRecord(unitId, kind, typeId, owner, ownerName, level, enabled, damageTaken, wear, targetSettings,
                trust, ammo, extras, location, r);
    }

    /** True when everything but the revision is the same (the order of map keys doesn't matter; list order does). */
    public boolean sameContent(UnitRecord o) {
        return o != null && withRevision(0).equals(o.withRevision(0));
    }

    /** The total of every ammo source (the infinite ammo box is no rounds). */
    public long totalAmmo() {
        long sum = 0;
        for (AmmoBalance a : ammo) {
            if (!tw.sunlittown.ironroost.ammo.AmmoCatalog.BOX_ID.equals(a.sourceId())) {
                sum = Math.addExact(sum, a.rounds());
            }
        }
        return sum;
    }
}
