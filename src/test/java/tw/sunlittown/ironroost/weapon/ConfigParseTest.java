package tw.sunlittown.ironroost.weapon;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import tw.sunlittown.ironroost.config.ConfigProblems;
import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.ironroost.target.Targeting;
import tw.sunlittown.turrets.type.TurretType;
import tw.sunlittown.turrets.type.TypeLoader;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.*;

/** The weapon and unit-type files of plan section 6.3: layers, overrides, sharing and every kind of mistake. */
class ConfigParseTest {

    record Behavior(String id, Set<UnitKind> kinds) implements WeaponBehavior {
    }

    static final Map<String, WeaponBehavior> BEHAVIORS = Map.of(
            "hitscan", new Behavior("hitscan", Set.of(UnitKind.TURRET, UnitKind.DRONE)),
            "siege", new Behavior("siege", Set.of(UnitKind.TURRET)));

    static final String MACHINE_GUN_WEAPON = """
            id: machine_gun
            behavior: hitscan
            cooldown-ticks: 2
            accuracy: 1.0
            damage:
              min: 3.5
              max: 5.0
              bonus-roll-chance: 0.45
            ammo:
              required: true
              items: [light]
              rounds-per-shot: 1
            targeting:
              max-targets: 1
              line-of-sight: true
            """;

    static final String MACHINE_GUN_DRONE = """
            id: machine_gun
            weapon: machine_gun
            scan-interval-ticks: 3
            wear-every-rounds: 15
            groups:
              default:
                levels:
                  1:
                    range: 10
                    max-ammo: 128
                    health: 50
            """;

    static final String MG_TURRET = """
            id: mg_example
            enabled: true
            block: DISPENSER
            weapon: machine_gun
            levels:
              1:
                range: 24
                max-ammo: 512
                health: 200
            """;

    static YamlConfiguration yaml(String text) {
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.loadFromString(text);
        } catch (InvalidConfigurationException e) {
            throw new IllegalStateException(e);
        }
        return y;
    }

    static Map<String, YamlConfiguration> files(String... nameThenText) {
        Map<String, YamlConfiguration> m = new LinkedHashMap<>();
        for (int i = 0; i < nameThenText.length; i += 2) {
            m.put(nameThenText[i], yaml(nameThenText[i + 1]));
        }
        return m;
    }

    final ConfigProblems problems = new ConfigProblems();

    Map<String, WeaponDef> weapons(String... nameThenText) {
        return new WeaponLoader(BEHAVIORS::get, List.of("hitscan", "siege")).load(files(nameThenText), problems);
    }

    Map<String, UnitTypeDef> drones(Map<String, WeaponDef> weapons, String globals, String... nameThenText) {
        return new DroneTypeLoader(weapons::get, BEHAVIORS::get).load(files(nameThenText), globals == null ? null : yaml(globals), problems);
    }

    Map<String, TurretType> turrets(Map<String, WeaponDef> weapons, String globals, String... nameThenText) {
        return new TypeLoader(b -> Set.of("DISPENSER", "LODESTONE").contains(b), weapons::get, BEHAVIORS::get,
                globals == null ? null : yaml(globals)).load(files(nameThenText), Targeting.DEFAULTS, problems);
    }

    @Test
    void aUnitsAmmoChoiceReplacesTheWeaponsOtherOne() {
        Map<String, WeaponDef> w = weapons("machine_gun.yml", MACHINE_GUN_WEAPON);
        TurretType all = turrets(w, null, "mg.yml", MG_TURRET + "ammo:\n  accept-all: true\n").get("mg_example");
        assertTrue(all.section().getBoolean("ammo.accept-all"));
        assertFalse(all.section().contains("ammo.items"), "the weapon's list is replaced");

        Map<String, WeaponDef> any = weapons("machine_gun.yml",
                MACHINE_GUN_WEAPON.replace("items: [light]", "accept-all: true"));
        TurretType listed = turrets(any, null, "mg.yml", MG_TURRET + "ammo:\n  items: [arrow]\n").get("mg_example");
        assertFalse(listed.section().getBoolean("ammo.accept-all"), "the weapon's accept-all is replaced");
        assertEquals(List.of("arrow"), listed.section().getStringList("ammo.items"));
    }

    @Test
    void theExampleFilesOfSection63Read() {
        Map<String, WeaponDef> w = weapons("machine_gun.yml", MACHINE_GUN_WEAPON);
        assertEquals(List.of(), problems);
        WeaponDef mg = w.get("machine_gun");
        assertEquals("hitscan", mg.behavior());
        assertEquals(List.of("light"), mg.section().getStringList("ammo.items"));

        UnitTypeDef drone = drones(w, null, "machine_gun.yml", MACHINE_GUN_DRONE).get("machine_gun");
        assertEquals(List.of(), problems);
        UnitCatalog catalog = new UnitCatalog(7, w, List.of(drone));
        ResolvedStats s = catalog.stats(UnitKind.DRONE, "machine_gun", "default", 1);
        assertEquals(10, s.range());
        assertEquals(128, s.maxAmmo(-1));
        assertEquals(50, s.health(-1));
        assertEquals(3, s.scanIntervalTicks(5), "searches for targets every 3 ticks");
        assertEquals(2, s.cooldownTicks(), "and fires every 2, from the weapon: the two are separate");
        assertEquals(15, s.wearEveryRounds());
        assertEquals(3.5, s.values().damage());
        assertEquals(5.0, s.values().damageMax());
        assertEquals(0.45, s.values().bonusRollChance(), "the old chance stays a damage roll, not a hit chance");
        assertEquals(1.0, s.values().accuracy());
        assertEquals(1, s.values().maxTargets());
        assertEquals(7, s.configVersion());
        assertEquals("machine_gun", s.weaponId());
    }

    @Test
    void aDroneAndATurretShareOneWeaponAndEachSetsItsOwnRangeAndCapacity() {
        Map<String, WeaponDef> w = weapons("machine_gun.yml", MACHINE_GUN_WEAPON);
        UnitTypeDef drone = drones(w, null, "machine_gun.yml", MACHINE_GUN_DRONE).get("machine_gun");
        TurretType turret = turrets(w, null, "mg_example.yml", MG_TURRET).get("mg_example");
        assertEquals(List.of(), problems);
        assertSame(drone.weapon(), turret.weapon(), "one weapon definition");
        UnitCatalog c = new UnitCatalog(1, w, List.of(drone, turret.unitType()));
        ResolvedStats d = c.stats(UnitKind.DRONE, "machine_gun", null, 1);
        ResolvedStats t = c.stats(UnitKind.TURRET, "mg_example", null, 1);
        assertEquals(10, d.range());
        assertEquals(24, t.range());
        assertEquals(128, d.maxAmmo(-1));
        assertEquals(512, t.maxAmmo(-1));
        assertEquals(d.cooldownTicks(), t.cooldownTicks(), "the weapon's cooldown for both");
        assertEquals(d.values().damage(), t.values().damage());
        assertEquals(3.5, turret.stats(1).damage());
        assertEquals(5.0, turret.stats(1).extra("damage-max", 0));
        assertEquals(List.of("light"), turret.section().getStringList("ammo.items"), "the turret gets the weapon's ammo");
    }

    @Test
    void layersApplyInOrderAndEachLevelStartsFromTheOneBelow() {
        Map<String, WeaponDef> w = weapons("gun.yml", """
                id: gun
                behavior: hitscan
                range: 12
                damage: 4
                cooldown-ticks: 20
                health: 30
                """);
        Map<String, UnitTypeDef> d = drones(w, "health: 10\nmax-ammo: 64\naccuracy: 0.5\n", "gun.yml", """
                id: gun
                weapon: gun
                damage: 6
                groups:
                  default:
                    levels:
                      1: {}
                      2: {range: 14}
                      3: {cooldown-ticks: 10}
                  vip:
                    health: 80
                    levels:
                      1: {range: 16}
                """);
        assertEquals(List.of(), problems);
        UnitCatalog c = new UnitCatalog(1, w, d.values());
        ResolvedStats l1 = c.stats(UnitKind.DRONE, "gun", "default", 1);
        assertEquals(0.5, l1.values().accuracy(), "global value nobody overrides");
        assertEquals(64, l1.maxAmmo(-1), "global value");
        assertEquals(30, l1.health(-1), "the weapon wins over the global value");
        assertEquals(12, l1.range(), "the weapon's range");
        assertEquals(6, l1.values().damage(), "the type wins over the weapon");
        ResolvedStats l3 = c.stats(UnitKind.DRONE, "gun", "default", 3);
        assertEquals(14, l3.range(), "level 3 keeps level 2's range");
        assertEquals(10, l3.cooldownTicks());
        assertEquals(l3, c.stats(UnitKind.DRONE, "gun", "default", 99), "levels above the top use the top");
        assertEquals(c.stats(UnitKind.DRONE, "gun", "default", 1), c.stats(UnitKind.DRONE, "gun", "default", 0));
        ResolvedStats vip = c.stats(UnitKind.DRONE, "gun", "vip", 1);
        assertEquals(80, vip.health(-1), "the group wins over the type and weapon");
        assertEquals(16, vip.range(), "the group's level wins over the group");
        assertEquals(6, vip.values().damage(), "the type's value reaches every group");
        assertEquals(1, d.get("gun").maxLevel("vip"), "a group doesn't take levels from default");
        assertEquals(c.stats(UnitKind.DRONE, "gun", "default", 2), c.stats(UnitKind.DRONE, "gun", "elite", 2),
                "a group the type doesn't have uses default");
    }

    @Test
    void listsAreReplacedAndSectionsMergedKeyByKey() {
        Map<String, WeaponDef> w = weapons("gun.yml", """
                id: gun
                behavior: hitscan
                ammo: {required: true, items: [arrow, shell], rounds-per-shot: 2}
                effects: {particle: CRIT, shoot-sound: "minecraft:entity.arrow.shoot"}
                """);
        TurretType t = turrets(w, null, "t.yml", """
                id: t
                block: LODESTONE
                weapon: gun
                ammo: {items: [tnt]}
                effects: {particle: FLAME}
                levels: {1: {range: 8}}
                """).get("t");
        assertEquals(List.of(), problems);
        assertEquals(List.of("tnt"), t.section().getStringList("ammo.items"), "a list is replaced, not joined");
        assertTrue(t.section().getBoolean("ammo.required"), "the rest of the section stays the weapon's");
        assertEquals(2, t.section().getInt("ammo.rounds-per-shot"));
        assertEquals("FLAME", t.effects().particle());
        assertEquals("minecraft:entity.arrow.shoot", t.effects().shootSound());
        assertFalse(t.section().contains("behavior"), "the weapon's own keys are not the type's");
        assertEquals("hitscan", t.attack());
    }

    @Test
    void noFileCanRaiseTheServerWideRangeLimit() {
        Map<String, WeaponDef> w = weapons("gun.yml", "id: gun\nbehavior: hitscan\nrange: 500\n");
        UnitTypeDef d = drones(w, null, "d.yml", "id: d\nweapon: gun\nlevels: {1: {}, 2: {range: 300}}\n").get("d");
        assertEquals(StatLayers.MAX_RANGE, d.groups().get("default").get(0).range());
        assertEquals(StatLayers.MAX_RANGE, d.groups().get("default").get(1).range());
        assertFalse(problems.hasErrors(), "a value made safe is a warning: " + problems);
        assertTrue(problems.stream().anyMatch(p -> p.contains("weapons/gun.yml.range") && p.contains("500")), problems.toString());
        assertTrue(problems.stream().anyMatch(p -> p.contains("drones/d.yml.levels.2.range")), problems.toString());
    }

    @Test
    void brokenWeaponsAreSkippedWithFileKeyValueAndFix() {
        Map<String, WeaponDef> w = weapons(
                "a.yml", "id: 'Bad Id'\nbehavior: hitscan\n",
                "b.yml", "id: nobehavior\n",
                "c.yml", "id: laser\nbehavior: lazer\n",
                "d.yml", "id: twin\nbehavior: hitscan\n",
                "e.yml", "id: twin\nbehavior: siege\n",
                "f.yml", "id: off\nbehavior: lazer\nenabled: false\n");
        assertEquals(Set.of("twin"), w.keySet());
        assertEquals("hitscan", w.get("twin").behavior(), "the first file with an id keeps it");
        assertEquals(4, problems.errors().size(), problems.toString());
        assertTrue(has("weapons/a.yml", "id", "'bad id'", "lowercase"));
        assertTrue(has("weapons/b.yml", "behavior", "missing", "hitscan, siege"));
        assertTrue(has("weapons/c.yml", "behavior", "'lazer'", "use one of: hitscan, siege"));
        assertTrue(has("weapons/e.yml", "id", "'twin'", "weapons/d.yml"));
    }

    @Test
    void unitFilesThatPointAtNothingOrTheWrongKindAreSkipped() {
        Map<String, WeaponDef> w = weapons("mg.yml", MACHINE_GUN_WEAPON, "mortar.yml", "id: mortar\nbehavior: siege\n");
        Map<String, UnitTypeDef> d = drones(w, null,
                "a.yml", "id: a\nweapon: rocket\nlevels: {1: {range: 5}}\n",
                "b.yml", "id: b\nweapon: mortar\nlevels: {1: {range: 5}}\n",
                "c.yml", "id: c\nlevels: {1: {range: 5}}\n",
                "d.yml", "id: d\nweapon: machine_gun\ngroups: {vip: {levels: {1: {range: 5}}}}\n",
                "e.yml", "id: e\nweapon: machine_gun\ngroups: {default: {range: 4}}\n");
        assertTrue(d.isEmpty(), d.toString());
        assertTrue(has("drones/a.yml", "weapon", "'rocket'", "not a weapon in weapons/"));
        assertTrue(has("drones/b.yml", "weapon", "'mortar'", "only turrets can carry"));
        assertTrue(has("drones/c.yml", "weapon", "missing"));
        assertTrue(has("drones/d.yml", "groups.default", "missing"));
        assertTrue(has("drones/e.yml", "groups.default.levels.1", "missing"));
        Map<String, TurretType> t = turrets(w, null, "old.yml", "id: old\nblock: LODESTONE\nattack: burst\nlevels: {1: {range: 5}}\n");
        assertTrue(t.isEmpty());
        assertTrue(has("turrets/old.yml", "attack", "'burst'", "weapon: <id>"));
        assertEquals(7, problems.errors().size(), "e.yml has two: no level 1 in default, so no default group: " + problems);
    }

    @Test
    void numbersThatAreNoNumbersAreErrors() {
        Map<String, WeaponDef> w = weapons("gun.yml", "id: gun\nbehavior: hitscan\ndamage: .nan\nrange: .inf\n");
        assertTrue(has("weapons/gun.yml.damage", "'NaN'"), problems.toString());
        assertTrue(has("weapons/gun.yml.range", "'Infinity'"), problems.toString());
        Map<String, UnitTypeDef> d = drones(w, null, "d.yml", """
                id: d
                weapon: gun
                health: lots
                levels:
                  1: {range: far, cooldown-ticks: 2.5, max-ammo: -3}
                """);
        assertTrue(has("drones/d.yml.health", "'lots'", "write a number such as 40"));
        assertTrue(has("drones/d.yml.levels.1.range", "'far'", "write a number such as 16"));
        assertTrue(has("drones/d.yml.levels.1.cooldown-ticks", "2.5", "whole number of ticks"));
        assertTrue(has("drones/d.yml.levels.1.max-ammo", "-3", "below 0"));
        StatValues l1 = d.get("d").groups().get("default").getFirst();
        assertEquals(3, l1.cooldownTicks(), "2.5 ticks is rounded and reported");
        assertEquals(10, l1.range(), "a range that isn't a number keeps the value below it");
        assertFalse(l1.extra().containsKey("max-ammo"));
        assertTrue(problems.hasErrors());
        int errors = problems.errors().size();
        assertEquals(4, errors, "NaN, infinity, 'lots' and 'far' are errors; the rest are warnings: " + problems.errors());
    }

    @Test
    void battleDronesKeysAreExplained() {
        Map<String, WeaponDef> w = weapons("gun.yml", "id: gun\nbehavior: hitscan\n");
        drones(w, null, "d.yml", """
                id: d
                weapon: gun
                levels:
                  1: {range: 10, cooldown: 2, find-target: 3, max-ammo-slots: 2, chance: 0.45, min: 3.5, max: 5}
                """);
        assertTrue(has("drones/d.yml.levels.1.cooldown", "cooldown-ticks"));
        assertTrue(has("drones/d.yml.levels.1.find-target", "scan-interval-ticks"));
        assertTrue(has("drones/d.yml.levels.1.max-ammo-slots", "slots x 64"));
        assertTrue(has("drones/d.yml.levels.1.chance", "bonus-roll-chance"));
        assertFalse(problems.hasErrors(), "a key that means nothing is only a warning");
        StatValues l1 = new UnitCatalog(1, w, drones(w, null, "d.yml", "id: d\nweapon: gun\nlevels: {1: {cooldown: 2}}\n").values())
                .stats(UnitKind.DRONE, "d", null, 1).values();
        assertFalse(l1.extra().containsKey("cooldown"), "and it isn't kept as a number");
    }

    @Test
    void sameTypeIdOfTwoKindsStaysApart() {
        Map<String, WeaponDef> w = weapons("heal.yml", "id: heal\nbehavior: hitscan\n");
        UnitTypeDef drone = drones(w, null, "healing.yml", "id: healing\nweapon: heal\nlevels: {1: {range: 5}}\n").get("healing");
        TurretType turret = turrets(w, null, "healing.yml", "id: healing\nblock: LODESTONE\nweapon: heal\nlevels: {1: {range: 9}}\n")
                .get("healing");
        UnitCatalog c = new UnitCatalog(1, w, List.of(drone, turret.unitType()));
        assertEquals(5, c.stats(UnitKind.DRONE, "healing", null, 1).range());
        assertEquals(9, c.stats(UnitKind.TURRET, "healing", null, 1).range());
        assertNull(c.stats(UnitKind.DRONE, "nothing", null, 1));
        assertThrows(IllegalArgumentException.class, () -> new UnitCatalog(1, w, List.of(drone, drone)));
    }

    @Test
    void aBonusRollWorksLikeBattleDronesAndAPlainDamageUsesNoRandomNumber() {
        StatValues plain = new StatValues(10, 4, 4, 0, 20, 1, 1, Map.of());
        SplittableRandom a = new SplittableRandom(3), b = new SplittableRandom(3);
        assertEquals(4, plain.rollDamage(a));
        assertEquals(b.nextDouble(), a.nextDouble(), "no random number was used");
        StatValues always = new StatValues(10, 3.5, 5, 1, 2, 1, 1, Map.of());
        StatValues never = new StatValues(10, 3.5, 5, 0.0001, 2, 1, 1, Map.of());
        SplittableRandom r = new SplittableRandom(9);
        for (int i = 0; i < 200; i++) {
            double d = always.rollDamage(r);
            assertTrue(d >= 3.5 && d <= 5, String.valueOf(d));
        }
        int above = 0;
        for (int i = 0; i < 200; i++) {
            if (never.rollDamage(r) > 3.5) {
                above++;
            }
        }
        assertTrue(above <= 1, "a tiny chance almost never rolls: " + above);
    }

    @Test
    void aWeaponWithLevelsIsToldTheyBelongToTheUnit() {
        weapons("gun.yml", "id: gun\nbehavior: hitscan\nlevels: {1: {range: 5}}\n");
        assertTrue(has("weapons/gun.yml", "levels", "has no levels"));
        assertFalse(problems.hasErrors());
    }

    @Test
    void aDamageSectionKeepsWhatItLeavesOutFromTheLayerBelow() {
        Map<String, WeaponDef> w = weapons("machine_gun.yml", MACHINE_GUN_WEAPON);
        Map<String, TurretType> t = turrets(w, null, "mg.yml", """
                id: mg
                block: DISPENSER
                weapon: machine_gun
                damage:
                  max: 6.0
                levels:
                  1: {range: 20}
                  2: {damage: {min: 4.0}}
                  3: {damage: 5}
                  4: {damage: {max: 7.0}}
                """);
        assertEquals(List.of(), problems);
        StatValues l1 = t.get("mg").stats(1).values(), l2 = t.get("mg").stats(2).values();
        StatValues l3 = t.get("mg").stats(3).values(), l4 = t.get("mg").stats(4).values();
        assertEquals(List.of(3.5, 6.0, 0.45), List.of(l1.damage(), l1.damageMax(), l1.bonusRollChance()),
                "only max was changed: min and the roll chance stay the weapon's");
        assertEquals(List.of(4.0, 6.0, 0.45), List.of(l2.damage(), l2.damageMax(), l2.bonusRollChance()));
        assertEquals(List.of(5.0, 5.0, 0.0), List.of(l3.damage(), l3.damageMax(), l3.bonusRollChance()),
                "a plain number is a fixed damage");
        assertEquals(List.of(5.0, 7.0, 0.0), List.of(l4.damage(), l4.damageMax(), l4.bonusRollChance()),
                "after a fixed damage, a new max alone gives no roll: the chance is 0 from the level below");

        problems.clear();
        turrets(w, null, "low.yml", "id: low\nblock: DISPENSER\nweapon: machine_gun\ndamage: {min: 6.0}\nlevels: {1: {range: 5}}\n");
        assertEquals(List.of(), problems, "a min above the inherited max raises the max quietly");
        problems.clear();
        turrets(w, null, "bad.yml", "id: bad\nblock: DISPENSER\nweapon: machine_gun\ndamage: {min: 6.0, max: 2}\nlevels: {1: {range: 5}}\n");
        assertTrue(has("bad.yml.damage.max", "below min"), problems.toString());
        problems.clear();
        turrets(w, null, "nan.yml", "id: nan\nblock: DISPENSER\nweapon: machine_gun\ndamage: {min: lots}\nlevels: {1: {range: 5}}\n");
        assertTrue(problems.hasErrors() && has("nan.yml.damage.min", "'lots'", "not a number"), problems.toString());
        problems.clear();
        turrets(w, null, "neg.yml", "id: neg\nblock: DISPENSER\nweapon: machine_gun\nlevels: {1: {damage: -2}}\n");
        assertTrue(has("neg.yml.levels.1.damage", "below 0"), problems.toString());
    }

    @Test
    void countsAreWholeNumbersAndOddLevelKeysDontStopTheFile() {
        Map<String, WeaponDef> w = weapons("machine_gun.yml", MACHINE_GUN_WEAPON);
        Map<String, TurretType> t = turrets(w, null, "mg.yml", """
                id: mg
                block: DISPENSER
                weapon: machine_gun
                levels:
                  1: {range: 20, max-targets: 2.6, max-ammo: 100.5, wear-every-rounds: 14.2}
                  99999999999: {range: 30}
                  -3: {range: 30}
                """);
        assertNotNull(t.get("mg"), "the file still loads");
        assertEquals(1, t.get("mg").maxLevel());
        assertEquals(3, t.get("mg").stats(1).maxTargets());
        assertEquals(101, t.get("mg").stats(1).extra("max-ammo", 0));
        assertEquals(14, t.get("mg").stats(1).extra("wear-every-rounds", 0));
        assertTrue(has("mg.yml.levels.1.max-targets", "whole number"), problems.toString());
        assertTrue(has("mg.yml.levels.1.max-ammo", "whole number"), problems.toString());
        assertTrue(has("mg.yml.levels.99999999999", "not read"), problems.toString());
        assertTrue(has("mg.yml.levels.-3", "not read"), problems.toString());
        assertFalse(problems.hasErrors(), problems.toString());

        problems.clear();
        weapons("w.yml", "id: w\nbehavior: hitscan\ntargeting: {max-targets: many}\n");
        assertTrue(problems.hasErrors() && has("weapons/w.yml.targeting.max-targets", "'many'"), problems.toString());
    }

    /** True if one problem contains every part (case ignored). */
    boolean has(String... parts) {
        return problems.stream().anyMatch(p -> {
            String low = p.toLowerCase();
            for (String part : parts) {
                if (!low.contains(part.toLowerCase())) {
                    return false;
                }
            }
            return true;
        });
    }
}
