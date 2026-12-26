package tw.sunlittown.turrets.upgrade;

import tw.sunlittown.turrets.testkit.LegacyAmmo;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.menu.MenuClick;
import tw.sunlittown.turrets.menu.MenuView;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class UpgradeTest {

    @TempDir
    Path dir;
    TestCore t;
    Mocks.TestPlayer bob;
    Turret turret;
    final BlockPos at = TestCore.pos(0, 64, 0);

    static final int MAIN_UPGRADE = 13, CURRENT = 11, BUY = 13, NEXT = 15, CONFIRM = 11, CANCEL = 15;

    @BeforeEach
    void setUp() {
        LegacyAmmo.install(dir);
        t = new TestCore(dir);
        bob = Mocks.player(t.platform, "Bob");
        turret = t.place(bob, at);
    }

    UpgradeService upgrades() {
        return t.core.upgrades();
    }

    void giveLevel2Price(Mocks.TestPlayer p) {
        t.platform.putItem(p.player, 0, "IRON_INGOT", null, 16);
        t.platform.putItem(p.player, 1, "REDSTONE", null, 8);
    }

    MenuView open(Mocks.TestPlayer p, String page) {
        t.core.menus().open(p.player, turret, page);
        return view(p);
    }

    MenuView view(Mocks.TestPlayer p) {
        return t.platform.openMenus.get(p.player);
    }

    void click(Mocks.TestPlayer p, int slot) {
        MenuView v = view(p);
        assertNotNull(v.at(slot), "no button at " + slot + " on " + v.page());
        v.at(slot).click(new MenuClick(p.player, v, slot, false, false));
    }

    @Test
    void buyingALevelTakesThePriceAndRaisesTheNumbers() {
        giveLevel2Price(bob);
        assertTrue(upgrades().upgrade(bob.player, turret));
        assertEquals(2, turret.level());
        assertEquals(0, t.platform.carried(bob.player, "IRON_INGOT", null));
        assertEquals(0, t.platform.carried(bob.player, "REDSTONE", null));
        assertEquals(14, t.burst().stats(turret.level()).range());
        assertEquals(512, t.core.ammo().capacity(turret, t.burst()), "max ammo goes up with the level");
        assertTrue(t.platform.sounds.getFirst().startsWith("minecraft:entity.player.levelup"));
        assertTrue(bob.lastMessage().contains("2"), bob.lastMessage());
    }

    @Test
    void notEnoughTakesNothing() {
        t.platform.putItem(bob.player, 0, "IRON_INGOT", null, 16);
        t.platform.putItem(bob.player, 1, "REDSTONE", null, 4);
        assertEquals(UpgradeService.Denial.CANT_AFFORD, upgrades().check(bob.player, turret));
        assertFalse(upgrades().upgrade(bob.player, turret));
        assertEquals(1, turret.level());
        assertEquals(16, t.platform.carried(bob.player, "IRON_INGOT", null));
        assertEquals(4, t.platform.carried(bob.player, "REDSTONE", null));
    }

    @Test
    void theMenuAsksBeforeBuying() {
        giveLevel2Price(bob);
        open(bob, "main");
        click(bob, MAIN_UPGRADE);
        assertEquals("upgrade", view(bob).page());
        List<String> lore = t.platform.iconOf(view(bob).at(BUY).icon()).lore();
        assertTrue(lore.stream().anyMatch(l -> l.contains("16") && l.contains("iron_ingot")), lore.toString());
        assertTrue(t.platform.iconOf(view(bob).at(NEXT).icon()).lore().stream().anyMatch(l -> l.contains("12") && l.contains("14")));
        click(bob, BUY);
        assertEquals("upgrade-confirm", view(bob).page());
        assertEquals(1, turret.level(), "nothing bought yet");
        click(bob, CONFIRM);
        assertEquals(2, turret.level());
        assertEquals("upgrade", view(bob).page());
    }

    @Test
    void anOldConfirmPageDoesNotBuyTwice() {
        giveLevel2Price(bob);
        open(bob, "upgrade-confirm");
        MenuView stale = view(bob);
        upgrades().setLevel(turret, 2);
        stale.at(CONFIRM).click(new MenuClick(bob.player, stale, CONFIRM, false, false));
        assertEquals(2, turret.level());
        assertEquals(16, t.platform.carried(bob.player, "IRON_INGOT", null), "nothing taken");
    }

    @Test
    void confirmCanBeSwitchedOff() {
        t.edit("config.yml", "  confirm: true\n  # Sound on a successful upgrade", "  confirm: false\n  # Sound on a successful upgrade");
        giveLevel2Price(bob);
        open(bob, "upgrade");
        click(bob, BUY);
        assertEquals(2, turret.level());
    }

    @Test
    void theButtonShowsWhyNot() {
        open(bob, "upgrade");
        var icon = t.platform.iconOf(view(bob).at(BUY).icon());
        assertEquals("GLASS_BOTTLE", icon.material());
        assertTrue(icon.lore().stream().anyMatch(l -> l.contains("can't afford")), icon.lore().toString());
    }

    @Test
    void thePermissionIsNeeded() {
        giveLevel2Price(bob);
        bob.denied.add(UpgradeService.PERM_UPGRADE);
        assertEquals(UpgradeService.Denial.NO_PERMISSION, upgrades().check(bob.player, turret));
    }

    @Test
    void aLevelCanNeedItsOwnPermission() {
        upgrades().setLevel(turret, 4);
        t.platform.putItem(bob.player, 0, "NETHERITE_INGOT", null, 1);
        t.platform.putItem(bob.player, 1, "DIAMOND", null, 8);
        assertEquals(UpgradeService.Denial.LEVEL_PERMISSION, upgrades().check(bob.player, turret));
        bob.with("ironroost.arsenal.turret.upgrade.burst.5");
        assertTrue(upgrades().upgrade(bob.player, turret));
        assertEquals(5, turret.level());
        assertEquals(UpgradeService.Denial.MAX_LEVEL, upgrades().check(bob.player, turret));
        open(bob, "upgrade");
        assertEquals("NETHER_STAR", t.platform.iconOf(view(bob).at(BUY).icon()).material());
        open(bob, "main");
        assertEquals("NETHER_STAR", t.platform.iconOf(view(bob).at(MAIN_UPGRADE).icon()).material());
    }

    @Test
    void freeUpgradesForThoseAllowed() {
        bob.with(UpgradeService.PERM_FREE);
        assertTrue(upgrades().upgrade(bob.player, turret));
        assertEquals(2, turret.level());
    }

    @Test
    void whoMayUpgradeIsASetting() {
        t.edit("config.yml", "can-open-menu: false", "can-open-menu: true");
        Mocks.TestPlayer eve = Mocks.player(t.platform, "Eve");
        t.core.trust().add(turret.owner(), eve.id, "Eve");
        giveLevel2Price(eve);
        assertEquals(UpgradeService.Denial.NOT_OWNER, upgrades().check(eve.player, turret));
        t.edit("config.yml", "who-can-upgrade: OWNER", "who-can-upgrade: MANAGERS");
        assertTrue(upgrades().upgrade(eve.player, turret));
        assertTrue(bob.lastMessage().contains("Eve"), "the owner is told: " + bob.lastMessage());
    }

    @Test
    void upgradesCanBeSwitchedOff() {
        t.edit("config.yml", "upgrade:\n  # Switches upgrades as a whole\n  enabled: true", "upgrade:\n  # Switches upgrades as a whole\n  enabled: false");
        assertEquals(UpgradeService.Denial.DISABLED, upgrades().check(bob.player, turret));
        assertNull(open(bob, "main").at(MAIN_UPGRADE));
    }

    @Test
    void customAmmoCanBePartOfThePrice() {
        t.edit("turrets/burst.yml", "        IRON_INGOT: 16\n", "        IRON_INGOT: 16\n        \"ammo:shell\": 2\n");
        giveLevel2Price(bob);
        t.platform.putItem(bob.player, 2, "IRON_NUGGET", null, 2);
        assertEquals(UpgradeService.Denial.CANT_AFFORD, upgrades().check(bob.player, turret), "plain nuggets aren't shells");
        t.platform.putItem(bob.player, 3, "IRON_NUGGET", "shell", 2);
        assertTrue(upgrades().upgrade(bob.player, turret));
        assertEquals(2, t.platform.carried(bob.player, "IRON_NUGGET", null));
        assertEquals(0, t.platform.carried(bob.player, "IRON_NUGGET", "shell"));
    }

    /** A made-up second kind of price, to show new kinds (money later) plug in. */
    static final class Wallet implements CostKind {
        final Map<UUID, Integer> money = new HashMap<>();

        public String key() { return "coins"; }

        public Cost read(ConfigurationSection cost, List<String> problems, String where) {
            int amount = cost.getInt("coins");
            return new Cost() {
                public boolean canPay(Player p) { return money.getOrDefault(p.getUniqueId(), 0) >= amount; }
                public boolean pay(Player p) {
                    if (!canPay(p)) return false;
                    money.merge(p.getUniqueId(), -amount, Integer::sum);
                    return true;
                }
                public void refund(Player p) { money.merge(p.getUniqueId(), amount, Integer::sum); }
                public List<Component> describe(Player p, Lang lang) { return List.of(Component.text(amount + " coins")); }
            };
        }
    }

    @Test
    void newKindsOfPriceCanBeAdded() {
        Wallet wallet = new Wallet();
        upgrades().registerCostKind(wallet);
        t.edit("turrets/burst.yml", "      items:\n        IRON_INGOT: 16\n", "      coins: 100\n      items:\n        IRON_INGOT: 16\n");
        giveLevel2Price(bob);
        wallet.money.put(bob.id, 50);
        assertEquals(UpgradeService.Denial.CANT_AFFORD, upgrades().check(bob.player, turret));
        wallet.money.put(bob.id, 150);
        open(bob, "upgrade");
        assertTrue(t.platform.iconOf(view(bob).at(BUY).icon()).lore().contains("100 coins"));
        assertTrue(upgrades().upgrade(bob.player, turret));
        assertEquals(50, wallet.money.get(bob.id));
        assertEquals(0, t.platform.carried(bob.player, "IRON_INGOT", null));
    }

    @Test
    void aFailedPartIsRefunded() {
        Wallet wallet = new Wallet();
        upgrades().registerCostKind(wallet);
        // items are read first, then coins; the coins run out between the check and the payment
        t.edit("turrets/burst.yml", "      items:\n        IRON_INGOT: 16\n        REDSTONE: 8\n",
                "      items:\n        IRON_INGOT: 16\n        REDSTONE: 8\n      coins: 100\n");
        giveLevel2Price(bob);
        wallet.money.put(bob.id, 100);
        Cost items = upgrades().costOf(t.burst(), 2).parts().getFirst();
        assertTrue(items.pay(bob.player));
        wallet.money.put(bob.id, 0);
        items.refund(bob.player);
        assertEquals(Map.of("IRON_INGOT", 16, "REDSTONE", 8), t.platform.receivedTotals(bob), "refunds come back");
    }

    @Test
    void badPricesAreReported() {
        t.edit("turrets/burst.yml", "        IRON_INGOT: 16\n", "        IRON_INGOT: 16\n        NOT_AN_ITEM: 3\n");
        t.edit("turrets/burst.yml", "      items:\n        GOLD_INGOT: 12", "      gems: 3\n      items:\n        GOLD_INGOT: 12");
        assertTrue(t.core.problems().stream().anyMatch(p -> p.contains("levels.2.cost.items.NOT_AN_ITEM")), t.core.problems().toString());
        assertTrue(t.core.problems().stream().anyMatch(p -> p.contains("levels.3.cost.gems")), t.core.problems().toString());
    }

    BlockPlaceEvent placeEvent(Mocks.TestPlayer p, ItemStack item, BlockPos pos) {
        Block placed = Mocks.block(pos, Material.LODESTONE);
        return new BlockPlaceEvent(placed, mock(BlockState.class), mock(Block.class), item, p.player, true);
    }

    @Test
    void aPickedUpTurretKeepsItsLevel() {
        upgrades().setLevel(turret, 3);
        bob.received.clear();
        t.core.service().pickUp(bob.player, turret);
        ItemStack item = bob.received.stream().filter(i -> t.platform.typeOf(i) != null).findFirst().orElseThrow();
        assertEquals(3, t.platform.levelOf(item));
        BlockPos other = TestCore.pos(10, 64, 10);
        t.placeBlock(placeEvent(bob, item, other));
        assertEquals(3, t.core.turrets().at(other).level());
    }

    @Test
    void keepingTheLevelCanBeSwitchedOff() {
        t.edit("config.yml", "keep-level-on-pick-up: true", "keep-level-on-pick-up: false");
        upgrades().setLevel(turret, 3);
        bob.received.clear();
        t.core.service().pickUp(bob.player, turret);
        ItemStack item = bob.received.stream().filter(i -> t.platform.typeOf(i) != null).findFirst().orElseThrow();
        assertEquals(1, t.platform.levelOf(item));
    }

    @Test
    void theLevelIsSaved() {
        giveLevel2Price(bob);
        upgrades().upgrade(bob.player, turret);
        t.core.stop();
        assertEquals(2, new TestCore(dir).core.turrets().byId(turret.id()).level());
    }

    @Test
    void healthIsKeptForLater() {
        assertEquals(40, t.burst().stats(1).extra("health", 0));
        assertEquals(150, t.burst().stats(5).extra("health", 0));
        open(bob, "upgrade");
        assertTrue(t.platform.iconOf(view(bob).at(CURRENT).icon()).lore().stream().anyMatch(l -> l.contains("40")));
    }

    @Test
    void givenAndDestroyedTurretsKeepTheirLevelWhenPickedUpOnesDoNot() {
        t.edit("config.yml", "keep-level-on-pick-up: true", "keep-level-on-pick-up: false");
        ItemStack given = t.core.service().newTurretItem(t.burst(), 1, 3, bob.player);
        assertEquals(3, t.core.service().levelOf(given, t.burst()));
        upgrades().setLevel(turret, 3);
        t.platform.drops.clear();
        t.core.health().damage(turret, 10_000, tw.sunlittown.turrets.health.TurretHealth.Cause.values()[0], null);
        assertEquals(3, t.platform.levelOf(t.platform.drops.getFirst().item()), "health.on-destroy.keep-level");
    }

    @Test
    void aPriceThatIsNoListOfPartsIsNeverFree() throws Exception {
        java.nio.file.Path file = dir.resolve("turrets/burst.yml");
        var yaml = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file.toFile());
        yaml.set("levels.2.cost", 150);
        yaml.save(file.toFile());
        List<String> problems = t.core.reload();
        assertTrue(problems.stream().anyMatch(p -> p.contains("levels.2.cost")), problems.toString());
        assertFalse(upgrades().upgrade(bob.player, turret));
        assertEquals(1, turret.level());
    }

    @Test
    void aPriceChangedWhileConfirmingIsShownBeforeItIsPaid() throws Exception {
        t.platform.putItem(bob.player, 0, "IRON_INGOT", null, 64);
        t.platform.putItem(bob.player, 1, "REDSTONE", null, 64);
        open(bob, "upgrade-confirm");
        MenuView stale = view(bob);
        java.nio.file.Path file = dir.resolve("turrets/burst.yml");
        var yaml = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file.toFile());
        yaml.set("levels.2.cost", null);
        yaml.set("levels.2.cost.items.IRON_INGOT", 40);
        yaml.save(file.toFile());
        t.core.reload();
        stale.at(CONFIRM).click(new MenuClick(bob.player, stale, CONFIRM, false, false));
        assertEquals(1, turret.level());
        assertEquals("upgrade-confirm", view(bob).page());
        click(bob, CONFIRM);
        assertEquals(2, turret.level());
        assertEquals(24, t.platform.carried(bob.player, "IRON_INGOT", null));
    }

    @Test
    void aTurretWithoutItsBlockCantBeUpgraded() {
        giveLevel2Price(bob);
        turret.settings().setEnabled(false); // the turret loop doesn't notice the block is gone
        t.platform.blocks.clear();
        assertFalse(upgrades().upgrade(bob.player, turret));
        assertEquals(1, turret.level());
        assertEquals(16, t.platform.carried(bob.player, "IRON_INGOT", null), "nothing taken");
        assertEquals(UpgradeService.Denial.BLOCK_GONE, upgrades().check(bob.player, turret));
    }
}
