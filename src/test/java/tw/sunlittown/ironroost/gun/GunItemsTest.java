package tw.sunlittown.ironroost.gun;

import net.kyori.adventure.text.Component;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.Crafter;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.inventory.FurnaceBurnEvent;
import org.bukkit.event.inventory.PrepareInventoryResultEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MerchantInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** G01: what a gun item carries, how it looks, and that every gun has its own id. */
class GunItemsTest {

    @TempDir
    Path dir;

    /** Item data in a map, as the item's persistent data keeps it on a server. */
    static final class MapStore implements GunItemData.Store {
        final Map<String, Object> values = new HashMap<>();
        public String getString(String key) { return values.get(key) instanceof String s ? s : null; }
        public Integer getInt(String key) { return values.get(key) instanceof Integer i ? i : null; }
        public void setString(String key, String value) { values.put(key, value); }
        public void setInt(String key, int value) { values.put(key, value); }
    }

    // ------------------------------------------------------------------ item data

    @Test
    void aGunItemKeepsEveryValue() {
        GunStack s = new GunStack("rifle", UUID.randomUUID(), 17, "light", FireMode.AUTO, 3);
        MapStore store = new MapStore();
        GunItemData.write(store, s);
        GunItemData.Read r = GunItemData.read(store);
        assertEquals(s, r.stack());
        assertFalse(r.repaired());
        assertEquals(Set.of("gun_format", "gun_type", "gun_id", "gun_magazine", "gun_ammo", "gun_mode", "gun_durability"),
                store.values.keySet(), "the keys are fixed: changing one turns every gun back into its base item");
    }

    @Test
    void anItemWithoutAGunTypeIsNoGun() {
        assertNull(GunItemData.read(new MapStore()));
        MapStore blank = new MapStore();
        blank.setString(GunItemData.TYPE, " ");
        assertNull(GunItemData.read(blank));
    }

    @Test
    void brokenValuesAreRepaired() {
        MapStore store = new MapStore();
        store.setString(GunItemData.TYPE, "rifle");
        store.setString(GunItemData.ID, "not-a-uuid");
        store.setInt(GunItemData.MAGAZINE, -5);
        store.setString(GunItemData.MODE, "warp");
        GunItemData.Read r = GunItemData.read(store);
        assertTrue(r.repaired(), "the id was broken: the item must be written again with the new one");
        assertNotNull(r.stack().gunId());
        assertEquals(0, r.stack().magazine(), "never more rounds than the item said");
        assertEquals(FireMode.SEMI, r.stack().mode());
        assertEquals("", r.stack().ammoId());
    }

    // ------------------------------------------------------------------ the look (plan 6.6)

    private static ItemMeta meta(CustomModelDataComponent cmd) {
        ItemMeta meta = mock(ItemMeta.class);
        when(meta.getCustomModelDataComponent()).thenReturn(cmd);
        return meta;
    }

    @Test
    void customModelDataModeWritesTheModelString() {
        CustomModelDataComponent cmd = mock(CustomModelDataComponent.class);
        ItemMeta meta = meta(cmd);
        BukkitGunPort.decorate(meta, new GunLook(Component.text("Rifle"), List.of(Component.text("lore")), "FEATHER", "rifle",
                ModelMode.CUSTOM_MODEL_DATA));
        verify(meta).displayName(Component.text("Rifle"));
        verify(meta).lore(List.of(Component.text("lore")));
        verify(meta).setMaxStackSize(1);
        verify(cmd).setStrings(List.of("ironroost:rifle"));
        verify(meta).setCustomModelDataComponent(cmd);
        verify(meta, never()).setItemModel(any());
    }

    @Test
    void itemModelModeWritesTheItemModel() {
        CustomModelDataComponent cmd = mock(CustomModelDataComponent.class);
        ItemMeta meta = meta(cmd);
        BukkitGunPort.decorate(meta, new GunLook(Component.text("Rifle"), List.of(), "FEATHER", "rifle", ModelMode.ITEM_MODEL));
        verify(meta).setItemModel(new NamespacedKey("ironroost", "gun/rifle"));
        verifyNoInteractions(cmd);
    }

    @Test
    void noModelLeavesTheBaseItemAsItIs() {
        CustomModelDataComponent cmd = mock(CustomModelDataComponent.class);
        ItemMeta meta = meta(cmd);
        BukkitGunPort.decorate(meta, new GunLook(Component.text("Rifle"), List.of(), "FEATHER", "", ModelMode.ITEM_MODEL));
        verify(meta, never()).setItemModel(any());
        verify(meta, never()).setCustomModelDataComponent(any());
    }

    @Test
    void theLookFollowsTheGunFileAndConfig() throws Exception {
        GunWorld w = new GunWorld(dir);
        GunLook look = w.guns().look(w.type("rifle"));
        assertEquals("Assault Rifle", tw.sunlittown.turrets.config.Lang.plain(look.name()));
        assertEquals("FEATHER", look.material());
        assertEquals("rifle", look.model());
        assertEquals(ModelMode.CUSTOM_MODEL_DATA, look.modelMode(), "the default works without the pack");
        Path config = dir.resolve("config.yml");
        java.nio.file.Files.writeString(config, java.nio.file.Files.readString(config)
                .replace("model-mode: custom-model-data", "model-mode: item-model"));
        w.core.turrets().reload();
        assertEquals(ModelMode.ITEM_MODEL, w.guns().look(w.type("rifle")).modelMode());
    }

    // ------------------------------------------------------------------ giving and identity

    @Test
    void giveMakesSeparateGunsWithFullMagazines() {
        GunWorld w = new GunWorld(dir);
        var admin = Mocks.admin(w.platform, "Op");
        var ann = w.join("Ann");
        new GunCommand(w.guns()).onCommand(admin.player, null, "ir gun", new String[] {"give", "Ann", "rifle", "3"});
        List<ItemStack> got = w.port().given.get(ann.id);
        assertEquals(3, got.size());
        Set<UUID> ids = new HashSet<>();
        for (ItemStack i : got) {
            GunStack s = w.port().data.get(i);
            assertEquals(30, s.magazine());
            assertEquals("light", s.ammoId());
            assertEquals(FireMode.AUTO, s.mode());
            ids.add(s.gunId());
        }
        assertEquals(3, ids.size(), "each gun its own id, so its own magazine");
        assertTrue(admin.lastMessage().contains("Gave 3"), admin.lastMessage());
        assertTrue(ann.lastMessage().contains("You got 3"), ann.lastMessage());
    }

    @Test
    void giveChecksWhatItIsGiven() {
        GunWorld w = new GunWorld(dir);
        var admin = Mocks.admin(w.platform, "Op");
        var bob = w.join("Bob");
        GunCommand cmd = new GunCommand(w.guns());
        cmd.onCommand(bob.player, null, "ir gun", new String[] {"give", "Bob", "rifle"});
        assertNull(w.port().given.get(bob.id), "players can't give themselves guns");
        cmd.onCommand(admin.player, null, "ir gun", new String[] {"give", "Bob", "bazooka"});
        assertTrue(admin.lastMessage().contains("There is no gun 'bazooka'. Guns: pistol, rifle"), admin.lastMessage());
        cmd.onCommand(admin.player, null, "ir gun", new String[] {"give", "Bob", "rifle", "65"});
        assertTrue(admin.lastMessage().contains("not an amount from 1 to 64"), admin.lastMessage());
        cmd.onCommand(admin.player, null, "ir gun", new String[] {"give", "Nobody", "rifle"});
        assertTrue(admin.lastMessage().contains("Nobody is not online"), admin.lastMessage());
        cmd.onCommand(bob.player, null, "ir gun", new String[] {"list"});
        assertTrue(bob.messages.stream().anyMatch(m -> m.contains("rifle: Assault Rifle (magazine 30, ammo light, energy)")), bob.messages.toString());
        assertEquals(List.of("pistol", "rifle"), cmd.onTabComplete(admin.player, new String[] {"give", "Bob", ""}));
    }

    @Test
    void aCopiedGunGetsItsOwnIdWhenTakenInHand() {
        GunWorld w = new GunWorld(dir);
        var ann = w.join("Ann");
        ItemStack original = w.hold(ann, "rifle", 0);
        GunStack first = w.inSlot(ann, 0);
        // a copy with the same data in slot 1 (a creative middle-click, a duplication bug)
        w.port().put(ann.player, 1, w.port().item(first));
        w.port().select(ann.player, 1);
        w.guns().slotChanged(ann.player, 1);
        GunStack copy = w.inSlot(ann, 1);
        assertNotEquals(first.gunId(), copy.gunId(), "the copy got a new id");
        assertEquals(first.gunId(), w.port().data.get(original).gunId(), "the original keeps its id");
        assertEquals(first.magazine(), copy.magazine());
        // moving one gun between slots is no copy
        w.port().put(ann.player, 1, null);
        w.port().put(ann.player, 5, original);
        w.port().put(ann.player, 0, null);
        w.port().select(ann.player, 5);
        w.guns().slotChanged(ann.player, 5);
        assertEquals(first.gunId(), w.inSlot(ann, 5).gunId());
    }

    @Test
    void aGunInAnotherPlayersHandWithTheSameIdIsACopy() {
        GunWorld w = new GunWorld(dir);
        var ann = w.join("Ann");
        var bob = w.join("Bob");
        w.hold(ann, "rifle", 0);
        GunStack anns = w.inSlot(ann, 0);
        w.port().put(bob.player, 0, w.port().item(anns));
        w.guns().slotChanged(bob.player, 0);
        assertNotEquals(anns.gunId(), w.inSlot(bob, 0).gunId());
        assertEquals(anns.gunId(), w.inSlot(ann, 0).gunId());
    }

    @Test
    void theCreativeCopyGetsANewIdAtOnce() {
        GunWorld w = new GunWorld(dir);
        var ann = w.join("Ann");
        ItemStack held = w.hold(ann, "rifle", 0);
        GunStack s = w.inSlot(ann, 0);
        ItemStack cursor = w.port().item(s);
        assertTrue(w.guns().creativeItem(ann.player, cursor));
        assertNotEquals(s.gunId(), w.port().data.get(cursor).gunId());
        assertEquals(s.gunId(), w.port().data.get(held).gunId());
        assertFalse(w.guns().creativeItem(ann.player, w.port().plainItem("dirt")));
    }
}
