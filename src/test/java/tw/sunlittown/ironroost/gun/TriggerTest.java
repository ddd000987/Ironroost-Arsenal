package tw.sunlittown.ironroost.gun;

import org.bukkit.GameMode;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Item;
import org.bukkit.event.Event;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * The keys a gun reads, the situations that deny an action (WeaponMechanics' circumstances), and the
 * events the listener turns into keys.
 */
class TriggerTest {

    @TempDir
    Path dir;

    GunWorld w;
    Mocks.TestPlayer ann;
    final List<GunUse> uses = new ArrayList<>();

    @BeforeEach
    void setUp() {
        w = new GunWorld(dir);
        for (GunAction a : List.of(GunAction.SHOOT, GunAction.SCOPE, GunAction.RELOAD, GunAction.SWITCH_AMMO)) {
            w.guns().keys().handle(a, uses::add);
        }
        ann = w.join("Ann");
    }

    private List<GunAction> actions() {
        return uses.stream().map(GunUse::action).toList();
    }

    private PlayerInteractEvent click(Action action, EquipmentSlot hand) {
        Block block = action == Action.RIGHT_CLICK_BLOCK || action == Action.LEFT_CLICK_BLOCK ? mock(Block.class) : null;
        return new PlayerInteractEvent(ann.player, action, null, block, block == null ? null : BlockFace.UP, hand);
    }

    @Test
    void eachKeyStartsItsAction() {
        w.hold(ann, "rifle", 0);
        assertTrue(w.guns().keys().input(ann.player, GunTrigger.Key.RIGHT_CLICK).handled());
        w.tick();
        assertTrue(w.guns().keys().input(ann.player, GunTrigger.Key.LEFT_CLICK).handled());
        w.tick();
        assertEquals(List.of(GunAction.SHOOT, GunAction.SCOPE), actions());
        GunUse shot = uses.getFirst();
        assertEquals("rifle", shot.type().id());
        assertEquals(0, shot.slot());
        assertEquals(30, shot.stack().magazine());
        assertSame(w.guns().holder(ann.player), shot.holder());
    }

    @Test
    void withoutAGunEveryKeyIsLeftAlone() {
        for (GunTrigger.Key k : GunTrigger.Key.values()) {
            assertEquals(GunsCore.Input.PASS, w.guns().keys().input(ann.player, k));
        }
        w.port().put(ann.player, 0, w.port().plainItem("stick"));
        assertEquals(GunsCore.Input.PASS, w.guns().keys().input(ann.player, GunTrigger.Key.RIGHT_CLICK));
        assertTrue(uses.isEmpty());
    }

    @Test
    void aKeyWithNoActionIsLeftAlone() {
        w.hold(ann, "sidearm", 0);
        assertEquals(GunsCore.Input.PASS, w.guns().keys().input(ann.player, GunTrigger.Key.LEFT_CLICK), "the pistol has no scope");
        assertEquals(GunsCore.Input.PASS, w.guns().keys().input(ann.player, GunTrigger.Key.SWAP_HANDS), "one mode, one ammo kind");
    }

    @Test
    void onePressReportedTwiceInATickCountsOnce() {
        w.hold(ann, "rifle", 0);
        w.guns().keys().input(ann.player, GunTrigger.Key.LEFT_CLICK);
        assertTrue(w.guns().keys().input(ann.player, GunTrigger.Key.LEFT_CLICK).handled(), "still taken, so nothing else happens");
        assertEquals(List.of(GunAction.SCOPE), actions());
        w.tick();
        w.guns().keys().input(ann.player, GunTrigger.Key.LEFT_CLICK);
        assertEquals(List.of(GunAction.SCOPE, GunAction.SCOPE), actions());
    }

    @Test
    void denyWhenStopsShootingOnly() {
        w.hold(ann, "rifle", 0);
        when(ann.player.isSprinting()).thenReturn(true);
        assertTrue(w.guns().keys().input(ann.player, GunTrigger.Key.RIGHT_CLICK).handled(), "the key is still the gun's");
        assertTrue(actions().isEmpty(), "no shot while sprinting");
        w.guns().keys().input(ann.player, GunTrigger.Key.LEFT_CLICK);
        assertEquals(List.of(GunAction.SCOPE), actions(), "scoping has its own list");
        when(ann.player.isSprinting()).thenReturn(false);
        when(ann.player.isSwimming()).thenReturn(true);
        w.tick();
        w.guns().keys().input(ann.player, GunTrigger.Key.RIGHT_CLICK);
        assertEquals(List.of(GunAction.SCOPE), actions(), "no shot while swimming");
        when(ann.player.isSwimming()).thenReturn(false);
        w.tick();
        w.guns().keys().input(ann.player, GunTrigger.Key.RIGHT_CLICK);
        assertEquals(List.of(GunAction.SCOPE, GunAction.SHOOT), actions());
    }

    @Test
    void onlyWhenNeedsEverySituation() {
        GunWorld.write(dir, "sniper.yml", "shoot:\n  only-when: [sneaking]\n");
        w.core.turrets().reload();
        w.hold(ann, "sniper", 2);
        w.guns().keys().input(ann.player, GunTrigger.Key.RIGHT_CLICK);
        assertTrue(actions().isEmpty());
        ann.sneaking = true;
        w.tick();
        w.guns().keys().input(ann.player, GunTrigger.Key.RIGHT_CLICK);
        assertEquals(List.of(GunAction.SHOOT), actions());
    }

    @Test
    void movementGivesStandingWalkingAndMidair() {
        w.hold(ann, "rifle", 0);
        GunHolder h = w.guns().holder(ann.player);
        for (int i = 0; i < 5; i++) {
            w.tick();
        }
        assertTrue(h.situations(ann.player, null).contains(GunSituation.STANDING), "still for more than 3 ticks");
        w.port().motion.put(ann.id, new Motion(1, 64, 0, false, false));
        w.tick();
        assertEquals(Set.of(GunSituation.WALKING), h.situations(ann.player, null));
        w.port().motion.put(ann.id, new Motion(2, 65, 0, false, true));
        w.tick();
        assertEquals(Set.of(GunSituation.IN_MIDAIR), h.situations(ann.player, null));
        w.port().motion.put(ann.id, new Motion(3, 63, 0, true, false));
        w.tick();
        assertEquals(Set.of(GunSituation.SWIMMING), h.situations(ann.player, null), "swimming wins over the rest");
        assertTrue(h.situations(ann.player, w.inSlot(ann, 0).withMagazine(0)).contains(GunSituation.AMMO_EMPTY));
    }

    @Test
    void withoutPermissionTheGunDoesNothingAndSaysSoOnceASecond() {
        w.hold(ann, "rifle", 0);
        ann.denied.add("ironroost.arsenal.gun.type.rifle");
        assertTrue(w.guns().keys().input(ann.player, GunTrigger.Key.RIGHT_CLICK).handled());
        w.tick();
        w.guns().keys().input(ann.player, GunTrigger.Key.RIGHT_CLICK);
        assertTrue(actions().isEmpty());
        assertEquals(1, ann.messages.stream().filter(m -> m.contains("have permission to use Assault Rifle")).count(), ann.messages.toString());
        w.ticks(20);
        w.guns().keys().input(ann.player, GunTrigger.Key.RIGHT_CLICK);
        assertEquals(2, ann.messages.stream().filter(m -> m.contains("have permission to use")).count());
        ann.denied.clear();
        ann.permissions.remove("ironroost.arsenal.gun.use");
        w.tick();
        w.guns().keys().input(ann.player, GunTrigger.Key.RIGHT_CLICK);
        assertTrue(actions().isEmpty(), "ironroost.arsenal.gun.use is needed for every gun");
    }

    @Test
    void spectatorsAndSwitchedOffGunsLeaveKeysAlone() throws Exception {
        w.hold(ann, "rifle", 0);
        ann.gameMode = GameMode.SPECTATOR;
        assertEquals(GunsCore.Input.PASS, w.guns().keys().input(ann.player, GunTrigger.Key.RIGHT_CLICK));
        ann.gameMode = GameMode.SURVIVAL;
        Path config = dir.resolve("config.yml");
        String text = java.nio.file.Files.readString(config);
        java.nio.file.Files.writeString(config, text.replaceFirst("guns:\\n(\\s+#.*\\n)*  enabled: true", "guns:\n  enabled: false"));
        w.core.turrets().reload();
        assertFalse(w.guns().settings().enabled());
        w.tick();
        assertEquals(GunsCore.Input.PASS, w.guns().keys().input(ann.player, GunTrigger.Key.RIGHT_CLICK));
        assertTrue(actions().isEmpty());
    }

    // ------------------------------------------------------------------ the drop key

    private PlayerDropItemEvent drop(ItemStack stack) {
        Item entity = mock(Item.class);
        when(entity.getItemStack()).thenReturn(stack);
        return new PlayerDropItemEvent(ann.player, entity);
    }

    @Test
    void theDropKeyReloadsAndKeepsTheGun() {
        ItemStack gun = w.hold(ann, "rifle", 0);
        PlayerDropItemEvent e = drop(gun);
        new GunListener(w.guns()).onDrop(e);
        assertTrue(e.isCancelled(), "the gun is not thrown");
        assertTrue(actions().isEmpty(), "the reload waits until the server put the gun back");
        assertTrue(w.guns().keys().input(ann.player, GunTrigger.Key.LEFT_CLICK).handled(), "the swing after a drop is no scope");
        w.tick();
        assertEquals(List.of(GunAction.RELOAD), actions());
    }

    @Test
    void aDropFromTheInventoryScreenReallyDropsWithTheNewestMagazine() {
        ItemStack gun = w.hold(ann, "rifle", 0);
        GunHolder h = w.guns().holder(ann.player);
        h.remember(h.current().withMagazine(7), true); // seven rounds left, not yet on the item
        w.guns().keys().inventoryClicked(ann.player);
        PlayerDropItemEvent e = drop(gun);
        new GunListener(w.guns()).onDrop(e);
        assertFalse(e.isCancelled());
        assertEquals(7, w.port().data.get(gun).magazine(), "the dropped item carries what was left");
        assertFalse(h.holding());
        w.tick();
        assertTrue(actions().isEmpty());
    }

    @Test
    void aGunWithNothingOnTheDropKeyDrops() {
        GunWorld.write(dir, "flare.yml", "reload:\n  trigger: none\n");
        w.core.turrets().reload();
        ItemStack gun = w.hold(ann, "flare", 0);
        PlayerDropItemEvent e = drop(gun);
        new GunListener(w.guns()).onDrop(e);
        assertFalse(e.isCancelled());
    }

    // ------------------------------------------------------------------ the listener

    @Test
    void theListenerCancelsWhatTheGunTook() {
        w.hold(ann, "rifle", 0);
        GunListener l = new GunListener(w.guns());
        PlayerInteractEvent air = click(Action.RIGHT_CLICK_AIR, EquipmentSlot.HAND);
        l.onInteract(air);
        assertEquals(Event.Result.DENY, air.useItemInHand());
        PlayerInteractEvent off = click(Action.RIGHT_CLICK_AIR, EquipmentSlot.OFF_HAND);
        l.onInteract(off);
        assertEquals(Event.Result.DENY, off.useItemInHand(), "the off hand item is not used while a gun is in the main hand");
        assertEquals(List.of(GunAction.SHOOT), actions(), "only the main hand's event is a press");
        BlockBreakEvent br = new BlockBreakEvent(mock(Block.class), ann.player);
        l.onBreak(br);
        assertTrue(br.isCancelled(), "a gun breaks no blocks");
    }

    @Test
    void blockInteractionsCanStayOn() {
        GunWorld.write(dir, "carbine.yml", "cancel:\n  block-interactions: false\n  break-blocks: false\n");
        w.core.turrets().reload();
        w.hold(ann, "carbine", 0);
        GunListener l = new GunListener(w.guns());
        PlayerInteractEvent door = click(Action.RIGHT_CLICK_BLOCK, EquipmentSlot.HAND);
        l.onInteract(door);
        assertEquals(Event.Result.DENY, door.useItemInHand());
        assertNotEquals(Event.Result.DENY, door.useInteractedBlock(), "the door still opens");
        BlockBreakEvent br = new BlockBreakEvent(mock(Block.class), ann.player);
        l.onBreak(br);
        assertFalse(br.isCancelled());
    }

    @Test
    void aPlainItemIsLeftToTheServer() {
        w.port().put(ann.player, 0, w.port().plainItem("stick"));
        GunListener l = new GunListener(w.guns());
        PlayerInteractEvent e = click(Action.RIGHT_CLICK_AIR, EquipmentSlot.HAND);
        l.onInteract(e);
        assertNotEquals(Event.Result.DENY, e.useItemInHand());
    }

    @Test
    void leavingAndDyingWriteTheMagazineBack() {
        ItemStack gun = w.hold(ann, "rifle", 0);
        GunHolder h = w.guns().holder(ann.player);
        h.remember(h.current().withMagazine(11), true);
        w.guns().hands().died(ann.player, new ArrayList<>(List.of(gun)));
        assertEquals(11, w.port().data.get(gun).magazine());

        ItemStack second = w.hold(ann, "rifle", 1);
        h.remember(h.current().withMagazine(4), true);
        w.guns().playerLeft(ann.player);
        assertEquals(4, w.port().data.get(second).magazine());
        assertNull(w.guns().holderIfAny(ann.id));
    }

    @Test
    void switchingSlotsWritesTheGunBefore() {
        ItemStack first = w.hold(ann, "rifle", 0);
        GunHolder h = w.guns().holder(ann.player);
        h.remember(h.current().withMagazine(9), true);
        w.hold(ann, "sidearm", 1);
        assertEquals(9, w.port().data.get(first).magazine());
        assertEquals("sidearm", h.typeId());
    }

    // ------------------------------------------------------------------ only lose, never gain

    @Test
    void memoryThatTheItemOutlivedAddsNoRounds() {
        ItemStack gun = w.hold(ann, "rifle", 0);
        GunStack full = w.inSlot(ann, 0);
        // the gun goes into a chest; another player empties it there down to 5 rounds and it comes back
        w.port().put(ann.player, 0, null);
        w.ticks(10);
        assertFalse(w.guns().holder(ann.player).holding());
        w.port().data.put(gun, full.withMagazine(5));
        w.port().put(ann.player, 0, gun);
        w.guns().keys().slotChanged(ann.player, 0);
        assertEquals(5, w.inSlot(ann, 0).magazine(), "the item, not Ann's old memory of a full magazine");
        assertEquals(5, w.guns().holder(ann.player).current().magazine());
    }

    @Test
    void theItemChangingWhileHeldWinsOverMemory() {
        ItemStack gun = w.hold(ann, "rifle", 0);
        GunStack s = w.inSlot(ann, 0);
        w.port().data.put(gun, s.withMagazine(2)); // changed in place (another plugin, a quick swap in between)
        assertEquals(2, w.guns().hands().inHand(ann.player).stack().magazine());
        GunHolder h = w.guns().holder(ann.player);
        h.remember(h.current().withMagazine(1), true); // a shot
        w.port().data.put(gun, w.port().data.get(gun).withMagazine(20));
        assertEquals(1, w.guns().hands().inHand(ann.player).stack().magazine(), "unwritten fewer rounds stay fewer");
    }

    @Test
    void roundsNotWrittenBecauseTheGunWasAwayAreKeptAsTheLowerCount() {
        ItemStack gun = w.hold(ann, "rifle", 0);
        GunHolder h = w.guns().holder(ann.player);
        h.remember(h.current().withMagazine(10), true);
        // the gun is out of the inventory (on the cursor, in the crafting grid) when it is written back
        w.port().put(ann.player, 0, null);
        w.guns().hands().writeBack(ann.player);
        assertEquals(30, w.port().data.get(gun).magazine());
        assertTrue(h.hasUnwritten(), "still owed to the item");
        w.port().put(ann.player, 4, gun);
        w.guns().hands().writeBack(ann.player);
        assertEquals(10, w.port().data.get(gun).magazine(), "written once it is back");
        assertFalse(h.hasUnwritten());

        // and taken in hand while still owed, it has the lower count, whatever the item says
        ItemStack other = w.hold(ann, "rifle", 1);
        h.remember(h.current().withMagazine(3), true);
        w.port().put(ann.player, 1, null);
        w.guns().hands().writeBack(ann.player);
        w.port().put(ann.player, 2, other);
        w.port().select(ann.player, 2);
        w.guns().keys().slotChanged(ann.player, 2);
        assertEquals(3, w.guns().hands().inHand(ann.player).stack().magazine());
    }

    @Test
    void anInventoryClickWritesTheMagazinesFirst() {
        ItemStack gun = w.hold(ann, "rifle", 0);
        GunHolder h = w.guns().holder(ann.player);
        h.remember(h.current().withMagazine(6), true);
        w.guns().keys().inventoryClicked(ann.player); // the server never hears that a player opened their own inventory
        assertEquals(6, w.port().data.get(gun).magazine());
        assertFalse(h.hasUnwritten());
    }

    @Test
    void writeBackGoesToTheGunInHandNotACopyElsewhere() {
        ItemStack held = w.hold(ann, "rifle", 3);
        GunStack s = w.inSlot(ann, 3);
        ItemStack copy = w.port().item(s); // same id, in an earlier slot, never taken in hand
        w.port().put(ann.player, 1, copy);
        GunHolder h = w.guns().holder(ann.player);
        h.remember(h.current().withMagazine(9), true);
        w.guns().hands().writeBack(ann.player);
        assertEquals(9, w.port().data.get(held).magazine());
        assertEquals(30, w.port().data.get(copy).magazine());
    }

    @Test
    void droppingOrDyingWithStaleMemoryWritesNoMoreRounds() {
        ItemStack gun = w.hold(ann, "rifle", 0);
        GunStack s = w.inSlot(ann, 0);
        GunHolder h = w.guns().holder(ann.player);
        h.remember(s.withMagazine(25), true);
        w.port().data.put(gun, s.withMagazine(4)); // fewer on the item than memory says
        w.guns().hands().died(ann.player, new ArrayList<>(List.of(gun)));
        assertEquals(4, w.port().data.get(gun).magazine());
    }
}
