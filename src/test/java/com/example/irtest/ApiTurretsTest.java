package com.example.irtest;

import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.IronroostApiImpl;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.ironroost.ammo.AmmoLedger;
import tw.sunlittown.ironroost.api.IronroostApi;
import tw.sunlittown.ironroost.api.event.RepairEvent;
import tw.sunlittown.ironroost.api.event.TurretDamageEvent;
import tw.sunlittown.ironroost.api.event.TurretRemoveEvent;
import tw.sunlittown.ironroost.drone.Drone;
import tw.sunlittown.turrets.command.TurretCommand;
import tw.sunlittown.turrets.health.TurretHealth;
import tw.sunlittown.turrets.listener.CombatListener;
import tw.sunlittown.turrets.listener.TurretListener;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.SplittableRandom;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/** What API 1.3 added: hits on turrets, how a turret was removed, removing and repairing. */
class ApiTurretsTest {

    @TempDir
    Path dir;
    FakePlatform platform;
    IronroostCore core;
    IronroostApi api;
    ExampleAddon addon;
    Mocks.TestPlayer ann, bob;

    @BeforeEach
    void setUp() {
        platform = new FakePlatform(dir);
        core = new IronroostCore(platform, new SplittableRandom(1));
        core.start();
        api = new IronroostApiImpl(core);
        addon = new ExampleAddon(api);
        platform.eventListeners.add(e -> ExternalApiTest.deliver(addon, e));
        ann = join("Ann");
        bob = join("Bob");
    }

    Mocks.TestPlayer join(String name) {
        Mocks.TestPlayer p = Mocks.player(platform, name);
        core.playerJoined(p.id);
        return p;
    }

    /** Ann's turret with one stack of ammo that comes out as items again. */
    Turret turret(int x) {
        var type = core.turrets().types().get("burst");
        BlockPos at = new BlockPos("world", x, 64, 0);
        platform.putBlock(at, type.block());
        Turret t = core.turrets().service().place(ann.player, type, at);
        core.turrets().ammo().setByCommand(t, 0);
        String kind = core.turrets().ammo().rules(type).order().getFirst();
        AmmoLedger.credit(t.ammoAccount(), core.turrets().ammo().catalog().get(kind), 20);
        return t;
    }

    TurretHealth health() {
        return core.turrets().health();
    }

    double hp(Turret t) {
        return api.unit(t.id()).orElseThrow().health();
    }

    TurretRemoveEvent.Cause removedBy(Turret t, Player by) {
        assertNull(core.turrets().turrets().byId(t.id()));
        TurretRemoveEvent e = addon.removed.getLast();
        assertEquals(t.id(), e.turret().unitId());
        assertSame(by, e.player());
        assertTrue(e.turret().ammo() > 0, "the ammo it held");
        assertFalse(e.turret().active());
        return e.cause();
    }

    // ------------------------------------------------------------------ hits

    @Test
    void everyKindOfHitIsHeardWithWhoDidIt() {
        Turret t = turret(0);
        double full = hp(t);
        double dealt = health().punched(bob.player, t);
        dealt += health().shot(bob.player, false, t, 1);
        dealt += health().bullet(bob.player, t, 1);
        dealt += health().blown(bob.player, t, 1);
        dealt += health().exploded(t, 0, null, 1);
        assertEquals(List.of(TurretDamageEvent.Cause.MELEE, TurretDamageEvent.Cause.PROJECTILE, TurretDamageEvent.Cause.PROJECTILE,
                TurretDamageEvent.Cause.EXPLOSION, TurretDamageEvent.Cause.EXPLOSION), addon.turretHits.stream().map(TurretDamageEvent::cause).toList());
        assertSame(bob.player, addon.turretHits.getFirst().damager());
        assertNull(addon.turretHits.getLast().damager());
        assertEquals(full, addon.turretHits.getFirst().turret().health(), "as before the hit");
        assertEquals(dealt, addon.turretHits.stream().mapToDouble(TurretDamageEvent::damage).sum(), 0.001);
        assertEquals(full - dealt, hp(t), 0.02);

        addon.turretHits.clear();
        assertEquals(0, health().bullet(ann.player, t, 5), "the owner's own hits don't count");
        assertTrue(addon.turretHits.isEmpty());
    }

    @Test
    void aHitCanBeRefusedOrChanged() {
        Turret t = turret(0);
        double full = hp(t);
        platform.effects.clear();
        ann.messages.clear();
        addon.onTurretHit = e -> e.setCancelled(true);
        assertEquals(0, health().bullet(bob.player, t, 1000));
        addon.onTurretHit = e -> e.setDamage(0);
        assertEquals(0, health().bullet(bob.player, t, 1000));
        assertEquals(full, hp(t));
        assertTrue(platform.effects.isEmpty(), "no hit sound: " + platform.effects);
        assertTrue(ann.messages.isEmpty(), "the owner isn't told: " + ann.messages);

        addon.onTurretHit = e -> {
            e.setDamage(Double.NaN);
            e.setDamage(-1);
            e.setDamage(3);
        };
        assertEquals(3, health().bullet(bob.player, t, 1000));
        assertEquals(full - 3, hp(t), 0.001);
    }

    @Test
    void aTurretCanBeRemovedWhileItsHitIsDecided() {
        Turret t = turret(0);
        addon.onTurretHit = e -> api.removeTurret(e.turret().unitId());
        Block block = Mocks.block(t.pos(), org.bukkit.Material.valueOf(core.turrets().types().get("burst").block()));
        BlockDamageEvent e = new BlockDamageEvent(bob.player, block, org.bukkit.block.BlockFace.UP, null, false);
        new CombatListener(core.turrets()).onPunch(e);
        assertTrue(e.isCancelled(), "nothing is left to dig");
        assertEquals(TurretRemoveEvent.Cause.API, removedBy(t, null));
        assertEquals(1, addon.removed.size(), "not destroyed as well");
    }

    // ------------------------------------------------------------------ removal

    @Test
    void theRemovalSaysHow() {
        Turret t = turret(0);
        assertTrue(core.turrets().service().pickUp(ann.player, t));
        assertEquals(TurretRemoveEvent.Cause.PICKED_UP, removedBy(t, ann.player));

        t = turret(1);
        Block block = Mocks.block(t.pos(), org.bukkit.Material.valueOf(core.turrets().types().get("burst").block()));
        new TurretListener(core.turrets()).onBroken(new BlockBreakEvent(block, ann.player));
        assertEquals(TurretRemoveEvent.Cause.BROKEN, removedBy(t, ann.player));

        t = turret(2);
        health().bullet(bob.player, t, 100000);
        assertEquals(TurretRemoveEvent.Cause.DESTROYED, removedBy(t, bob.player));

        t = turret(3);
        platform.drops.clear();
        Mocks.TestPlayer admin = Mocks.admin(platform, "Admin");
        new TurretCommand(core.turrets()).onCommand(admin.player, mock(Command.class), "ars", new String[]{"remove", t.shortId()});
        assertEquals(TurretRemoveEvent.Cause.ADMIN, removedBy(t, null));
        assertFalse(platform.drops.isEmpty(), "its ammo still comes out");

        t = turret(4);
        platform.drops.clear();
        platform.setAir(t.pos());
        core.turrets().ticker().runTicks(100);
        assertEquals(TurretRemoveEvent.Cause.BLOCK_GONE, removedBy(t, null));
        assertTrue(platform.drops.isEmpty(), "nothing comes out");
        assertEquals(5, addon.removed.size(), "once each");
    }

    @Test
    void aPluginRemovesATurretAndNothingComesOut() {
        Turret t = turret(0);
        platform.drops.clear();
        platform.unloadedChunks.add("world:0:0");
        assertTrue(api.removeTurret(t.id()));
        assertEquals(TurretRemoveEvent.Cause.API, removedBy(t, null));
        assertFalse(platform.blocks.containsKey(t.pos()), "its block is gone too");
        assertTrue(platform.drops.isEmpty());
        assertTrue(ann.received.isEmpty());
        assertFalse(api.removeTurret(t.id()), "already gone");
        assertFalse(api.removeTurret(UUID.randomUUID()));

        t = turret(1);
        platform.putBlock(t.pos(), "STONE");
        assertTrue(api.removeTurret(t.id()));
        assertEquals("STONE", platform.blocks.get(t.pos()), "somebody else's block stays");
    }

    // ------------------------------------------------------------------ drones and repairs

    @Test
    void aDroneIsPutAwayAndStaysAway() {
        assertTrue(core.drones().unlock(ann.player, "machine_gun").ok());
        assertFalse(api.putAwayDrone(ann.id), "none is out");
        assertTrue(core.drones().summon(ann.player, "machine_gun").ok());
        ann.messages.clear();
        assertTrue(api.putAwayDrone(ann.id));
        assertTrue(api.activeDrone(ann.id).isEmpty());
        assertTrue(ann.messages.isEmpty(), "silent: " + ann.messages);
        assertFalse(api.putAwayDrone(ann.id));
        assertFalse(api.putAwayDrone(UUID.randomUUID()));

        core.playerLeft(ann.id);
        core.playerJoined(ann.id);
        for (int i = 0; i < 100; i++) {
            platform.runRepeating();
        }
        assertTrue(api.activeDrone(ann.id).isEmpty(), "it doesn't come back by itself");
    }

    @Test
    void unitsAreRepairedForFree() throws Exception {
        Turret t = turret(0);
        assertFalse(api.repair(t.id()), "not hurt");
        double full = hp(t);
        health().bullet(bob.player, t, 5);
        assertTrue(hp(t) < full);
        assertTrue(api.repair(t.id()));
        assertEquals(full, hp(t));
        assertFalse(api.repair(UUID.randomUUID()));

        assertTrue(core.drones().unlock(ann.player, "machine_gun").ok());
        Drone d = core.drones().player(ann.id).drone("machine_gun");
        assertFalse(api.repair(d.id()), "not hurt");
        d.setDamageTaken(5);
        assertTrue(api.repair(d.id()));
        assertEquals(0, d.damageTaken());
        assertTrue(platform.events(RepairEvent.class).isEmpty());

        health().bullet(bob.player, t, 5);
        Path f = dir.resolve("config.yml");
        String text = Files.readString(f);
        Files.writeString(f, text.replaceFirst("(?m)^(health:(?:\\R\\s+#.*)*\\R\\s+enabled:) true", "$1 false"));
        assertNotEquals(text, Files.readString(f));
        core.turrets().reload();
        assertFalse(api.repair(t.id()), "it has no health now");
    }

    @Test
    void theseAreForTheMainThread() {
        platform.offMain = true;
        assertThrows(IllegalStateException.class, () -> api.removeTurret(UUID.randomUUID()));
        assertThrows(IllegalStateException.class, () -> api.putAwayDrone(ann.id));
        assertThrows(IllegalStateException.class, () -> api.repair(UUID.randomUUID()));
    }
}
