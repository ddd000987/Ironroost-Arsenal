package tw.sunlittown.ironroost.drone;

import tw.sunlittown.ironroost.ammo.AmmoCatalog;
import tw.sunlittown.ironroost.ammo.AmmoAccount;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.ammo.AmmoItem;
import tw.sunlittown.ironroost.ammo.AmmoRules;
import tw.sunlittown.turrets.TurretService;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** The bundled six ammo kinds, and the infinite ammo box in turrets and drones. */
class InfiniteBoxTest {

    static final Set<String> KINDS = Set.of("light-shell", "pistol-round", "rifle-round", "shotgun-shell", "heavy-shell", "rocket",
            "energy-cell");
    static final BlockPos AT = TestCore.pos(1, 64, -2);
    static final Map<String, Integer> ONE_BOX = Map.of("ammo:infinite-box", 1);

    @TempDir
    Path dir;

    static void putBox(DroneWorld w, Mocks.TestPlayer p, int slot) {
        AmmoItem box = w.core.turrets().ammo().catalog().box();
        w.platform.putItem(p.player, slot, box.material(), box.id(), 1);
    }

    static void putRounds(DroneWorld w, Mocks.TestPlayer p, int slot, String kind, int amount) {
        w.platform.putItem(p.player, slot, w.core.turrets().ammo().catalog().get(kind).material(), kind, amount);
    }

    static int boxes(DroneWorld w, Mocks.TestPlayer p) {
        AmmoItem box = w.core.turrets().ammo().catalog().box();
        return w.platform.carried(p.player, box.material(), box.id());
    }

    static DroneWorld restart(DroneWorld w) {
        w.core.stop();
        FakePlatform next = new FakePlatform(w.platform.dataFolder);
        next.putBlock(AT, w.core.turrets().types().get("burst").block());
        return new DroneWorld(next);
    }

    @Test
    void everyBundledWeaponAndGunTakesExactlyOneOfTheSevenKinds() {
        DroneWorld w = new DroneWorld(dir);
        var ammo = w.core.turrets().ammo();
        assertEquals(KINDS, ammo.catalog().items().keySet());
        List<AmmoRules> rules = new ArrayList<>(w.core.turrets().droneAmmo().values());
        w.core.turrets().types().ids().forEach(id -> rules.add(ammo.rules(w.core.turrets().types().get(id))));
        for (AmmoRules r : rules) {
            if (r.required()) {
                assertEquals(1, r.order().size(), r.toString());
                assertTrue(KINDS.contains(r.order().getFirst()), r.toString());
            }
        }
        for (var gun : w.core.guns().registry().types()) {
            if (gun.reload().needsAmmo()) {
                assertEquals(1, gun.reload().ammo().size(), gun.id());
                assertTrue(KINDS.contains(gun.reload().ammo().getFirst()), gun.id());
            }
        }
    }

    @Test
    void aTurretWithTheBoxNeverRunsOutKeepsItsRoundsAndGivesTheBoxBackOnce() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Turret t = w.burst(p, AT);
        var ammo = w.core.turrets().ammo();
        putRounds(w, p, 0, "rifle-round", 5);
        assertEquals(5, ammo.depositAll(p.player, t));
        putBox(w, p, 1);
        ammo.depositAll(p.player, t);
        assertEquals(1, boxes(w, p), "put all in leaves the box alone");
        assertEquals(1, ammo.deposit(p.player, t, ammo.kindIn(p.player, 1, w.core.turrets().types().get("burst")), 1, 1));
        assertEquals(0, boxes(w, p));
        assertTrue(ammo.isInfinite(t));
        putBox(w, p, 1);
        assertEquals(0, ammo.deposit(p.player, t, ammo.catalog().box(), 1, 1), "one box a turret");
        assertEquals(1, boxes(w, p));
        w.platform.inventories.get(p.id).remove(1);
        w.zombie(4, 64, -2);
        w.ticks(100);
        assertFalse(w.platform.hits.isEmpty());
        assertEquals(5, t.ammo(), "stored rounds aren't used");
        assertTrue(w.core.turrets().service().pickUp(p.player, t));
        assertEquals(1, w.platform.receivedTotals(p).get("ammo:infinite-box"));
        assertEquals(5, w.platform.receivedTotals(p).get("ammo:rifle-round"));
    }

    @Test
    void aDestroyedTurretDropsTheBoxOnceAndTheBoxCanBeTakenOut() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        var ammo = w.core.turrets().ammo();
        Turret t = w.burst(p, AT);
        putBox(w, p, 0);
        assertEquals(1, ammo.deposit(p.player, t, ammo.catalog().box(), 1, 0));
        assertEquals(1, ammo.withdraw(p.player, t, ammo.catalog().box(), 1));
        assertFalse(ammo.isInfinite(t));
        assertEquals(1, w.platform.receivedTotals(p).get("ammo:infinite-box"));
        assertEquals(0, ammo.withdraw(p.player, t, ammo.catalog().box(), 1), "there is only one");

        putBox(w, p, 0);
        assertEquals(1, ammo.deposit(p.player, t, ammo.catalog().box(), 1, 0));
        w.core.turrets().service().removed(t, TurretService.Removal.DESTROYED, null);
        w.core.turrets().service().removed(t, TurretService.Removal.DESTROYED, null);
        assertEquals(ONE_BOX, w.platform.droppedTotals());
    }

    @Test
    void theBoxStaysInATurretOverARestart() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Turret t = w.burst(p, AT);
        putBox(w, p, 0);
        w.core.turrets().ammo().deposit(p.player, t, w.core.turrets().ammo().catalog().box(), 1, 0);
        w.ticks(100);
        DroneWorld again = restart(w);
        Turret loaded = again.core.turrets().turrets().byId(t.id());
        assertTrue(loaded.ammoAccount().hasBox());
        assertEquals(0, loaded.ammo(), "the box is no rounds");
    }

    @Test
    void aDroneWithTheBoxSpendsNothingAndGivesItBackOnceAlsoAfterARestart() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p);
        putRounds(w, p, 0, "rifle-round", 3);
        assertTrue(w.drones().load(p.player, "machine_gun").ok());
        putBox(w, p, 1);
        w.drones().load(p.player, "machine_gun");
        assertEquals(1, boxes(w, p), "put all in leaves the box alone");
        assertEquals("box-loaded", w.drones().loadFrom(p.player, "machine_gun", 1, 1).key());
        putBox(w, p, 1);
        assertEquals("box-already", w.drones().loadFrom(p.player, "machine_gun", 1, 1).key());
        assertEquals(1, boxes(w, p));
        w.platform.inventories.get(p.id).remove(1);

        w.summon(p);
        var zombie = w.zombie(6, 64, 0);
        w.ticks(100);
        assertTrue(w.droneShotsAt(zombie) > 3, "fires past its stored rounds");
        assertEquals(3, d.ammo().total());

        w.leave(p);
        DroneWorld again = restart(w);
        again.rejoin(p);
        Drone loaded = again.drones().player(p.id).drone("machine_gun");
        assertTrue(loaded.ammo().hasBox());
        assertEquals("unloading", again.drones().unload(p.player, "machine_gun").key());
        again.ticks(100);
        assertEquals(1, again.platform.receivedTotals(p).get("ammo:infinite-box"));
        assertFalse(loaded.ammo().hasBox());
    }

    @Test
    void aDestroyedDroneKeepsTheBoxWhateverHappensToItsAmmo() {
        DroneWorld w = new DroneWorld(dir);
        w.edit("drones/machine_gun.yml", "keep-ammo: false", "keep-ammo: true");
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p);
        putBox(w, p, 0);
        w.drones().loadFrom(p.player, "machine_gun", 0, 1);
        ActiveDrone a = w.summon(p);
        w.drones().destroy(w.drones().player(p.id), a, "destroyed-hit");
        assertTrue(d.ammo().hasBox(), "kept with the ammo");

        w.edit("drones/machine_gun.yml", "keep-ammo: true", "keep-ammo: false");
        w.unlock(p);
        a = w.summon(p);
        d.ammo().load(List.of(new AmmoAccount.Entry("rifle-round", 10, true),
                new AmmoAccount.Entry(AmmoCatalog.BOX_ID, 1, true)));
        w.drones().destroy(w.drones().player(p.id), a, "destroyed-hit");
        assertEquals(0, d.ammo().total(), "the rounds are lost");
        assertTrue(d.ammo().hasBox(), "the box isn't");
        assertEquals(Map.of(), w.platform.droppedTotals());
    }
}
