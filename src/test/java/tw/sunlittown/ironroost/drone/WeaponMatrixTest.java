package tw.sunlittown.ironroost.drone;

import tw.sunlittown.turrets.testkit.LegacyAmmo;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Zombie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tw.sunlittown.ironroost.ammo.AmmoLedger;
import tw.sunlittown.turrets.ammo.AmmoService;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Plan 6.1: one table row per unit type (the 4 bundled turrets and the 10 bundled drones), each run down the same six
 * paths: normal, no ammo, infinite ammo, target gone, unit removed (with anything still in the air), and a restart
 * (its rounds kept, and a drone that attacks attacks again).
 * Every row pays through the shared ammo path; a type that needs no ammo must still work without it.
 */
class WeaponMatrixTest {

    @TempDir
    Path dir;

    @BeforeEach
    void legacyAmmo() {
        LegacyAmmo.install(dir);
    }

    /** What a unit acts on in its scene. */
    enum Scene { ENEMY, HEAL, SHIELD, TELEPORT }

    /** One row of the table. */
    record Row(boolean turret, String type, String ammo, Scene scene) {
        @Override
        public String toString() {
            return (turret ? "T/" : "D/") + type;
        }

        boolean needsAmmo() {
            return ammo != null;
        }
    }

    static List<Row> rows() {
        return List.of(
                new Row(true, "burst", "arrow", Scene.ENEMY),
                new Row(true, "slowness", "arrow", Scene.ENEMY),
                new Row(true, "siege", "tnt", Scene.ENEMY),
                new Row(true, "healing", null, Scene.HEAL),
                new Row(false, "machine_gun", "light", Scene.ENEMY),
                new Row(false, "laser", "energy", Scene.ENEMY),
                new Row(false, "healing", "medical", Scene.HEAL),
                new Row(false, "flamethrower", "fuel", Scene.ENEMY),
                new Row(false, "lightning", "energy", Scene.ENEMY),
                new Row(false, "rocket", "warhead", Scene.ENEMY),
                new Row(false, "mortar", "warhead", Scene.ENEMY),
                new Row(false, "faf_missile", "guided", Scene.ENEMY),
                new Row(false, "shield_generator", "shield_cell", Scene.SHIELD),
                new Row(false, "teleport", "phase_cell", Scene.TELEPORT));
    }

    static final int TICKS = 120;

    /** One row set up on one fake server. */
    final class Rig {
        final Row row;
        final DroneWorld w;
        final Mocks.TestPlayer p;
        Turret t;
        Drone d;
        Zombie enemy;
        boolean cancelHits;
        int shielded;

        Rig(Row row, DroneWorld w, boolean infinite) {
            this.row = row;
            this.w = w;
            this.p = w.join("Pilot");
            if (infinite) {
                p.with(row.turret() ? AmmoService.PERM_INFINITE : DronesCore.PERM_INFINITE + row.type());
            }
            if (row.turret()) {
                var type = w.core.turrets().types().get(row.type());
                assertNotNull(type, row.type());
                w.platform.putBlock(TestCore.pos(0, 64, -3), type.block());
                t = w.core.turrets().service().place(p.player, type, TestCore.pos(0, 64, -3));
                assertNotNull(t, "placed " + row.type());
                w.core.turrets().ammo().setByCommand(t, 0);
            } else {
                d = w.unlock(p, row.type());
            }
        }

        long perShot() {
            if (row.turret()) {
                return Math.max(1, w.core.turrets().ammo().rules(w.core.turrets().types().get(row.type())).roundsPerShot());
            }
            return Math.max(1, w.drones().ammoRules(d).roundsPerShot());
        }

        void load(long rounds) {
            if (row.turret()) {
                w.core.turrets().ammo().setByCommand(t, rounds);
            } else if (rounds > 0) {
                w.give(d, row.ammo(), rounds);
            }
        }

        long ammo() {
            return row.turret() ? t.ammo() : d.ammo().total();
        }

        void scene() {
            switch (row.scene()) {
                case ENEMY -> enemy = w.zombie(5, 64, 0);
                case HEAL -> {
                    p.health = 10;
                    w.platform.entities.add(p.player);
                }
                case SHIELD -> enemy = w.zombie(3, 64, 0);
                case TELEPORT -> enemy = w.zombie(12, 64, 0);
            }
        }

        void start() {
            if (!row.turret()) {
                w.summon(p, row.type());
                if (row.scene() == Scene.TELEPORT) {
                    w.platform.giveController(p.player, false);
                    w.drones().controllerClick(p.player, false, DronesCore.Click.LEFT, false, enemy);
                }
            }
        }

        void run(int ticks) {
            for (int i = 0; i < ticks; i++) {
                w.tick();
                w.landShells();
                if (row.scene() == Scene.SHIELD && i % 20 == 0 && enemy != null) {
                    double after = w.drones().shieldHit(p.player, enemy, 10);
                    w.drones().shieldDone(p.player, cancelHits);
                    if (after < 10 && !cancelHits) {
                        shielded++;
                    }
                }
            }
        }

        long effects() {
            return switch (row.scene()) {
                case ENEMY -> row.turret() ? w.turretShotsAt(enemy) : w.droneShotsAt(enemy);
                case HEAL -> w.platform.actions.healed.containsKey(p.player) ? 1 : 0;
                case SHIELD -> shielded;
                case TELEPORT -> w.platform.bodies.teleports.size();
            };
        }

        /** The target is gone before the unit acts (dead, nobody hurt, or every hit on the owner cancelled). */
        void targetGone() {
            switch (row.scene()) {
                case ENEMY, TELEPORT -> w.dead.add(enemy);
                case HEAL -> p.health = 20;
                case SHIELD -> cancelHits = true;
            }
        }

        void remove() {
            if (row.turret()) {
                assertTrue(w.core.turrets().service().pickUp(p.player, t), "picked up");
            } else {
                assertTrue(w.drones().deactivate(p.player).ok());
            }
        }
    }

    // ------------------------------------------------------------------ the six paths

    @ParameterizedTest(name = "{0}")
    @MethodSource("rows")
    void normal(Row row) {
        Rig r = new Rig(row, new DroneWorld(dir), false);
        r.load(10);
        long start = r.ammo();
        r.scene();
        r.start();
        r.run(TICKS);
        assertTrue(r.effects() >= 1, row + " acted: " + r.effects());
        long used = start - r.ammo();
        if (row.needsAmmo()) {
            assertTrue(used >= r.perShot(), row + " paid: " + used);
            assertEquals(0, used % r.perShot(), row + " pays whole actions");
        } else {
            assertEquals(0, used, row + " uses no ammo");
        }
        assertFalse(row.turret() ? r.t.ammoAccount().busy() : r.d.ammo().busy(), "nothing left set aside");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rows")
    void noAmmo(Row row) {
        Rig r = new Rig(row, new DroneWorld(dir), false);
        r.scene();
        r.start();
        r.run(TICKS);
        if (row.needsAmmo()) {
            assertEquals(0, r.effects(), row + " does nothing without ammo");
        } else {
            assertTrue(r.effects() >= 1, row + " needs no ammo and works");
        }
        assertEquals(0, r.ammo(), "never below 0");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rows")
    void infiniteAmmo(Row row) {
        Rig r = new Rig(row, new DroneWorld(dir), true);
        r.scene();
        r.start();
        r.run(TICKS);
        assertTrue(r.effects() >= 1, row + " acts with infinite ammo");
        assertEquals(0, r.ammo(), row + " uses nothing");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rows")
    void targetGone(Row row) {
        Rig r = new Rig(row, new DroneWorld(dir), false);
        r.load(10);
        long start = r.ammo();
        r.scene();
        r.targetGone();
        r.start();
        r.run(TICKS);
        assertEquals(0, r.effects(), row + " acts on nothing");
        assertEquals(start, r.ammo(), row + " pays nothing");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rows")
    void removedWithSomethingInTheAir(Row row) {
        Rig r = new Rig(row, new DroneWorld(dir), true);
        r.scene();
        r.start();
        // run until the first action (a shot fired, a projectile launched, a heal, a shield, a teleport)
        int ran = 0;
        while (ran < TICKS && r.effects() == 0 && (row.turret() || r.w.drones().projectiles().size() == 0)) {
            r.run(1);
            ran++;
        }
        long before = r.effects();
        long ammo = r.ammo();
        r.remove();
        r.run(TICKS * 2);
        assertEquals(before, r.effects(), row + ": nothing more after it was removed (no projectile lands)");
        if (!row.turret()) {
            assertEquals(0, r.w.drones().projectiles().size());
            assertEquals(ammo, r.ammo());
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rows")
    void restart(Row row) {
        DroneWorld w = new DroneWorld(dir);
        Rig r = new Rig(row, w, false);
        r.load(10);
        r.scene();
        r.start();
        r.run(TICKS);
        long left = r.ammo();
        w.core.stop();
        DroneWorld again = new DroneWorld(w.platform.dataFolder);
        again.rejoin(r.p);
        if (row.turret()) {
            assertEquals(left, again.core.turrets().turrets().byId(r.t.id()).ammo(), row + " keeps its rounds");
        } else {
            Drone back = again.drones().player(r.p.id).drone(row.type());
            assertEquals(left, back.ammo().total(), row + " keeps its rounds");
            assertTrue(back.unlocked());
            if (row.scene() == Scene.ENEMY) {
                // and it still works after the restart
                again.give(back, row.ammo(), 5);
                Zombie z = again.zombie(5, 64, 0);
                if (again.drones().player(r.p.id).active() == null) {
                    again.summon(r.p, row.type()); // (one that was out comes back out on its own)
                }
                for (int i = 0; i < TICKS; i++) {
                    again.tick();
                    again.landShells();
                }
                assertTrue(again.droneShotsAt(z) >= 1, row + " acts again after the restart");
            }
        }
        again.core.stop();
    }

    @org.junit.jupiter.api.Test
    void theTableHasFourteenRows() {
        assertEquals(14, rows().size());
        assertEquals(4, rows().stream().filter(Row::turret).count());
        assertEquals(10, rows().stream().filter(r -> !r.turret()).count());
        assertNotNull(AmmoLedger.class);
    }
}
