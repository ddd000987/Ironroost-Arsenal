package tw.sunlittown.turrets.type;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import tw.sunlittown.ironroost.weapon.WeaponDef;
import tw.sunlittown.turrets.combat.BurstAttack;
import tw.sunlittown.ironroost.target.Targeting;
import tw.sunlittown.ironroost.target.Priority;
import tw.sunlittown.ironroost.target.TargetCategory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class TypeLoaderTest {

    /** One weapon, burst, with no numbers of its own: the turret files below set them all. */
    static final WeaponDef BURST = new WeaponDef("burst", "hitscan", "weapons/burst.yml", yaml("id: burst\nbehavior: hitscan\n"));
    static final BurstAttack HITSCAN = new BurstAttack();

    final TypeLoader loader = new TypeLoader(b -> Set.of("LODESTONE", "DISPENSER", "OBSERVER").contains(b),
            w -> w.equals("burst") ? BURST : null, b -> b.equals("hitscan") ? HITSCAN : null, null);

    static YamlConfiguration yaml(String text) {
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.loadFromString(text);
        } catch (InvalidConfigurationException e) {
            throw new IllegalStateException(e);
        }
        return y;
    }

    Map<String, TurretType> load(List<String> problems, String... files) {
        Map<String, YamlConfiguration> m = new LinkedHashMap<>();
        for (int i = 0; i < files.length; i++) {
            m.put("t" + i + ".yml", yaml(files[i]));
        }
        return loader.load(m, Targeting.DEFAULTS, problems);
    }

    @Test
    void levelsInheritFromTheLevelBelow() {
        List<String> problems = new ArrayList<>();
        Map<String, TurretType> types = load(problems, """
                id: sniper
                display-name: "<red>Sniper"
                block: DISPENSER
                weapon: burst
                levels:
                  1: {range: 20, damage: 6, cooldown-ticks: 40, max-targets: 1, accuracy: 0.8}
                  2: {damage: 9}
                  3: {range: 30, max-targets: 2}
                """);
        assertEquals(List.of(), problems);
        TurretType t = types.get("sniper");
        assertEquals(3, t.maxLevel());
        assertEquals(20, t.stats(2).range());
        assertEquals(9, t.stats(2).damage());
        assertEquals(40, t.stats(3).cooldownTicks());
        assertEquals(30, t.stats(3).range());
        assertEquals(9, t.stats(3).damage());
        assertEquals(2, t.stats(3).maxTargets());
        assertEquals(0.8, t.stats(3).accuracy());
        assertEquals(t.stats(3), t.stats(99), "levels above the top use the top level");
        assertEquals("ironroost.arsenal.turret.place.sniper", t.permission());
    }

    @Test
    void badFilesAreSkippedWithAReason() {
        List<String> problems = new ArrayList<>();
        Map<String, TurretType> types = load(problems,
                "id: 'Bad Id!'\nblock: LODESTONE\nweapon: burst\nlevels: {1: {range: 5}}\n",
                "id: noblock\nblock: NOT_REAL\nweapon: burst\nlevels: {1: {range: 5}}\n",
                "id: noattack\nblock: OBSERVER\nweapon: laser\nlevels: {1: {range: 5}}\n",
                "id: gap\nblock: LODESTONE\nweapon: burst\nlevels: {1: {range: 5}, 3: {range: 6}}\n");
        assertEquals(Set.of("gap"), types.keySet(), "a gap in levels keeps the levels before it");
        assertEquals(1, types.get("gap").maxLevel());
        assertTrue(problems.size() >= 4, problems.toString());
    }

    @Test
    void numbersAreKeptInRange() {
        List<String> problems = new ArrayList<>();
        Map<String, TurretType> types = load(problems, """
                id: odd
                block: LODESTONE
                weapon: burst
                muzzle-height: 9
                levels:
                  1: {range: 500, damage: -3, cooldown-ticks: 0, max-targets: 0, accuracy: 4}
                """);
        TurretType t = types.get("odd");
        assertNotNull(t);
        assertEquals(64, t.stats(1).range());
        assertEquals(0, t.stats(1).damage());
        assertTrue(t.stats(1).cooldownTicks() >= 1);
        assertEquals(1, t.stats(1).maxTargets());
        assertEquals(1.0, t.stats(1).accuracy());
        assertEquals(3.0, t.muzzleHeight());
        assertFalse(problems.isEmpty());
    }

    @Test
    void sameIdOrSameBlockIsReported() {
        List<String> problems = new ArrayList<>();
        Map<String, TurretType> types = load(problems,
                "id: a\nblock: LODESTONE\nweapon: burst\nlevels: {1: {range: 5}}\n",
                "id: a\nblock: OBSERVER\nweapon: burst\nlevels: {1: {range: 5}}\n",
                "id: b\nblock: LODESTONE\nweapon: burst\nlevels: {1: {range: 5}}\n");
        assertEquals(Set.of("a", "b"), types.keySet());
        assertEquals("LODESTONE", types.get("a").block());
        assertEquals(2, problems.size(), problems.toString());
    }

    @Test
    void lockedOptionsAndPrioritiesAndTargetingOverrides() {
        List<String> problems = new ArrayList<>();
        Map<String, TurretType> types = load(problems, """
                id: guard
                block: OBSERVER
                weapon: burst
                defaults:
                  targets: {players: true, monsters: false}
                  priority: LOWEST_HEALTH
                player-can-change: {players: false, priority: false}
                allowed-priorities: [LOWEST_HEALTH, CLOSEST, NOT_A_PRIORITY]
                targeting: {line-of-sight: false, ignore-named-mobs: true}
                levels: {1: {range: 8}}
                """);
        TurretType t = types.get("guard");
        assertTrue(t.defaults().targets(TargetCategory.PLAYERS));
        assertFalse(t.defaults().targets(TargetCategory.MONSTERS));
        assertEquals(Priority.LOWEST_HEALTH, t.defaults().priority());
        assertFalse(t.canChange("players"));
        assertFalse(t.canChange("priority"));
        assertTrue(t.canChange("monsters"));
        assertEquals(List.of(Priority.LOWEST_HEALTH, Priority.CLOSEST), t.allowedPriorities());
        assertFalse(t.targeting().lineOfSight());
        assertTrue(t.targeting().ignoreNamedMobs());
        assertTrue(t.targeting().ignoreInvisible(), "the rest comes from config.yml");
        assertEquals(1, problems.size(), problems.toString());
    }

    @Test
    void disabledTypeIsSkippedQuietly() {
        List<String> problems = new ArrayList<>();
        Map<String, TurretType> types = load(problems, "id: off\nenabled: false\nblock: LODESTONE\nweapon: burst\nlevels: {1: {range: 5}}\n");
        assertTrue(types.isEmpty());
    }

    @Test
    void aMuzzleHeightThatIsNoNumberIsReported() {
        List<String> problems = new ArrayList<>();
        TurretType t = load(problems, "id: odd\nblock: LODESTONE\nweapon: burst\nmuzzle-height: .nan\nlevels: {1: {range: 5}}\n").get("odd");
        assertEquals(1.2, t.muzzleHeight());
        assertTrue(problems.stream().anyMatch(x -> x.contains("muzzle-height")), problems.toString());
    }
}
