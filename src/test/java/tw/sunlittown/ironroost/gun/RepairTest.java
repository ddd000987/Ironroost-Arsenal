package tw.sunlittown.ironroost.gun;

import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.api.event.GunShootEvent;
import tw.sunlittown.turrets.menu.Button;
import tw.sunlittown.turrets.menu.MenuClick;
import tw.sunlittown.turrets.menu.MenuView;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * G06 (plan 7.2): guns with a {@code durability:} wear one point a shot, can't fire once worn out (they are never
 * destroyed), and are repaired with the turrets' and drones' repair rules: money through Vault (refused without it,
 * never free), paid into the income account, partial repairs as far as the money goes. A repair writes the item and
 * memory together, so a write-back can never undo it and the magazine never gains rounds by it.
 */
class RepairTest {

    @TempDir
    Path dir;

    /** Three shots before it is worn out; shoots every tick, needs no ammo. */
    static final String WEAR = """
            display-name: "<gray>Worn Gun"
            shoot:
              mode: semi
              delay-between-shots: 1
              projectile-speed: 100
              projectile: {range: 100, trail: ""}
            reload: {magazine: 50, ammo: none}
            durability: 3
            """;

    static final String PRICEY = """
            shoot: {mode: semi, delay-between-shots: 1}
            reload: {magazine: 50, ammo: none}
            durability: 5
            repair:
              money-per-health: 10
            """;

    static final String NO_REPAIR = """
            shoot: {mode: semi, delay-between-shots: 1}
            reload: {magazine: 50, ammo: none}
            durability: 5
            repair:
              enabled: false
            """;

    GunWorld w;
    tw.sunlittown.turrets.testkit.Mocks.TestPlayer ann;

    void world() {
        w = new GunWorld(dir, List.of(new String[] {"wear.yml", WEAR}, new String[] {"pricey.yml", PRICEY},
                new String[] {"norepair.yml", NO_REPAIR}), true);
        ann = w.join("Ann");
    }

    GunStack memory() {
        return w.guns().holder(ann.player).current();
    }

    GunStack item() {
        return w.inSlot(ann, 0);
    }

    void fire(int shots) {
        for (int i = 0; i < shots; i++) {
            w.guns().input(ann.player, GunTrigger.Key.RIGHT_CLICK);
            w.ticks(2);
        }
    }

    @Test
    void eachShotWearsOnePointAndAWornOutGunCantFire() {
        world();
        w.hold(ann, "wear", 0);
        assertEquals(3, memory().durability(), "a new gun is unworn");
        fire(3);
        assertEquals(0, memory().durability());
        assertEquals(47, memory().magazine());
        assertTrue(ann.bars.stream().anyMatch(b -> b.contains("just wore out")), ann.bars.toString());
        w.ticks(10); // a new press, not the held key
        fire(2);
        assertEquals(47, memory().magazine(), "a worn-out gun fires nothing and uses no round");
        assertTrue(ann.bars.stream().anyMatch(b -> b.contains("worn out: repair")), ann.bars.toString());
        assertEquals(3, w.platform.events(GunShootEvent.class).size(), "nothing about to fire after it wore out");
        w.ticks(40);
        assertEquals(0, item().durability(), "the wear is written onto the item like the rounds");
        assertEquals(0, w.guns().holder(ann.player).current().durability());
    }

    @Test
    void infiniteAmmoStillWearsTheGun() {
        world();
        ann.with(GunsCore.PERM_INFINITE);
        w.hold(ann, "wear", 0);
        fire(2);
        assertEquals(50, memory().magazine());
        assertEquals(1, memory().durability(), "as a drone with infinite ammo still wears by the rounds it would use");
    }

    @Test
    void aGunThatNeverWearsOutKeepsFiring() {
        world();
        w.hold(ann, "wear", 0);
        w.hold(ann, "rifle", 1);
        GunStack rifle = memory();
        assertEquals(0, w.type("rifle").durability());
        assertEquals(GunStack.UNWORN, rifle.durability(), "no wear counted on a gun that doesn't wear out (G06 review)");
        assertEquals("never-wears", w.guns().repair().repairInHand(ann.player).key());
    }

    @Test
    void aRepairIsPaidIntoTheIncomeAccountAndAWriteBackNeverUndoesIt() throws IOException {
        world();
        GunShopTest.edit(dir, "config.yml", "income-account: \"\"", "income-account: \"treasury\"");
        w.core.turrets().reload();
        var wallet = w.platform.wallet;
        wallet.set(ann.player, 100);
        double total = wallet.total();
        w.hold(ann, "wear", 0);
        fire(3);
        assertEquals(0, memory().durability());

        GunRepair.Answer a = w.guns().repair().repairInHand(ann.player);
        assertTrue(a.ok(), a.key());
        assertEquals("done", a.key());
        assertEquals(97, wallet.balance(ann.player), 1e-9, "1 a point (config.yml guns.repair)");
        assertEquals(3, wallet.accounts.getOrDefault("treasury", 0.0), 1e-9);
        assertEquals(total, wallet.total(), 1e-9, "money only moved");
        assertEquals(3, memory().durability());
        assertEquals(3, item().durability(), "the item says it at once");
        assertEquals(47, item().magazine(), "the rounds fired are on the item too: a repair never refills the magazine");
        w.ticks(60);
        assertEquals(3, item().durability(), "a later write-back doesn't undo it");
        assertEquals("full", w.guns().repair().repairInHand(ann.player).key());
        assertEquals(97, wallet.balance(ann.player), 1e-9, "nothing paid for an unworn gun");
        fire(1);
        assertEquals(2, memory().durability(), "it fires again");
    }

    @Test
    void withoutAnEconomyARepairThatCostsMoneyIsRefusedNeverFree() {
        world();
        w.platform.wallet.set(ann.player, 100);
        w.hold(ann, "wear", 0);
        fire(2);
        w.platform.wallet.active = false;
        assertEquals("payment-unavailable", w.guns().repair().repairInHand(ann.player).key());
        assertEquals(1, memory().durability());
        ann.with(GunRepair.PERM_FREE);
        assertEquals("done", w.guns().repair().repairInHand(ann.player).key(), "the free permission needs no money");
        assertEquals(3, memory().durability());
    }

    @Test
    void aPlayerShortOfMoneyRepairsAsFarAsItGoes() {
        world();
        w.platform.wallet.set(ann.player, 25);
        w.hold(ann, "pricey", 0);
        fire(5);
        assertEquals(0, memory().durability());
        GunRepair.Answer a = w.guns().repair().repairInHand(ann.player);
        assertEquals("done-partial", a.key());
        assertEquals(2, memory().durability(), "two points at 10 each");
        assertEquals(5, w.platform.wallet.balance(ann.player), 1e-9);
        w.platform.wallet.set(ann.player, 5);
        assertEquals("cant-afford", w.guns().repair().repairInHand(ann.player).key());
        assertEquals(2, memory().durability());
    }

    @Test
    void repairsCanBeSwitchedOffAndNeedThePermission() {
        world();
        w.platform.wallet.set(ann.player, 100);
        w.hold(ann, "norepair", 0);
        fire(1);
        assertEquals("switched-off", w.guns().repair().repairInHand(ann.player).key());
        w.hold(ann, "wear", 1);
        fire(1);
        ann.denied.add(GunRepair.PERM_REPAIR);
        assertEquals("no-permission", w.guns().repair().repairInHand(ann.player).key());
        assertEquals(2, memory().durability());
        assertEquals(100, w.platform.wallet.balance(ann.player), 1e-9);
    }

    @Test
    void theRepairButtonOfTheShopRepairsTheGunInHand() {
        world();
        w.platform.wallet.set(ann.player, 100);
        w.hold(ann, "wear", 0);
        fire(3);
        w.guns().menus().openShop(ann.player);
        MenuView v = w.platform.openMenus.get(ann.player);
        Button b = v.at(32);
        assertNotNull(b);
        b.click(new MenuClick(ann.player, v, 32, false, false));
        assertEquals(3, memory().durability());
        assertEquals(97, w.platform.wallet.balance(ann.player), 1e-9);
    }

    @Test
    void theItemsShowTheWearOfTheirType() {
        world();
        assertEquals(3, w.port().wearLimits.applyAsInt("wear"), "the port knows each type's durability for the bar");
        assertEquals(0, w.port().wearLimits.applyAsInt("rifle"));
        assertEquals(0, w.port().wearLimits.applyAsInt("no-such-gun"));
    }

    @Test
    void theGameNeverWearsAGunItemNorMendsIt() {
        world();
        ItemStack gun = w.guns().newItem(w.type("rifle"));
        ItemStack plain = mock(ItemStack.class);
        GunListener l = new GunListener(w.guns());
        var damage = new org.bukkit.event.player.PlayerItemDamageEvent(ann.player, gun, 2);
        l.onItemDamage(damage);
        assertTrue(damage.isCancelled(), "a gun whose base item is a tool doesn't wear out and vanish");
        var other = new org.bukkit.event.player.PlayerItemDamageEvent(ann.player, plain, 2);
        l.onItemDamage(other);
        assertFalse(other.isCancelled(), "other items wear as usual");
        var orb = mock(org.bukkit.entity.ExperienceOrb.class);
        var mend = new org.bukkit.event.player.PlayerItemMendEvent(ann.player, gun, org.bukkit.inventory.EquipmentSlot.HAND, orb, 4);
        l.onMend(mend);
        assertTrue(mend.isCancelled());
    }

    @Test
    void anAnvilRenamesAGunButNeverRepairsOrCombinesIt() {
        ItemStack gun = mock(ItemStack.class);
        ItemStack ingots = mock(ItemStack.class);
        java.util.function.Predicate<ItemStack> isGun = i -> i == gun;
        assertFalse(GunIngredients.blocksResult(true, new ItemStack[] {gun, null}, isGun), "a rename");
        assertTrue(GunIngredients.blocksResult(true, new ItemStack[] {gun, ingots}, isGun),
                "ingots would only fill the base item's bar, not the gun's wear");
        assertTrue(GunIngredients.blocksResult(true, new ItemStack[] {ingots, gun}, isGun));
        assertFalse(GunIngredients.blocksResult(true, new ItemStack[] {ingots, ingots}, isGun));
    }
}
