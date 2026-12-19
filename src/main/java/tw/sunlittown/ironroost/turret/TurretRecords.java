package tw.sunlittown.ironroost.turret;

import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.ironroost.store.UnitRecord;
import tw.sunlittown.ironroost.store.UnitRecord.AmmoBalance;
import tw.sunlittown.ironroost.store.UnitRecord.TrustEntry;
import tw.sunlittown.ironroost.store.UnitRecord.TurretLocation;
import tw.sunlittown.turrets.ammo.AmmoStock;
import tw.sunlittown.turrets.health.TurretHealth;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Priority;
import tw.sunlittown.turrets.model.TargetCategory;
import tw.sunlittown.turrets.model.TargetSettings;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.rule.RuleBook;
import tw.sunlittown.turrets.rule.TrustedList;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Turns a turret into a stored record and back. The turret's well-known values get their own columns and tables
 * (level, health, wear, target switches, trusted players, ammo by kind); every other saved value of a feature
 * goes to the extras as text, unchanged. A value that can't be read the expected way (for example a health
 * value that isn't a number) also stays in the extras as it is, so nothing is lost.
 */
public final class TurretRecords {

    public static final String CATEGORY = "category.";
    public static final String PRIORITY = "priority";
    public static final String PEACEKEEPING = "peacekeeping";

    private TurretRecords() {
    }

    public static UnitRecord toRecord(Turret t, String serverId, long revision) {
        Map<String, String> extras = new LinkedHashMap<>(t.data());
        double damage = 0;
        String rawDamage = extras.get(TurretHealth.KEY);
        if (rawDamage != null) {
            try {
                double d = Double.parseDouble(rawDamage);
                if (Double.isFinite(d)) {
                    damage = d;
                    extras.remove(TurretHealth.KEY);
                }
            } catch (NumberFormatException ignored) {
                // stays in the extras as it is
            }
        }
        long wear = 0;
        String rawWear = extras.get(TurretAdapter.WEAR_KEY);
        if (rawWear != null) {
            try {
                wear = Long.parseLong(rawWear.trim());
                extras.remove(TurretAdapter.WEAR_KEY);
            } catch (NumberFormatException ignored) {
                // stays in the extras as it is
            }
        }
        Map<String, String> settings = new LinkedHashMap<>();
        for (TargetCategory c : TargetCategory.values()) {
            settings.put(CATEGORY + c.key(), Boolean.toString(t.settings().targets(c)));
        }
        settings.put(PRIORITY, t.settings().priority().name());
        String peace = extras.remove(RuleBook.PEACE_KEY);
        if (peace != null) {
            settings.put(PEACEKEEPING, peace);
        }
        List<TrustEntry> trust = new ArrayList<>();
        for (Map.Entry<UUID, String> e : TrustedList.of(t).entrySet()) {
            trust.add(new TrustEntry(e.getKey(), e.getValue(), ""));
        }
        extras.remove(TrustedList.KEY);
        List<AmmoBalance> ammo = new ArrayList<>();
        for (Map.Entry<String, Long> e : AmmoStock.of(t).entries().entrySet()) {
            ammo.add(new AmmoBalance(e.getKey(), e.getValue(), !AmmoStock.FREE.equals(e.getKey())));
        }
        extras.remove(AmmoStock.KEY);
        BlockPos p = t.pos();
        return new UnitRecord(t.id(), UnitKind.TURRET, t.typeId(), t.owner(), t.ownerName(), t.level(), t.settings().enabled(),
                damage, wear, settings, trust, ammo, extras, new TurretLocation(serverId, p.world(), p.x(), p.y(), p.z(), t.placedAt()),
                revision);
    }

    public static Turret fromRecord(UnitRecord r) {
        if (r.kind() != UnitKind.TURRET || r.location() == null) {
            throw new IllegalArgumentException("not a turret: " + r.unitId());
        }
        Map<TargetCategory, Boolean> targets = new EnumMap<>(TargetCategory.class);
        for (TargetCategory c : TargetCategory.values()) {
            String v = r.targetSettings().get(CATEGORY + c.key());
            targets.put(c, v == null ? c == TargetCategory.MONSTERS : Boolean.parseBoolean(v));
        }
        TargetSettings ts = new TargetSettings(r.enabled(), targets, Priority.parse(r.targetSettings().get(PRIORITY), Priority.CLOSEST));
        TurretLocation l = r.location();
        Turret t = new Turret(r.unitId(), r.typeId(), r.owner(), r.ownerName(), new BlockPos(l.world(), l.x(), l.y(), l.z()),
                l.placedAt(), r.level(), r.totalAmmo(), ts);
        Map<String, String> data = t.data();
        data.putAll(r.extras());
        if (r.damageTaken() > 0.0001) {
            String two = String.format(Locale.ROOT, "%.2f", r.damageTaken());
            data.put(TurretHealth.KEY, Double.parseDouble(two) == r.damageTaken() ? two : Double.toString(r.damageTaken()));
        }
        if (r.wear() != 0) {
            data.put(TurretAdapter.WEAR_KEY, Long.toString(r.wear()));
        }
        String peace = r.targetSettings().get(PEACEKEEPING);
        if (peace != null) {
            data.put(RuleBook.PEACE_KEY, peace);
        }
        if (!r.trust().isEmpty()) {
            StringBuilder b = new StringBuilder();
            for (TrustEntry e : r.trust()) {
                if (!b.isEmpty()) {
                    b.append(';');
                }
                b.append(e.member()).append(':').append(e.name().replace(";", "").replace(":", ""));
            }
            data.put(TrustedList.KEY, b.toString());
        }
        if (!r.ammo().isEmpty()) {
            StringBuilder b = new StringBuilder();
            for (AmmoBalance a : r.ammo()) {
                if (a.rounds() <= 0) {
                    continue;
                }
                if (!b.isEmpty()) {
                    b.append(';');
                }
                b.append(a.sourceId()).append(':').append(a.rounds());
            }
            if (!b.isEmpty()) {
                data.put(AmmoStock.KEY, b.toString());
            }
        }
        return t;
    }

    /**
     * Puts a stored record's values into a turret that is already placed (when another server or an admin changed
     * it in the database). Only values that can change are copied; returns false when the record is for another
     * block or owner, which can't be put into this turret.
     */
    public static boolean apply(UnitRecord r, Turret t) {
        Turret fresh = fromRecord(r);
        if (!fresh.pos().equals(t.pos()) || !fresh.owner().equals(t.owner())) {
            return false;
        }
        t.setTypeId(fresh.typeId());
        t.setOwnerName(fresh.ownerName());
        t.setLevel(fresh.level());
        t.setAmmo(fresh.ammo());
        t.settings().setEnabled(fresh.settings().enabled());
        for (TargetCategory c : TargetCategory.values()) {
            t.settings().setTargets(c, fresh.settings().targets(c));
        }
        t.settings().setPriority(fresh.settings().priority());
        t.data().clear();
        t.data().putAll(fresh.data());
        return true;
    }
}
