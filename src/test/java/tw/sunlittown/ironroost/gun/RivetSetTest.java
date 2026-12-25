package tw.sunlittown.ironroost.gun;

import org.bukkit.Location;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Zombie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.weapon.UpgradeTrack;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;
import tw.sunlittown.turrets.type.LevelStats;
import tw.sunlittown.turrets.type.TurretType;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** The starter set: a gun, a turret and a drone that fire ordinary iron and copper nuggets with compressed air. */
class RivetSetTest {

    @TempDir
    Path dir;

    private static void nuggets(ReloadWorld r, int slot, String material, int amount) {
        r.w.platform.putItem(r.ann.player, slot, material, null, amount);
    }

    @Test
    void oneReloadTakesBothNuggetsAndTopsUpAMixedMagazine() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("rivet-gun");
        r.setItemMagazine(0);
        nuggets(r, 9, "IRON_NUGGET", 4);
        nuggets(r, 10, "COPPER_NUGGET", 20);
        r.reloadKey();
        r.ticks(40);
        assertEquals(9, r.memory().magazine());
        assertEquals(9, r.item().magazine(), "written to the item");
        assertEquals(0, r.carried("iron-nugget"));
        assertEquals(15, r.carried("copper-nugget"));

        r.setItemMagazine(7);
        r.w.platform.putItem(r.ann.player, 10, "COPPER_NUGGET", null, 0);
        nuggets(r, 11, "IRON_NUGGET", 5);
        int copper = r.carried("copper-nugget");
        r.reloadKey();
        r.ticks(40);
        assertEquals(9, r.memory().magazine());
        assertEquals(copper + 5 - 2, r.carried("copper-nugget") + r.carried("iron-nugget"));
    }

    @Test
    void switchingAmmoCantTurnCopperIntoIron() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("rivet-gun");
        r.setItemMagazine(0);
        nuggets(r, 9, "COPPER_NUGGET", 10);
        r.reloadKey();
        r.ticks(40);
        int before = r.ann.received.size();
        r.switchKey();
        assertEquals(9, r.memory().magazine(), "the magazine stays as it is");
        assertEquals(before, r.ann.received.size());
    }

    @Test
    void markedAmmoIsNoNuggetAndOtherGunsStillDontMix() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("rivet-gun");
        r.setItemMagazine(0);
        r.ammo("pistol-round", 20); // looks like an iron nugget
        r.reloadKey();
        r.ticks(40);
        assertEquals(0, r.memory().magazine());
        assertFalse(r.w.type("pistol").reload().mixAmmo());
        assertFalse(r.w.type("rifle").reload().mixAmmo());
    }

    @Test
    void nuggetsDontGoIntoAmmoBags() {
        ReloadWorld r = new ReloadWorld(dir);
        for (String kind : List.of("iron-nugget", "copper-nugget")) {
            assertFalse(r.kind(kind).custom());
            assertEquals(0, r.catalog().bags().space().getOrDefault(kind, 0), kind);
        }
    }

    @Test
    void theTurretEatsNuggetsAndPuffsInsteadOfFlashing() {
        TestCore t = new TestCore(dir, () -> 0L);
        Mocks.TestPlayer owner = Mocks.player(t.platform, "Owner");
        Turret turret = t.placeType(owner, "rivet", TestCore.pos(0, 64, 0));
        t.core.ammo().setByCommand(turret, 0);
        t.core.heads().upkeep();
        t.platform.putItem(owner.player, 9, "COPPER_NUGGET", null, 64);
        long start = turret.ammo();
        assertEquals(64, t.core.ammo().depositAll(owner.player, turret), owner.messages.toString());
        assertEquals(start + 64, turret.ammo());
        LivingEntity z = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 6, 64, 0.5, 2000);
        t.platform.entities.add(z);
        for (int i = 0; i < 80; i++) {
            t.platform.runRepeating();
        }
        assertTrue(turret.ammo() < start + 64, "it fired");
        TurretType type = t.core.types().get("rivet");
        assertEquals(0, type.effects().flash());
        assertEquals(0, type.effects().light());
        assertTrue(type.effects().smoke() > 0);
        assertTrue(t.platform.visuals.particles.contains("WHITE_SMOKE"));
    }

    @Test
    void everyLevelStaysBelowTheOrdinaryTurretsAndTheDroneHasThreeUpgrades() {
        TestCore t = new TestCore(dir, () -> 0L);
        TurretType rivet = t.core.types().get("rivet");
        assertEquals(3, rivet.maxLevel());
        for (int level = 1; level <= 3; level++) {
            assertTrue(perSecond(rivet.stats(level)) < perSecond(t.core.types().get("machine_gun").stats(level)));
        }
        assertEquals(Set.of(UpgradeTrack.POWER, UpgradeTrack.DURABILITY, UpgradeTrack.AMMO),
                Set.copyOf(t.core.catalog().type(tw.sunlittown.ironroost.core.UnitKind.DRONE, "rivet").upgrades(null).tracks()));
    }

    private static double perSecond(LevelStats s) {
        return s.damage() * s.accuracy() * 20 / s.cooldownTicks();
    }
}
