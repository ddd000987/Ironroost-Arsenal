package tw.sunlittown.ironroost.drone;

import tw.sunlittown.ironroost.ammo.AmmoAccount;
import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.ironroost.store.UnitRecord;

import java.util.ArrayList;
import java.util.List;

/**
 * A drone as a stored record and back. A drone's {@code enabled} column holds whether it is unlocked (written to
 * drone_ownership too); drones have no block and no trusted list of their own (friends are per player).
 */
public final class DroneRecords {

    private DroneRecords() {
    }

    public static UnitRecord toRecord(Drone d, long revision) {
        List<UnitRecord.AmmoBalance> ammo = new ArrayList<>();
        for (AmmoAccount.Entry e : d.ammo().entries()) {
            ammo.add(new UnitRecord.AmmoBalance(e.source(), e.rounds(), e.withdrawable()));
        }
        return new UnitRecord(d.id(), UnitKind.DRONE, d.typeId(), d.owner(), d.ownerName(), d.level(), d.unlocked(),
                d.damageTaken(), d.wear(), d.settings(), List.of(), ammo, d.extras(), null, revision);
    }

    public static Drone fromRecord(UnitRecord r) {
        if (r.kind() != UnitKind.DRONE) {
            throw new IllegalArgumentException(r.unitId() + " is a " + r.kind() + ", not a drone");
        }
        List<AmmoAccount.Entry> entries = new ArrayList<>();
        for (UnitRecord.AmmoBalance a : r.ammo()) {
            entries.add(new AmmoAccount.Entry(a.sourceId(), a.rounds(), a.withdrawable()));
        }
        return new Drone(r.unitId(), r.owner(), r.ownerName(), r.typeId(), r.level(), r.enabled(), r.damageTaken(), r.wear(),
                AmmoAccount.of(entries), r.targetSettings(), r.extras());
    }
}
