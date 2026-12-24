package tw.sunlittown.ironroost.gun;

import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.papi.PlaceholderValues;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * G06 (plan 7.3): the PlaceholderAPI placeholders about the gun in the player's main hand ({@code %ironroostarsenal_gun_*%},
 * WeaponMechanics' weapon placeholders): empty while they hold none, the magazine as memory has it (rounds fired
 * before the item is written count), a grenade stack's count, the ammo they carry for it, reloading, mode and wear.
 */
class PlaceholderTest {

    @TempDir
    Path dir;

    @Test
    void everyGunPlaceholderIsListed() {
        for (String n : List.of("gun", "gun_name", "gun_ammo_left", "gun_magazine", "gun_ammo_type", "gun_ammo_available",
                "gun_reloading", "gun_mode", "gun_durability", "gun_durability_max", "gun_durability_percent")) {
            assertTrue(PlaceholderValues.NAMES.contains(n), n);
        }
    }

    @Test
    void theGunInHandIsDescribedAsMemoryHasIt() {
        ReloadWorld r = new ReloadWorld(dir);
        PlaceholderValues v = new PlaceholderValues(r.w.core);
        java.util.UUID ann = r.ann.id;
        assertEquals("", v.value(ann, "gun"), "no gun in hand");
        assertEquals("", v.value(ann, "gun_ammo_left"));

        r.hold("rifle");
        assertEquals("rifle", v.value(ann, "gun"));
        assertEquals("Auto Weapon", v.value(ann, "gun_name"));
        assertEquals("30", v.value(ann, "gun_ammo_left"));
        assertEquals("30", v.value(ann, "gun_magazine"));
        assertFalse(v.value(ann, "gun_ammo_type").isEmpty(), "the loaded kind's name");
        assertEquals("auto", v.value(ann, "gun_mode"));
        assertEquals("false", v.value(ann, "gun_reloading"));
        assertEquals("3000", v.value(ann, "gun_durability"), "the rifle starts unworn at 3000");
        assertEquals("3000", v.value(ann, "gun_durability_max"));
        assertEquals("100", v.value(ann, "gun_durability_percent"));
        assertEquals("0", v.value(ann, "gun_ammo_available"), "no rifle rounds carried");

        r.pull();
        assertEquals("29", v.value(ann, "gun_ammo_left"), "a shot not yet written onto the item still counts");
        r.ammo("rifle-round", 12);
        assertEquals("0", v.value(ann, "gun_ammo_available"), "kept for half a second (R5)");
        r.w.platform.now += 500;
        assertEquals("12", v.value(ann, "gun_ammo_available"));
        r.reloadKey();
        assertEquals("true", v.value(ann, "gun_reloading"));
        assertNull(v.value(ann, "gun_nonsense"), "a name that isn't one");
    }

    @Test
    void aMoneyGunCountsTheRoundsTheMoneyPaysFor() {
        ReloadWorld r = new ReloadWorld(dir);
        PlaceholderValues v = new PlaceholderValues(r.w.core);
        r.hold("cash");
        r.w.platform.wallet.set(r.ann.player, 23);
        assertEquals("4", v.value(r.ann.id, "gun_ammo_available"), "5 a round");
        r.w.platform.wallet.active = false;
        r.w.platform.now += 500;
        assertEquals("0", v.value(r.ann.id, "gun_ammo_available"), "no economy, no rounds");
        assertEquals("", v.value(r.ann.id, "gun_ammo_type"));
    }

    @Test
    void aGrenadeStackShowsHowManyAreLeftAndWearShowsOnWearingGuns() {
        List<String[]> files = new java.util.ArrayList<>();
        files.add(new String[] {"wear.yml", RepairTest.WEAR});
        GunWorld w = new GunWorld(dir, files, true);
        var ann = w.join("Ann");
        PlaceholderValues v = new PlaceholderValues(w.core);
        ItemStack grenades = w.hold(ann, "grenade", 0);
        w.port().amounts.put(grenades, 7);
        assertEquals("7", v.value(ann.id, "gun_ammo_left"));
        assertEquals("1", v.value(ann.id, "gun_magazine"));

        w.hold(ann, "wear", 1);
        assertEquals("3", v.value(ann.id, "gun_durability"));
        assertEquals("3", v.value(ann.id, "gun_durability_max"));
        assertEquals("100", v.value(ann.id, "gun_durability_percent"));
        w.guns().input(ann.player, GunTrigger.Key.RIGHT_CLICK);
        assertEquals("2", v.value(ann.id, "gun_durability"));
        assertEquals("67", v.value(ann.id, "gun_durability_percent"));
    }

    @Test
    void anotherThreadNeverReadsTheInventory() {
        ReloadWorld r = new ReloadWorld(dir);
        PlaceholderValues v = new PlaceholderValues(r.w.core);
        r.hold("rifle");
        r.ammo("rifle-round", 12);
        r.w.platform.offMain = true;
        r.w.platform.holdSync = true;
        assertEquals("", v.value(r.ann.id, "gun_ammo_available"), "nothing counted yet");
        assertEquals("", v.value(r.ann.id, "gun_ammo_available"));
        assertEquals(1, r.w.platform.heldSync.size(), "one count waits for the main thread, not one per question");

        r.w.platform.offMain = false;
        r.w.platform.runHeldSync();
        r.w.platform.offMain = true;
        assertEquals("12", v.value(r.ann.id, "gun_ammo_available"), "counted on the main thread");
    }
}
