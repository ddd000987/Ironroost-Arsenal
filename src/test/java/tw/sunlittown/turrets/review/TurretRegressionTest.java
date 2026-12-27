package tw.sunlittown.turrets.review;

import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Zombie;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.ammo.AmmoCatalog;
import tw.sunlittown.ironroost.target.FilterChain;
import tw.sunlittown.ironroost.target.TargetFilter;
import tw.sunlittown.turrets.menu.MenuClick;
import tw.sunlittown.turrets.menu.MenuView;
import tw.sunlittown.turrets.menu.Menus;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/** One test (or more) for each problem fixed in version 1.0.1. */
class TurretRegressionTest {

    @TempDir
    Path dir;
    TestCore t;
    Mocks.TestPlayer bob;
    final BlockPos at = TestCore.pos(10, 64, 10);

    static final int MAIN_REMOVE = 53, CONFIRM = 11;

    @BeforeEach
    void setUp() {
        t = new TestCore(dir, new SplittableRandom(7));
        bob = Mocks.player(t.platform, "Bob");
    }

    BlockPlaceEvent placeEvent(Mocks.TestPlayer p, ItemStack item, BlockPos pos) {
        return new BlockPlaceEvent(Mocks.block(pos, Material.LODESTONE), mock(BlockState.class), mock(Block.class),
                item, p.player, true);
    }

    long freeAmmo(Turret turret) {
        return turret.ammoAccount().get(AmmoCatalog.FREE);
    }

    // ------------------------------------------------------------------ placing and breaking run late

    @Test
    void aPlaceAnotherPluginCancelsAfterUsMakesNoTurret() {
        BlockPlaceEvent e = placeEvent(bob, t.platform.create(t.burst(), 1), at);
        t.listener.onPlace(e);
        assertFalse(e.isCancelled(), "our rules allow it");
        assertNull(t.core.turrets().at(at), "nothing is made before the other plugins had their say");
        e.setCancelled(true); // a protection plugin at HIGHEST
        // MONITOR handlers with ignoreCancelled are skipped for cancelled events
        assertNull(t.core.turrets().at(at));
        assertTrue(bob.messages.isEmpty());
    }

    @Test
    void aBreakAnotherPluginCancelsAfterUsKeepsTheTurretAndDropsNothing() {
        Turret turret = t.place(bob, at);
        BlockBreakEvent e = new BlockBreakEvent(Mocks.block(at, Material.LODESTONE), bob.player);
        t.listener.onBreak(e);
        assertFalse(e.isCancelled());
        e.setCancelled(true); // a protection plugin at HIGHEST
        assertNotNull(t.core.turrets().byId(turret.id()), "the turret stays");
        assertTrue(t.platform.drops.isEmpty(), "no turret item and no ammo were dropped");

        t.breakBlock(new BlockBreakEvent(Mocks.block(at, Material.LODESTONE), bob.player));
        assertNull(t.core.turrets().byId(turret.id()), "an allowed break still works");
        assertFalse(t.platform.drops.isEmpty());
    }

    @Test
    void aBreakAnotherPluginForcesThroughAfterWeSaidNoKeepsTheTurret() {
        Turret turret = t.place(bob, at);
        Mocks.TestPlayer eve = Mocks.player(t.platform, "Eve");
        BlockBreakEvent e = new BlockBreakEvent(Mocks.block(at, Material.LODESTONE), eve.player);
        t.listener.onBreak(e);
        assertTrue(e.isCancelled());
        e.setCancelled(false); // some other plugin un-cancels it
        t.listener.onBroken(e);
        assertTrue(e.isCancelled(), "cancelled again so the block stays with its turret");
        assertNotNull(t.core.turrets().byId(turret.id()));
        assertTrue(t.platform.drops.isEmpty());
    }

    // ------------------------------------------------------------------ starting ammo can't be farmed

    @Test
    void startingAmmoIsGivenOnlyOnceNotEveryTimeTheTurretIsPutBack() {
        t.placeBlock(placeEvent(bob, t.platform.create(t.burst(), 1), at));
        t.platform.putBlock(at, "LODESTONE"); // the server puts the block there
        Turret first = t.core.turrets().at(at);
        assertEquals(32, freeAmmo(first), "a new turret item gets the starting ammo");

        assertTrue(t.core.service().pickUp(bob.player, first));
        ItemStack back = bob.received.stream().filter(i -> t.platform.typeOf(i) != null).findFirst().orElseThrow();
        assertTrue(t.platform.isUsed(back), "the item from a taken-down turret is marked");

        t.platform.putBlock(at, "LODESTONE");
        t.placeBlock(placeEvent(bob, back, at));
        Turret again = t.core.turrets().at(at);
        assertNotNull(again);
        assertEquals(0, freeAmmo(again), "no second helping of free ammo");
    }

    @Test
    void brokenAndDestroyedTurretsAlsoDropMarkedItems() {
        t.place(bob, at);
        t.breakBlock(new BlockBreakEvent(Mocks.block(at, Material.LODESTONE), bob.player));
        ItemStack dropped = t.platform.drops.stream().map(FakePlatform.Drop::item)
                .filter(i -> t.platform.typeOf(i) != null).findFirst().orElseThrow();
        assertTrue(t.platform.isUsed(dropped));
    }

    @Test
    void startingAmmoOnEveryPlaceCanBeSwitchedBackOn() {
        t.edit("config.yml", "starting-ammo-only-new-items: true", "starting-ammo-only-new-items: false");
        ItemStack used = t.platform.markUsed(t.platform.create(t.burst(), 1));
        t.placeBlock(placeEvent(bob, used, at));
        assertEquals(32, freeAmmo(t.core.turrets().at(at)));
    }

    // ------------------------------------------------------------------ only the owner takes a turret away by menu

    MenuView open(Mocks.TestPlayer p, Turret turret, String page) {
        t.core.menus().open(p.player, turret, page);
        return t.platform.openMenus.get(p.player);
    }

    void click(Mocks.TestPlayer p, int slot) {
        MenuView v = t.platform.openMenus.get(p.player);
        v.at(slot).click(new MenuClick(p.player, v, slot, false, false));
    }

    @Test
    void trustedPlayersWhoMayOpenTheMenuStillCannotTakeTheTurret() {
        t.edit("config.yml", "  can-open-menu: false", "  can-open-menu: true");
        Turret turret = t.place(bob, at);
        Mocks.TestPlayer alice = Mocks.player(t.platform, "Alice");
        t.core.trust().add(turret.owner(), alice.id, "Alice");
        assertTrue(t.core.service().mayManage(alice.player, turret), "Alice can open the menu");

        open(alice, turret, Menus.MAIN);
        click(alice, MAIN_REMOVE);
        assertEquals(t.msg("remove.owner-only", "owner", "Bob"), alice.lastMessage());
        open(alice, turret, Menus.CONFIRM_REMOVE);
        click(alice, CONFIRM);
        assertNotNull(t.core.turrets().byId(turret.id()), "the turret stays");
        assertTrue(alice.received.isEmpty());

        open(bob, turret, Menus.CONFIRM_REMOVE);
        click(bob, CONFIRM);
        assertNull(t.core.turrets().byId(turret.id()), "the owner still can");
    }

    @Test
    void trustedRemovalCanBeAllowedInTheSettings() {
        t.edit("config.yml", "  can-open-menu: false", "  can-open-menu: true");
        t.edit("config.yml", "trusted-can-remove: false", "trusted-can-remove: true");
        Turret turret = t.place(bob, at);
        Mocks.TestPlayer alice = Mocks.player(t.platform, "Alice");
        t.core.trust().add(turret.owner(), alice.id, "Alice");
        open(alice, turret, Menus.CONFIRM_REMOVE);
        click(alice, CONFIRM);
        assertNull(t.core.turrets().byId(turret.id()));
    }

    // ------------------------------------------------------------------ the widest siege splash keeps the safety rules

    double damageTo(Object target) {
        return t.platform.hits.stream().filter(h -> h.target() == target).mapToDouble(FakePlatform.Hit::amount).sum();
    }

    @Test
    void everyoneExceptFriendsSplashStillSparesBypassAndPlayersAnotherPluginProtects() {
        t.edit("weapons/siege.yml", "accuracy: 0.85\n", "accuracy: 1.0\n");
        t.edit("weapons/siege.yml", "splash-hits: VALID_TARGETS", "splash-hits: EVERYONE_EXCEPT_FRIENDS");
        Mocks.TestPlayer owner = Mocks.player(t.platform, "Owner");
        Turret turret = t.placeType(owner, "siege", TestCore.pos(0, 64, 0));
        Zombie aimed = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 10, 64, 0, 20);
        Mocks.TestPlayer staff = Mocks.player(t.platform, "Staff");
        staff.permissions.add("ironroost.arsenal.bypass");
        staff.at(10, 64, 1);
        Mocks.TestPlayer passer = Mocks.player(t.platform, "Passer");
        passer.at(11, 64, 0);
        t.platform.entities.add(aimed);
        t.platform.entities.add(staff.player);
        t.platform.entities.add(passer.player);

        org.bukkit.plugin.Plugin plugin = org.mockito.Mockito.mock(org.bukkit.plugin.Plugin.class);
        org.mockito.Mockito.when(plugin.isEnabled()).thenReturn(true);
        assertTrue(t.core.targetRules().add(plugin, a -> a.target() != passer.player));
        t.fire();
        t.platform.visuals.landAll();
        assertTrue(damageTo(aimed) > 0, "the zombie is hit");
        assertEquals(0, damageTo(staff.player), "bypass permission is respected");
        assertEquals(0, damageTo(passer.player), "another plugin's rule protects them");

        t.core.removeAddon(plugin);
        t.platform.hits.clear();
        t.fire();
        t.platform.visuals.landAll();
        assertTrue(damageTo(passer.player) > 0, "without the rule the wide splash reaches other players");
        assertEquals(0, damageTo(staff.player));
    }

    // ------------------------------------------------------------------ performance

    @Test
    void aCrowdBehindWallsDoesNotCostALineOfSightCheckEach() {
        t.place(bob, TestCore.pos(0, 64, 0));
        t.edit("config.yml", "max-sight-checks-per-scan: 24", "max-sight-checks-per-scan: 5");
        List<LivingEntity> crowd = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            Zombie z = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 3 + (i % 5), 64, 3 + i / 5, 20);
            crowd.add(z);
            t.platform.entities.add(z);
            t.platform.behindWalls.add(z);
        }
        int before = t.platform.sightChecks;
        t.fire();
        assertEquals(5, t.platform.sightChecks - before, "only up to the limit");
        assertTrue(t.platform.hits.isEmpty());

        t.platform.behindWalls.clear();
        t.fire();
        assertFalse(t.platform.hits.isEmpty(), "in plain sight they are shot as before");
    }

    @Test
    void theFilterListIsNotCopiedOnEveryRead() {
        FilterChain chain = new FilterChain();
        chain.register(new TargetFilter() {
            public String id() { return "a"; }
            public int order() { return 1; }
            public boolean allows(tw.sunlittown.ironroost.target.TargetContext c) { return true; }
        });
        assertSame(chain.filters(), chain.filters());
        assertThrows(UnsupportedOperationException.class, () -> chain.filters().clear());
        chain.unregister("a");
        assertTrue(chain.filters().isEmpty());
    }
}
