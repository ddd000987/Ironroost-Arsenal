package tw.sunlittown.ironroost.gun;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.menu.Button;
import tw.sunlittown.turrets.menu.MenuClick;
import tw.sunlittown.turrets.menu.MenuView;
import tw.sunlittown.turrets.testkit.Mocks;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The gun and ammo shop. Prices in money need an economy (Vault): without one they are refused and never
 * free, while prices in items still work. Every part is asked before anything is taken, a part that fails gives back
 * the parts already taken, money goes to the income account only once the items were handed over, and nothing is
 * ever given without being paid for.
 */
class GunShopTest {

    @TempDir
    Path dir;

    static final String IRON = """
            display-name: "<gray>Iron Gun"
            shoot: {mode: semi}
            reload: {magazine: 6, ammo: none}
            shop:
              cost:
                items: {IRON_INGOT: 3}
            """;

    static final String MIXED = """
            display-name: "<gray>Mixed Gun"
            shoot: {mode: semi}
            reload: {magazine: 6, ammo: none}
            shop:
              amount: 2
              cost:
                items: {IRON_INGOT: 3}
                money: 50
            """;

    static final String BROKEN_PRICE = """
            shoot: {mode: semi}
            reload: {magazine: 6, ammo: none}
            shop:
              cost:
                gems: 3
            """;

    GunWorld world() {
        tw.sunlittown.turrets.testkit.LegacyAmmo.install(dir); // prices of kinds by the dozen, ordinary arrows
        return new GunWorld(dir, List.of(new String[] {"iron.yml", IRON}, new String[] {"mixed.yml", MIXED},
                new String[] {"oddprice.yml", BROKEN_PRICE}), true);
    }

    static int given(GunWorld w, Mocks.TestPlayer p, String type) {
        List<org.bukkit.inventory.ItemStack> items = w.port().given.getOrDefault(p.id, List.of());
        int n = 0;
        for (var item : items) {
            GunStack s = w.port().data.get(item);
            if (s != null && s.typeId().equals(type)) {
                n++;
            }
        }
        return n;
    }

    static void edit(Path dir, String file, String from, String to) throws IOException {
        Path f = dir.resolve(file);
        String text = Files.readString(f);
        assertTrue(text.contains(from), file + " has " + from);
        Files.writeString(f, text.replace(from, to));
    }

    @Test
    void aBundledGunIsSoldForMoneyAndTheMoneyGoesToTheIncomeAccount() throws IOException {
        GunWorld w = world();
        edit(dir, "config.yml", "income-account: \"\"", "income-account: \"treasury\"");
        w.core.turrets().reload();
        assertTrue(w.core.turrets().reloadErrors().isEmpty());
        var wallet = w.platform.wallet;
        Mocks.TestPlayer ann = w.join("Ann");
        wallet.set(ann.player, 1000);
        double total = wallet.total();

        GunShop.Answer a = w.guns().shop().buyGun(ann.player, "rifle");
        assertTrue(a.ok(), a.key());
        assertEquals(880, wallet.balance(ann.player), 1e-9, "the bundled rifle costs 120");
        assertEquals(120, wallet.accounts.getOrDefault("treasury", 0.0), 1e-9, "paid into the income account");
        assertEquals(1, given(w, ann, "rifle"));
        GunStack bought = w.port().data.get(w.port().given.get(ann.id).getFirst());
        assertEquals(30, bought.magazine(), "a new gun with a full magazine");
        assertEquals(total, wallet.total(), 1e-9, "money only moved");
    }

    @Test
    void withoutAnEconomyAMoneyPriceIsRefusedAndNeverFree() throws IOException {
        GunWorld w = world();
        edit(dir, "config.yml", "enabled: auto", "enabled: false"); // no vouchers either
        Mocks.TestPlayer ann = w.join("Ann");
        w.platform.wallet.set(ann.player, 1000);
        w.platform.wallet.active = false;

        GunShop.Answer a = w.guns().shop().buyGun(ann.player, "rifle");
        assertFalse(a.ok());
        assertEquals("payment-unavailable", a.key());
        assertEquals(0, given(w, ann, "rifle"));
        GunShop.Answer ammo = w.guns().shop().buyAmmo(ann.player, "rifle-round");
        assertEquals("payment-unavailable", ammo.key());
        assertTrue(w.platform.receivedTotals(ann).isEmpty(), "no ammo given");
        assertTrue(w.core.turrets().reload().stream().anyMatch(l -> l.contains("gun and ammo prices in money")),
                "/ars reload and /ars status say money can't be paid");
    }

    @Test
    void anItemPriceWorksWithoutVault() {
        GunWorld w = world();
        Mocks.TestPlayer ann = w.join("Ann");
        w.platform.wallet.active = false;
        w.platform.putItem(ann.player, 20, "IRON_INGOT", null, 5);

        GunShop.Answer a = w.guns().shop().buyGun(ann.player, "iron");
        assertTrue(a.ok(), a.key());
        assertEquals(2, w.platform.carried(ann.player, "IRON_INGOT", null));
        assertEquals(1, given(w, ann, "iron"));
    }

    @Test
    void aMixedPriceWithoutVaultTakesNoItems() {
        GunWorld w = world();
        Mocks.TestPlayer ann = w.join("Ann");
        w.platform.wallet.active = false;
        w.platform.putItem(ann.player, 20, "IRON_INGOT", null, 5);

        assertEquals("payment-unavailable", w.guns().shop().buyGun(ann.player, "mixed").key());
        assertEquals(5, w.platform.carried(ann.player, "IRON_INGOT", null), "asked before anything is taken");
        assertEquals(0, given(w, ann, "mixed"));
    }

    @Test
    void whenTheMoneyCantBeTakenTheItemsComeBackAndNothingIsGiven() {
        GunWorld w = world();
        Mocks.TestPlayer ann = w.join("Ann");
        w.platform.wallet.set(ann.player, 100);
        w.platform.putItem(ann.player, 20, "IRON_INGOT", null, 5);
        w.platform.wallet.failTakes = true; // the economy refuses at the last moment

        assertFalse(w.guns().shop().buyGun(ann.player, "mixed").ok());
        int back = w.platform.receivedTotals(ann).getOrDefault("IRON_INGOT", 0);
        assertEquals(5, w.platform.carried(ann.player, "IRON_INGOT", null) + back, "the ingots taken came back");
        assertEquals(100, w.platform.wallet.balance(ann.player), 1e-9);
        assertEquals(0, given(w, ann, "mixed"));
    }

    @Test
    void aPlayerWhoCantAffordItGetsNothingAndPaysNothing() {
        GunWorld w = world();
        Mocks.TestPlayer ann = w.join("Ann");
        w.platform.wallet.set(ann.player, 10);
        w.platform.putItem(ann.player, 20, "IRON_INGOT", null, 5);

        GunShop.Answer a = w.guns().shop().buyGun(ann.player, "mixed");
        assertEquals("cant-afford", a.key());
        assertEquals(10, w.platform.wallet.balance(ann.player), 1e-9);
        assertEquals(5, w.platform.carried(ann.player, "IRON_INGOT", null));
        assertEquals(0, given(w, ann, "mixed"));
    }

    @Test
    void aPriceThatCouldNotBeReadCanNeverBePaid() {
        GunWorld w = world();
        Mocks.TestPlayer ann = w.join("Ann");
        w.platform.wallet.set(ann.player, 1000);
        assertTrue(w.core.turrets().reload().stream().anyMatch(l -> l.contains("oddprice.yml shop.cost.gems")));
        GunShop.Answer a = w.guns().shop().buyGun(ann.player, "oddprice");
        assertFalse(a.ok(), "never free because part of its price is unknown");
        assertEquals(0, given(w, ann, "oddprice"));
        assertEquals(1000, w.platform.wallet.balance(ann.player), 1e-9);
    }

    @Test
    void aTypeDeniedOnItsOwnIsNotSoldEvenWithShopAll() {
        GunWorld w = world();
        Mocks.TestPlayer ann = w.join("Ann");
        ann.denied.add("ironroost.arsenal.gun.shop.rifle");
        w.platform.wallet.set(ann.player, 1000);
        assertEquals("no-permission", w.guns().shop().buyGun(ann.player, "rifle").key());
        assertTrue(w.guns().shop().buyGun(ann.player, "pistol").ok(), "other guns still are");
        ann.denied.add("ironroost.arsenal.gun.shop");
        assertEquals("no-permission", w.guns().shop().buyGun(ann.player, "pistol").key(), "no shop at all");
        assertEquals("no-permission", w.guns().shop().buyAmmo(ann.player, "rifle-round").key());
    }

    @Test
    void grenadesComeAsAStackAndAmmoInLots() {
        GunWorld w = world();
        Mocks.TestPlayer ann = w.join("Ann");
        w.platform.wallet.set(ann.player, 100);
        assertTrue(w.guns().shop().buyGun(ann.player, "grenade").ok());
        assertEquals(4, given(w, ann, "grenade"), "four grenades (the same id, so they stack)");
        assertEquals(60, w.platform.wallet.balance(ann.player), 1e-9);

        assertTrue(w.guns().shop().buyAmmo(ann.player, "rifle-round").ok());
        assertEquals(30, w.platform.receivedTotals(ann).get("ammo:rifle-round"));
        assertEquals(45, w.platform.wallet.balance(ann.player), 1e-9);
    }

    @Test
    void aPriceWrittenAsOneNumberIsNeverFree() throws IOException {
        GunWorld w = world();
        for (String f : new String[] {"ammo.yml items.arrow.shop.cost", "guns/rifle.yml shop.cost", "drones/laser.yml shop.cost"}) {
            java.nio.file.Path file = dir.resolve(f.split(" ")[0]);
            YamlConfiguration y = YamlConfiguration.loadConfiguration(file.toFile());
            y.set(f.split(" ")[1], 150);
            y.save(file.toFile());
        }
        w.core.turrets().reload();
        Mocks.TestPlayer ann = w.join("Ann");
        w.platform.wallet.set(ann.player, 1000);
        assertFalse(w.guns().shop().buyAmmo(ann.player, "arrow").ok());
        assertFalse(w.guns().shop().buyGun(ann.player, "rifle").ok());
        assertFalse(w.core.drones().buy(ann.player, "laser").ok());
        assertEquals(1000, w.platform.wallet.balance(ann.player), 1e-9);
        assertEquals(3, w.core.turrets().problems().stream().filter(e -> e.contains("write money:")).count(),
                () -> String.valueOf(w.core.turrets().problems()));
    }

    @Test
    void aKindWithoutAPriceIsNotSold() throws IOException {
        GunWorld w = world();
        YamlConfiguration ammo = YamlConfiguration.loadConfiguration(dir.resolve("ammo.yml").toFile());
        ammo.set("items.arrow.shop", null);
        ammo.save(dir.resolve("ammo.yml").toFile());
        w.core.turrets().reload();
        Mocks.TestPlayer ann = w.join("Ann");
        w.platform.wallet.set(ann.player, 100);
        assertEquals("not-sold", w.guns().shop().buyAmmo(ann.player, "arrow").key());
        assertEquals(100, w.platform.wallet.balance(ann.player), 1e-9);
    }

    @Test
    void switchedOffGunsAreNotSold() throws IOException {
        GunWorld w = world();
        edit(dir, "config.yml", "guns:\n  # false = guns can't be used or given on this server (gun items stay as they are and work again when switched back on)\n  enabled: true",
                "guns:\n  enabled: false");
        w.core.turrets().reload();
        assertTrue(w.core.turrets().reloadErrors().isEmpty());
        Mocks.TestPlayer ann = w.join("Ann");
        w.platform.wallet.set(ann.player, 1000);
        assertEquals("disabled", w.guns().shop().buyGun(ann.player, "rifle").key());
        new GunCommand(w.guns()).onCommand(ann.player, null, "ars gun", new String[] {"shop"});
        assertNull(w.platform.openMenus.get(ann.player));
        assertEquals(1000, w.platform.wallet.balance(ann.player), 1e-9);
        assertTrue(w.platform.receivedTotals(ann).isEmpty());
        // ammo is for turrets and drones too: still sold, and still paid for
        assertEquals("bought", w.guns().shop().buyAmmo(ann.player, "rifle-round").key());
        assertTrue(w.platform.wallet.balance(ann.player) < 1000);
        assertEquals(30, w.platform.receivedTotals(ann).get("ammo:rifle-round"));
    }

    // ------------------------------------------------------------------ the menus

    static MenuView open(GunWorld w, Mocks.TestPlayer p) {
        return w.platform.openMenus.get(p.player);
    }

    static void click(GunWorld w, Mocks.TestPlayer p, int slot) {
        MenuView v = open(w, p);
        Button b = v.at(slot);
        assertNotNull(b, "a button at " + slot + " of " + v.page());
        b.click(new MenuClick(p.player, v, slot, false, false));
    }

    @Test
    void theShopMenusBuyWithAClickAndLeadToTheAmmo() {
        GunWorld w = world();
        Mocks.TestPlayer ann = w.join("Ann");
        w.platform.wallet.set(ann.player, 1000);
        new GunCommand(w.guns()).onCommand(ann.player, null, "ars gun", new String[] {"shop"});
        assertEquals(GunMenus.GUNS, open(w, ann).page());
        String first = w.guns().shop().guns().keySet().iterator().next();
        click(w, ann, 10);
        assertEquals(1, given(w, ann, first) > 0 ? 1 : 0, "the first gun sold was bought");
        assertTrue(w.platform.wallet.balance(ann.player) < 1000);
        assertEquals(GunMenus.GUNS, open(w, ann).page(), "the page stays open");

        click(w, ann, 7); // the ammo tab
        assertEquals(GunMenus.AMMO, open(w, ann).page());
        double before = w.platform.wallet.balance(ann.player);
        click(w, ann, 10);
        assertEquals(before - 10, w.platform.wallet.balance(ann.player), 1e-9, "the first kind sold: 32 arrows");
        assertEquals(32, w.platform.receivedTotals(ann).get("ARROW"), "in ammo.yml's order");
        click(w, ann, 1);
        assertEquals(GunMenus.GUNS, open(w, ann).page(), "back to the guns by their tab");
        click(w, ann, 45);
        assertEquals("home", open(w, ann).page(), "back to the first page of /ars");
        click(w, ann, 14);
        assertEquals(GunMenus.GUNS, open(w, ann).page(), "the first page leads to the shop, on the guns");
    }

    @Test
    void aGunTheShopDoesntShowIsntInTheMenu() {
        GunWorld w = world();
        Mocks.TestPlayer ann = w.join("Ann");
        ann.denied.add("ironroost.arsenal.gun.shop.grenade");
        w.guns().menus().openShop(ann.player);
        MenuView v = open(w, ann);
        long shown = w.guns().shop().guns().keySet().stream().filter(id -> !id.equals("grenade")).count();
        long buttons = java.util.stream.IntStream.range(9, 45)
                .filter(s -> v.at(s) != null).count();
        // one page has 28 places
        assertEquals(Math.min(shown, 28), buttons, "every gun for sale but the denied one, a page at a time");
    }

    // ------------------------------------------------------------------ files

    @Test
    void anOwnersPriceIsNeverGivenTheBundledMoney() {
        YamlConfiguration bundled = new YamlConfiguration();
        bundled.set("shop.enabled", true);
        bundled.set("shop.amount", 1);
        bundled.set("shop.cost.money", 120);
        bundled.set("repair.money-per-health", 2);
        YamlConfiguration own = new YamlConfiguration();
        own.set("config-version", 2);
        own.set("shop.cost.items.IRON_INGOT", 8);
        own.set("repair.enabled", false);
        GunFiles.upgrade("rifle.yml", own, bundled, new java.util.ArrayList<>());
        assertFalse(own.contains("shop.cost.money"), "an items-only price stays items only");
        assertFalse(own.contains("repair.money-per-health"));
        assertTrue(own.getBoolean("shop.enabled"), "the rest of a section is still filled in");

        YamlConfiguration old = new YamlConfiguration();
        old.set("config-version", 2);
        GunFiles.upgrade("rifle.yml", old, bundled, new java.util.ArrayList<>());
        assertEquals(120, old.getInt("shop.cost.money"), "a file from before the shop gets the bundled price");
    }

    @Test
    void theAmmoCommandGivesTheSharedAmmoItems() {
        GunWorld w = world();
        Mocks.TestPlayer admin = w.join("Admin");
        admin.with("ironroost.arsenal.gun.command.giveammo");
        Mocks.TestPlayer ann = w.join("Ann");
        GunCommand cmd = new GunCommand(w.guns());
        cmd.onCommand(admin.player, null, "ars gun", new String[] {"ammo", "Ann", "rifle-round", "64"});
        assertEquals(64, w.platform.receivedTotals(ann).get("ammo:rifle-round"));
        cmd.onCommand(ann.player, null, "ars gun", new String[] {"ammo", "Ann", "rifle-round", "64"});
        assertEquals(64, w.platform.receivedTotals(ann).get("ammo:rifle-round"), "players can't give themselves ammo");
        cmd.onCommand(admin.player, null, "ars gun", new String[] {"ammo", "Ann", "nothing"});
        assertTrue(admin.lastMessage().contains("nothing"), admin.lastMessage());
    }
}
