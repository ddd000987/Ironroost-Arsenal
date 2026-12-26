package tw.sunlittown.ironroost.gun;

import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.api.event.RepairEvent;
import tw.sunlittown.ironroost.api.event.GunShootEvent;
import tw.sunlittown.turrets.menu.Button;
import tw.sunlittown.turrets.menu.MenuClick;
import tw.sunlittown.turrets.menu.MenuView;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * Guns with a {@code durability:} wear one point a shot, can't fire once worn out (they are never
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

    static final String NO_WEAR = """
            shoot: {mode: semi, delay-between-shots: 1}
            reload: {magazine: 50, ammo: none}
            durability: 0
            """;

    static final String FIXED_PRICE = """
            shoot: {mode: semi, delay-between-shots: 1}
            reload: {magazine: 50, ammo: none}
            durability: 10
            repair-price: 20
            shop:
              enabled: true
              amount: 1
              cost:
                money: 200
            """;

    GunWorld w;
    tw.sunlittown.turrets.testkit.Mocks.TestPlayer ann;

    void world() {
        w = new GunWorld(dir, List.of(new String[] {"wear.yml", WEAR}, new String[] {"pricey.yml", PRICEY},
                new String[] {"norepair.yml", NO_REPAIR}, new String[] {"nowear.yml", NO_WEAR},
                new String[] {"fixed.yml", FIXED_PRICE}), true);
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
            w.guns().keys().input(ann.player, GunTrigger.Key.RIGHT_CLICK);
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
        assertTrue(ann.bars.stream().anyMatch(b -> b.contains("weapon broke")), ann.bars.toString());
        w.ticks(10); // a new press, not the held key
        fire(2);
        assertEquals(47, memory().magazine(), "a worn-out gun fires nothing and uses no round");
        assertTrue(ann.bars.stream().anyMatch(b -> b.contains("Weapon broken")), ann.bars.toString());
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
        w.hold(ann, "nowear", 1);
        GunStack nowear = memory();
        assertEquals(0, w.guns().maxDurability(w.type("nowear")));
        assertEquals(GunStack.UNWORN, nowear.durability(), "no wear counted on a gun that doesn't wear out");
        assertEquals("never-wears", w.guns().repair().repairInHand(ann.player).key());
    }

    @Test
    void aRepairIsPaidIntoTheIncomeAccountAndAWriteBackNeverUndoesIt() throws IOException {
        world();
        GunShopTest.edit(dir, "config.yml", "income-account: \"\"", "income-account: \"treasury\"");
        w.core.turrets().reload();
        var wallet = w.platform.wallet;
        wallet.integerOnly = false;
        wallet.set(ann.player, 100);
        double total = wallet.total();
        w.hold(ann, "wear", 0);
        fire(3);
        assertEquals(0, memory().durability());

        GunRepair.Answer a = w.guns().repair().repairInHand(ann.player);
        assertTrue(a.ok(), a.key());
        assertEquals("done", a.key());
        assertEquals(99.85, wallet.balance(ann.player), 1e-9, "0.05 fallback per point for a gun with no shop price");
        assertEquals(0.15, wallet.accounts.getOrDefault("treasury", 0.0), 1e-9);
        assertEquals(total, wallet.total(), 1e-9, "money only moved");
        assertEquals(3, memory().durability());
        assertEquals(3, item().durability(), "the item says it at once");
        assertEquals(47, item().magazine(), "the rounds fired are on the item too: a repair never refills the magazine");
        w.ticks(60);
        assertEquals(3, item().durability(), "a later write-back doesn't undo it");
        assertEquals("full", w.guns().repair().repairInHand(ann.player).key());
        assertEquals(99.85, wallet.balance(ann.player), 1e-9, "nothing paid for an unworn gun");
        fire(1);
        assertEquals(2, memory().durability(), "it fires again");
    }

    @Test
    void aGunRepairCallsAnEventCostsTheSameWithADiscountAndIsLogged() throws IOException {
        world();
        GunShopTest.edit(dir, "config.yml", "  discounts: {}", "  discounts: {vip: 50}");
        GunShopTest.edit(dir, "config.yml", "  purchases: false\n", "  purchases: true\n");
        w.core.turrets().reload();
        ann.with(tw.sunlittown.ironroost.shop.ShopAccess.PERM_DISCOUNT + "vip");
        w.platform.wallet.set(ann.player, 100);
        w.hold(ann, "fixed", 0);
        fire(5);
        java.util.function.Consumer<org.bukkit.event.Event> stop = e -> {
            if (e instanceof RepairEvent r) {
                r.setCancelled(true);
            }
        };
        w.platform.eventListeners.add(stop);
        assertEquals("cancelled", w.guns().repair().repairInHand(ann.player).key());
        assertEquals(5, memory().durability());
        assertEquals(100, w.platform.wallet.balance(ann.player), 1e-9);
        w.platform.eventListeners.remove(stop);
        assertTrue(w.guns().repair().repairInHand(ann.player).ok());
        assertEquals(90, w.platform.wallet.balance(ann.player), 1e-9, "half of the fixed price of 20, discount or not");
        RepairEvent e = w.platform.events(RepairEvent.class).getLast();
        assertEquals(RepairEvent.Kind.GUN, e.kind());
        assertEquals("fixed", e.type());
        assertEquals(10, e.price(), 1e-9);

        w.core.turrets().tradeLog().close();
        try (var files = Files.list(dir.resolve("logs"))) {
            List<String> lines = Files.readAllLines(files.findFirst().orElseThrow());
            assertEquals(1, lines.size(), lines.toString()); // the cancelled one isn't there
            assertTrue(lines.getFirst().endsWith("\tgun-repair\tfixed\t1\t-\tmoney=10 vouchers=0\t-"), lines.getFirst());
        }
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
        w.platform.wallet.integerOnly = false;
        w.platform.wallet.set(ann.player, 100);
        w.hold(ann, "wear", 0);
        fire(3);
        w.guns().menus().openShop(ann.player);
        MenuView v = w.platform.openMenus.get(ann.player);
        Button b = v.at(53);
        assertNotNull(b);
        b.click(new MenuClick(ann.player, v, 53, false, false));
        assertEquals(3, memory().durability());
        assertEquals(99.85, w.platform.wallet.balance(ann.player), 1e-9);
    }

    @Test
    void fullRepairCostsHalfShopPriceAndProportionalWhenPartiallyWorn() {
        world();
        w.platform.wallet.set(ann.player, 500);
        // rifle: shop 120, durability 3000 -> full repair 60 (half of shop price)
        GunType rifle = w.type("rifle");
        assertEquals(3000, w.guns().maxDurability(rifle));
        GunStack emptyWear = rifle.newStack(java.util.UUID.randomUUID()).withDurability(0);
        assertEquals(60.0, w.guns().repair().quote(ann.player, rifle, emptyWear).price(), 1e-9);
        GunStack halfWear = emptyWear.withDurability(1500);
        assertEquals(30.0, w.guns().repair().quote(ann.player, rifle, halfWear).price(), 1e-9);
        GunStack oneShot = emptyWear.withDurability(2999);
        assertTrue(w.guns().repair().quote(ann.player, rifle, oneShot).price() > 0, "never free unless configured");

        // pistol: shop 50, durability 1500 -> full repair 25
        GunType pistol = w.type("pistol");
        assertEquals(1500, w.guns().maxDurability(pistol));
        assertEquals(25.0, w.guns().repair().quote(ann.player, pistol,
                pistol.newStack(java.util.UUID.randomUUID()).withDurability(0)).price(), 1e-9);

        // per-gun repair-price: override (20 instead of 200 * 0.5 = 100)
        GunType fixed = w.type("fixed");
        GunStack fixedEmpty = fixed.newStack(java.util.UUID.randomUUID()).withDurability(0);
        assertEquals(20.0, w.guns().repair().quote(ann.player, fixed, fixedEmpty).price(), 1e-9);
        assertEquals(10.0, w.guns().repair().quote(ann.player, fixed, fixedEmpty.withDurability(5)).price(), 1e-9);
    }

    @Test
    void masterDurabilitySwitchOffAndOnPreservesStoredWear() throws IOException {
        world();
        w.platform.wallet.set(ann.player, 500);
        w.hold(ann, "wear", 0);
        fire(3);
        assertEquals(0, memory().durability());
        assertTrue(w.guns().wearEnabled());
        assertEquals(3, w.guns().maxDurability(w.type("wear")));

        // switch off
        GunShopTest.edit(dir, "config.yml", "  durability:\n    enabled: true", "  durability:\n    enabled: false");
        w.core.turrets().reload();
        assertFalse(w.guns().wearEnabled());
        assertEquals(0, w.guns().maxDurability(w.type("wear")));
        assertEquals(0, memory().durability(), "stored wear is kept while off");
        assertEquals(0, w.guns().view(w.type("wear"), memory(), false).maxDurability());

        // broken gun can fire while wear is off, and doesn't wear further
        int beforeMag = memory().magazine();
        fire(2);
        assertEquals(beforeMag - 2, memory().magazine(), "broken gun fires when wear is off");
        assertEquals(0, memory().durability());

        // repair command says not needed; repair button hidden in shop
        assertEquals("wear-disabled", w.guns().repair().repairInHand(ann.player).key());
        w.guns().menus().openShop(ann.player);
        assertNull(w.platform.openMenus.get(ann.player).at(53), "repair button hidden when wear is off");

        // switch back on: stored wear (0) is still there, so gun cannot fire until repaired
        GunShopTest.edit(dir, "config.yml", "  durability:\n    enabled: false", "  durability:\n    enabled: true");
        w.core.turrets().reload();
        assertTrue(w.guns().wearEnabled());
        assertEquals(3, w.guns().maxDurability(w.type("wear")));
        assertEquals(0, memory().durability(), "stored wear survived off->on reload");
        int magAfterReload = memory().magazine();
        w.ticks(10);
        fire(1);
        assertEquals(magAfterReload, memory().magazine(), "broken gun is blocked again once wear is back on");
    }

    @Test
    void knifeWearsOnePerStabAndBundledDefaultsMatch() {
        tw.sunlittown.turrets.testkit.RetiredUnits.guns(dir);
        world();
        assertEquals(1500, w.guns().maxDurability(w.type("pistol")));
        assertEquals(1000, w.guns().maxDurability(w.type("revolver")));
        assertEquals(3000, w.guns().maxDurability(w.type("smg")));
        assertEquals(3000, w.guns().maxDurability(w.type("rifle")));
        assertEquals(4000, w.guns().maxDurability(w.type("lmg")));
        assertEquals(800, w.guns().maxDurability(w.type("shotgun")));
        assertEquals(1500, w.guns().maxDurability(w.type("marksman-rifle")));
        assertEquals(500, w.guns().maxDurability(w.type("sniper")));
        assertEquals(100, w.guns().maxDurability(w.type("rocket-launcher")));
        assertEquals(1000, w.guns().maxDurability(w.type("knife")));
        assertEquals(0, w.guns().maxDurability(w.type("grenade")));
        assertEquals(0, w.guns().maxDurability(w.type("stim")));

        w.hold(ann, "knife", 0);
        assertEquals(1000, memory().durability());
        w.guns().keys().input(ann.player, GunTrigger.Key.LEFT_CLICK);
        w.ticks(12);
        assertEquals(999, memory().durability(), "one stab wears 1 durability");
    }

    @Test
    void theItemsShowTheAmmoBarOfTheirType() {
        tw.sunlittown.turrets.testkit.RetiredUnits.guns(dir);
        world();
        assertEquals(50, w.port().ammoBarSizes.applyAsInt("wear"), "the port knows each type's magazine for the bar");
        assertEquals(30, w.port().ammoBarSizes.applyAsInt("rifle"));
        assertEquals(0, w.port().ammoBarSizes.applyAsInt("knife"));
        assertEquals(0, w.port().ammoBarSizes.applyAsInt("grenade"));
        assertEquals(0, w.port().ammoBarSizes.applyAsInt("stim"));
        assertEquals(0, w.port().ammoBarSizes.applyAsInt("no-such-gun"));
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
