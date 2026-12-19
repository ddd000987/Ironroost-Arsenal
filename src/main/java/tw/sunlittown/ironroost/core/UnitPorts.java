package tw.sunlittown.ironroost.core;

import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The ports of every kind of unit the plugin runs, one per kind. */
public final class UnitPorts {

    private final EnumMap<UnitKind, UnitPort> ports = new EnumMap<>(UnitKind.class);

    /** Adds a port. Each kind has exactly one. */
    public void register(UnitPort port) {
        if (ports.putIfAbsent(port.kind(), port) != null) {
            throw new IllegalStateException("a port for " + port.kind() + " is already registered");
        }
    }

    /** The port for this kind, or empty if that kind isn't running (yet). */
    public Optional<UnitPort> port(UnitKind kind) {
        return Optional.ofNullable(ports.get(kind));
    }

    public Collection<UnitPort> all() {
        return List.copyOf(ports.values());
    }

    /** The port that holds this unit, whatever its kind. */
    public Optional<UnitPort> holding(UUID unitId) {
        for (UnitPort p : ports.values()) {
            if (p.snapshot(unitId).isPresent()) {
                return Optional.of(p);
            }
        }
        return Optional.empty();
    }
}
