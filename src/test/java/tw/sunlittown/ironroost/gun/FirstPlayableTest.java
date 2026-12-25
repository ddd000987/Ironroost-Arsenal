package tw.sunlittown.ironroost.gun;

import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.BoundingBox;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.ironroost.gun.damage.HitZone;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The first playable acceptance scenario, on the fake server with no optional plugin, one test per step,
 * with the bundled guns. The steps reuse the parts tested on their own; each assertion is what a player would see.
 */
class FirstPlayableTest {

    @TempDir
    Path dir;

    /** The bundled rifle's damage with no spread, to measure the damage of a hit exactly. */
    static final String MARKSMAN = """
            shoot:
              mode: semi
              projectile-speed: 80
              projectile: {range: 128, trail: ""}
            reload:
              magazine: 30
              ammo: none
            damage:
              base: 10.2
              head: 2.0
              legs: 0.75
              armor-wear: 3
              dropoff: ["10 -1.66", "25 -3.32", "50 -4.98"]
            """;

    @Test
    void step1EveryBundledGunCanBeGiven() {
        GunWorld w = new GunWorld(dir, List.of(), true);
        var admin = Mocks.admin(w.platform, "Op");
        var ann = w.join("Ann");
        Map<String, Integer> magazines = Map.of("rifle", 30, "pistol", 7, "shotgun", 8, "sniper", 5, "smg", 32, "lmg", 100);
        for (String gun : List.of("rifle", "pistol", "shotgun", "sniper", "smg", "lmg")) {
            new GunCommand(w.guns()).onCommand(admin.player, null, "ars gun", new String[] {"give", "Ann", gun});
            ItemStack got = w.port().given.get(ann.id).getLast();
            GunStack s = w.port().data.get(got);
            assertEquals(gun, s.typeId());
            assertEquals((int) magazines.get(gun), s.magazine(), gun + " comes loaded");
        }
        assertEquals("rifle-round", w.type("sniper").reload().ammo().getFirst());
        assertEquals("rifle-round", w.type("lmg").reload().ammo().getFirst(), "the machine gun takes the rifle's rounds");
        assertTrue(w.guns().pack().built().models().stream().anyMatch(m -> m.model().equals("sniper")),
                "the sniper and lmg models of the resource pack are wired to their guns");
    }

    @Test
    void step2RightClickShootsHoldingKeepsFiringDropReloadsLeftClickScopes() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("rifle");
        r.pull();
        assertEquals(29, r.memory().magazine(), "one press fires");
        for (int t = 0; t < 20; t++) {
            r.tick();
            if (t % 4 == 0) {
                r.pull(); // the client repeats a held key every 4 ticks
            }
        }
        assertTrue(r.memory().magazine() <= 21, "holding the key keeps the rifle firing (10 a second): " + r.memory().magazine());
        r.ticks(10);
        r.ammo("rifle-round", 30);
        r.reloadKey();
        r.ticks(80);
        assertEquals(30, r.memory().magazine(), "the drop key reloads");
        r.tick();
        r.w.guns().keys().input(r.ann.player, GunTrigger.Key.LEFT_CLICK);
        assertEquals(1.5, r.w.port().zoomOf(r.ann.player), "left click scopes");
        r.hold("sniper");
        for (double level : new double[] {1.5, 4, 10}) {
            r.tick();
            r.w.guns().keys().input(r.ann.player, GunTrigger.Key.LEFT_CLICK);
            assertEquals(level, r.w.port().zoomOf(r.ann.player), "the sniper zooms in steps");
        }
    }

    @Test
    void step3TheAimClimbsWhileFiringStaysThereAndSpreadFollowsWhatThePlayerDoes() {
        ShotWorld s = new ShotWorld(dir);
        s.hold("rifle");
        float pitch = 0;
        float peak = 0;
        for (int t = 0; t < 80; t++) {
            int before = s.w.port().rotations.size();
            if (t < 20) {
                s.pull();
            }
            s.tick();
            for (String turn : s.w.port().rotations.subList(before, s.w.port().rotations.size())) {
                pitch += Float.parseFloat(turn.split(":")[2]);
            }
            peak = Math.max(peak, pitch);
        }
        assertTrue(peak > 3, "the aim climbs while firing: " + peak);
        assertEquals(peak, pitch, 1e-3, "and never sinks back by itself");
        var spread = s.w.type("rifle").shoot().fire().spread();
        GunHolder h = s.holder();
        double still = spread.spreadFor(h.situations(s.ann.player, h.current()));
        s.ann.sneaking = true;
        assertTrue(spread.spreadFor(h.situations(s.ann.player, h.current())) < still, "sneaking narrows it");
        s.ann.sneaking = false;
        s.w.guns().keys().input(s.ann.player, GunTrigger.Key.LEFT_CLICK);
        assertTrue(spread.spreadFor(h.situations(s.ann.player, h.current())) < still, "so does the scope");
        s.tick();
        s.w.guns().keys().input(s.ann.player, GunTrigger.Key.LEFT_CLICK);
        s.w.port().motion.put(s.ann.id, new Motion(0, 66, 0, false, true));
        s.tick();
        assertTrue(spread.spreadFor(h.situations(s.ann.player, h.current())) > still, "jumping widens it");
    }

    @Test
    void step4WallsStopBulletsDistanceLowersDamageAndHeadsHurtMore() {
        ShotWorld s = new ShotWorld(dir, new String[] {"marksman.yml", MARKSMAN});
        s.hold("marksman");
        LivingEntity behind = s.zombie(0, 64.5, 10);
        s.w.port().walls.add(new BoundingBox(-2, 63, 5, 2, 68, 6));
        s.pull();
        assertTrue(s.hits().isEmpty(), "the zombie behind the wall is not hit");
        s.w.port().walls.clear();
        s.w.port().entities.remove(behind);

        s.zombie(0, 64.5, 5);
        s.tick();
        s.pull();
        GunFiring.HitReport near = s.w.guns().firing().recentHits().getLast();
        s.w.port().entities.clear();
        s.zombie(0, 64.5, 30);
        s.tick();
        s.pull();
        GunFiring.HitReport far = s.w.guns().firing().recentHits().getLast();
        assertEquals(HitZone.BODY, near.zone());
        assertEquals(HitZone.BODY, far.zone());
        assertTrue(far.damage() < near.damage(), "less damage far away: " + far.damage() + " < " + near.damage());

        s.w.port().entities.clear();
        s.zombie(0, 64.0, 5); // a shorter target: the shot at eye height meets its head
        s.tick();
        s.pull();
        GunFiring.HitReport head = s.w.guns().firing().recentHits().getLast();
        assertEquals(HitZone.HEAD, head.zone());
        assertTrue(head.damage() > near.damage(), "the head hurts more than the body");
    }

    @Test
    void step5AnEmptyMagazineAsksForAReloadAndAReloadNeedsTheRounds() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("pistol");
        for (int i = 0; i < 7; i++) {
            r.pull();
            r.ticks(8);
        }
        assertEquals(0, r.memory().magazine());
        r.pull();
        assertTrue(r.ann.bars.stream().anyMatch(b -> b.contains("needs reloading")), r.ann.bars.toString());
        r.tick();
        r.reloadKey();
        assertFalse(r.holder().reloading(), "no pistol rounds, no reload");
        r.ammo("pistol-round", 7);
        r.tick();
        r.reloadKey();
        r.ticks(60);
        assertEquals(7, r.memory().magazine());
        assertEquals(0, r.carried("pistol-round"));
        assertTrue(r.catalog().items().containsKey("rifle-round"),
                "the same ammo.yml rounds that drones can take (shared catalogue)");
    }

    @Test
    void step6TheMagazineIsRightAfterSwitchingRejoiningAndRestarting() {
        ShotWorld s = new ShotWorld(dir);
        s.hold("pistol");
        for (int i = 0; i < 3; i++) {
            s.pull();
            s.ticks(8);
        }
        s.w.port().select(s.ann.player, 1);
        s.w.guns().keys().slotChanged(s.ann.player, 1);
        assertEquals(4, s.w.inSlot(s.ann, 0).magazine(), "written when switching slots");
        s.w.guns().playerLeft(s.ann.player);
        s.w.guns().playerJoined(s.ann.player);
        s.w.port().select(s.ann.player, 0);
        s.w.guns().keys().slotChanged(s.ann.player, 0);
        assertEquals(4, s.holder().current().magazine(), "after joining again");
        s.pull();
        s.ticks(30);
        s.w.core.stop();
        IronroostCore again = new IronroostCore(s.w.platform, new SplittableRandom(2));
        again.start();
        again.guns().playerJoined(s.ann.player);
        again.guns().keys().slotChanged(s.ann.player, 0);
        assertEquals(3, again.guns().hands().inHand(s.ann.player).stack().magazine(), "after a restart");
    }

    @Test
    void step7TheShotgunLoadsShellByShellAndAShotStopsIt() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("shotgun");
        r.setItemMagazine(4);
        r.ammo("shotgun-shell", 10);
        r.reloadKey();
        r.ticks(8);
        assertEquals(6, r.memory().magazine(), "two shells in after 8 ticks");
        r.pull();
        assertEquals(5, r.memory().magazine(), "the shot stops the loading and fires");
        r.ticks(14);
        assertFalse(r.holder().reloading(), "only the pump was worked after it");
        assertEquals(5, r.memory().magazine());
        assertEquals(8, r.carried("shotgun-shell"), "only the shells loaded were taken");
    }

    @Test
    void step8WithWorldGuardsNoPvpAreaPlayersAreSparedAndMobsAreNot() {
        ShotWorld s = new ShotWorld(dir);
        var bob = Mocks.player(s.w.platform, "Bob").at(0, 64.5, 10);
        s.w.core.playerJoined(bob.id);
        s.w.port().entities.add(bob.player);
        s.w.platform.regions.installed = true;
        s.w.platform.regions.denyPvp(0, 10);
        s.w.core.turrets().reload();
        s.hold("sniper");
        s.ann.sneaking = true; // with the scope: the sniper's tightest spread
        s.w.guns().keys().input(s.ann.player, GunTrigger.Key.LEFT_CLICK);
        s.ticks(17);
        s.pull();
        GunFiring.HitReport atBob = s.w.guns().firing().recentHits().getLast();
        assertEquals(bob.player, atBob.target());
        assertEquals("worldguard", atBob.refusal(), "no PvP where Bob stands");
        assertTrue(s.hits().isEmpty());
        s.w.port().entities.remove(bob.player);
        LivingEntity zombie = s.zombie(0, 64.5, 10);
        s.ticks(40);
        s.w.guns().keys().input(s.ann.player, GunTrigger.Key.LEFT_CLICK);
        s.ticks(17);
        s.pull();
        assertTrue(s.hits().stream().anyMatch(h -> h.target() == zombie), "the zombie in the same spot is hit");
    }
}
