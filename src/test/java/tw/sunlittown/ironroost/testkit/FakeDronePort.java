package tw.sunlittown.ironroost.testkit;

import tw.sunlittown.ironroost.ammo.AmmoAccount;
import tw.sunlittown.ironroost.core.AmmoView;
import tw.sunlittown.ironroost.core.ChangeResult;
import tw.sunlittown.ironroost.core.TargetPrefs;
import tw.sunlittown.ironroost.core.UnitChange;
import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.ironroost.core.UnitPort;
import tw.sunlittown.ironroost.core.UnitPosition;
import tw.sunlittown.ironroost.core.UnitRef;
import tw.sunlittown.ironroost.core.UnitSnapshot;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * A drone port with no server behind it, for tests of shared code until real drones arrive (M07). It holds plain
 * drone records, numbers revisions itself, and keeps every rule of {@link UnitPort} the turret adapter keeps.
 * Drones here have three target groups (players, monsters, animals), as BattleDrones drones do.
 */
public final class FakeDronePort implements UnitPort {

    public static final Set<String> CATEGORIES = Set.of("players", "monsters", "animals");
    public static final Set<String> PRIORITIES = Set.of("closest", "farthest", "lowest_health", "highest_health");

    /** A drone's state; tests may change it directly to act like a game event the port didn't see. */
    public static final class Drone {
        public final UnitRef ref;
        public int level = 1;
        public int maxLevel;
        public double maxHp;
        public double hp;
        public long wear;
        public boolean enabled = true;
        public boolean summoned = true;
        public UnitPosition position = new UnitPosition("world", 0.5, 66, 0.5);
        public TargetPrefs targets = new TargetPrefs(Map.of("players", false, "monsters", true, "animals", false), "closest");
        /** The drone's rounds; only the ammo ledger changes them, as for turrets. */
        public final AmmoAccount ammo = AmmoAccount.empty();
        public final Map<String, String> traits = new LinkedHashMap<>();
        long revision = 1;
        UnitSnapshot last;

        Drone(UnitRef ref, int maxLevel, double maxHp) {
            this.ref = ref;
            this.maxLevel = maxLevel;
            this.maxHp = maxHp;
            this.hp = maxHp;
        }
    }

    private final Map<UUID, Drone> drones = new LinkedHashMap<>();

    /** Adds a summoned drone of this type for this owner, with 5 levels and 20 health. */
    public UnitRef add(UUID owner, String typeId) {
        UnitRef ref = new UnitRef(UUID.randomUUID(), owner, UnitKind.DRONE, typeId);
        drones.put(ref.unitId(), new Drone(ref, 5, 20));
        return ref;
    }

    public Drone drone(UUID id) {
        return drones.get(id);
    }

    /** Changes a drone without going through the port, as a game event would. */
    public void edit(UUID id, Consumer<Drone> edit) {
        edit.accept(drones.get(id));
    }

    public void remove(UUID id) {
        drones.remove(id);
    }

    @Override
    public UnitKind kind() {
        return UnitKind.DRONE;
    }

    @Override
    public List<UnitRef> units() {
        List<UnitRef> out = new ArrayList<>();
        for (Drone d : drones.values()) {
            out.add(d.ref);
        }
        return out;
    }

    @Override
    public Optional<UnitSnapshot> snapshot(UUID unitId) {
        Drone d = drones.get(unitId);
        return d == null ? Optional.empty() : Optional.of(current(d));
    }

    private UnitSnapshot current(Drone d) {
        UnitSnapshot now = new UnitSnapshot(d.ref, d.revision, d.level, "default", d.hp, d.maxHp, d.wear, d.enabled,
                d.targets, new AmmoView(d.ammo.asMap()), d.traits);
        if (d.last != null && !now.sameStateAs(d.last)) {
            d.revision = d.last.revision() + 1;
            now = now.withRevision(d.revision);
        }
        d.last = now;
        return now;
    }

    @Override
    public Optional<UnitPosition> origin(UUID unitId) {
        Drone d = drones.get(unitId);
        return d == null ? Optional.empty() : Optional.of(d.position);
    }

    @Override
    public boolean isOperational(UUID unitId) {
        Drone d = drones.get(unitId);
        return d != null && d.summoned && d.hp > 0;
    }

    @Override
    public ChangeResult applyChange(UUID unitId, long expectedRevision, UnitChange change) {
        Drone d = drones.get(unitId);
        if (d == null) {
            return ChangeResult.gone();
        }
        UnitSnapshot before = current(d);
        if (before.revision() != expectedRevision) {
            return ChangeResult.stale(before);
        }
        String problem = change.problem();
        if (problem == null && change.level() != null && change.level() > d.maxLevel) {
            problem = "level above " + d.maxLevel;
        }
        if (problem == null && change.hp() != null && change.hp() > d.maxHp) {
            problem = "health above " + d.maxHp;
        }
        if (problem == null && change.targets() != null) {
            if (!CATEGORIES.containsAll(change.targets().categories().keySet())) {
                problem = "unknown target group in " + change.targets().categories().keySet();
            } else if (!PRIORITIES.contains(change.targets().priority())) {
                problem = "unknown priority " + change.targets().priority();
            }
        }
        if (problem != null) {
            return ChangeResult.rejected(before, problem);
        }
        if (change.level() != null) d.level = change.level();
        if (change.enabled() != null) d.enabled = change.enabled();
        if (change.hp() != null) d.hp = change.hp();
        if (change.wear() != null) d.wear = change.wear();
        if (change.targets() != null) {
            Map<String, Boolean> m = new LinkedHashMap<>(d.targets.categories());
            m.putAll(change.targets().categories());
            d.targets = new TargetPrefs(m, change.targets().priority());
        }
        change.removeTraits().forEach(d.traits::remove);
        d.traits.putAll(change.setTraits());
        return ChangeResult.applied(current(d));
    }
}
