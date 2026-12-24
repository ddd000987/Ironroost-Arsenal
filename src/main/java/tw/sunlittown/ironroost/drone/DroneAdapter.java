package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;
import tw.sunlittown.ironroost.core.AmmoView;
import tw.sunlittown.ironroost.core.ChangeResult;
import tw.sunlittown.ironroost.core.TargetPrefs;
import tw.sunlittown.ironroost.core.UnitChange;
import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.ironroost.core.UnitPort;
import tw.sunlittown.ironroost.core.UnitPosition;
import tw.sunlittown.ironroost.core.UnitRef;
import tw.sunlittown.ironroost.core.UnitSnapshot;
import tw.sunlittown.ironroost.target.Priority;
import tw.sunlittown.ironroost.target.TargetCategory;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Drones seen as units (plan 3.2, the drone side of {@code UnitPort}, M09). The port holds the drones of players whose
 * data is loaded on this server; a player who leaves takes theirs away. Like the turret adapter it numbers a revision
 * by comparing with the last snapshot, so a change made any other way (a command, a menu, firing) also moves it on.
 * {@code enabled} is whether the drone is unlocked; it can act ({@link #isOperational}) while it is out with health
 * left. Health is written the way an admin would: a drone set to 0 is not destroyed, it just can't act or be summoned.
 */
public final class DroneAdapter implements UnitPort {

    /** Settings that belong to a feature of their own and are never shown or written as traits. */
    static boolean owned(String key) {
        String k = key.toLowerCase(Locale.ROOT);
        return k.startsWith(Drone.CATEGORY) || k.equals(Drone.PRIORITY) || k.equals(Drone.ATTACK_MODE)
                || k.equals(Drone.FIRST_ATTACKERS_ONLY) || tw.sunlittown.ironroost.target.HealTargets.owns(k)
                || k.equals(tw.sunlittown.ironroost.drone.weapon.ShieldRules.PRIORITY);
    }

    private final DronesCore core;
    private final Map<UUID, UnitSnapshot> lastSeen = new HashMap<>();

    public DroneAdapter(DronesCore core) {
        this.core = core;
    }

    @Override
    public UnitKind kind() {
        return UnitKind.DRONE;
    }

    private record Found(PlayerDrones owner, Drone drone) {
    }

    private Found find(UUID unitId) {
        for (PlayerDrones s : core.players()) {
            if (!s.ready()) {
                continue;
            }
            for (Drone d : s.drones()) {
                if (d.id().equals(unitId)) {
                    return new Found(s, d);
                }
            }
        }
        lastSeen.remove(unitId);
        return null;
    }

    @Override
    public List<UnitRef> units() {
        List<UnitRef> out = new ArrayList<>();
        for (PlayerDrones s : core.players()) {
            if (s.ready()) {
                for (Drone d : s.drones()) {
                    out.add(ref(d));
                }
            }
        }
        return out;
    }

    private static UnitRef ref(Drone d) {
        return new UnitRef(d.id(), d.owner(), UnitKind.DRONE, d.typeId());
    }

    @Override
    public Optional<UnitSnapshot> snapshot(UUID unitId) {
        Found f = find(unitId);
        return f == null ? Optional.empty() : Optional.of(snapshot(f));
    }

    private UnitSnapshot snapshot(Found f) {
        UnitSnapshot last = lastSeen.get(f.drone().id());
        UnitSnapshot now = read(f, last == null ? 1 : last.revision());
        if (last != null && !now.sameStateAs(last)) {
            now = now.withRevision(last.revision() + 1);
        }
        lastSeen.put(f.drone().id(), now);
        return now;
    }

    private UnitSnapshot read(Found f, long revision) {
        Drone d = f.drone();
        double max = core.maxHealth(f.owner(), d);
        Map<String, Boolean> groups = new LinkedHashMap<>();
        for (TargetCategory c : TargetCategory.values()) {
            groups.put(c.key(), d.targets(c));
        }
        Map<String, String> traits = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : d.settings().entrySet()) {
            if (!owned(e.getKey()) && UnitSnapshot.Traits.problem(e.getKey(), e.getValue()) == null) {
                traits.put(e.getKey(), e.getValue());
            }
        }
        return new UnitSnapshot(ref(d), revision, d.level(), f.owner().group(), Math.min(max, d.health(max)), max, 0,
                d.unlocked(), new TargetPrefs(groups, d.priority().name()), new AmmoView(d.ammo().asMap()), traits);
    }

    @Override
    public Optional<UnitPosition> origin(UUID unitId) {
        Found f = find(unitId);
        if (f == null) {
            return Optional.empty();
        }
        ActiveDrone a = f.owner().active();
        if (a != null && a.drone() == f.drone()) {
            Location l = a.body().location();
            return Optional.of(new UnitPosition(l.getWorld() == null ? "world" : l.getWorld().getName(), l.getX(), l.getY(), l.getZ()));
        }
        // a drone that isn't out acts from beside its owner once summoned: their position, if they are online
        var p = core.platform().player(f.owner().player());
        if (p == null) {
            return Optional.empty();
        }
        Location l = p.getLocation();
        return Optional.of(new UnitPosition(l.getWorld() == null ? "world" : l.getWorld().getName(), l.getX(), l.getY(), l.getZ()));
    }

    @Override
    public boolean isOperational(UUID unitId) {
        Found f = find(unitId);
        if (f == null) {
            return false;
        }
        ActiveDrone a = f.owner().active();
        return a != null && a.drone() == f.drone() && !a.dying() && f.drone().health(core.maxHealth(f.owner(), f.drone())) > 0;
    }

    @Override
    public ChangeResult applyChange(UUID unitId, long expectedRevision, UnitChange change) {
        Found f = find(unitId);
        if (f == null) {
            return ChangeResult.gone();
        }
        UnitSnapshot before = snapshot(f);
        if (before.revision() != expectedRevision) {
            return ChangeResult.stale(before);
        }
        EnumMap<TargetCategory, Boolean> groups = new EnumMap<>(TargetCategory.class);
        Priority[] priority = new Priority[1];
        String problem = check(f, change, before, groups, priority);
        if (problem != null) {
            return ChangeResult.rejected(before, problem);
        }
        Drone d = f.drone();
        if (change.level() != null) {
            d.setLevel(change.level());
        }
        if (change.enabled() != null && change.enabled() != d.unlocked()) {
            if (!change.enabled() && f.owner().active() != null && f.owner().active().drone() == d) {
                core.retract(f.owner(), null);
            }
            d.setUnlocked(change.enabled());
        }
        if (change.targets() != null) {
            groups.forEach(d::setTargets);
            d.settings().put(Drone.PRIORITY, priority[0].name());
        }
        if (change.hp() != null) {
            double max = core.maxHealth(f.owner(), d);
            d.setDamageTaken(max - change.hp());
        }
        change.removeTraits().forEach(d.settings()::remove);
        d.settings().putAll(change.setTraits());
        UnitSnapshot after = snapshot(f);
        if (!after.sameStateAs(before)) {
            core.capture(f.owner());
        }
        return ChangeResult.applied(after);
    }

    private String check(Found f, UnitChange change, UnitSnapshot before, EnumMap<TargetCategory, Boolean> groups,
                         Priority[] priority) {
        String problem = change.problem();
        if (problem != null) {
            return problem;
        }
        DroneType type = core.type(f.drone().typeId());
        int level = change.level() == null ? before.level() : change.level();
        if (change.level() != null) {
            if (type == null) {
                return "the drone's type isn't loaded, so its levels are unknown";
            }
            int max = type.def().maxLevel(f.owner().group());
            if (change.level() > max) {
                return "level above this type's highest, " + max;
            }
        }
        if (change.hp() != null) {
            var stats = core.turrets().catalog().stats(UnitKind.DRONE, f.drone().typeId(), f.owner().group(), level);
            double max = stats == null ? before.maxHp() : Math.max(1, stats.health(40));
            if (change.hp() > max) {
                return "health above the maximum, " + DronesCore.fmt(max);
            }
        }
        if (change.targets() != null) {
            for (Map.Entry<String, Boolean> e : change.targets().categories().entrySet()) {
                TargetCategory c = TargetCategory.parse(e.getKey());
                if (c == null) {
                    return "unknown target group: " + e.getKey();
                }
                groups.put(c, e.getValue());
            }
            priority[0] = Priority.parse(change.targets().priority(), null);
            if (priority[0] == null) {
                return "unknown priority: " + change.targets().priority();
            }
        }
        for (String k : change.setTraits().keySet()) {
            if (owned(k)) {
                return k + " is kept by its own feature and can't be written as a trait";
            }
        }
        for (String k : change.removeTraits()) {
            if (owned(k)) {
                return k + " is kept by its own feature and can't be removed as a trait";
            }
        }
        return null;
    }
}
