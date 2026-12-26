package com.example.irtest;

import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Zombie;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.IronroostApiImpl;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.ironroost.api.GunView;
import tw.sunlittown.ironroost.api.IronroostApi;
import tw.sunlittown.ironroost.combat.DamageOutcome;
import tw.sunlittown.ironroost.gun.GunTrigger;
import tw.sunlittown.ironroost.gun.GunsCore;
import tw.sunlittown.turrets.platform.PlayerItems;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Another plugin built only on the public API 1.1 sees the guns. Its listener gets the four gun events
 * the way Bukkit delivers them (by type, in priority order, skipping cancelled ones when it asks to): a cancelled shot
 * fires and uses nothing, a hit's damage can be changed or the hit cancelled, a kill is told once, a cancelled reload
 * takes nothing. The queries describe a gun item and the gun in a player's hand.
 */
class ApiGunTest {

    /** A gun that shoots exactly where it points, every other tick, and needs no ammo. */
    static final String AIM = """
            shoot:
              mode: semi
              delay-between-shots: 1
              projectile-speed: 100
              projectile: {range: 100, trail: ""}
            reload: {magazine: 10, ammo: none}
            damage: {base: 10}
            """;

    @TempDir
    Path dir;
    FakePlatform platform;
    IronroostCore core;
    IronroostApi api;
    GunAddon addon;
    Mocks.TestPlayer ann;

    @BeforeEach
    void setUp() throws Exception {
        platform = new FakePlatform(dir);
        Files.createDirectories(dir.resolve("guns"));
        Files.writeString(dir.resolve("guns").resolve("aim.yml"), AIM);
        core = new IronroostCore(platform, new SplittableRandom(1));
        core.start();
        api = new IronroostApiImpl(core);
        addon = new GunAddon();
        platform.eventListeners.add(e -> ExternalApiTest.deliver(addon, e));
        ann = Mocks.player(platform, "Ann");
        core.playerJoined(ann.id);
        core.guns().playerJoined(ann.player);
    }

    GunsCore guns() {
        return core.guns();
    }

    ItemStack hold(String gun) {
        ItemStack item = guns().newItem(guns().registry().get(gun));
        platform.guns.put(ann.player, 0, item);
        platform.guns.select(ann.player, 0);
        guns().keys().slotChanged(ann.player, 0);
        return item;
    }

    void pull() {
        guns().keys().input(ann.player, GunTrigger.Key.RIGHT_CLICK);
        for (int i = 0; i < 3; i++) {
            platform.runRepeating();
        }
    }

    LivingEntity zombie() {
        LivingEntity e = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 0, 64.5, 10, 20);
        platform.guns.entities.add(e);
        return e;
    }

    int magazine() {
        return api.heldGun(ann.player).orElseThrow().magazine();
    }

    @Test
    void theApiDescribesGuns() {
        assertEquals("1.3", api.version());
        assertTrue(api.gunTypes().containsAll(List.of("aim", "rifle", "grenade")), api.gunTypes().toString());
        ItemStack item = hold("rifle");
        GunView fromItem = api.gun(item).orElseThrow();
        assertEquals("rifle", fromItem.type());
        assertEquals(30, fromItem.magazine());
        assertEquals(30, fromItem.magazineSize());
        assertEquals("auto", fromItem.mode());
        assertTrue(fromItem.wears());
        assertFalse(fromItem.reloading());
        assertTrue(api.gun(platform.guns.plainItem("STICK")).isEmpty(), "not a gun");
        assertTrue(api.gun(null).isEmpty());

        hold("aim");
        pull();
        assertEquals(9, magazine(), "the gun in hand counts a shot not yet written onto its item");
        assertEquals(10, api.gun(platform.guns.itemAt(ann.player, 0)).orElseThrow().magazine(), "the item doesn't yet");
    }

    @Test
    void aCancelledShotFiresAndUsesNothing() {
        LivingEntity z = zombie();
        hold("aim");
        addon.refuseShots = true;
        pull();
        assertEquals(10, magazine());
        assertTrue(platform.droneHits.isEmpty(), "no bullet flew");
        assertEquals(List.of("shoot aim 10"), addon.heard, "a listener skipping cancelled events never hears it");

        addon.refuseShots = false;
        addon.heard.clear();
        pull();
        assertEquals(9, magazine());
        assertEquals(1, platform.droneHits.size());
        assertSame(z, platform.droneHits.getFirst().target());
        assertTrue(addon.heard.containsAll(List.of("shoot aim 10", "shot went ahead", "hit aim body 10.0")), addon.heard.toString());
    }

    @Test
    void aHitsDamageCanBeChangedOrTheHitCancelled() {
        zombie();
        hold("aim");
        addon.damageFactor = 2;
        pull();
        assertEquals(20, platform.droneHits.getLast().amount(), 1e-9, "the listener doubled it");

        addon.refuseHits = true;
        int before = platform.droneHits.size();
        pull();
        assertEquals(before, platform.droneHits.size(), "a cancelled hit deals nothing");
        assertEquals(8, magazine(), "the shot itself still happened");
        assertTrue(addon.heard.stream().noneMatch(h -> h.startsWith("kill")));
    }

    @Test
    void aKillIsToldOnce() {
        zombie();
        hold("aim");
        platform.damageOutcome = e -> DamageOutcome.KILLED;
        pull();
        assertEquals(List.of("kill aim ZOMBIE"), addon.heard.stream().filter(h -> h.startsWith("kill")).toList());
    }

    @Test
    void aCancelledReloadTakesNothing() {
        hold("rifle");
        var kind = core.turrets().ammo().catalog().get("rifle-round");
        platform.putItem(ann.player, 20, kind.material(), kind.id(), 40);
        for (int i = 0; i < 5; i++) {
            pull(); // the rifle is automatic: each press fires a few
        }
        for (int i = 0; i < 40; i++) {
            platform.runRepeating(); // the key is let go and the shots stop
        }
        int left = magazine();
        assertTrue(left < 30);
        addon.refuseReloads = true;
        guns().keys().input(ann.player, GunTrigger.Key.DROP);
        for (int i = 0; i < 100; i++) {
            platform.runRepeating();
        }
        assertEquals(left, magazine(), "no reload started");
        assertEquals(40, platform.count(ann.player, PlayerItems.ItemMatch.of(kind)), "no round was taken");
        assertTrue(addon.heard.contains("reload rifle rifle-round"), addon.heard.toString());
        assertFalse(api.heldGun(ann.player).orElseThrow().reloading());

        addon.refuseReloads = false;
        guns().keys().input(ann.player, GunTrigger.Key.DROP);
        assertTrue(api.heldGun(ann.player).orElseThrow().reloading(), "the next one goes ahead");
    }

    @Test
    void askingForTheHeldGunChangesNothing() {
        ItemStack item = guns().newItem(guns().registry().get("rifle"));
        platform.guns.put(ann.player, 0, item);
        platform.guns.select(ann.player, 0); // the server hasn't heard of the new slot yet
        assertEquals("rifle", api.heldGun(ann.player).orElseThrow().type());
        assertFalse(guns().holder(ann.player).holding(), "it isn't taken in hand by looking");
        hold("aim");
        pull();
        assertEquals(9, magazine(), "the rounds as they are now, not as last written on the item");
    }
}
