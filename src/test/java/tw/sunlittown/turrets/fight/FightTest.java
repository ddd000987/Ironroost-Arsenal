package tw.sunlittown.turrets.fight;

import org.bukkit.entity.Cow;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Zombie;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.listener.CombatListener;
import tw.sunlittown.turrets.platform.EntityActions;
import tw.sunlittown.turrets.testkit.FakeActions;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Critical hits, armour and shields, on-hit effects and what killed mobs drop. */
class FightTest {

    @TempDir
    Path dir;
    TestCore t;
    Mocks.TestPlayer owner;
    Zombie zombie;

    @BeforeEach
    void setUp() {
        t = new TestCore(dir);
        owner = Mocks.player(t.platform, "Owner");
        t.place(owner, TestCore.pos(0, 64, 0));
        zombie = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 5, 64, 0, 20);
        t.platform.entities.add(zombie);
    }

    double damageTo(Object target) {
        return t.platform.hits.stream().filter(h -> h.target() == target).mapToDouble(FakePlatform.Hit::amount).sum();
    }

    // ------------------------------------------------------------------ critical hits

    @Test
    void levelOneNeverCrits() {
        for (int i = 0; i < 50; i++) {
            t.fire();
        }
        assertEquals(50 * 4.0, damageTo(zombie), 1e-9);
        assertFalse(t.platform.visuals.numberTexts().stream().anyMatch(s -> s.endsWith("!")));
    }

    @Test
    void critsMultiplyDamageAndShowTheirOwnNumber() {
        t.edit("turrets/burst.yml", "    crit-chance: 0\n    crit-multiplier: 1.5", "    crit-chance: 1\n    crit-multiplier: 2");
        t.fire();
        assertEquals(8.0, damageTo(zombie), 1e-9);
        assertTrue(t.platform.visuals.numberTexts().contains("-8.0!"), t.platform.visuals.numberTexts().toString());
        assertTrue(t.platform.visuals.sounds.contains("minecraft:entity.player.attack.crit"));
        assertTrue(t.platform.visuals.particles.contains("CRIT"));
    }

    @Test
    void someCritsAtAFewPercent() {
        t.edit("turrets/burst.yml", "    crit-chance: 0\n    crit-multiplier: 1.5", "    crit-chance: 0.3\n    crit-multiplier: 1.5");
        int crits = 0;
        for (int i = 0; i < 200; i++) { // the turret holds 256 arrows
            t.platform.hits.clear();
            t.fire();
            if (damageTo(zombie) > 4.0) {
                crits++;
            }
        }
        assertTrue(crits > 40 && crits < 80, "about 30%: " + crits);
    }

    @Test
    void critsCanBeSwitchedOff() {
        t.edit("turrets/burst.yml", "    crit-chance: 0\n    crit-multiplier: 1.5", "    crit-chance: 1\n    crit-multiplier: 2");
        t.edit("config.yml", "  # Switches critical hits\n  enabled: true", "  # Switches critical hits\n  enabled: false");
        t.fire();
        assertEquals(4.0, damageTo(zombie), 1e-9);
    }

    // ------------------------------------------------------------------ armour and shields

    @Test
    void gameModeLeavesArmourToTheGame() {
        t.platform.actions.armor.put(zombie, new EntityActions.Armor(10, 0));
        t.fire();
        assertEquals(4.0, damageTo(zombie), 1e-9);
        assertEquals("minecraft:arrow", t.platform.damageTypes.getLast());
        assertTrue(t.platform.actions.armorWear.isEmpty());
    }

    @Test
    void pluginModeUsesTheArmourFormulaAndWearsArmour() {
        t.edit("config.yml", "  mode: GAME\n  plugin:", "  mode: PLUGIN\n  plugin:");
        t.platform.actions.armor.put(zombie, new EntityActions.Armor(10, 0));
        t.fire();
        // 10 armour against 4 damage: max(10 - 4/2, 2) = 8 points, so 8/25 is stopped
        assertEquals(4.0 * (1 - 8.0 / 25), damageTo(zombie), 1e-9);
        assertEquals("minecraft:generic", t.platform.damageTypes.getLast(), "the game must not count armour again");
        assertEquals(1, t.platform.actions.armorWear.get(zombie));
        assertEquals(4.0 * (1 - 8.0 / 25), ArmorRules.afterArmor(4, 10, 0), 1e-9);
        assertEquals(10 * (1 - 15.0 / 25), ArmorRules.afterArmor(10, 20, 0), 1e-9);
        assertEquals(10 * (1 - 17.5 / 25), ArmorRules.afterArmor(10, 20, 8), 1e-9, "toughness keeps more of the armour");
        assertEquals(50 * (1 - 4.0 / 25), ArmorRules.afterArmor(50, 20, 0), 1e-9, "never less than a fifth of the armour");
    }

    @Test
    void shieldsBlockFacingHits() {
        t.edit("config.yml", "  mode: GAME\n  plugin:", "  mode: PLUGIN\n  plugin:");
        t.platform.actions.blocking.add(zombie);
        t.fire();
        assertEquals(0, damageTo(zombie), 1e-9);
        assertEquals(5, t.platform.actions.shieldWear.get(zombie));
        assertTrue(t.platform.visuals.numberTexts().contains("blocked"), t.platform.visuals.numberTexts().toString());

        t.edit("config.yml", "    shield-reduction: 1.0", "    shield-reduction: 0.5");
        t.platform.hits.clear();
        t.fire();
        assertEquals(2.0, damageTo(zombie), 1e-9);
    }

    @Test
    void noneModeIgnoresArmourAndShields() {
        t.edit("config.yml", "  mode: GAME\n  plugin:", "  mode: NONE\n  plugin:");
        t.platform.actions.armor.put(zombie, new EntityActions.Armor(20, 8));
        t.platform.actions.blocking.add(zombie);
        t.fire();
        assertEquals(4.0, damageTo(zombie), 1e-9);
        assertEquals("minecraft:generic", t.platform.damageTypes.getLast());
    }

    @Test
    void aTypeCanHaveItsOwnArmourRules() {
        t.edit("turrets/burst.yml", "on-hit: []", "on-hit: []\narmor:\n  mode: PLUGIN");
        t.platform.actions.armor.put(zombie, new EntityActions.Armor(10, 0));
        t.fire();
        assertEquals(4.0 * (1 - 8.0 / 25), damageTo(zombie), 1e-9);
    }

    // ------------------------------------------------------------------ on-hit effects

    static final String EFFECTS = """
            on-hit:
              - type: potion
                effect: POISON
                seconds: 2
                amplifier: 1
              - type: fire
                seconds: 3
              - type: knockback
                strength: 0.8
              - type: potion
                effect: GLOWING
                targets: PLAYERS
              - type: command
                command: "/say {target} was hit by {owner} for {amount}"
            """;

    @Test
    void hitsApplyTheTypesEffects() {
        t.edit("turrets/burst.yml", "on-hit: []\n", EFFECTS);
        t.fire();
        assertEquals(List.of(new FakeActions.Potion(zombie, "POISON", 40, 1)), t.platform.actions.potions,
                "the glowing is for players only");
        assertEquals(60, t.platform.actions.fire.get(zombie));
        assertEquals(1, t.platform.actions.pushes.size());
        assertEquals(0.8, t.platform.actions.pushes.getFirst().strength(), 1e-9);
        assertTrue(t.platform.actions.commands.isEmpty(), "commands are off until an admin turns them on");
    }

    @Test
    void commandsRunOnlyWhenAllowedAndNotTooOften() {
        t.edit("turrets/burst.yml", "on-hit: []\n", EFFECTS);
        t.edit("config.yml", "    enabled: false\n    # Most such commands", "    enabled: true\n    # Most such commands");
        t.edit("config.yml", "    max-per-second: 20", "    max-per-second: 2");
        t.fire();
        assertEquals(List.of("say zombie was hit by Owner for 4.0"), t.platform.actions.commands);
        t.fire();
        t.fire();
        assertEquals(2, t.platform.actions.commands.size(), "two a second at most");
        t.platform.now += 1000;
        t.fire();
        assertEquals(3, t.platform.actions.commands.size());
    }

    @Test
    void levelsCanChangeTheEffectsAndBadOnesAreReported() {
        t.edit("turrets/burst.yml", "on-hit: []\n", EFFECTS.replace("type: fire", "type: lightning"));
        assertTrue(t.core.problems().stream().anyMatch(p -> p.contains("lightning")), t.core.problems().toString());
        t.edit("turrets/burst.yml", "    crit-chance: 0.05\n", "    crit-chance: 0.05\n    on-hit:\n      - type: freeze\n        seconds: 5\n");
        t.core.upgrades().setLevel(t.core.turrets().all().iterator().next(), 2);
        t.fire();
        assertEquals(100, t.platform.actions.frozen.get(zombie));
        assertTrue(t.platform.actions.potions.isEmpty(), "level 2 has only the freeze");
    }

    @Test
    void effectsCanBeSwitchedOffEverywhere() {
        t.edit("turrets/burst.yml", "on-hit: []\n", EFFECTS);
        t.edit("config.yml", "  # Switches hit effects as a whole\n  enabled: true", "  # Switches hit effects as a whole\n  enabled: false");
        t.fire();
        assertTrue(t.platform.actions.potions.isEmpty());
        assertTrue(t.platform.actions.fire.isEmpty());
    }

    // ------------------------------------------------------------------ what killed mobs drop

    EntityDeathEvent death(Object who, List<ItemStack> drops) {
        EntityDeathEvent e = mock(EntityDeathEvent.class);
        when(e.getEntity()).thenReturn((org.bukkit.entity.LivingEntity) who);
        when(e.getDrops()).thenReturn(drops);
        return e;
    }

    @Test
    void killedMobsDropAsUsualByDefault() {
        t.fire();
        List<ItemStack> drops = new ArrayList<>(List.of(mock(ItemStack.class)));
        EntityDeathEvent e = death(zombie, drops);
        new CombatListener(t.core).onDeath(e);
        assertEquals(1, drops.size());
        verify(e, never()).setDroppedExp(0);
    }

    @Test
    void killedMonstersCanDropNothing() {
        t.edit("config.yml", "  monsters:\n    drop-items: true\n    drop-exp: true", "  monsters:\n    drop-items: false\n    drop-exp: false");
        t.fire();
        List<ItemStack> drops = new ArrayList<>(List.of(mock(ItemStack.class)));
        EntityDeathEvent e = death(zombie, drops);
        new CombatListener(t.core).onDeath(e);
        assertTrue(drops.isEmpty());
        verify(e).setDroppedExp(0);

        Cow cow = Mocks.mob(Cow.class, EntityType.COW, 30, 64, 0, 10);
        assertNull(t.core.killDrops().onDeath(cow), "the turret never touched it");
    }

    @Test
    void lateDeathsOnlyCountForAFewSeconds() {
        t.edit("config.yml", "  monsters:\n    drop-items: true\n    drop-exp: true", "  monsters:\n    drop-items: false\n    drop-exp: true");
        t.fire();
        t.platform.now += 3000;
        assertEquals(new KillDrops.Drops(false, true), t.core.killDrops().onDeath(zombie), "burned to death soon after");
        t.fire();
        t.platform.now += 6000;
        assertNull(t.core.killDrops().onDeath(zombie), "too long after");
    }

    // ------------------------------------------------------------------ M06: a cancelled hit has no effects (R07, H02)

    @Test
    void aHitAnotherPluginCancelsHasNoEffectsButStillCostsItsShot() {
        t.edit("turrets/burst.yml", "on-hit: []\n", EFFECTS);
        t.edit("config.yml", "    enabled: false\n    # Most such commands", "    enabled: true\n    # Most such commands");
        var turret = t.core.turrets().all().iterator().next();
        for (var outcome : new tw.sunlittown.ironroost.combat.DamageOutcome[] {
                tw.sunlittown.ironroost.combat.DamageOutcome.CANCELLED, tw.sunlittown.ironroost.combat.DamageOutcome.UNKNOWN}) {
            t.platform.damageOutcome = e -> outcome;
            long ammo = turret.ammo();
            int refused = t.platform.refusedHits.size();
            t.fire();
            assertEquals(refused + 1, t.platform.refusedHits.size(), outcome + ": the server was asked");
            assertEquals(0, damageTo(zombie), 1e-9, outcome::toString);
            assertTrue(t.platform.actions.potions.isEmpty(), outcome + ": no poison");
            assertTrue(t.platform.actions.fire.isEmpty(), outcome + ": no fire");
            assertTrue(t.platform.actions.pushes.isEmpty(), outcome + ": no knockback");
            assertTrue(t.platform.actions.commands.isEmpty(), outcome + ": no command");
            assertTrue(t.platform.visuals.numberTexts().isEmpty(), outcome + ": no damage number");
            assertEquals(0, t.core.killDrops().remembered(), outcome + ": not noted as the turret's hit");
            assertEquals(ammo - 1, turret.ammo(), outcome + ": the shot was fired, so it is paid (plan 4.3)");
        }
        t.platform.damageOutcome = e -> tw.sunlittown.ironroost.combat.DamageOutcome.DEALT;
        t.fire();
        assertEquals(4.0, damageTo(zombie), 1e-9);
        assertFalse(t.platform.actions.potions.isEmpty(), "a hit that lands has its effects");
        assertEquals(1, t.platform.actions.commands.size());
    }

    @Test
    void aShieldThatBlocksEverythingStillCountsAsAHitWithoutDamage() {
        // a hit fully stopped before the server is asked (here: no damage at all) is not a cancelled hit
        t.edit("weapons/burst.yml", "damage: 4.0", "damage: 0.0");
        t.edit("turrets/burst.yml", "on-hit: []\n", EFFECTS);
        t.fire();
        assertTrue(t.platform.hits.isEmpty(), "no damage asked for");
        assertTrue(t.platform.refusedHits.isEmpty());
        assertFalse(t.platform.actions.potions.isEmpty(), "a hit meant to do no damage keeps its effects");
    }
}
