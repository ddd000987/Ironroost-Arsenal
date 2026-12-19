package tw.sunlittown.turrets.listener;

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
        bob.denied.add("ironroost.turret.place");
        BlockPlaceEvent e = placeTurret(bob, at);
        assertTrue(e.isCancelled());
        assertEquals(0, t.core.turrets().size());
        assertNotNull(bob.lastMessage());
    }

    @Test
    void typePermissionSetOnPurposeIsRespected() {
        bob.denied.add("ironroost.turret.place.burst");
        assertTrue(placeTurret(bob, at).isCancelled());
        bob.denied.clear();
        bob.permissions.remove("ironroost.turret.place.all");
        assertTrue(placeTurret(bob, at).isCancelled(), "without place.all and no type permission");
        bob.permissions.add("ironroost.turret.place.burst");
        assertFalse(placeTurret(bob, at).isCancelled());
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
        t.listener.onEntityExplode(e);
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
        t.listener.onEntityExplode(e);
        assertNull(t.core.turrets().at(at));
        assertEquals(1, t.platform.drops.size());
    }

    PlayerInteractEvent rightClick(Mocks.TestPlayer p, BlockPos pos, EquipmentSlot hand) {
        return new PlayerInteractEvent(p.player, Action.RIGHT_CLICK_BLOCK, null, Mocks.block(pos, Material.LODESTONE),
                BlockFace.UP, hand);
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
        when(click.getRawSlot()).thenReturn(22); // close button
        t.listener.onMenuClick(click);
        verify(click).setCancelled(true);
        assertNull(t.platform.openMenus.get(bob.player));
    }

    @Test
    void ownerNameFollowsRenames() {
        placeTurret(bob, at);
        when(bob.player.getName()).thenReturn("Robert");
        t.listener.onJoin(new org.bukkit.event.player.PlayerJoinEvent(bob.player, (net.kyori.adventure.text.Component) null));
        assertEquals("Robert", t.core.turrets().at(at).ownerName());
    }
}
