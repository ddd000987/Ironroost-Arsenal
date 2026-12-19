package tw.sunlittown.ironroost.ammo;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import tw.sunlittown.ironroost.config.ConfigProblems;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * R06 and A06, the file side: a unit's ammo list can only ever be read narrower than written. An unknown code, a
 * missing or empty list where ammo is needed, both a list and accept-all, too big a number: errors (so a reload with
 * them is refused), and the rules kept take only the known codes listed.
 */
class AmmoCatalogTest {

    static YamlConfiguration yaml(String text) {
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.loadFromString(text);
        } catch (InvalidConfigurationException e) {
            throw new AssertionError(e);
        }
        return y;
    }

    static final String KINDS = """
            items:
              arrow: {material: ARROW, rounds: 1}
              spectral: {material: SPECTRAL_ARROW, rounds: 2}
              shell: {material: IRON_NUGGET, rounds: 32, custom: true}
            """;

    ConfigProblems problems = new ConfigProblems();
    AmmoCatalog catalog = AmmoCatalog.read(yaml(KINDS), m -> m.matches("[A-Z_]+"), problems);

    AmmoRules rules(String ammoSection) {
        return catalog.rules(yaml(ammoSection).getConfigurationSection("ammo"), "turrets/x.yml", problems);
    }

    @Test
    void theBundledKindsRead() {
        assertEquals(List.of(), problems);
        assertEquals(List.of("arrow", "spectral", "shell"), List.copyOf(catalog.items().keySet()));
        assertEquals(32, catalog.get("shell").rounds());
        assertTrue(catalog.get("shell").custom());
    }

    @Test
    void aGoodListIsKeptInItsOrder() {
        AmmoRules r = rules("ammo: {required: true, items: [shell, arrow], rounds-per-shot: 2, starting-ammo: 8}");
        assertFalse(problems.hasErrors(), problems.toString());
        assertEquals(List.of("shell", "arrow"), r.order());
        assertEquals(2, r.roundsPerShot());
        assertEquals(8, r.startingAmmo());
        assertFalse(r.accepts("spectral", catalog));
    }

    @Test
    void anUnknownCodeIsAnErrorAndIsNotTaken() {
        AmmoRules r = rules("ammo: {required: true, items: [bogus]}");
        assertTrue(problems.hasErrors());
        assertTrue(problems.errors().stream().anyMatch(p -> p.contains("'bogus'")), problems.toString());
        assertEquals(List.of(), r.order(), "takes nothing, never everything");
        for (String id : catalog.items().keySet()) {
            assertFalse(r.accepts(id, catalog), id);
        }
    }

    @Test
    void aPartlyUnknownListTakesOnlyTheKnownCodes() {
        AmmoRules r = rules("ammo: {required: true, items: [arrow, bogus]}");
        assertTrue(problems.hasErrors());
        assertEquals(List.of("arrow"), r.order());
        assertFalse(r.accepts("spectral", catalog));
    }

    @Test
    void anEmptyOrMissingListWhereAmmoIsNeededIsAnError() {
        AmmoRules empty = rules("ammo: {required: true, items: []}");
        assertEquals(1, problems.errors().size(), problems.toString());
        assertFalse(empty.acceptAll());
        assertEquals(List.of(), empty.order());
        AmmoRules missing = rules("ammo: {required: true}");
        assertEquals(2, problems.errors().size(), problems.toString());
        assertFalse(missing.acceptAll());
        assertEquals(List.of(), missing.order());
    }

    @Test
    void acceptAllTakesEveryKindButNotTogetherWithAList() {
        AmmoRules all = rules("ammo: {required: true, accept-all: true}");
        assertFalse(problems.hasErrors(), problems.toString());
        assertTrue(all.accepts("spectral", catalog));
        assertFalse(all.accepts("bogus", catalog));
        AmmoRules both = rules("ammo: {required: true, accept-all: true, items: [arrow]}");
        assertTrue(problems.hasErrors());
        assertFalse(both.acceptAll(), "the narrower reading: only the list");
        assertEquals(List.of("arrow"), both.order());
    }

    @Test
    void aUnitThatNeedsNoAmmoMayHaveNoListButNoUnknownCodes() {
        assertEquals(AmmoRules.NONE, catalog.rules(null, "turrets/x.yml", problems));
        rules("ammo: {required: false, items: []}");
        assertFalse(problems.hasErrors(), problems.toString());
        rules("ammo: {required: false, items: [bogus]}");
        assertTrue(problems.hasErrors());
    }

    @Test
    void numbersOutOfRangeAreErrors() {
        AmmoRules r = rules("ammo: {required: true, items: [arrow], rounds-per-shot: 0, starting-ammo: 99999999999}");
        assertEquals(2, problems.errors().size(), problems.toString());
        assertEquals(1, r.roundsPerShot());
        assertEquals(0, r.startingAmmo());
        rules("ammo: {required: true, items: [arrow], rounds-per-shot: 1.5}");
        assertEquals(3, problems.errors().size(), problems.toString());
    }

    @Test
    void badKindsAreErrorsAndLeftOut() {
        ConfigProblems p = new ConfigProblems();
        AmmoCatalog c = AmmoCatalog.read(yaml("""
                items:
                  ok: {material: ARROW, rounds: 1}
                  huge: {material: TNT, rounds: 2000000000}
                  zero: {material: TNT, rounds: 0}
                  half: {material: TNT, rounds: 1.5}
                  notitem: {material: "not an item", rounds: 1}
                  _free: {material: TNT, rounds: 1}
                  this-code-is-far-too-long-for-the-database-x: {material: TNT, rounds: 1}
                  again: {material: ARROW, rounds: 2}
                  fine: {material: ARROW, rounds: 3, custom: true}
                """), m -> m.matches("[A-Z_]+"), p);
        assertEquals(List.of("ok", "fine"), List.copyOf(c.items().keySet()));
        assertEquals(7, p.errors().size(), p.toString());
        assertTrue(p.stream().anyMatch(s -> s.contains("items.again") && s.contains("ordinary item of 'ok'")), p.toString());
    }

    @Test
    void codesFitTheDatabaseColumn() {
        assertTrue(AmmoCatalog.MAX_ID_LENGTH <= 64);
        assertTrue(AmmoCatalog.validId("a".repeat(AmmoCatalog.MAX_ID_LENGTH)));
        assertFalse(AmmoCatalog.validId("a".repeat(AmmoCatalog.MAX_ID_LENGTH + 1)));
        assertFalse(AmmoCatalog.validId(AmmoCatalog.FREE), "the free source can never be a kind");
        assertFalse(AmmoCatalog.validId("Arrow"));
    }

    @Test
    void aMissingListOfKindsIsAnError() {
        ConfigProblems p = new ConfigProblems();
        AmmoCatalog c = AmmoCatalog.read(yaml("something: 1"), m -> true, p);
        assertTrue(p.hasErrors());
        assertTrue(c.items().isEmpty());
    }
}
