package tw.sunlittown.ironroost.gun;

import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.ammo.AmmoBags;
import tw.sunlittown.ironroost.ammo.AmmoCatalog;
import tw.sunlittown.turrets.ammo.AmmoBagItems;
import tw.sunlittown.turrets.listener.AmmoBagListener;
import tw.sunlittown.turrets.testkit.FakePlatform;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** The ammo bag and the ammo crate: what fits, clicking ammo in and out, and guns reloading from them. */
class AmmoBagTest {

    @TempDir
    Path dir;

    private ReloadWorld r;
    private FakePlatform platform;
    private AmmoBagItems bags;
    private AmmoCatalog catalog;
    private Player ann;

    @BeforeEach
    void start() {
        r = new ReloadWorld(dir);
        platform = r.w.platform;
        bags = r.w.core.turrets().ammo().bags();
        catalog = r.w.core.turrets().ammo().catalog();
        ann = r.ann.player;
    }

    private ItemStack newBag(String id) {
        return r.w.core.turrets().ammo().make(catalog.sellable(id), 1, null);
    }

    private ItemStack ammo(String kind, int amount) {
        return platform.ammo(catalog.get(kind), amount);
    }

    private ItemStack filled(String id, Object... kindsAndAmounts) {
        ItemStack bag = newBag(id);
        for (int i = 0; i < kindsAndAmounts.length; i += 2) {
            int n = (int) kindsAndAmounts[i + 1];
            AmmoBagItems.Moved m = bags.put(bag, ammo((String) kindsAndAmounts[i], n));
            assertEquals(n, m.items());
            bag = m.bag();
        }
        return bag;
    }

    private Map<String, Integer> holds(ItemStack bag) {
        return platform.bag(bag).holds();
    }

    private Map<String, Integer> holds(int slot) {
        return holds(platform.item(ann, slot));
    }

    // ------------------------------------------------------------------ what fits

    @Test
    void eachKindTakesItsOwnRoomAndAFullBagTakesNoMore() {
        Map<String, Integer> inABag = Map.of("pistol-round", 640, "rifle-round", 320, "shotgun-shell", 160,
                "energy-cell", 160, "light-shell", 64, "rocket", 16);
        inABag.forEach((kind, most) -> {
            assertEquals(most, bags.put(newBag("ammo-bag"), ammo(kind, 5000)).items(), kind);
            assertEquals(most * 3, bags.put(newBag("ammo-crate"), ammo(kind, 5000)).items(), kind + " in the crate");
        });
        assertEquals(0, bags.put(newBag("ammo-bag"), ammo("heavy-shell", 1)).items(), "heavy shells don't go in");

        ItemStack mixed = filled("ammo-bag", "rifle-round", 300, "pistol-round", 30);
        assertEquals(10, bags.put(mixed, ammo("pistol-round", 64)).items(), "10 of 640 left");
        assertEquals(2, bags.put(mixed, ammo("shotgun-shell", 64)).items(), "2 shells of 4 each");
        assertEquals(0, bags.put(mixed, ammo("rocket", 1)).items());
    }

    @Test
    void onlyRealAmmoGoesIn() {
        assertEquals(0, bags.put(newBag("ammo-bag"), platform.plain("GOLD_NUGGET", 5)).items(), "an ordinary item");
        assertEquals(0, bags.put(newBag("ammo-bag"), newBag("ammo-bag")).items(), "no bag in a bag");
        assertEquals(0, bags.put(newBag("ammo-crate"), platform.ammo(catalog.box(), 1)).items(), "not the infinite box");
    }

    @Test
    void theBarNameAndDescriptionTellWhatIsInside() {
        ItemStack empty = newBag("ammo-bag");
        assertEquals(0, platform.barLengths.get(empty));
        assertEquals("Ammo Bag (0/640)", platform.itemTexts.get(empty).getFirst());
        assertTrue(platform.itemTexts.get(empty).contains("Empty"));

        ItemStack half = filled("ammo-bag", "rifle-round", 150, "pistol-round", 20);
        assertEquals(32, platform.barLengths.get(half), "half of a bundle's 64");
        List<String> text = platform.itemTexts.get(half);
        assertEquals("Ammo Bag (320/640)", text.getFirst());
        assertTrue(text.stream().anyMatch(s -> s.endsWith(": 150")) && text.stream().anyMatch(s -> s.endsWith(": 20")), text.toString());

        assertEquals(1, platform.barLengths.get(filled("ammo-bag", "pistol-round", 1)), "never empty with something in it");
        assertEquals(63, platform.barLengths.get(filled("ammo-bag", "pistol-round", 639)), "never full with room left");
        assertEquals(64, platform.barLengths.get(filled("ammo-bag", "pistol-round", 640)));
    }

    @Test
    void takingOutGivesStacksOfTheKindPutInLast() {
        ItemStack bag = filled("ammo-bag", "pistol-round", 10, "rifle-round", 100, "pistol-round", 60);
        List<String> out = new ArrayList<>();
        for (AmmoBagItems.Taken t = bags.takeOut(bag); t != null; t = bags.takeOut(t.bag())) {
            var s = platform.describe(t.out());
            out.add(s.ammoId() + " " + s.amount());
            bag = t.bag();
        }
        assertEquals(List.of("pistol-round 64", "pistol-round 6", "rifle-round 64", "rifle-round 36"), out);
        assertEquals(Map.of(), holds(bag));
    }

    // ------------------------------------------------------------------ reloading

    @Test
    void aGunReloadsFromABagAnywhereOnThePlayer() {
        for (int slot : new int[] {8, 20, 40}) {
            r.hold("rifle");
            r.setItemMagazine(5);
            platform.setItem(ann, slot, filled("ammo-bag", "rifle-round", 100, "pistol-round", 7));
            r.reloadKey();
            r.ticks(120);
            assertEquals(30, r.memory().magazine(), "slot " + slot);
            assertEquals(Map.of("rifle-round", 75, "pistol-round", 7), holds(slot));
            platform.takeSlot(ann, slot, 1);
        }
    }

    @Test
    void looseAmmoIsUsedFirstThenTheBags() {
        r.hold("rifle");
        r.setItemMagazine(0);
        r.ammo("rifle-round", 12);
        platform.setItem(ann, 20, filled("ammo-bag", "rifle-round", 10));
        platform.setItem(ann, 21, filled("ammo-crate", "rifle-round", 50));
        assertEquals(72, r.w.guns().reloading().pouch().count(ann, catalog.get("rifle-round")));
        r.reloadKey();
        r.ticks(120);
        assertEquals(30, r.memory().magazine());
        assertEquals(0, platform.carried(ann, "GOLD_NUGGET", "rifle-round"));
        assertEquals(Map.of(), holds(20));
        assertEquals(Map.of("rifle-round", 42), holds(21));
    }

    @Test
    void aShotgunTakesOneShellAtATime() {
        r.hold("shotgun");
        r.setItemMagazine(4);
        platform.setItem(ann, 20, filled("ammo-bag", "shotgun-shell", 2));
        r.reloadKey();
        r.ticks(60);
        assertEquals(6, r.memory().magazine());
        assertEquals(Map.of(), holds(20));
        assertFalse(r.holder().reloading(), "it ends when the bag is empty");
    }

    @Test
    void turretsAndDronesTakeNothingOutOfABag() {
        platform.setItem(ann, 20, filled("ammo-bag", "rifle-round", 100));
        assertEquals(0, platform.count(ann, tw.sunlittown.turrets.platform.PlayerItems.ItemMatch.of(catalog.get("rifle-round"))));
    }

    // ------------------------------------------------------------------ clicking

    /** An ammo stack whose copy with another amount can be told apart. */
    private ItemStack stack(String kind, int amount) {
        ItemStack item = ammo(kind, amount);
        ItemStack copy = mock(ItemStack.class);
        when(item.clone()).thenReturn(copy);
        doAnswer(a -> when(copy.getAmount()).thenReturn(a.getArgument(0))).when(copy).setAmount(org.mockito.ArgumentMatchers.anyInt());
        return item;
    }

    @Test
    void ammoGoesInBothWaysAndWhatDoesNotFitStays() {
        AmmoBagItems.Clicked ammoOnBag = bags.click(true, newBag("ammo-bag"), stack("rocket", 40), true);
        assertEquals(Map.of("rocket", 16), holds(ammoOnBag.slot()));
        assertEquals(24, ammoOnBag.cursor().getAmount());

        AmmoBagItems.Clicked bagOnAmmo = bags.click(true, stack("rocket", 5), newBag("ammo-bag"), true);
        assertNull(bagOnAmmo.slot());
        assertEquals(Map.of("rocket", 5), holds(bagOnAmmo.cursor()));
    }

    @Test
    void aRightClickTakesAStackOut() {
        AmmoBagItems.Clicked onBag = bags.click(false, filled("ammo-bag", "rifle-round", 100), null, true);
        assertEquals(64, platform.describe(onBag.cursor()).amount());
        assertEquals(Map.of("rifle-round", 36), holds(onBag.slot()));

        AmmoBagItems.Clicked withBag = bags.click(false, null, filled("ammo-bag", "rifle-round", 10), true);
        assertEquals("rifle-round", platform.describe(withBag.slot()).ammoId());
        assertEquals(Map.of(), holds(withBag.cursor()));
    }

    @Test
    void theGameNeverTreatsABagAsItsOwnBundle() {
        ItemStack bag = filled("ammo-bag", "rifle-round", 10);
        ItemStack dirt = platform.plain("DIRT", 5);
        assertFalse(bags.click(true, bag, dirt, true).changed(), "nothing else goes in");
        assertFalse(bags.click(true, dirt, bag, true).changed());
        assertFalse(bags.click(true, bag, newBag("ammo-crate"), true).changed(), "no bag in a bag");
        assertFalse(bags.click(false, newBag("ammo-bag"), null, true).changed(), "an empty bag");
        assertFalse(bags.click(false, null, bag, false).changed(), "not into a crafting grid");
        assertFalse(bags.click(true, ammo("rifle-round", 5), newBag("ammo-bag"), false).changed(), "nor out of one");
        assertNull(bags.click(true, bag, null, true), "picking the bag up is left to the game");
        assertNull(bags.click(true, null, bag, true), "so is putting it down");
        assertNull(bags.click(false, dirt, bag, true), "and swapping");
        assertNull(bags.click(true, dirt, dirt, true), "and everything without a bag");
    }

    @Test
    void standInsNeverStayAnItem() {
        ItemStack fake = platform.plain("GOLD_NUGGET", 5);
        platform.standIns.add(fake);
        InventoryClickEvent click = mock(InventoryClickEvent.class);
        when(click.getWhoClicked()).thenReturn(ann);
        when(click.getCurrentItem()).thenReturn(fake);
        ItemSpawnEvent spawn = mock(ItemSpawnEvent.class, RETURNS_DEEP_STUBS);
        when(spawn.getEntity().getItemStack()).thenReturn(fake);
        AmmoBagListener listener = new AmmoBagListener(platform, bags);
        listener.onClick(click);
        verify(click).setCancelled(true);
        verify(click).setCurrentItem(null);
        listener.onSpawn(spawn);
        verify(spawn).setCancelled(true);

        // a drag over one slot: the server put the stand-ins down by itself
        ItemStack[] slot = {fake};
        ItemStack[] cursor = {filled("ammo-bag", "rifle-round", 100)};
        Player p = mock(Player.class, RETURNS_DEEP_STUBS);
        when(p.getInventory().getItem(20)).thenAnswer(a -> slot[0]);
        when(p.getItemOnCursor()).thenAnswer(a -> cursor[0]);
        doAnswer(a -> slot[0] = a.getArgument(1)).when(p.getInventory()).setItem(org.mockito.ArgumentMatchers.eq(20), any());
        doAnswer(a -> cursor[0] = a.getArgument(0)).when(p).setItemOnCursor(any());
        var change = mock(io.papermc.paper.event.player.PlayerInventorySlotChangeEvent.class);
        when(change.getPlayer()).thenReturn(p);
        when(change.getSlot()).thenReturn(20);
        when(change.getNewItemStack()).thenReturn(fake);
        listener.onSlot(change);
        platform.runNextTick();
        assertEquals(64, platform.describe(slot[0]).amount(), "changed for the ammo they stood for");
        assertEquals(Map.of("rifle-round", 36), holds(cursor[0]));
    }

    @Test
    void inTheCreativeInventoryTheAmmoTheClientPutInCounts() {
        ItemStack bag = filled("ammo-bag", "rifle-round", 10);
        platform.inBundles.put(bag, List.of(ammo("pistol-round", 30), platform.plain("DIRT", 1)));
        InventoryCreativeEvent e = mock(InventoryCreativeEvent.class);
        when(e.getWhoClicked()).thenReturn(ann);
        when(e.getCursor()).thenReturn(bag);
        ItemStack[] now = new ItemStack[1];
        doAnswer(a -> now[0] = a.getArgument(0)).when(e).setCursor(any());
        new AmmoBagListener(platform, bags).onClick(e);
        assertEquals(Map.of("rifle-round", 10, "pistol-round", 30), holds(now[0]));
    }

    @Test
    void aRightClickInTheHandDoesNotEmptyIt() {
        PlayerInteractEvent e = mock(PlayerInteractEvent.class);
        when(e.getAction()).thenReturn(org.bukkit.event.block.Action.RIGHT_CLICK_AIR);
        ItemStack bag = newBag("ammo-bag");
        when(e.getItem()).thenReturn(bag);
        new AmmoBagListener(platform, bags).onInteract(e);
        verify(e).setUseItemInHand(Event.Result.DENY);
    }

    // ------------------------------------------------------------------ shop, files

    @Test
    void theShopSellsBothAndGiveKnowsThem() {
        var offers = r.w.guns().shop().ammo();
        assertTrue(offers.containsKey("ammo-bag") && offers.containsKey("ammo-crate"), offers.keySet().toString());
        assertTrue(catalog.sellableCodes().containsAll(List.of("ammo-bag", "ammo-crate", "infinite-box", "rocket")));
        r.w.guns().reloading().pouch().give(ann, catalog.sellable("ammo-crate"), 2);
        assertEquals(2, r.ann.received.stream().filter(i -> platform.bag(i) != null).count(), "two items, not a stack");
    }

    @Test
    void mistakesInTheFileAreReported() throws Exception {
        var file = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(dir.resolve("ammo.yml").toFile());
        List<String> problems = new ArrayList<>();
        AmmoBags fine = AmmoCatalog.read(file, m -> true, problems).bags();
        assertEquals(List.of(), problems);
        assertEquals(640, fine.get("ammo-bag").capacity());
        assertEquals(1920, fine.get("ammo-crate").capacity());

        file.set("ammo-bags.types.ammo-bag.capacity", 0);
        file.set("ammo-bags.types.ammo-crate.material", "CHEST");
        file.set("ammo-bags.types.rocket.capacity", 5);
        file.set("ammo-bags.space.rocket", -1);
        AmmoBags read = AmmoCatalog.read(file, m -> true, problems).bags();
        assertEquals(4, problems.size(), problems.toString());
        assertEquals("BUNDLE", read.get("ammo-crate").item().material());
        assertNull(read.get("rocket"), "an ammo kind's code");
        assertFalse(read.space().containsKey("rocket"));
    }
}
