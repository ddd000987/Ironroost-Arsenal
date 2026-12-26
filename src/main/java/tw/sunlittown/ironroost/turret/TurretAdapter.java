package tw.sunlittown.ironroost.turret;

import tw.sunlittown.ironroost.core.AmmoView;
import tw.sunlittown.ironroost.core.ChangeResult;
import tw.sunlittown.ironroost.core.TargetPrefs;
import tw.sunlittown.ironroost.core.UnitChange;
import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.ironroost.core.UnitPort;
import tw.sunlittown.ironroost.core.UnitPosition;
import tw.sunlittown.ironroost.core.UnitRef;
import tw.sunlittown.ironroost.core.UnitSnapshot;
import tw.sunlittown.turrets.TurretsCore;
import tw.sunlittown.turrets.ammo.AmmoService;
import tw.sunlittown.turrets.health.TurretHealth;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.ironroost.target.Priority;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.turrets.model.TargetSettings;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.rule.RuleBook;
import tw.sunlittown.turrets.type.TurretType;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Turrets seen as units. While turrets still keep their own state (this milestone), the adapter reads and writes
 * the {@link Turret} objects directly and adds what they lack:
 * <ul>
 *   <li>a revision, which goes up whenever a turret's state is seen to have changed since its last snapshot,
 *       however the change was made (menu, command, upgrade, firing…). Changes that cancel out between two
 *       reads (hurt, then healed back to the same health) leave it as it was, which is safe for a change
 *       checked against that revision, since the state really is the one it was decided on. Revisions aren't
 *       saved and start at 1 again after a restart; storage replaces this numbering;</li>
 *   <li>wear, kept in the turret's saved data under {@value #WEAR_KEY} (nothing uses it yet);</li>
 *   <li>traits: the turret's saved data, minus the values that belong to a feature of their own
 *       ({@link #OWNED_KEYS}), which no one may write as a trait.</li>
 * </ul>
 * Health is written the way the admin command sets it: a turret set to 0 isn't destroyed, it just can't act.
 */
public final class TurretAdapter implements UnitPort {

    /** Saved data key for wear. */
    public static final String WEAR_KEY = "wear";

    /** Saved data that belongs to one feature each; it is never shown or written as a trait. */
    public static final Set<String> OWNED_KEYS = Set.of(
            TurretHealth.KEY, WEAR_KEY, AmmoService.INFINITE_KEY, AmmoService.OWNER_INFINITE_KEY,
            RuleBook.PEACE_KEY, tw.sunlittown.turrets.TurretService.BLOCK_GONE_KEY,
            tw.sunlittown.turrets.model.Facing.KEY);

    /** Turrets have no permission groups (yet); every turret is in this one. */
    public static final String GROUP = "default";

    private final TurretsCore core;
    private final Map<UUID, UnitSnapshot> lastSeen = new HashMap<>();

    public TurretAdapter(TurretsCore core) {
        this.core = core;
        core.service().forgetListeners.add(t -> lastSeen.remove(t.id()));
    }

    @Override
    public UnitKind kind() {
        return UnitKind.TURRET;
    }

    @Override
    public List<UnitRef> units() {
        List<UnitRef> out = new ArrayList<>();
        for (Turret t : core.turrets().all()) {
            out.add(ref(t));
        }
        return out;
    }

    @Override
    public Optional<UnitSnapshot> snapshot(UUID unitId) {
        Turret t = core.turrets().byId(unitId);
        return t == null ? Optional.empty() : Optional.of(snapshot(t));
    }

    /**
     * The turret's snapshot now, numbering the revision against the last one seen. A turret object that is no
     * longer placed (an event still holding a removed turret) is read but not remembered, so it can't linger.
     */
    public UnitSnapshot snapshot(Turret t) {
        UnitSnapshot last = lastSeen.get(t.id());
        UnitSnapshot now = read(t, last == null ? 1 : last.revision());
        if (last != null && !now.sameStateAs(last)) {
            now = now.withRevision(last.revision() + 1);
        }
        if (core.turrets().byId(t.id()) == t) {
            lastSeen.put(t.id(), now);
        }
        return now;
    }

    private UnitSnapshot read(Turret t, long revision) {
        TurretType type = core.types().get(t.typeId());
        TurretHealth health = core.health();
        double max = health.max(t, type);
        double hp = Math.min(max, health.current(t, type));
        return new UnitSnapshot(ref(t), revision, t.level(), GROUP, hp, max, wear(t), t.settings().enabled(),
                prefs(t.settings()), new AmmoView(t.ammoAccount().asMap()), traits(t));
    }

    private static UnitRef ref(Turret t) {
        return new UnitRef(t.id(), t.owner(), UnitKind.TURRET, t.typeId());
    }

    private static long wear(Turret t) {
        String raw = t.data().get(WEAR_KEY);
        if (raw == null) {
            return 0;
        }
        try {
            return Math.max(0, Long.parseLong(raw.trim()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static TargetPrefs prefs(TargetSettings s) {
        Map<String, Boolean> m = new LinkedHashMap<>();
        for (TargetCategory c : TargetCategory.values()) {
            m.put(c.key(), s.targets(c));
        }
        return new TargetPrefs(m, s.priority().name());
    }

    private static Map<String, String> traits(Turret t) {
        Map<String, String> m = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : t.data().entrySet()) {
            // saved values that can't be traits (a core name, an odd key from an older version) are left out
            if (!OWNED_KEYS.contains(e.getKey()) && !tw.sunlittown.ironroost.target.HealTargets.owns(e.getKey()) && UnitSnapshot.Traits.problem(e.getKey(), e.getValue()) == null) {
                m.put(e.getKey(), e.getValue());
            }
        }
        return m;
    }

    @Override
    public Optional<UnitPosition> origin(UUID unitId) {
        Turret t = core.turrets().byId(unitId);
        if (t == null) {
            return Optional.empty();
        }
        TurretType type = core.types().get(t.typeId());
        BlockPos p = t.pos();
        double height = type == null ? 0.5 : type.muzzleHeight();
        return Optional.of(new UnitPosition(p.world(), p.x() + 0.5, p.y() + height, p.z() + 0.5));
    }

    /** Exists, its type is loaded, its chunk is loaded, its block is intact and (where turrets have health) it has some left. */
    @Override
    public boolean isOperational(UUID unitId) {
        Turret t = core.turrets().byId(unitId);
        if (t == null) {
            return false;
        }
        TurretType type = core.types().get(t.typeId());
        if (type == null || !core.platform().worlds().isLoaded(t.pos()) || !core.platform().worlds().isBlock(t.pos(), type.block())) {
            return false;
        }
        return !core.health().enabled(type) || core.health().current(t, type) > 0;
    }

    @Override
    public ChangeResult applyChange(UUID unitId, long expectedRevision, UnitChange change) {
        Turret t = core.turrets().byId(unitId);
        if (t == null) {
            return ChangeResult.gone();
        }
        UnitSnapshot before = snapshot(t);
        if (before.revision() != expectedRevision) {
            return ChangeResult.stale(before);
        }
        TurretType type = core.types().get(t.typeId());
        EnumMap<TargetCategory, Boolean> groups = new EnumMap<>(TargetCategory.class);
        Priority[] priority = new Priority[1];
        String problem = check(change, type, before, groups, priority);
        if (problem != null) {
            return ChangeResult.rejected(before, problem);
        }
        if (change.level() != null) {
            t.setLevel(change.level());
        }
        if (change.enabled() != null) {
            t.settings().setEnabled(change.enabled());
        }
        if (change.targets() != null) {
            groups.forEach(t.settings()::setTargets);
            t.settings().setPriority(priority[0]);
        }
        // after the level, so the new level's maximum health applies
        if (change.hp() != null) {
            core.health().set(t, change.hp());
        }
        if (change.wear() != null) {
            if (change.wear() == 0) {
                t.data().remove(WEAR_KEY);
            } else {
                t.data().put(WEAR_KEY, Long.toString(change.wear()));
            }
        }
        change.removeTraits().forEach(t.data()::remove);
        t.data().putAll(change.setTraits());
        UnitSnapshot after = snapshot(t);
        if (!after.sameStateAs(before)) {
            core.turrets().markDirty();
        }
        return ChangeResult.applied(after);
    }

    private String check(UnitChange change, TurretType type, UnitSnapshot before,
                         EnumMap<TargetCategory, Boolean> groups, Priority[] priority) {
        String problem = change.problem();
        if (problem != null) {
            return problem;
        }
        if (change.level() != null) {
            if (type == null) {
                return "the turret's type isn't loaded, so its levels are unknown";
            }
            if (change.level() > type.maxLevel()) {
                return "level above this type's highest, " + type.maxLevel();
            }
        }
        if (change.hp() != null) {
            if (!core.health().enabled(type)) {
                return "this type of turret has no health on this server";
            }
            // the maximum of the level the turret will have after this change
            int level = change.level() == null ? before.level() : change.level();
            double max = core.health().maxAt(type, level);
            if (change.hp() > max) {
                return "health above the maximum, " + TurretHealth.fmt(max);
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
            // the same choice the options menu offers; keeping a priority the type no longer allows is fine
            String current = before.targets().priority();
            if (type != null && !priority[0].name().equalsIgnoreCase(current)
                    && !type.allowedPriorities().contains(priority[0])) {
                return "priority not allowed for this type: " + change.targets().priority();
            }
        }
        for (String k : change.setTraits().keySet()) {
            if (OWNED_KEYS.contains(k.toLowerCase(Locale.ROOT)) || tw.sunlittown.ironroost.target.HealTargets.owns(k)) {
                return k + " is kept by its own feature and can't be written as a trait";
            }
        }
        for (String k : change.removeTraits()) {
            if (OWNED_KEYS.contains(k.toLowerCase(Locale.ROOT)) || tw.sunlittown.ironroost.target.HealTargets.owns(k)) {
                return k + " is kept by its own feature and can't be removed as a trait";
            }
        }
        return null;
    }

    /** How many turrets the adapter remembers a last snapshot for (for tests: removed turrets are forgotten). */
    public int remembered() {
        return lastSeen.size();
    }
}
