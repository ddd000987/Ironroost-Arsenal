package tw.sunlittown.ironroost.weapon;

import tw.sunlittown.ironroost.core.UnitKind;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.ToIntFunction;

/**
 * One complete, checked version of the weapon and unit-type files. It is built in full before it replaces
 * the running one, so a reload either swaps everything at once or nothing (see {@code TurretsCore#reload}).
 * Every {@link ResolvedStats} of a level is worked out when the catalog is built; looking one up costs a map read.
 */
public final class UnitCatalog {

    /** The catalog before the first load: no weapons, no unit types, version 0. */
    public static final UnitCatalog EMPTY = new UnitCatalog(0, Map.of(), List.of());

    private record Key(UnitKind kind, String typeId, String group) {
    }

    private final long version;
    private final Map<String, WeaponDef> weapons;
    private final Map<String, String> weaponByFile = new HashMap<>();
    private final Map<UnitKind, Map<String, UnitTypeDef>> types = new EnumMap<>(UnitKind.class);
    private final Map<Key, List<ResolvedStats>> stats = new HashMap<>();
    /** Drones with their upgrades at different levels, worked out the first time one is seen. */
    private final Map<Key, Map<Long, ResolvedStats>> mixed = new ConcurrentHashMap<>();

    public UnitCatalog(long version, Map<String, WeaponDef> weapons, Collection<UnitTypeDef> unitTypes) {
        this.version = version;
        this.weapons = Map.copyOf(weapons);
        for (UnitKind kind : UnitKind.values()) {
            types.put(kind, new HashMap<>());
        }
        for (UnitTypeDef t : unitTypes) {
            if (t.file() != null && t.weapon() != null) {
                weaponByFile.putIfAbsent(t.file(), t.weapon().id());
            }
            if (types.get(t.kind()).putIfAbsent(t.id(), t) != null) {
                throw new IllegalArgumentException("two " + t.kind() + " types called " + t.id());
            }
            for (Map.Entry<String, List<StatValues>> g : t.groups().entrySet()) {
                List<ResolvedStats> levels = new ArrayList<>();
                for (int i = 0; i < g.getValue().size(); i++) {
                    levels.add(new ResolvedStats(t.kind(), t.id(), t.weapon().id(), t.weapon().behavior(), g.getKey(),
                            i + 1, version, g.getValue().get(i)));
                }
                stats.put(new Key(t.kind(), t.id(), g.getKey()), List.copyOf(levels));
            }
        }
        types.replaceAll((k, m) -> Map.copyOf(m));
    }

    /** Counts up by one with every load that is put in use. */
    public long version() {
        return version;
    }

    /** Resolves the weapon used by a unit file without scanning the catalog on every shot. */
    public String weaponIdForFile(String file) {
        return weaponByFile.get(file);
    }

    public Map<String, WeaponDef> weapons() {
        return weapons;
    }

    public UnitTypeDef type(UnitKind kind, String id) {
        return id == null ? null : types.get(kind).get(id.toLowerCase(Locale.ROOT));
    }

    public Collection<UnitTypeDef> types(UnitKind kind) {
        return types.get(kind).values();
    }

    /**
     * The numbers of a type at a group and level. A group the type doesn't have uses its default group; a level
     * above the top uses the top level and one below 1 uses level 1. Null if there is no such type.
     */
    public ResolvedStats stats(UnitKind kind, String typeId, String group, int level) {
        if (typeId == null) {
            return null;
        }
        String id = typeId.toLowerCase(Locale.ROOT);
        List<ResolvedStats> levels = stats.get(new Key(kind, id, group == null ? ResolvedStats.DEFAULT_GROUP : group));
        if (levels == null) {
            levels = stats.get(new Key(kind, id, ResolvedStats.DEFAULT_GROUP));
        }
        if (levels == null || levels.isEmpty()) {
            return null;
        }
        return levels.get(Math.max(1, Math.min(level, levels.size())) - 1);
    }

    /** The numbers of a drone type in a group with each of its upgrades at its own level. Null if there is no such type. */
    public ResolvedStats stats(UnitKind kind, String typeId, String group, ToIntFunction<UpgradeTrack> levels) {
        UnitTypeDef def = type(kind, typeId);
        Upgrades up = def == null ? null : def.upgrades(group);
        if (up == null) {
            return def == null ? null : stats(kind, typeId, group, levels.applyAsInt(UpgradeTrack.LEVEL));
        }
        String g = def.groups().containsKey(group == null ? "" : group) ? group : ResolvedStats.DEFAULT_GROUP;
        return mixed.computeIfAbsent(new Key(kind, def.id(), g), k -> new ConcurrentHashMap<>())
                .computeIfAbsent(up.index(levels), i -> new ResolvedStats(kind, def.id(), def.weapon().id(),
                        def.weapon().behavior(), g, up.reached(levels), version, up.values(levels)));
    }
}
