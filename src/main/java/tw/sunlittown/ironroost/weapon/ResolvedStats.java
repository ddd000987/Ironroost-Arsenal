package tw.sunlittown.ironroost.weapon;

import tw.sunlittown.ironroost.core.UnitKind;

/**
 * The finished numbers of one unit type at one group and level, worked out once when the files are read.
 * Two kinds can share a type id (a turret and a drone both called {@code healing}), so the key always
 * includes the kind (see {@link UnitCatalog#stats}).
 *
 * @param configVersion the {@link UnitCatalog#version()} these numbers belong to; a reload makes a new one
 */
public record ResolvedStats(UnitKind kind, String typeId, String weaponId, String behavior, String group, int level,
                            long configVersion, StatValues values) {

    public static final String DEFAULT_GROUP = "default";

    public double range() {
        return values.range();
    }

    /** The same numbers with a range this many times as far. */
    public ResolvedStats reaching(double times) {
        return new ResolvedStats(kind, typeId, weaponId, behavior, group, level, configVersion,
                new StatValues(values.range() * times, values.damage(), values.damageMax(), values.bonusRollChance(),
                        values.cooldownTicks(), values.maxTargets(), values.accuracy(), values.extra()));
    }

    public int cooldownTicks() {
        return values.cooldownTicks();
    }

    /** How much ammo the unit holds at this level, or {@code fallback} when no layer sets {@code max-ammo}. */
    public long maxAmmo(long fallback) {
        Double v = values.extra().get("max-ammo");
        return v == null ? fallback : v.longValue();
    }

    /** The unit's health at this level, or {@code fallback} when no layer sets {@code health}. */
    public double health(double fallback) {
        return values.extra("health", fallback);
    }

    /** How often an idle unit looks for targets, or {@code fallback} (the server's own setting) when not set. */
    public int scanIntervalTicks(int fallback) {
        Double v = values.extra().get("scan-interval-ticks");
        return v == null ? fallback : v.intValue();
    }
}
