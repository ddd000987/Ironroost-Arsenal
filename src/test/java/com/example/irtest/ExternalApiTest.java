package com.example.irtest;

import org.bukkit.entity.EntityType;
import org.bukkit.entity.Zombie;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.IronroostApiImpl;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.ironroost.ammo.AmmoLedger;
import tw.sunlittown.ironroost.api.UnitView;
import tw.sunlittown.ironroost.combat.DamageOutcome;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

/**
 * M09 (plan 7.3): another plugin built only on the public API. Its events reach it the way Bukkit would deliver them
 * (each @EventHandler method by its event type, in priority order, skipping cancelled events when it asks to), its
 * queries see the units, and its own drone weapon fires and is paid for by Ironroost.
 */
class ExternalApiTest {

    @TempDir
    Path dir;
    FakePlatform platform;
    IronroostCore core;
    ExampleAddon addon;

    /** Delivers an event to a listener's handlers as Bukkit does. */
    static void deliver(Object listener, Event e) {
        List<Method> handlers = new ArrayList<>();
        for (Method m : listener.getClass().getMethods()) {
            EventHandler h = m.getAnnotation(EventHandler.class);
            if (h != null && m.getParameterCount() == 1 && m.getParameterTypes()[0].isInstance(e)) {
                handlers.add(m);
            }
        }
        handlers.sort(Comparator.comparingInt(m -> m.getAnnotation(EventHandler.class).priority().getSlot()));
        for (Method m : handlers) {
            if (m.getAnnotation(EventHandler.class).ignoreCancelled() && e instanceof Cancellable c && c.isCancelled()) {
                continue;
            }
            try {
                m.invoke(listener, e);
            } catch (ReflectiveOperationException ex) {
                throw new AssertionError(ex);
            }
        }
    }

    @BeforeEach
    void setUp() {
        platform = new FakePlatform(dir);
        core = new IronroostCore(platform, new SplittableRandom(1));
        core.start();
        addon = new ExampleAddon(new IronroostApiImpl(core));
        platform.eventListeners.add(e -> deliver(addon, e));
    }

    Mocks.TestPlayer join(String name) {
        Mocks.TestPlayer p = Mocks.player(platform, name);
        core.playerJoined(p.id);
        return p;
    }

    @Test
    void theAddonOnlyUsesThePublicApi() throws Exception {
        Path src = Path.of("src/test/java/com/example/irtest");
        List<String> bad = new ArrayList<>();
        for (String file : List.of("ExampleAddon.java", "SparklerWeapon.java")) {
            for (String line : Files.readAllLines(src.resolve(file))) {
                if (line.startsWith("import tw.sunlittown.") && !line.startsWith("import tw.sunlittown.ironroost.api.")
                        && !line.equals("import tw.sunlittown.ironroost.drone.weapon.DroneShot;")
                        && !line.equals("import tw.sunlittown.ironroost.drone.weapon.DroneWeapon;")) {
                    bad.add(file + ": " + line);
                }
            }
        }
        assertEquals(List.of(), bad);
    }

    @Test
    void queriesSeeDronesAndTurretsAndEventsReachTheAddon() {
        Mocks.TestPlayer p = join("Pilot");
        assertEquals(List.of("loaded 0"), addon.heard);
        assertTrue(addon.api.ready(p.player));
        assertTrue(addon.api.droneTypes().contains("machine_gun"));
        assertFalse(addon.api.turretTypes().isEmpty());
        assertEquals("standalone", addon.api.serverId());

        platform.wallet.set(p.player, 5000);
        addon.banned.add("rocket");
        assertFalse(core.drones().buy(p.player, "rocket").ok());
        assertTrue(core.drones().buy(p.player, "machine_gun").ok());
        addon.maxLevel = 1;
        assertFalse(core.drones().upgrade(p.player, "machine_gun").ok());
        addon.maxLevel = 9;
        assertTrue(core.drones().upgrade(p.player, "machine_gun").ok());
        assertTrue(core.drones().summon(p.player, "machine_gun").ok());
        assertEquals("machine_gun lv2 out:machine_gun", addon.describe(p.id));
        UnitView v = addon.api.activeDrone(p.id).orElseThrow();
        assertEquals(UnitView.Kind.DRONE, v.kind());
        assertEquals(v, addon.api.unit(v.unitId()).orElseThrow());

        BlockPos at = new BlockPos("world", 20, 64, 20);
        var type = core.turrets().types().get("healing");
        platform.putBlock(at, type.block());
        var turret = core.turrets().service().place(p.player, type, at);
        assertNotNull(turret);
        assertEquals(1, addon.api.turrets(p.id).size());
        assertEquals(UnitView.Kind.TURRET, addon.api.unit(turret.id()).orElseThrow().kind());
        assertTrue(core.turrets().service().pickUp(p.player, turret));

        assertEquals(List.of("loaded 0", "buy-refused rocket", "buy machine_gun", "upgrade machine_gun 2", "upgrade machine_gun 2",
                "place healing", "remove healing"), addon.heard, "a cancelled upgrade is heard by later handlers only when they ask");
    }

    @Test
    void anAddonWeaponFiresAndIronroostPaysForIt() throws Exception {
        assertTrue(addon.enable());
        assertFalse(addon.api.registerDroneWeapon("hitscan", new SparklerWeapon()), "Ironroost's own ids stay its own");
        assertFalse(addon.api.registerDroneWeapon("sparkler", new SparklerWeapon()), "taken");
        Path data = platform.dataFolder;
        Files.writeString(data.resolve("weapons/sparkler.yml"), """
                id: sparkler
                behavior: sparkler
                damage-type: "minecraft:player_attack"
                damage:
                  min: 2.0
                cooldown-ticks: 10
                accuracy: 1.0
                targeting:
                  max-targets: 1
                  line-of-sight: true
                ammo:
                  required: true
                  items:
                    - light
                """);
        String mg = Files.readString(data.resolve("drones/machine_gun.yml"));
        Files.writeString(data.resolve("drones/sparkler.yml"),
                mg.replace("id: machine_gun", "id: sparkler").replace("weapon: machine_gun", "weapon: sparkler"));
        List<String> problems = core.turrets().reload();
        assertTrue(problems.stream().noneMatch(x -> x.contains("sparkler")), problems.toString());
        assertTrue(addon.api.droneTypes().contains("sparkler"));

        Mocks.TestPlayer p = join("Pilot");
        assertTrue(core.drones().unlock(p.player, "sparkler").ok());
        var drone = core.drones().player(p.id).drone("sparkler");
        AmmoLedger.credit(drone.ammo(), core.turrets().ammo().catalog().get("light"), 1);
        long before = drone.ammo().total();
        assertTrue(core.drones().summon(p.player, "sparkler").ok());
        Zombie z = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 5, 64, 0, 20);
        when(z.isValid()).thenReturn(true);
        platform.entities.add(z);
        platform.damageOutcome = e -> DamageOutcome.DEALT;
        for (int i = 0; i < 40; i++) {
            platform.runRepeating();
        }
        assertTrue(drone.ammo().total() < before, "each spark used a round");
        assertTrue(addon.heard.contains("fire DRONE sparkler"), addon.heard.toString());
        assertTrue(addon.heard.contains("hit sparkler"), addon.heard.toString());
    }
}
