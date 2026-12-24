package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.entity.Zombie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.api.event.UnitUpgradeEvent;
import tw.sunlittown.ironroost.command.IronroostCommand;
import tw.sunlittown.ironroost.weapon.UpgradeTrack;
import tw.sunlittown.turrets.command.TurretCommand;
import tw.sunlittown.turrets.menu.MenuView;
import tw.sunlittown.turrets.testkit.Mocks;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Drones whose power, fire rate, range, speed, durability and ammo go up one by one, and how fast they fly. */
class DroneUpgradesTest {

    @TempDir
    Path dir;
    private DroneWorld w;
    private Mocks.TestPlayer p;
    private Drone d;

    @BeforeEach
    void theBundledDrone() throws Exception {
        for (String file : List.of("drones/machine_gun.yml", "weapons/machine_gun.yml")) {
            Files.createDirectories(dir.resolve(file).getParent());
            try (InputStream in = getClass().getClassLoader().getResourceAsStream(file)) {
                Files.write(dir.resolve(file), in.readAllBytes());
            }
        }
        w = new DroneWorld(dir);
        p = w.join("Pilot").with("ironroost.arsenal.drone.ammo.infinite.machine_gun");
        d = w.unlock(p);
    }

    private int level(UpgradeTrack track) {
        return w.drones().level(w.drones().player(p.id), d, track);
    }

    private int[] had() {
        return w.drones().upgrades(w.drones().player(p.id), d);
    }

    @Test
    void oneUpgradeIsBoughtWithoutTheOthersAndIsKept() {
        w.platform.wallet.set(p.player, 550);
        var before = w.drones().stats(w.drones().player(p.id), d);
        assertEquals("upgrade.which", w.drones().upgrade(p.player, "machine_gun").key());
        assertEquals("upgrade.done", w.drones().upgrade(p.player, "machine_gun", UpgradeTrack.SPEED).key());
        assertEquals("upgrade.done", w.drones().upgrade(p.player, "machine_gun", UpgradeTrack.SPEED).key());
        assertEquals("upgrade.max-level", w.drones().upgrade(p.player, "machine_gun", UpgradeTrack.SPEED).key());
        assertEquals("upgrade.cant-afford", w.drones().upgrade(p.player, "machine_gun", UpgradeTrack.POWER).key());
        assertEquals(0, w.platform.wallet.balance(p.player));
        var now = w.drones().stats(w.drones().player(p.id), d);
        assertEquals(11, w.drones().type("machine_gun").speed(now));
        assertEquals(before.values().damage(), now.values().damage());
        assertEquals(before.range(), now.range());
        assertEquals(1, d.level(), "the level all of them have");
        assertArrayEquals(new int[] {2, 12}, had());

        w.leave(p);
        w.ticks(5);
        w.rejoin(p);
        d = w.drones().player(p.id).drone("machine_gun");
        assertEquals(3, level(UpgradeTrack.SPEED));
        assertEquals(1, level(UpgradeTrack.POWER));
    }

    @Test
    void aSavedLevelCountsForAllOfThemAndTheLowestIsTheDronesLevel() {
        PlayerDrones s = w.drones().player(p.id);
        w.drones().setLevel(s, d, 2);
        assertArrayEquals(new int[] {6, 12}, had());
        assertTrue(d.extras().isEmpty(), "nothing more to save");
        w.drones().setLevel(s, d, UpgradeTrack.RANGE, 1);
        assertEquals(1, d.level());
        assertEquals(2, level(UpgradeTrack.AMMO));
        w.drones().setLevel(s, d, UpgradeTrack.RANGE, 9);
        assertEquals(3, level(UpgradeTrack.RANGE), "no higher than it goes");
        assertEquals(2, d.level());
        d.setLevel(1); // destroyed
        assertArrayEquals(new int[] {0, 12}, had());
    }

    @Test
    void thePageBuysTheUpgradeThatIsClicked() {
        w.platform.wallet.set(p.player, 1000);
        List<String> heard = new ArrayList<>();
        w.platform.eventListeners.add(e -> {
            if (e instanceof UnitUpgradeEvent u) {
                heard.add(u.upgrade() + u.toLevel());
            }
        });
        w.drones().menus().openUpgrades(p.player, "machine_gun");
        MenuView page = w.platform.openMenus.get(p.player);
        assertEquals("drone-upgrade", page.page());
        assertNull(page.at(13), "only for drones that go up as a whole");
        String[] arts = {"power", "fire_rate", "range", null, "flight_speed", "durability", "ammo"};
        for (int i = 0; i < arts.length; i++) {
            if (arts[i] != null) {
                assertEquals(arts[i], w.platform.arts.get(page.at(10 + i).icon()));
            }
        }
        click(14);
        click(14);
        assertEquals(3, level(UpgradeTrack.SPEED));
        assertEquals("flight_speed_on", w.platform.arts.get(w.platform.openMenus.get(p.player).at(14).icon()), "lit at the top");
        assertEquals(List.of("speed2", "speed3"), heard);
    }

    @Test
    void thePageWritesNumbersThatDifferFromLevelToLevel() {
        DroneType type = w.drones().type("machine_gun");
        List<String> waits = new ArrayList<>();
        for (int level = 1; level <= 3; level++) {
            waits.add(w.drones().menus().numbers(type, w.core.catalog().stats(
                    tw.sunlittown.ironroost.core.UnitKind.DRONE, "machine_gun", "default", level)).get("cooldown"));
        }
        assertEquals(List.of("0.2", "0.15", "0.1"), waits);
    }

    private void click(int slot) {
        MenuView v = w.platform.openMenus.get(p.player);
        v.at(slot).click(new tw.sunlittown.turrets.menu.MenuClick(p.player, v, slot, false, false));
    }

    @Test
    void theCommandsNameAnUpgrade() {
        IronroostCommand cmd = new IronroostCommand(w.core, new TurretCommand(w.core.turrets()));
        Command command = mock(Command.class);
        Mocks.TestPlayer admin = w.join("Admin").with("ironroost.arsenal.drone.command.setlevel");
        cmd.onCommand(admin.player, command, "ars", "drone setlevel Pilot machine_gun 3 fire-rate".split(" "));
        assertEquals(3, level(UpgradeTrack.FIRE_RATE));
        assertEquals(1, level(UpgradeTrack.POWER));
        cmd.onCommand(admin.player, command, "ars", "drone setlevel Pilot machine_gun 2 looks".split(" "));
        assertEquals(1, level(UpgradeTrack.POWER), "an unknown one changes nothing");
        w.platform.wallet.set(p.player, 250);
        cmd.onCommand(p.player, command, "ars", "drone upgrade machine_gun power".split(" "));
        assertEquals(2, level(UpgradeTrack.POWER));
        cmd.onCommand(p.player, command, "ars", "drone upgrade machine_gun".split(" "));
        assertEquals("drone-upgrade", w.platform.openMenus.get(p.player).page());

        // a player who isn't here
        w.leave(p);
        w.ticks(5);
        w.platform.known.put("pilot", new tw.sunlittown.turrets.platform.Platform.KnownPlayer(p.id, "Pilot"));
        List<DronesCore.Answer> answers = new ArrayList<>();
        w.drones().admin().apply("Pilot", new DroneAdmin.Edit(DroneAdmin.Edit.Kind.SET_LEVEL, "machine_gun", "2", UpgradeTrack.AMMO), answers::add);
        w.ticks(5);
        assertEquals(List.of("admin.upgrade-set"), answers.stream().map(DronesCore.Answer::key).toList());
        w.rejoin(p);
        d = w.drones().player(p.id).drone("machine_gun");
        assertEquals(2, level(UpgradeTrack.AMMO));
        assertEquals(3, level(UpgradeTrack.FIRE_RATE));
    }

    @Test
    void mistakesInTheFileAreReported() {
        List<String> problems = w.edit("drones/machine_gun.yml", "      speed:\n", "      looks:\n        2: {range: 4}\n      speed:\n        5: {range: 3}\n");
        assertTrue(problems.stream().anyMatch(x -> x.contains("looks")), problems.toString());
        assertTrue(problems.stream().anyMatch(x -> x.contains("speed.5")), problems.toString());
    }

    // ------------------------------------------------------------------ flying at its own speed

    /** A zombie that runs away along x, this many blocks a tick. */
    private Zombie runner(double from, double[] speed) {
        Location at = DroneWorld.at(from, 64, 0);
        Zombie z = w.zombie(from, 64, 0);
        when(z.getLocation()).thenAnswer(i -> at.clone());
        when(z.getEyeLocation()).thenAnswer(i -> at.clone().add(0, 1.6, 0));
        when(z.getBoundingBox()).thenAnswer(i -> org.bukkit.util.BoundingBox.of(at.clone().add(0, 1, 0), 0.3, 1, 0.3));
        w.platform.repeat(() -> at.add(speed[0], 0, 0), 1);
        return z;
    }

    @Test
    void aTargetThatIsTooFastGetsAwayAndASlowOneDoesNot() {
        ActiveDrone a = w.summon(p);
        w.ticks(5);
        double[] speed = {0.3}; // 6 blocks a second; the drone flies 8
        Zombie z = runner(25, speed);
        assertTrue(w.drones().control().lock(p.player, z).ok());
        double most = 0;
        for (int i = 0; i < 110; i++) {
            Location before = a.body().location();
            w.tick();
            most = Math.max(most, before.distance(a.body().location()));
        }
        assertSame(z, a.chosen(), "it gains on a slower one");
        assertEquals(0.4, most, 1e-6, "at its own speed");
        speed[0] = 0;
        w.ticks(60);
        assertSame(z, a.chosen());

        w.drones().control().recall(p.player);
        w.ticks(200);
        Zombie fast = runner(25, new double[] {0.45});
        // (its owner goes along, so that it isn't lost for being too far away)
        assertTrue(w.drones().control().lock(p.player, fast).ok());
        w.ticks(70);
        assertSame(fast, a.chosen(), "not at once");
        w.ticks(50);
        assertNull(a.chosen(), "it got away");
        assertEquals(ActiveDrone.Mode.RETURN, a.mode());
        for (int i = 0; i < 200 && a.mode() == ActiveDrone.Mode.RETURN; i++) {
            Location before = a.body().location();
            w.tick();
            assertTrue(before.distance(a.body().location()) < 0.49, "it flies back at its own speed, too");
        }
        assertEquals(ActiveDrone.Mode.FOLLOW, a.mode());
        assertTrue(a.body().location().distance(p.location) < 5);
    }

    @Test
    void itIsPutBesideAnOwnerItCannotCatchUpWith() {
        ActiveDrone a = w.summon(p);
        w.drones().park(p.player);
        p.at(30, 64, 0);
        w.ticks(2);
        w.drones().park(p.player);
        assertEquals(ActiveDrone.Mode.RETURN, a.mode());
        for (int i = 0; i < 90; i++) {
            p.at(30 + i * 0.5, 64, 0);
            w.tick();
        }
        assertEquals(ActiveDrone.Mode.RETURN, a.mode());
        for (int i = 90; i < 120; i++) {
            p.at(30 + i * 0.5, 64, 0);
            w.tick();
        }
        assertEquals(ActiveDrone.Mode.FOLLOW, a.mode());
        assertTrue(a.body().location().distance(p.location) < 5);
    }
}
