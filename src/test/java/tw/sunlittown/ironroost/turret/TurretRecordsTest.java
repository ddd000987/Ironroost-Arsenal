package tw.sunlittown.ironroost.turret;

import org.junit.jupiter.api.Test;
import tw.sunlittown.ironroost.store.UnitRecord;
import tw.sunlittown.ironroost.ammo.AmmoAccount;
import tw.sunlittown.ironroost.ammo.AmmoCatalog;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.ironroost.target.Priority;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.turrets.model.TargetSettings;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.rule.TrustedList;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** A turret turned into a stored record and back keeps every value (plan section 8.1 columns and tables). */
class TurretRecordsTest {

    static Turret turret() {
        Map<TargetCategory, Boolean> targets = new EnumMap<>(TargetCategory.class);
        targets.put(TargetCategory.PLAYERS, true);
        targets.put(TargetCategory.ANIMALS, true);
        Turret t = new Turret(UUID.randomUUID(), "siege", UUID.randomUUID(), "Bob", new BlockPos("world_nether", -12, 70, 400),
                99L, 4, AmmoAccount.of(List.of(new AmmoAccount.Entry("arrow", 3, true), new AmmoAccount.Entry("shell", 64, true),
                        new AmmoAccount.Entry(AmmoCatalog.FREE, 32, false))), new TargetSettings(false, targets, Priority.LOWEST_HEALTH));
        t.data().put("damage", "12.50");
        t.data().put("wear", "7");
        t.data().put("peacekeeping", "off");
        t.data().put("ammo-infinite", "true");
        t.data().put("some-later-feature", "x:y;z");
        TrustedList.add(t, UUID.randomUUID(), "Ann");
        TrustedList.add(t, UUID.randomUUID(), "Cid");
        return t;
    }

    @Test
    void everyValueComesBack() {
        Turret t = turret();
        UnitRecord r = TurretRecords.toRecord(t, "survival", 5);
        assertEquals(12.5, r.damageTaken());
        assertEquals(7, r.wear());
        assertEquals("off", r.targetSettings().get("peacekeeping"));
        assertEquals("LOWEST_HEALTH", r.targetSettings().get("priority"));
        assertEquals(List.of("arrow", "shell", "_free"), r.ammo().stream().map(UnitRecord.AmmoBalance::sourceId).toList(),
                "the kinds in the order they are used up, free rounds kept apart");
        assertFalse(r.ammo().get(2).withdrawable(), "free rounds can't be taken out");
        assertEquals(99, r.totalAmmo());
        assertEquals(Map.of("ammo-infinite", "true", "some-later-feature", "x:y;z"), r.extras());
        assertEquals("survival", r.location().serverId());

        Turret back = TurretRecords.fromRecord(r);
        assertEquals(t.id(), back.id());
        assertEquals(t.pos(), back.pos());
        assertEquals(t.placedAt(), back.placedAt());
        assertEquals(t.owner(), back.owner());
        assertEquals("Bob", back.ownerName());
        assertEquals(4, back.level());
        assertEquals(99, back.ammo());
        assertFalse(back.settings().enabled());
        for (TargetCategory c : TargetCategory.values()) {
            assertEquals(t.settings().targets(c), back.settings().targets(c), c.key());
        }
        assertEquals(Priority.LOWEST_HEALTH, back.settings().priority());
        assertEquals(TrustedList.of(t), TrustedList.of(back));
        assertEquals(t.ammoAccount().entries(), back.ammoAccount().entries());
        assertEquals("12.50", back.data().get("damage"));
        assertEquals("7", back.data().get("wear"));
        assertEquals("off", back.data().get("peacekeeping"));
        assertTrue(r.sameContent(TurretRecords.toRecord(back, "survival", 9)), "saving it again changes nothing");
    }

    @Test
    void valuesThatArentWhatTheyShouldBeStayAsTheyAre() {
        Turret t = turret();
        t.data().put("damage", "lots");
        t.data().put("wear", "worn");
        t.data().remove("peacekeeping");
        UnitRecord r = TurretRecords.toRecord(t, "standalone", 1);
        assertEquals(0, r.damageTaken());
        assertEquals("lots", r.extras().get("damage"));
        assertEquals("worn", r.extras().get("wear"));
        assertNull(r.targetSettings().get("peacekeeping"), "no peacekeeping value means the turret type's default");
        Turret back = TurretRecords.fromRecord(r);
        assertEquals("lots", back.data().get("damage"));
        assertEquals("worn", back.data().get("wear"));
        assertNull(back.data().get("peacekeeping"));
    }

    @Test
    void anUnusualHealthValueKeepsItsPrecision() {
        Turret t = turret();
        t.data().put("damage", "1.234");
        assertEquals("1.234", TurretRecords.fromRecord(TurretRecords.toRecord(t, "standalone", 1)).data().get("damage"));
    }

    @Test
    void aRecordFromTheDatabaseIsPutIntoAPlacedTurret() {
        Turret t = turret();
        UnitRecord r = TurretRecords.toRecord(t, "standalone", 1);
        Turret other = TurretRecords.fromRecord(r);
        other.setLevel(9);
        other.settings().setPriority(Priority.FARTHEST);
        other.data().put("note", "new");
        assertTrue(TurretRecords.apply(TurretRecords.toRecord(other, "standalone", 2), t));
        assertEquals(9, t.level());
        assertEquals(Priority.FARTHEST, t.settings().priority());
        assertEquals("new", t.data().get("note"));
        Turret elsewhere = new Turret(t.id(), "siege", t.owner(), "Bob", new BlockPos("world", 0, 0, 0), 1, 1, 0, t.settings().copy());
        assertFalse(TurretRecords.apply(TurretRecords.toRecord(elsewhere, "standalone", 3), t), "a record for another block isn't put in");
    }
}
