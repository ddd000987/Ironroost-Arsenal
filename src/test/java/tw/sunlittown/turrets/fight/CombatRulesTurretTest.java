package tw.sunlittown.turrets.fight;

import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Zombie;
import org.bukkit.event.block.BlockDamageEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.combat.DamageOutcome;
import tw.sunlittown.turrets.health.TurretHealth;
import tw.sunlittown.turrets.listener.CombatListener;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.EntityActions;
import tw.sunlittown.turrets.platform.TownBridge;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Armour wear only for real hits, the grace for a hidden target, NaN damage and who counts as a turret's attacker. */
class CombatRulesTurretTest {

    @TempDir
    Path dir;
    TestCore t;
    Mocks.TestPlayer owner;
    Turret turret;
    BlockPos at = TestCore.pos(0, 64, 0);
    Zombie zombie;

    @BeforeEach
    void setUp() {
        t = new TestCore(dir);
        owner = Mocks.player(t.platform, "Owner");
        turret = t.place(owner, at);
        zombie = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 5, 64, 0, 20);
        t.platform.entities.add(zombie);
    }

    private void pluginArmour() {
        t.edit("config.yml", "  mode: GAME\n  plugin:", "  mode: PLUGIN\n  plugin:");
    }

    @Test
    void aCancelledHitWearsNoArmourAndNoShield() {
        pluginArmour();
        t.platform.actions.armor.put(zombie, new EntityActions.Armor(10, 0));
        t.platform.damageOutcome = e -> DamageOutcome.CANCELLED;
        t.fire();
        assertTrue(t.platform.actions.armorWear.isEmpty(), t.platform.actions.armorWear.toString());

        t.platform.actions.blocking.add(zombie);
        t.edit("config.yml", "    shield-reduction: 1.0", "    shield-reduction: 0.9");
        t.fire();
        assertTrue(t.platform.actions.shieldWear.isEmpty(), t.platform.actions.shieldWear.toString());

        t.platform.damageOutcome = e -> DamageOutcome.DEALT;
        t.fire();
        assertFalse(t.platform.actions.shieldWear.isEmpty());
        assertFalse(t.platform.actions.armorWear.isEmpty());
    }

    @Test
    void anAutomaticTargetBehindAWallForAMomentStaysLocked() {
        t.core.ticker().runTicks(5);
        long shots = hits();
        assertTrue(shots > 0);
        t.platform.behindWalls.add(zombie);
        t.core.ticker().runTicks(25);
        assertEquals(shots, hits(), "never through the wall");
        assertEquals(List.of(zombie), t.core.ticker().runtime(turret).lock().targets(), "still locked");
        t.platform.behindWalls.remove(zombie);
        t.core.ticker().runTicks(20);
        assertTrue(hits() > shots);
        t.platform.behindWalls.add(zombie);
        t.core.ticker().runTicks(80);
        assertTrue(t.core.ticker().runtime(turret).lock().isEmpty(), "hidden too long: given up");
    }

    private long hits() {
        return t.platform.hits.stream().filter(h -> h.target() == zombie).count();
    }

    @Test
    void damageThatIsNoNumberIsNoHit() {
        t.core.hooks().damageModifiers.add(new tw.sunlittown.turrets.combat.CombatHooks.DamageModifier() {
            public String id() { return "nan"; }
            public double modify(tw.sunlittown.turrets.combat.FireContext ctx, org.bukkit.entity.LivingEntity target, double damage) {
                return Double.NaN;
            }
        });
        List<Object> struck = new java.util.ArrayList<>();
        t.core.hooks().hitListeners.add(new tw.sunlittown.turrets.combat.CombatHooks.HitListener() {
            public String id() { return "seen"; }
            public void onHit(tw.sunlittown.turrets.combat.FireContext ctx, org.bukkit.entity.LivingEntity target, double amount) {
                struck.add(target);
            }
        });
        t.fire();
        assertTrue(struck.isEmpty(), "no on-hit effects");
        t.core.health().damage(turret, Double.NaN, TurretHealth.Cause.EXPLOSION, null);
        assertEquals(t.core.health().max(turret, t.burst()), t.core.health().current(turret, t.burst()));
    }

    private void punch(Mocks.TestPlayer p) {
        BlockDamageEvent e = mock(BlockDamageEvent.class);
        Block b = Mocks.block(at, Material.LODESTONE);
        when(e.getBlock()).thenReturn(b);
        when(e.getPlayer()).thenReturn(p.player);
        new CombatListener(t.core).onPunch(e);
    }

    private boolean aggressor(Mocks.TestPlayer p) {
        return t.core.rules().tracker().isAggressor(p.id, t.core.rules().rules("burst").peacekeeping(), at, 12,
                t.platform.nowMillis());
    }

    @Test
    void theHitThatDestroysATurretIsRecorded() {
        Mocks.TestPlayer raider = Mocks.player(t.platform, "Raider");
        t.platform.actions.melee.put(raider.id, 100.0);
        punch(raider);
        assertNull(t.core.turrets().byId(turret.id()));
        assertTrue(aggressor(raider));
    }

    @Test
    void aTownFriendsStrayHitDoesNotMakeThemAnAttacker() {
        t.platform.townyInstalled = true;
        Mocks.TestPlayer mate = Mocks.player(t.platform, "Townmate");
        Mocks.TestPlayer stranger = Mocks.player(t.platform, "Stranger");
        t.platform.towns.townOf.put(owner.id, "sun");
        t.platform.towns.townOf.put(mate.id, "sun");
        t.core.rules().recordTurretAttack(mate.player, turret);
        t.core.rules().recordTurretAttack(stranger.player, turret);
        assertFalse(aggressor(mate));
        assertTrue(aggressor(stranger));

        t.edit("config.yml", "protect-same-town: true", "protect-same-town: false");
        t.core.rules().recordTurretAttack(mate.player, turret);
        assertTrue(aggressor(mate), "a town mate turrets don't spare counts like anyone");
    }
}
