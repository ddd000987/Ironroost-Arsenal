package tw.sunlittown.ironroost.gun;

import org.bukkit.entity.LivingEntity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.RetiredUnits;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Where guns can't be used: {@code guns.worlds} and {@code no-use-regions.guns}. */
class GunPlaceRulesTest {

    static final String WORLD_SAYS = "weapons aren't allowed in this world";
    static final String REGION_SAYS = "weapons aren't allowed in this region";

    @TempDir
    Path dir;

    private static long told(Mocks.TestPlayer p, String text) {
        return p.messages.stream().filter(m -> m.contains(text)).count();
    }

    @Test
    void inABlockedWorldNothingWorksAndTheGunStaysAsItIs() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("rifle");
        r.setItemMagazine(10);
        r.ammo("rifle-round", 40);
        GunConfigs.set(r.w, "guns.worlds.list", java.util.List.of("World"));

        assertTrue(r.pull().handled(), "the key stays the gun's");
        r.reloadKey();
        r.w.guns().keys().input(r.ann.player, GunTrigger.Key.LEFT_CLICK);
        for (int i = 0; i < 10; i++) {
            r.pull();
            r.w.tick();
        }
        assertEquals(10, r.memory().magazine());
        assertEquals(10, r.item().magazine());
        assertFalse(r.holder().reloading());
        assertFalse(r.holder().zooming());
        assertEquals(1, told(r.ann, WORLD_SAYS), "said once, however often the trigger is pulled");
        r.w.ticks(20);
        r.pull();
        assertEquals(2, told(r.ann, WORLD_SAYS));

        r.ann.with(GunsCore.PERM_BYPASS_WORLD);
        r.w.ticks(20);
        r.pull();
        assertEquals(9, r.memory().magazine());
    }

    @Test
    void aWhitelistClosesEveryOtherWorld() {
        ShotWorld s = new ShotWorld(dir);
        GunConfigs.set(s.w, "guns.worlds.mode", "WHITELIST");
        s.hold("aim");
        LivingEntity zombie = s.zombie(0, 64.5, 10);
        s.pull();
        assertTrue(s.hits().isEmpty());
        GunConfigs.set(s.w, "guns.worlds.list", java.util.List.of("world"));
        s.ticks(20);
        s.pull();
        assertEquals(zombie, s.hits().getFirst().target());
    }

    @Test
    void knivesAndGrenadesAreRefusedToo() {
        RetiredUnits.guns(dir);
        BlastWorld b = new BlastWorld(dir, java.util.List.of());
        GunConfigs.set(b.w, "guns.worlds.list", java.util.List.of("world"));
        b.zombie(0, 64, 2);
        b.hold("knife", 1);
        b.guns().keys().input(b.ann.player, GunTrigger.Key.LEFT_CLICK);
        assertTrue(b.w.platform.droneHits.isEmpty());
        b.hold("grenade", 3);
        b.w.ticks(20);
        b.pull();
        assertEquals(3, b.w.port().amountAt(b.ann.player, 0));
        assertTrue(b.guns().explosions().flying().isEmpty());
    }

    private ReloadWorld regionWorld() {
        ReloadWorld r = new ReloadWorld(dir);
        r.w.platform.regions.installed = true;
        r.w.platform.regions.region(0, 0, "spawn");
        GunConfigs.set(r.w, "no-use-regions.guns", java.util.List.of("Spawn"));
        return r;
    }

    @Test
    void aListedRegionIsJudgedByWhereTheShooterStands() {
        ReloadWorld r = regionWorld();
        r.hold("pistol");
        int full = r.memory().magazine();
        r.pull();
        assertEquals(full, r.memory().magazine());
        assertEquals(1, told(r.ann, REGION_SAYS));

        r.ann.at(5, 64, 0);
        r.w.tick();
        r.pull();
        assertEquals(full - 1, r.memory().magazine(), "outside it, at once");

        r.ann.at(0, 64, 0);
        r.w.ticks(20);
        r.ann.with(GunsCore.PERM_BYPASS_REGION);
        r.pull();
        assertEquals(full - 2, r.memory().magazine());
    }

    @Test
    void walkingInStopsAutomaticFireAndAReload() {
        ReloadWorld r = regionWorld();
        r.ann.at(5, 64, 0);
        r.hold("rifle");
        r.pull();
        r.w.ticks(3);
        r.ann.at(0, 64, 0);
        int left = r.memory().magazine();
        for (int i = 0; i < 20; i++) {
            r.pull();
            r.w.tick();
        }
        assertEquals(left, r.memory().magazine());

        r.ann.at(5, 64, 0);
        r.w.ticks(20);
        r.ammo("rifle-round", 40);
        r.reloadKey();
        assertTrue(r.holder().reloading());
        r.ann.at(0, 64, 0);
        r.w.tick();
        assertFalse(r.holder().reloading());
        r.w.ticks(80);
        assertEquals(40, r.carried("rifle-round"));
        assertEquals(left, r.memory().magazine());
    }

    @Test
    void withoutWorldGuardOrWithoutReadableRegionsNothingIsRefused() {
        ReloadWorld r = regionWorld();
        r.hold("pistol");
        int full = r.memory().magazine();
        r.w.platform.regions.failing = true;
        r.pull();
        assertEquals(full - 1, r.memory().magazine());
        r.w.platform.regions.failing = false;
        r.w.platform.regions.installed = false;
        r.w.core.turrets().reload();
        r.w.ticks(20);
        r.pull();
        assertEquals(full - 2, r.memory().magazine());
    }
}
