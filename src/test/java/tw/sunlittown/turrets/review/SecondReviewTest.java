package tw.sunlittown.turrets.review;

import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Zombie;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.ammo.AmmoStock;
import tw.sunlittown.turrets.listener.CombatListener;
import tw.sunlittown.turrets.listener.RuleListener;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** One test (or more) for each problem fixed in the second review (version 1.1.1). */
class SecondReviewTest {

    @TempDir
    Path dir;
    TestCore t;
    Mocks.TestPlayer bob;
    final BlockPos at = TestCore.pos(0, 64, 0);

    @BeforeEach
    void setUp() {
        t = new TestCore(dir, new SplittableRandom(7));
        bob = Mocks.player(t.platform, "Bob");
    }

    BlockPlaceEvent placeEvent(Mocks.TestPlayer p, ItemStack item, BlockPos pos) {
        return new BlockPlaceEvent(Mocks.block(pos, Material.LODESTONE), mock(BlockState.class), mock(Block.class),
                item, p.player, true);
    }

    void runTicks(int ticks) {
        int interval = t.core.settings().scanIntervalTicks();
        for (int i = 0; i < ticks; i += interval) {
            t.core.ticker().run();
        }
    }

    // ------------------------------------------------------------------ reload keeps turrets firing

    @Test
    void turretsKeepFiringAfterAReload() {
        t.place(bob, at);
        t.platform.entities.add(Mocks.mob(Zombie.class, EntityType.ZOMBIE, 4, 64, 0, 2000));
        runTicks(2000); // the server has been up a while
        int before = t.platform.hits.size();
        assertTrue(before > 50, "it fired about once a second");

        t.core.reload();
        runTicks(100);
        assertTrue(t.platform.hits.size() >= before + 4,
                "still fires about once a second after /ir reload, not only after another 2000 ticks");
    }

    // ------------------------------------------------------------------ placing checks again at MONITOR

    @Test
    void aPlaceAnotherPluginUncancelsStillFollowsOurRules() {
        bob.denied.add("ironroost.turret.place");
        bob.permissions.remove("ironroost.turret.place");
        BlockPlaceEvent e = placeEvent(bob, t.platform.create(t.burst(), 1), at);
        t.listener.onPlace(e);
        assertTrue(e.isCancelled(), "our rules say no");
        e.setCancelled(false); // another plugin turns it back on
        t.listener.onPlaced(e);
        assertNull(t.core.turrets().at(at), "no turret is made");
        assertTrue(e.isCancelled(), "and the block isn't placed");
    }

    @Test
    void anAllowedPlaceStillMakesATurret() {
        t.placeBlock(placeEvent(bob, t.platform.create(t.burst(), 1), at));
        assertNotNull(t.core.turrets().at(at));
    }

    // ------------------------------------------------------------------ nothing grows without end

    PlayerQuitEvent quit(Mocks.TestPlayer p) {
        PlayerQuitEvent e = mock(PlayerQuitEvent.class);
        when(e.getPlayer()).thenReturn(p.player);
        return e;
    }

    @Test
    void onlyTurretOwnersAreRememberedWhenTheyLeaveAndOnlyForAWhile() {
        t.edit("config.yml", "  stop-firing: false", "  stop-firing: true");
        t.edit("config.yml", "  grace-seconds: 0", "  grace-seconds: 300");
        RuleListener rules = new RuleListener(t.core);
        Mocks.TestPlayer visitor = Mocks.player(t.platform, "Visitor");
        rules.onQuit(quit(visitor));
        assertEquals(0, t.core.rules().ownersRemembered(), "players without turrets aren't remembered");

        t.place(bob, at);
        rules.onQuit(quit(bob));
        assertEquals(1, t.core.rules().ownersRemembered());
        t.core.rules().tidy();
        assertEquals(1, t.core.rules().ownersRemembered(), "kept during the grace time");

        t.platform.now += 301_000L;
        t.core.rules().tidy();
        assertEquals(0, t.core.rules().ownersRemembered(), "forgotten once no grace time can need it");
    }

    @Test
    void punchCooldownsAreForgottenWhenThePlayerLeaves() {
        t.place(bob, at);
        Mocks.TestPlayer raider = Mocks.player(t.platform, "Raider");
        t.platform.actions.melee.put(raider.id, 5.0);
        BlockDamageEvent e = mock(BlockDamageEvent.class);
        Block b = Mocks.block(at, Material.LODESTONE);
        when(e.getBlock()).thenReturn(b);
        when(e.getPlayer()).thenReturn(raider.player);
        new CombatListener(t.core).onPunch(e);
        assertEquals(1, t.core.health().punchesRemembered());
        new RuleListener(t.core).onQuit(quit(raider));
        assertEquals(0, t.core.health().punchesRemembered());
    }

    // ------------------------------------------------------------------ damage numbers only when someone is near

    @Test
    void noDamageNumbersWhenNobodyIsNear() {
        t.place(bob, at);
        bob.at(500, 64, 500);
        t.platform.entities.add(Mocks.mob(Zombie.class, EntityType.ZOMBIE, 4, 64, 0, 20));
        t.fire();
        assertFalse(t.platform.hits.isEmpty(), "it still shoots");
        assertTrue(t.platform.visuals.numbers.isEmpty(), "but shows no number nobody could see");
    }

    // ------------------------------------------------------------------ floating text still follows changes

    @Test
    void floatingTextFollowsAmmoAndHealth() {
        Turret turret = t.place(bob, at);
        t.core.displays().run();
        FakePlatform.FakeHologram h = t.platform.holograms.get(turret.id());
        String first = h.plain();

        AmmoStock.of(turret).add(AmmoStock.FREE, 5);
        turret.setAmmo(turret.ammo() + 5);
        t.core.displays().run();
        assertNotEquals(first, h.plain(), "ammo change shows");

        String second = h.plain();
        t.core.displays().run();
        assertEquals(second, h.plain(), "nothing changed, same text");

        t.core.health().damage(turret, 7, tw.sunlittown.turrets.health.TurretHealth.Cause.OTHER, null);
        t.core.displays().run();
        assertNotEquals(second, h.plain(), "damage shows");
    }
}
