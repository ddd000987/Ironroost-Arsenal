package tw.sunlittown.turrets.health;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Skeleton;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.TurretService;
import tw.sunlittown.turrets.command.TurretCommand;
import tw.sunlittown.turrets.listener.CombatListener;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.rule.TrustedList;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class HealthTest {

    @TempDir
    Path dir;
    TestCore t;
    Mocks.TestPlayer owner;
    Mocks.TestPlayer raider;
    BlockPos at = TestCore.pos(0, 64, 0);
    Turret turret;
    TurretHealth health;
    CombatListener combat;

    @BeforeEach
    void setUp() {
        t = new TestCore(dir);
        owner = Mocks.player(t.platform, "Owner");
        raider = Mocks.player(t.platform, "Raider");
        turret = t.place(owner, at);
        health = t.core.health();
        combat = new CombatListener(t.core);
        t.platform.actions.melee.put(raider.id, 5.0);
    }

    double now() {
        return health.current(turret, t.burst());
    }

    BlockDamageEvent punch(Mocks.TestPlayer p) {
        BlockDamageEvent e = mock(BlockDamageEvent.class);
        Block b = Mocks.block(at, Material.LODESTONE);
        when(e.getBlock()).thenReturn(b);
        when(e.getPlayer()).thenReturn(p.player);
        combat.onPunch(e);
        return e;
    }

    @Test
    void levelOneStartsFull() {
        assertEquals(40, health.max(turret, t.burst()));
        assertEquals(40, now());
    }

    @Test
    void punchesHurtWithACooldown() {
        punch(raider);
        assertEquals(35, now());
        punch(raider);
        assertEquals(35, now(), "too soon after the last hit");
        t.platform.now += 600;
        punch(raider);
        assertEquals(30, now());
        assertTrue(owner.lastMessage().contains("Raider"), owner.lastMessage());
        assertTrue(t.platform.sounds.stream().anyMatch(s -> s.startsWith("minecraft:block.anvil.land")));
        assertTrue(t.platform.visuals.numberTexts().contains("-5.0"), "damage numbers over the turret");
    }

    @Test
    void ownerTrustedAndCreativePlayersDontHurtIt() {
        t.platform.actions.melee.put(owner.id, 5.0);
        punch(owner);
        Mocks.TestPlayer friend = Mocks.player(t.platform, "Friend");
        t.platform.actions.melee.put(friend.id, 5.0);
        TrustedList.add(turret, friend.id, "Friend");
        punch(friend);
        raider.gameMode = GameMode.CREATIVE;
        punch(raider);
        assertEquals(40, now());
        t.edit("config.yml", "    owner: false\n    # Players on the trusted list", "    owner: true\n    # Players on the trusted list");
        t.platform.now += 1000;
        punch(owner);
        assertEquals(35, now(), "the owner may if the setting says so");
    }

    @Test
    void zeroHealthDestroysTheTurretAndDropsIt() {
        List<TurretService.Removal> how = new ArrayList<>();
        t.core.service().removalHooks.add((x, h, by) -> how.add(h));
        t.core.upgrades().setLevel(turret, 2);
        t.platform.actions.melee.put(raider.id, 100.0);
        BlockDamageEvent e = punch(raider);
        assertNull(t.core.turrets().byId(turret.id()));
        assertNull(t.platform.blocks.get(at), "the block is gone");
        assertEquals(List.of(TurretService.Removal.DESTROYED), how);
        assertEquals(1, t.platform.drops.size());
        assertEquals(2, t.platform.levelOf(t.platform.drops.get(0).item()), "keeps its level");
        assertTrue(owner.lastMessage().contains("destroyed"), owner.lastMessage());
        org.mockito.Mockito.verify(e).setCancelled(true);
        assertEquals(1, t.platform.visuals.blasts.size(), "a blast to show it");
    }

    @Test
    void destroyedTurretsCanDropNothing() {
        t.edit("config.yml", "    drop-turret-item: true", "    drop-turret-item: false");
        t.platform.actions.melee.put(raider.id, 100.0);
        punch(raider);
        assertNull(t.core.turrets().byId(turret.id()));
        assertTrue(t.platform.drops.isEmpty());
    }

    @Test
    void healsAfterADelayAndUpgradesAddHealth() {
        punch(raider);
        punch(raider); // cooldown
        t.platform.now += 1000;
        punch(raider);
        assertEquals(30, now());
        health.regenerate();
        assertEquals(30, now(), "waits after being hit");
        t.platform.now += 10_000;
        health.regenerate();
        health.regenerate();
        assertEquals(31, now(), "0.5 a second");
        t.core.upgrades().setLevel(turret, 2);
        assertEquals(51, now(), "the upgrade's extra 20 is added");
        assertEquals(60, health.max(turret, t.burst()));
        t.platform.now += 1_000_000;
        for (int i = 0; i < 30; i++) {
            health.regenerate();
        }
        assertEquals(60, now());
        assertFalse(turret.data().containsKey(TurretHealth.KEY), "nothing stored when full");
    }

    @Test
    void healthIsSaved() {
        punch(raider);
        t.core.stop();
        TestCore again = new TestCore(dir);
        Turret loaded = again.core.turrets().byId(turret.id());
        assertEquals(35, again.core.health().current(loaded, again.burst()));
    }

    @Test
    void projectilesHurtIt() {
        Arrow arrow = mock(Arrow.class);
        when(arrow.getShooter()).thenReturn(raider.player);
        when(arrow.getDamage()).thenReturn(2.0);
        when(arrow.getVelocity()).thenReturn(new Vector(0, 0, 3));
        ProjectileHitEvent e = mock(ProjectileHitEvent.class);
        Block hit = Mocks.block(at, Material.LODESTONE);
        when(e.getEntity()).thenReturn(arrow);
        when(e.getHitBlock()).thenReturn(hit);
        combat.onShot(e);
        assertEquals(34, now(), "2 x speed 3");
        Arrow skeletons = mock(Arrow.class);
        Skeleton skeleton = mock(Skeleton.class);
        when(skeletons.getShooter()).thenReturn(skeleton);
        when(skeletons.getDamage()).thenReturn(2.0);
        when(skeletons.getVelocity()).thenReturn(new Vector(0, 0, 1));
        when(e.getEntity()).thenReturn(skeletons);
        combat.onShot(e);
        assertEquals(32, now(), "mobs too");
        t.edit("config.yml", "    from-mobs: true", "    from-mobs: false");
        combat.onShot(e);
        assertEquals(32, now());
    }

    @Test
    void explosionsTakeHealthByDistance() {
        TNTPrimed tnt = mock(TNTPrimed.class);
        when(tnt.getSource()).thenReturn(raider.player);
        List<Block> blocks = new ArrayList<>(List.of(Mocks.block(at, Material.LODESTONE)));
        EntityExplodeEvent e = new EntityExplodeEvent(tnt, new Location(Mocks.WORLD, 3.5, 64.5, 0.5), blocks, 4f,
                org.bukkit.ExplosionResult.DESTROY);
        t.listener.onEntityExplode(e);
        assertTrue(blocks.isEmpty(), "the block itself never breaks");
        assertEquals(25, now(), 1e-9, "3 blocks away from a 6 block blast: half of 30");
        assertEquals(1, t.core.rules().tracker().trackedPlayers(), "the attacker is remembered");
        EntityExplodeEvent creeper = new EntityExplodeEvent(mock(Creeper.class), new Location(Mocks.WORLD, 0.5, 64.5, 0.5),
                new ArrayList<>(), 3f, org.bukkit.ExplosionResult.DESTROY);
        t.listener.onEntityExplode(creeper);
        assertNull(t.core.turrets().byId(turret.id()), "a creeper right next to it finishes it off");
    }

    @Test
    void aGunsExplodeEventOnlyKeepsTheTurretBlockOutOfTheBlockList() {
        // R3: a gun's blast takes the turrets' health itself (in the shooter's name, block damage on or off); the explode
        // event it sends to break blocks has the shooter as the exploding entity and must not hurt them a second time
        List<Block> blocks = new ArrayList<>(List.of(Mocks.block(at, Material.LODESTONE)));
        EntityExplodeEvent e = new EntityExplodeEvent(raider.player, new Location(Mocks.WORLD, 3.5, 64.5, 0.5), blocks, 0f,
                org.bukkit.ExplosionResult.DESTROY);
        double before = now();
        t.listener.onEntityExplode(e);
        assertTrue(blocks.isEmpty(), "the block itself never breaks");
        assertEquals(before, now(), 1e-9, "no second damage from the event");
        t.core.blast("world", 3.5, 64.5, 0.5, raider.player);
        assertEquals(before - 15, now(), 1e-9, "the gun's own call: 3 blocks away from a 6 block blast, half of 30");
    }

    @Test
    void switchedOffHealthMeansNoDamage() {
        t.edit("config.yml", "  # Switches health as a whole. When off, turrets can't be destroyed (explosions follow protection.explosion-proof above)\n  enabled: true",
                "  enabled: false");
        punch(raider);
        assertFalse(health.enabled(t.burst()));
        assertNotNull(t.core.turrets().byId(turret.id()));
        assertFalse(turret.data().containsKey(TurretHealth.KEY));
        assertFalse(tw.sunlittown.turrets.config.Lang.plain(t.core.displays().text(turret, t.burst())).contains("Health"));
    }

    @Test
    void typesCanHaveTheirOwnHealthRules() {
        t.edit("turrets/burst.yml", "on-hit: []", "on-hit: []\nhealth:\n  from-players:\n    multiplier: 2");
        punch(raider);
        assertEquals(30, now());
    }

    @Test
    void theFloatingTextShowsHealth() {
        punch(raider);
        String text = tw.sunlittown.turrets.config.Lang.plain(t.core.displays().text(turret, t.burst()));
        assertTrue(text.contains("Health: 35/40"), text);
    }

    @Test
    void adminsCanSetHealth() {
        Mocks.TestPlayer admin = Mocks.admin(t.platform, "Admin").with("ironroost.arsenal.turret.command.sethealth");
        TurretCommand cmd = new TurretCommand(t.core);
        Command c = mock(Command.class);
        cmd.onCommand(admin.player, c, "st", new String[]{"sethealth", turret.shortId(), "12.5"});
        assertEquals(12.5, now());
        assertEquals(t.msg("sethealth.done", "id", turret.shortId(), "health", "12.5", "max_health", "40"), admin.lastMessage());
        cmd.onCommand(admin.player, c, "st", new String[]{"sethealth", turret.shortId(), "full"});
        assertEquals(40, now());
        cmd.onCommand(admin.player, c, "st", new String[]{"sethealth", turret.shortId(), "41"});
        assertEquals(t.msg("command.bad-health", "max", "40"), admin.lastMessage());
        cmd.onCommand(raider.player, c, "st", new String[]{"sethealth", turret.shortId(), "1"});
        assertEquals(40, now(), "players may not");
        cmd.onCommand(admin.player, c, "st", new String[]{"info", turret.shortId()});
        assertTrue(admin.messages.stream().anyMatch(m -> m.contains("40/40")), admin.messages.toString());
        assertEquals(List.of("full"), cmd.onTabComplete(admin.player, c, "st", new String[]{"sethealth", turret.shortId(), ""}));
    }
}
