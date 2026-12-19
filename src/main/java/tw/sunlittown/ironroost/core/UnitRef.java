package tw.sunlittown.ironroost.core;

import java.util.Objects;
import java.util.UUID;

/**
 * A unit's permanent identity: which unit, whose, what kind and what type. It never changes while the unit
 * exists, so it is safe to keep in maps, locks and saved data.
 */
public record UnitRef(UUID unitId, UUID ownerId, UnitKind kind, String typeId) {

    public UnitRef {
        Objects.requireNonNull(unitId, "unitId");
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(typeId, "typeId");
        if (typeId.isBlank()) {
            throw new IllegalArgumentException("typeId is blank");
        }
    }

    /**
     * The type with its kind, such as {@code turret:healing} or {@code drone:healing}. Anything looked up by
     * type (stats, weapons, texts) uses this, never the bare type id.
     */
    public String typeKey() {
        return kind.key() + ":" + typeId;
    }
}
