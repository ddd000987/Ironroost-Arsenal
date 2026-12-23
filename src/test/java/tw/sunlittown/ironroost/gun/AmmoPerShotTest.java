package tw.sunlittown.ironroost.gun;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** reload.ammo-per-shot (a round costs several items) and reloading from a carried infinite ammo box. */
class AmmoPerShotTest {

    static final String BIG = """
            display-name: "<yellow>Big"
            shoot: {mode: semi, delay-between-shots: 0, projectile-speed: 100, projectile: {range: 10, trail: ""}}
            reload:
              magazine: 5
              ammo: [rifle-round, pistol-round]
              ammo-per-shot: 4
              duration-ticks: 10
              ammo-trigger: {input: swap-hands, only-when: [sneaking]}
            """;

    @TempDir
    Path dir;

    ReloadWorld world() {
        ReloadWorld r = new ReloadWorld(dir, new String[] {"big.yml", BIG});
        r.hold("big");
        r.setItemMagazine(0);
        return r;
    }

    void reload(ReloadWorld r) {
        r.reloadKey();
        r.ticks(20);
    }

    @Test
    void aRoundCostsSeveralItemsAndNeverAPartialRound() {
        ReloadWorld r = world();
        assertEquals(4, r.w.type("big").reload().ammoPerShot());
        r.ammo("rifle-round", 11);
        reload(r);
        assertEquals(2, r.item().magazine());
        assertEquals(3, r.carried("rifle-round"), "what is left over stays in the inventory");
    }

    @Test
    void tooFewItemsForOneRoundTakesNothingAndSaysWhatARoundTakes() {
        ReloadWorld r = world();
        r.ammo("rifle-round", 3);
        assertEquals(GunReloading.Start.NO_AMMO,
                r.w.guns().reloading().start(r.ann.player, r.holder(), r.w.type("big"), r.memory(), r.w.now()));
        assertTrue(r.lastBar().contains("4 × Standard Ammo"), r.lastBar());
        assertEquals(3, r.carried("rifle-round"));
    }

    @Test
    void aLoadThatCantBeWrittenGivesBackTheExactItems() {
        ReloadWorld r = world();
        r.ammo("rifle-round", 23);
        r.reloadKey();
        r.w.port().failWrites = true;
        r.ticks(20);
        assertEquals(0, r.item().magazine());
        assertEquals(23, r.carried("rifle-round") + r.returned("rifle-round"));
    }

    @Test
    void switchingKindsGivesBackEveryItemPaid() {
        ReloadWorld r = world();
        r.ammo("rifle-round", 20);
        reload(r);
        assertEquals(5, r.item().magazine());
        assertEquals(0, r.carried("rifle-round"));
        r.switchKey();
        assertEquals(0, r.item().magazine());
        assertEquals(20, r.carried("rifle-round") + r.returned("rifle-round"));
    }

    @Test
    void aCarriedBoxReloadsWithoutTakingAnythingAndItsRoundsAreNeverCashedOut() {
        ReloadWorld r = world();
        var box = r.w.core.turrets().ammo().catalog().box();
        r.w.platform.putItem(r.ann.player, 40, box.material(), box.id(), 1);
        reload(r); // no ammo at all
        assertEquals(5, r.item().magazine());
        assertEquals(1, r.w.platform.carried(r.ann.player, box.material(), box.id()), "the box stays");
        r.switchKey();
        assertEquals(0, r.item().magazine());
        assertEquals(0, r.returned("rifle-round"), "rounds from the box are free rounds");
        r.ticks(20);
        r.setItemMagazine(0);
        r.ammo("rifle-round", 8);
        reload(r);
        assertEquals(8, r.carried("rifle-round"), "carried ammo is not used while the box is there");
    }
}
