package tw.sunlittown.turrets.listener;

import tw.sunlittown.turrets.testkit.LegacyAmmo;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Creeper;
import org.bukkit.event.Event;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.DragType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.ExplosionResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.menu.MenuHolder;
import tw.sunlittown.turrets.menu.MenuView;
import tw.sunlittown.turrets.menu.Menus;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.MenuEvents;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ListenerTest {

    @TempDir
    Path dir;
    TestCore t;
    Mocks.TestPlayer bob;
    final BlockPos at = TestCore.pos(10, 64, 10);

    @BeforeEach
    void setUp() {
        LegacyAmmo.install(dir);
        t = new TestCore(dir);
        bob = Mocks.player(t.platform, "Bob");
    }

    BlockPlaceEvent placeEvent(Mocks.TestPlayer p, ItemStack item, BlockPos pos, Material material) {
        Block placed = Mocks.block(pos, material);
        return new BlockPlaceEvent(placed, mock(BlockState.class), mock(Block.class), item, p.player, true);
    }

    BlockPlaceEvent placeTurret(Mocks.TestPlayer p, BlockPos pos) {
        ItemStack item = t.platform.create(t.burst(), 1);
        BlockPlaceEvent e = placeEvent(p, item, pos, Material.LODESTONE);
        t.placeBlock(e);
        if (!e.isCancelled()) {
            t.platform.putBlock(pos, "LODESTONE");
        }
        return e;
    }

    @Test
    void placingTheItemMakesATurret() {
        BlockPlaceEvent e = placeTurret(bob, at);
        assertFalse(e.isCancelled());
        Turret turret = t.core.turrets().at(at);
        assertNotNull(turret);
        assertEquals(bob.id, turret.owner());
        assertEquals("Bob", turret.ownerName());
        assertEquals(t.msg("place.placed", "type", t.core.lang().typeName(t.burst()),
                "id", turret.shortId()), bob.lastMessage());
    }

    @Test
    void ordinaryBlocksAreIgnored() {
        BlockPlaceEvent e = placeEvent(bob, mock(ItemStack.class), at, Material.LODESTONE);
        t.placeBlock(e);
        assertFalse(e.isCancelled());
        assertEquals(0, t.core.turrets().size());
        assertTrue(bob.messages.isEmpty());
    }

    @Test
    void placingNeedsPermission() {
        bob.denied.add("ironroost.arsenal.turret.place");
        BlockPlaceEvent e = placeTurret(bob, at);
        assertTrue(e.isCancelled());
        assertEquals(0, t.core.turrets().size());
        assertNotNull(bob.lastMessage());
    }

    @Test
    void typePermissionSetOnPurposeIsRespected() {
        bob.denied.add("ironroost.arsenal.turret.place.burst");
        assertTrue(placeTurret(bob, at).isCancelled());
        bob.denied.clear();
        bob.permissions.remove("ironroost.arsenal.turret.place.all");
        assertTrue(placeTurret(bob, at).isCancelled(), "without place.all and no type permission");
        bob.permissions.add("ironroost.arsenal.turret.place.burst");
        assertFalse(placeTurret(bob, at).isCancelled());
    }

    @Test
    void aPermissionNamedInTheTypeFileMustBeHeld() throws Exception {
        Path file = dir.resolve("turrets/burst.yml");
        String text = Files.readString(file);
        String named = text.replaceFirst("(?m)^permission: \"\"", "permission: \"myserver.vip\"");
        assertNotEquals(text, named);
        Files.writeString(file, named);
        t.core.reload();
        assertEquals("myserver.vip", t.burst().permission());

        assertTrue(bob.permissions.contains("ironroost.arsenal.turret.place.all"));
        assertTrue(placeTurret(bob, at).isCancelled(), "place.all doesn't stand in for the named permission");
        assertEquals(0, t.core.turrets().size());
        bob.permissions.add("myserver.vip");
        bob.permissions.remove("ironroost.arsenal.turret.place.all");
        assertFalse(placeTurret(bob, at).isCancelled(), "the named permission is enough");
        assertNotNull(t.core.turrets().at(at));
    }

    @Test
    void customPlacementRulesCanSayNo() {
        t.core.service().placementRules.add(new tw.sunlittown.turrets.rule.PlacementRule() {
            public String id() { return "test"; }
            public Denial check(org.bukkit.entity.Player p, tw.sunlittown.turrets.type.TurretType type, BlockPos pos) {
                return pos.y() < 0 ? new Denial("place.no-permission") : null;
            }
        });
        assertTrue(placeTurret(bob, TestCore.pos(0, -10, 0)).isCancelled());
        assertFalse(placeTurret(bob, at).isCancelled());
    }

    @Test
    void itemOfARemovedTypeCannotBePlaced() {
        ItemStack item = mock(ItemStack.class);
        t.platform.itemTypes.put(item, "gone");
        BlockPlaceEvent e = placeEvent(bob, item, at, Material.LODESTONE);
        t.placeBlock(e);
        assertTrue(e.isCancelled());
        assertEquals(t.msg("place.unknown-type", "type", "gone"), bob.lastMessage());
    }

    @Test
    void breakingFollowsTheBreakMode() {
        placeTurret(bob, at);
        Mocks.TestPlayer eve = Mocks.player(t.platform, "Eve");
        BlockBreakEvent byEve = new BlockBreakEvent(Mocks.block(at, Material.LODESTONE), eve.player);
        t.breakBlock(byEve);
        assertTrue(byEve.isCancelled(), "default mode: only the owner");
        assertNotNull(t.core.turrets().at(at));

        BlockBreakEvent byBob = new BlockBreakEvent(Mocks.block(at, Material.LODESTONE), bob.player);
        t.breakBlock(byBob);
        assertFalse(byBob.isCancelled());
        assertFalse(byBob.isDropItems(), "the plain block does not drop");
        assertNull(t.core.turrets().at(at));
        assertEquals(1, t.platform.drops.size());
        assertEquals("burst", t.platform.typeOf(t.platform.drops.getFirst().item()));
    }

    @Test
    void creativeBreakDropsNothingAndAdminsMayBreak() {
        placeTurret(bob, at);
        Mocks.TestPlayer admin = Mocks.admin(t.platform, "Admin");
        admin.gameMode = GameMode.CREATIVE;
        BlockBreakEvent e = new BlockBreakEvent(Mocks.block(at, Material.LODESTONE), admin.player);
        t.breakBlock(e);
        assertFalse(e.isCancelled());
        assertNull(t.core.turrets().at(at));
        assertEquals(0, t.platform.drops.size());
    }

    @Test
    void menuOnlyModeStopsEvenTheOwner() throws Exception {
        Files.writeString(dir.resolve("config.yml"),
                Files.readString(dir.resolve("config.yml")).replace("break-mode: OWNER", "break-mode: MENU_ONLY"));
        t.core.reload();
        placeTurret(bob, at);
        BlockBreakEvent e = new BlockBreakEvent(Mocks.block(at, Material.LODESTONE), bob.player);
        t.breakBlock(e);
        assertTrue(e.isCancelled());
        assertEquals(t.msg("break.use-menu", "owner", "Bob"), bob.lastMessage());
    }

    @Test
    void explosionsSkipTurrets() {
        placeTurret(bob, at);
        Block turretBlock = Mocks.block(at, Material.LODESTONE);
        Block dirt = Mocks.block(TestCore.pos(11, 64, 10), Material.DIRT);
        List<Block> blocks = new ArrayList<>(List.of(turretBlock, dirt));
        EntityExplodeEvent e = new EntityExplodeEvent(mock(Creeper.class), new Location(Mocks.WORLD, 10, 64, 10),
                blocks, 1f, ExplosionResult.DESTROY);
        t.explode(e);
        assertEquals(List.of(dirt), e.blockList());
        assertNotNull(t.core.turrets().at(at));
    }

    @Test
    void explosionsCanDestroyTurretsIfAllowed() throws Exception {
        Files.writeString(dir.resolve("config.yml"),
                Files.readString(dir.resolve("config.yml")).replace("explosion-proof: true", "explosion-proof: false")
                        .replace("health:\n  # Switches health as a whole. When off, turrets can't be destroyed (explosions follow protection.explosion-proof above)\n  enabled: true",
                                "health:\n  enabled: false"));
        t.core.reload();
        placeTurret(bob, at);
        List<Block> blocks = new ArrayList<>(List.of(Mocks.block(at, Material.LODESTONE)));
        EntityExplodeEvent e = new EntityExplodeEvent(mock(Creeper.class), new Location(Mocks.WORLD, 10, 64, 10),
                blocks, 1f, ExplosionResult.DESTROY);
        t.explode(e);
        assertNull(t.core.turrets().at(at));
        assertEquals(1, t.platform.drops.size());
    }

    PlayerInteractEvent rightClick(Mocks.TestPlayer p, BlockPos pos, EquipmentSlot hand) {
        return new PlayerInteractEvent(p.player, Action.RIGHT_CLICK_BLOCK, null, Mocks.block(pos, Material.LODESTONE),
                BlockFace.UP, hand);
    }

    @Test
    void aLargeTurretNeedsAnOpenBlockAbove() {
        t.platform.putBlock(TestCore.pos(10, 65, 10), "STONE");
        assertTrue(placeLarge(at).isCancelled());
        assertEquals(t.msg("place.no-room"), bob.lastMessage());
        assertNull(t.core.turrets().at(at));
        t.platform.setAir(TestCore.pos(10, 65, 10));
        assertFalse(placeLarge(at).isCancelled());
        t.platform.putBlock(TestCore.pos(10, 65, 10), "STONE"); // built over later: the turret stays
        t.core.heads().upkeep();
        assertNotNull(t.core.turrets().at(at));
    }

    private BlockPlaceEvent placeLarge(BlockPos pos) {
        ItemStack item = t.platform.create(t.core.types().get("siege"), 1);
        return t.placeBlock(placeEvent(bob, item, pos, Material.CHISELED_POLISHED_BLACKSTONE));
    }

    @Test
    void clicksOnTheUpperHalfCountAsClicksOnTheTurret() {
        placeTurret(bob, at);
        Turret turret = t.core.turrets().at(at);
        var upper = mock(org.bukkit.entity.Interaction.class);
        t.platform.visuals.upperHalves.put(upper, turret.id());

        var off = new org.bukkit.event.player.PlayerInteractEntityEvent(bob.player, upper, EquipmentSlot.OFF_HAND);
        t.listener.onInteractUpperHalf(off);
        assertTrue(off.isCancelled());
        assertNull(t.platform.openMenus.get(bob.player), "one click opens it once");
        t.listener.onInteractUpperHalf(new org.bukkit.event.player.PlayerInteractEntityEvent(bob.player, upper, EquipmentSlot.HAND));
        assertEquals(Menus.MAIN, t.platform.openMenus.get(bob.player).page());

        Mocks.TestPlayer eve = Mocks.player(t.platform, "Eve");
        t.listener.onInteractUpperHalf(new org.bukkit.event.player.PlayerInteractEntityEvent(eve.player, upper, EquipmentSlot.HAND));
        assertNull(t.platform.openMenus.get(eve.player));

        var other = new org.bukkit.event.player.PlayerInteractEntityEvent(bob.player,
                mock(org.bukkit.entity.Interaction.class), EquipmentSlot.HAND);
        t.listener.onInteractUpperHalf(other);
        assertFalse(other.isCancelled(), "another plugin's entity");
    }

    @Test
    void rightClickOpensTheMenuForTheOwnerOnly() {
        placeTurret(bob, at);
        PlayerInteractEvent e = rightClick(bob, at, EquipmentSlot.HAND);
        t.listener.onInteract(e);
        assertEquals(Event.Result.DENY, e.useInteractedBlock());
        MenuView view = t.platform.openMenus.get(bob.player);
        assertNotNull(view);
        assertEquals(Menus.MAIN, view.page());

        Mocks.TestPlayer eve = Mocks.player(t.platform, "Eve");
        t.listener.onInteract(rightClick(eve, at, EquipmentSlot.HAND));
        assertNull(t.platform.openMenus.get(eve.player));
        assertEquals(t.msg("menu.not-yours", "owner", "Bob"), eve.lastMessage());

        Mocks.TestPlayer admin = Mocks.admin(t.platform, "Admin");
        t.listener.onInteract(rightClick(admin, at, EquipmentSlot.HAND));
        assertNotNull(t.platform.openMenus.get(admin.player), "admins may open any menu");
    }

    @Test
    void offHandClickDoesNotOpenTwice() {
        placeTurret(bob, at);
        t.listener.onInteract(rightClick(bob, at, EquipmentSlot.OFF_HAND));
        assertNull(t.platform.openMenus.get(bob.player));
    }

    @Test
    void clickingInTheMenuIsCancelledAndRunsTheButton() {
        placeTurret(bob, at);
        t.listener.onInteract(rightClick(bob, at, EquipmentSlot.HAND));
        MenuView view = t.platform.openMenus.get(bob.player);
        MenuHolder holder = new MenuHolder(view);
        Inventory top = mock(Inventory.class);
        when(top.getHolder(false)).thenReturn(holder);
        InventoryView iv = mock(InventoryView.class);
        when(iv.getTopInventory()).thenReturn(top);
        InventoryClickEvent click = mock(InventoryClickEvent.class);
        when(click.getView()).thenReturn(iv);
        when(click.getWhoClicked()).thenReturn(bob.player);
        when(click.getRawSlot()).thenReturn(46); // main menu button
        when(click.getClick()).thenReturn(ClickType.LEFT);
        t.listener.onMenuClick(click);
        verify(click).setCancelled(true);
        assertEquals("home", t.platform.openMenus.get(bob.player).page());
    }

    // ------------------------------------------------------------------ the ammo bay

    static final int BAY = 9;

    /** Bob's turret (32 free rounds of 256) with its ammo page open. */
    private Turret openBay() {
        placeTurret(bob, at);
        Turret turret = t.core.turrets().at(at);
        t.core.menus().open(bob.player, turret, "ammo");
        return turret;
    }

    private MenuEvents events() {
        return new MenuEvents(t.platform, t.listener, bob);
    }

    private int arrows() {
        return t.platform.carried(bob.player, "ARROW", null);
    }

    @Test
    void theCursorPutsAmmoIntoTheBay() {
        Turret turret = openBay();
        assertTrue(events().view().isBay(BAY));
        assertFalse(events().view().isBay(4));
        t.platform.putCursor(bob.player, "ARROW", null, 20);
        assertTrue(events().click(BAY + 5, ClickType.RIGHT), "cancelled: the menu never holds real items");
        assertEquals(33, turret.ammo(), "right click puts in one");
        assertEquals(19, t.platform.onCursor(bob.player));
        assertTrue(events().click(BAY, ClickType.LEFT), "any slot of the bar takes it");
        assertEquals(52, turret.ammo(), "left click puts in the rest");
        assertEquals(0, t.platform.onCursor(bob.player));
        assertEquals(20, turret.ammoAccount().get("arrow"));
    }

    @Test
    void onlyWhatFitsGoesInAndTheRestStaysOnTheCursor() {
        Turret turret = openBay();
        t.core.ammo().setByCommand(turret, 250);
        t.platform.putCursor(bob.player, "ARROW", null, 10);
        events().click(BAY, ClickType.LEFT);
        assertEquals(256, turret.ammo());
        assertEquals(4, t.platform.onCursor(bob.player));
        assertEquals(t.msg("ammo.full", "max", 256), bob.lastMessage());
        events().click(BAY, ClickType.RIGHT);
        assertEquals(4, t.platform.onCursor(bob.player));
        assertEquals(256, turret.ammo());
    }

    @Test
    void otherItemsOnTheCursorStayThere() {
        Turret turret = openBay();
        t.platform.putCursor(bob.player, "DIRT", null, 7);
        events().click(BAY, ClickType.LEFT);
        assertEquals(t.msg("ammo.not-accepted"), bob.lastMessage());
        events().click(BAY, ClickType.RIGHT);
        t.platform.putCursor(bob.player, "IRON_NUGGET", null, 7); // the custom ammo's material without its mark
        events().click(BAY, ClickType.LEFT);
        assertEquals(7, t.platform.onCursor(bob.player));
        assertEquals(32, turret.ammo());
    }

    @Test
    void aCursorThatChangedMeanwhileGivesOnlyWhatIsReallyThere() {
        Turret turret = openBay();
        events().click(BAY, ClickType.LEFT); // nothing on the cursor any more
        assertEquals(32, turret.ammo());
        t.platform.putCursor(bob.player, "ARROW", null, 8);
        events().drag(DragType.EVEN, BAY, BAY + 1);
        t.platform.cursors.clear(); // put down again before the drag's next tick
        t.platform.putItem(bob.player, 0, "ARROW", null, 8);
        t.platform.runNextTick();
        assertEquals(32, turret.ammo());
        assertEquals(8, arrows());
        assertTrue(bob.received.isEmpty());
    }

    @Test
    void draggingOverTheBayPutsTheCursorInAfterTheEvent() {
        Turret turret = openBay();
        t.platform.putCursor(bob.player, "ARROW", null, 20);
        assertTrue(events().drag(DragType.SINGLE, BAY + 3, BAY + 4), "right button: the stack, not one a slot");
        assertEquals(20, t.platform.onCursor(bob.player), "nothing is taken while the server may still undo it");
        t.platform.runNextTick();
        assertEquals(0, t.platform.onCursor(bob.player));
        t.platform.putCursor(bob.player, "ARROW", null, 3);
        assertTrue(events().drag(DragType.EVEN, BAY, BAY + 1, 90));
        t.platform.runNextTick();
        assertEquals(0, t.platform.onCursor(bob.player));
        assertEquals(55, turret.ammo());

        t.platform.putCursor(bob.player, "ARROW", null, 5);
        assertTrue(events().drag(DragType.EVEN, 0, 1), "menu slots outside the bay: refused");
        assertFalse(events().drag(DragType.EVEN, 54, 55), "only the player's own inventory: theirs to do");
        t.platform.runNextTick();
        assertEquals(5, t.platform.onCursor(bob.player));
        assertEquals(55, turret.ammo());
    }

    @Test
    void shiftClickingInYourInventoryPutsThatStackIn() {
        Turret turret = openBay();
        t.platform.putItem(bob.player, 3, "ARROW", null, 20);
        t.platform.putItem(bob.player, 4, "ARROW", null, 30);
        t.platform.putItem(bob.player, 5, "DIRT", null, 30);
        assertTrue(events().clickOwn(3, ClickType.SHIFT_LEFT));
        assertEquals(52, turret.ammo(), "that stack only");
        assertEquals(30, arrows());
        assertTrue(events().clickOwn(5, ClickType.SHIFT_RIGHT));
        assertEquals(t.msg("ammo.not-accepted"), bob.lastMessage());
        assertEquals(30, t.platform.carried(bob.player, "DIRT", null));
        t.edit("config.yml", "click-inventory-to-deposit: true", "click-inventory-to-deposit: false");
        assertTrue(events().clickOwn(4, ClickType.SHIFT_LEFT), "still cancelled");
        assertEquals(30, arrows());
        assertEquals(52, turret.ammo());
    }

    @Test
    void onlyPlainClicksInYourOwnInventoryGoThrough() {
        Turret turret = openBay();
        t.core.ammo().deposit(bob.player, turret, t.core.ammo().catalog().get("arrow"), 0, -1);
        t.platform.putItem(bob.player, 0, "ARROW", null, 10);
        t.platform.putItem(bob.player, 1, "ARROW", null, 10);
        t.core.ammo().deposit(bob.player, turret, t.core.ammo().catalog().get("arrow"), 10, 0);
        t.core.menus().open(bob.player, turret, "ammo");
        t.platform.putCursor(bob.player, "ARROW", null, 4);

        assertFalse(events().clickOwn(1, ClickType.LEFT));
        assertFalse(events().clickOwn(1, ClickType.RIGHT));
        assertTrue(events().clickOwn(1, ClickType.LEFT, InventoryAction.COLLECT_TO_CURSOR));
        for (ClickType type : List.of(ClickType.DOUBLE_CLICK, ClickType.NUMBER_KEY, ClickType.SWAP_OFFHAND, ClickType.DROP,
                ClickType.CONTROL_DROP, ClickType.MIDDLE, ClickType.CREATIVE, ClickType.UNKNOWN)) {
            assertTrue(events().clickOwn(1, type), type + " in the inventory");
            assertTrue(events().click(BAY, type), type + " on the bay");
            assertTrue(events().click(26, type), type + " on a button");
        }
        t.platform.cursors.clear();
        for (ClickType type : List.of(ClickType.DOUBLE_CLICK, ClickType.NUMBER_KEY, ClickType.SWAP_OFFHAND, ClickType.DROP)) {
            assertTrue(events().click(BAY, type), type + " on the bar");
        }
        assertEquals(42, turret.ammo(), "none of them moved anything");
        assertEquals(10, arrows());
        assertTrue(bob.received.isEmpty());

        t.core.menus().open(bob.player, turret, "main");
        assertTrue(events().clickOwn(1, ClickType.LEFT), "other pages keep cancelling everything");
        assertTrue(events().drag(DragType.EVEN, 60, 61));
    }

    @Test
    void aTurretGoneWhileTheBayIsOpenTakesNothing() {
        Turret turret = openBay();
        MenuView open = events().view();
        t.core.service().pickUp(bob.player, turret);
        t.platform.openMenus.put(bob.player, open);
        t.platform.putCursor(bob.player, "ARROW", null, 4);
        events().click(BAY, ClickType.LEFT);
        assertEquals(4, t.platform.onCursor(bob.player));
        assertEquals(t.msg("menu.turret-gone"), bob.lastMessage());
        assertNull(t.platform.openMenus.get(bob.player));
    }

    @Test
    void ownerNameFollowsRenames() {
        placeTurret(bob, at);
        when(bob.player.getName()).thenReturn("Robert");
        t.listener.onJoin(new org.bukkit.event.player.PlayerJoinEvent(bob.player, (net.kyori.adventure.text.Component) null));
        assertEquals("Robert", t.core.turrets().at(at).ownerName());
    }

    @Test
    void anExplosionAnotherPluginCancelsLeavesTheTurretsWhole() {
        placeTurret(bob, at);
        Turret turret = t.core.turrets().at(at);
        EntityExplodeEvent e = new EntityExplodeEvent(mock(Creeper.class), new Location(Mocks.WORLD, 10.5, 64.5, 10.5),
                new ArrayList<>(List.of(Mocks.block(at, Material.LODESTONE))), 3f, ExplosionResult.DESTROY);
        t.listener.onEntityExplode(e);
        assertTrue(e.blockList().isEmpty());
        assertEquals(0, t.core.health().damageTaken(turret), "nothing yet: a plugin may cancel it at HIGHEST");
        t.listener.onEntityExploded(e);
        assertTrue(t.core.health().damageTaken(turret) > 0);
    }

    @Test
    void aTurretWithoutPowerCannotBeDugOutByItsOwner() {
        placeTurret(bob, at);
        Turret turret = t.core.turrets().at(at);
        t.core.outages().shutDown(turret, 200);
        BlockBreakEvent e = new BlockBreakEvent(Mocks.block(at, Material.LODESTONE), bob.player);
        t.breakBlock(e);
        assertTrue(e.isCancelled());
        assertNotNull(t.core.turrets().at(at));
        assertEquals(t.msg("outage.turret", "seconds", 10), bob.lastMessage());
        BlockBreakEvent byAdmin = new BlockBreakEvent(Mocks.block(at, Material.LODESTONE), Mocks.admin(t.platform, "Admin").player);
        t.breakBlock(byAdmin);
        assertFalse(byAdmin.isCancelled());
    }

    @Test
    void onlyRealClicksPressAMenuButton() {
        placeTurret(bob, at);
        t.listener.onInteract(rightClick(bob, at, EquipmentSlot.HAND));
        for (ClickType type : ClickType.values()) {
            if (!type.isMouseClick() || type == ClickType.DOUBLE_CLICK || type == ClickType.MIDDLE) {
                assertTrue(events().click(46, type), type + " is cancelled");
                assertEquals("main", t.platform.openMenus.get(bob.player).page(), type + " presses nothing");
            }
        }
        events().click(46, ClickType.SHIFT_LEFT);
        assertEquals("home", t.platform.openMenus.get(bob.player).page());
    }
}
