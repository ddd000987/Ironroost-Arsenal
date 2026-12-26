package tw.sunlittown.ironroost.gun;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.gun.shoot.FireRate;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** The fire modes (WeaponMechanics' selective fire and FullAutoTask), the rounds a shot takes and the bundled guns. */
class ShootModeTest {

    @TempDir
    Path dir;

    @Test
    void theRateTableFiresTheAskedShotsEverySecond() {
        for (int rate = 0; rate <= 60; rate++) {
            int sum = 0;
            for (int t = 0; t < 20; t++) {
                sum += FireRate.shotsOnTick(rate, t);
            }
            assertEquals(rate, sum, "rate " + rate);
            if (rate > 0) {
                assertTrue(FireRate.shotsOnTick(rate, 0) >= 1, "the first tick always fires, rate " + rate);
            }
        }
        assertEquals(1, FireRate.shotsOnTick(10, 0));
        assertEquals(0, FireRate.shotsOnTick(10, 1), "10 a second: every other tick");
        assertEquals(1, FireRate.shotsOnTick(10, 2));
        assertEquals(2, FireRate.shotsOnTick(40, 7), "above 20 a second, more than one a tick");
    }

    @Test
    void theBundledGunsAreWrittenAndRead() {
        ShotWorld s = new ShotWorld(dir);
        assertTrue(dir.resolve("guns/rifle.yml").toFile().isFile());
        GunType rifle = s.w.type("rifle");
        GunType pistol = s.w.type("pistol");
        GunType smg = s.w.type("smg");
        assertNotNull(rifle);
        assertNotNull(pistol);
        assertNotNull(smg);
        assertEquals(FireMode.AUTO, rifle.shoot().mode());
        assertEquals(10, rifle.shoot().fire().shotsPerSecond());
        assertEquals(3.9, rifle.shoot().fire().spread().base(), 1e-9);
        assertEquals(30, rifle.reload().magazine());
        assertEquals(2, rifle.shoot().fire().delayTicks(), "semi mode is never faster than auto's 10 a second");
        assertEquals(FireMode.SEMI, pistol.shoot().mode());
        assertEquals(6, pistol.shoot().fire().delayTicks());
        assertEquals(java.util.List.of(FireMode.AUTO, FireMode.BURST), smg.shoot().modes());
        assertEquals(14, smg.shoot().fire().shotsPerSecond());
        assertTrue(rifle.shoot().fire().projectile().hitscan(), "80 blocks a second hits at once");
        assertEquals(6.0, rifle.part(tw.sunlittown.ironroost.gun.damage.DamageSpec.class).base(), 1e-9);
        assertEquals("Auto Weapon", tw.sunlittown.turrets.config.Lang.plain(s.w.guns().name(rifle)),
                "the name comes from the language file");
        assertFalse(s.w.guns().look(rifle).lore().isEmpty(), "and the line of description");
    }

    @Test
    void semiFiresOncePerPullAndWaitsItsDelay() {
        ShotWorld s = new ShotWorld(dir);
        s.hold("pistol");
        assertEquals(7, s.rounds());
        assertTrue(s.pull().handled());
        assertEquals(6, s.rounds());
        s.pull();
        assertEquals(6, s.rounds(), "the same press reported twice in one tick fires once");
        s.ticks(3);
        s.pull();
        assertEquals(6, s.rounds(), "within the pistol's 6-tick delay");
        s.ticks(3);
        s.pull();
        assertEquals(5, s.rounds(), "6 ticks after the last shot");
        s.ticks(20);
        assertEquals(5, s.rounds(), "a semi-automatic gun never fires by itself");
    }

    @Test
    void autoFiresAtItsRateWhileTheKeyIsHeldAndStopsWhenLetGo() {
        ShotWorld s = new ShotWorld(dir);
        s.hold("rifle");
        // the client repeats a held use key every 4 ticks
        for (int t = 0; t < 20; t++) {
            if (t % 4 == 0) {
                s.pull();
            }
            if (t < 19) {
                s.tick(); // the press tick and 19 more: one second
            }
        }
        assertEquals(30 - 10, s.rounds(), "10 shots in the first second at 10 a second");
        assertTrue(s.holder().firing());
        s.ticks(GunFiring.HOLD_TICKS + 1);
        int after = s.rounds();
        assertFalse(s.holder().firing(), "let go: the key wasn't repeated");
        s.ticks(20);
        assertEquals(after, s.rounds(), "no shots once let go");
        assertTrue(after >= 30 - 13, "at most the shots of the hold window more: " + after);
    }

    @Test
    void burstFiresItsShotsTicksApartOncePerPull() {
        ShotWorld s = new ShotWorld(dir);
        s.hold("smg");
        assertTrue(s.w.guns().keys().input(s.ann.player, GunTrigger.Key.SWAP_HANDS).handled());
        assertEquals(FireMode.BURST, s.holder().current().mode());
        s.tick();
        s.pull();
        assertEquals(31, s.rounds(), "the first shot at once");
        s.tick();
        assertEquals(31, s.rounds());
        s.pull();
        assertEquals(31, s.rounds(), "pulling again during a burst does nothing");
        s.tick();
        assertEquals(30, s.rounds(), "2 ticks between the shots of a burst");
        s.ticks(2);
        assertEquals(29, s.rounds());
        s.ticks(20);
        assertEquals(29, s.rounds(), "3 shots a burst");
        s.pull();
        assertEquals(28, s.rounds(), "a new burst after the delay");
    }

    @Test
    void anEmptyMagazineClicksStopsAndNeverGoesBelowZero() {
        ShotWorld s = new ShotWorld(dir);
        s.hold("rifle");
        GunStack two = s.holder().current().withMagazine(2);
        s.w.port().write(s.ann.player, 0, two);
        s.w.guns().keys().slotChanged(s.ann.player, 0);
        assertEquals(2, s.rounds());
        int writes = s.w.port().writes.size();
        for (int t = 0; t < 12; t++) {
            if (t % 4 == 0) {
                s.pull();
            }
            s.tick();
        }
        assertEquals(0, s.rounds());
        assertFalse(s.holder().firing(), "automatic fire stops on an empty magazine");
        verify(s.ann.player, atLeastOnce()).sendActionBar(any(net.kyori.adventure.text.Component.class));
        assertEquals(writes, s.w.port().writes.size(), "shots change memory only, never the item at once");
        assertEquals(2, s.w.inSlot(s.ann, 0).magazine());
        s.w.guns().hands().writeBack(s.ann.player);
        assertEquals(0, s.w.inSlot(s.ann, 0).magazine(), "the write-back point writes the lower count");
    }

    @Test
    void shotsOnlyEverLowerTheRoundsOnTheItem() {
        ShotWorld s = new ShotWorld(dir);
        s.hold("pistol");
        s.pull();
        s.ticks(8);
        s.pull();
        assertEquals(5, s.rounds());
        assertTrue(s.holder().unwritten(s.holder().gunId()));
        // the item gets fewer rounds behind memory's back (someone else used it): the item wins, no rounds come back
        s.w.port().write(s.ann.player, 0, s.w.inSlot(s.ann, 0).withMagazine(3));
        s.w.guns().hands().inHand(s.ann.player);
        assertEquals(3, s.rounds());
        s.w.guns().hands().writeBack(s.ann.player);
        assertEquals(3, s.w.inSlot(s.ann, 0).magazine());
    }

    @Test
    void theInfiniteAmmoPermissionTakesNoRounds() {
        ShotWorld s = new ShotWorld(dir);
        s.ann.with(GunsCore.PERM_INFINITE);
        s.hold("pistol");
        s.pull();
        s.ticks(8);
        s.pull();
        assertEquals(7, s.rounds());
    }

    @Test
    void noShotWhileReloadingOrWithTheShootKeyDenied() {
        ShotWorld s = new ShotWorld(dir);
        s.hold("pistol");
        s.holder().setReloading(true, s.w.now() + 40);
        s.pull();
        assertEquals(7, s.rounds(), "reloading");
        s.holder().setReloading(false, 0);
        when(s.ann.player.isSwimming()).thenReturn(true);
        s.pull();
        assertEquals(7, s.rounds(), "the pistol's deny-when has swimming");
    }

    @Test
    void everyBundledGunFiresWhileSprintingButStraysMore() {
        ShotWorld s = new ShotWorld(dir);
        int guns = 0;
        for (GunType type : s.w.guns().registry().types()) {
            if (!type.settings().contains("shoot.recoil")) {
                continue; // thrown, stabbed or injected
            }
            guns++;
            assertNull(type.shoot().circumstances().blockedBy(java.util.Set.of(GunSituation.SPRINTING)), type.id());
            assertEquals(GunSituation.SWIMMING, type.shoot().circumstances().blockedBy(java.util.Set.of(GunSituation.SWIMMING)), type.id());
            if (GuidedSpec.of(type) != null) {
                continue; // its missile finds the way by itself
            }
            var spread = type.shoot().fire().spread();
            assertEquals(1.5, spread.multipliers().get(GunSituation.SPRINTING), 1e-9, type.id());
        }
        assertEquals(11, guns);
        s.hold("pistol");
        when(s.ann.player.isSprinting()).thenReturn(true);
        s.pull();
        assertEquals(6, s.rounds());
    }

    @Test
    void manyPelletsTakeOneRound() {
        ShotWorld s = new ShotWorld(dir, new String[] {"scatter.yml", """
                shoot:
                  mode: semi
                  projectiles-per-shot: 6
                  projectile-speed: 100
                reload:
                  magazine: 4
                  ammo: none
                """});
        s.hold("scatter");
        int before = s.w.port().traces;
        s.pull();
        assertEquals(3, s.rounds());
        assertEquals(6, s.w.port().traces - before, "six bullets traced");
    }

    @Test
    void takingAnotherGunInHandEndsAutomaticFire() {
        ShotWorld s = new ShotWorld(dir);
        s.hold("rifle");
        s.pull();
        assertTrue(s.holder().firing());
        s.w.hold(s.ann, "pistol", 1);
        assertFalse(s.holder().firing());
        s.ticks(5);
        assertEquals(7, s.rounds(), "the pistol didn't fire");
    }

    @Test
    void aBurstEndsWithAnInventoryClickAndForSpectators() {
        ShotWorld s = new ShotWorld(dir);
        s.hold("smg");
        s.w.guns().keys().input(s.ann.player, GunTrigger.Key.SWAP_HANDS);
        s.tick();
        s.pull();
        assertEquals(31, s.rounds());
        s.w.guns().keys().inventoryClicked(s.ann.player);
        s.ticks(20);
        assertEquals(31, s.rounds(), "the gun may be in a chest by now");
        s.pull();
        assertEquals(30, s.rounds());
        s.ann.gameMode = org.bukkit.GameMode.SPECTATOR;
        s.ticks(20);
        assertEquals(30, s.rounds());
    }

    @Test
    void aBurstEndsWhereTheGunMayNotShoot() {
        ShotWorld s = new ShotWorld(dir, new String[] {"dry.yml", """
                shoot: {mode: burst, burst: {shots: 3, ticks-between-shots: 2}, deny-when: [swimming], projectile-speed: 100, projectile: {range: 10, trail: ""}}
                reload: {magazine: 10, ammo: [rifle-round], duration-ticks: 10}
                """});
        s.hold("dry");
        int full = s.rounds();
        s.pull();
        org.mockito.Mockito.when(s.ann.player.isSwimming()).thenReturn(true);
        s.ticks(20);
        assertEquals(full - 1, s.rounds());
    }

    @Test
    void theDeadCannotShoot() {
        ShotWorld s = new ShotWorld(dir);
        s.hold("rifle");
        int full = s.rounds();
        org.mockito.Mockito.when(s.ann.player.isDead()).thenReturn(true);
        assertFalse(s.pull().handled());
        assertEquals(full, s.rounds());
    }

    @Test
    void anExplosiveWhoseGunFileIsGoneStillFlies() {
        assertEquals(tw.sunlittown.ironroost.gun.explode.ThrowSpec.NONE, GunExplosions.flight(null));
    }

    @Test
    void automaticFireEndsWhenThePermissionIsTakenAway() {
        ShotWorld s = new ShotWorld(dir);
        s.hold("rifle");
        s.pull();
        assertTrue(s.holder().firing());
        s.ann.denied.add("ironroost.arsenal.gun.type.rifle");
        int left = s.rounds();
        s.tick();
        assertFalse(s.holder().firing());
        assertEquals(left, s.rounds());
    }
}
