package tw.sunlittown.ironroost.gun;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.config.ConfigProblems;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** G01: reading guns/*.yml, reporting what is wrong, keeping files up to date, and a broken file on reload. */
class GunTypeLoaderTest {

    @TempDir
    Path dir;

    private static YamlConfiguration yaml(String text) {
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.loadFromString(text);
        } catch (InvalidConfigurationException e) {
            throw new AssertionError(e);
        }
        return y;
    }

    private static GunTypeLoader loader() {
        return loader(List.of());
    }

    private static GunTypeLoader loader(List<GunPart<?>> parts) {
        return new GunTypeLoader(m -> m.matches("[A-Z_]+") && !m.equals("NOT_AN_ITEM"), Set.of("light", "energy")::contains, parts);
    }

    @Test
    void readsTheRifleOfThePlan() {
        ConfigProblems problems = new ConfigProblems();
        GunType t = loader().read("rifle.yml", yaml(GunWorld.RIFLE), problems);
        assertTrue(problems.isEmpty(), problems.toString());
        assertEquals("rifle", t.id());
        assertEquals("guns/rifle.yml", t.file());
        assertEquals("<gold>Assault Rifle", t.displayName());
        assertEquals("FEATHER", t.item().material());
        assertEquals("rifle", t.item().model());
        assertEquals(List.of("<gray>Fully automatic."), t.item().lore());
        assertEquals(FireMode.AUTO, t.shoot().mode());
        assertEquals(List.of(FireMode.AUTO, FireMode.SEMI), t.shoot().modes());
        assertEquals(Set.of(GunSituation.SWIMMING, GunSituation.SPRINTING), t.shoot().circumstances().deny());
        assertEquals(30, t.reload().magazine());
        assertEquals(List.of("light", "energy"), t.reload().ammo());
        assertEquals(List.of(1.5), t.scope().zoom());
        assertEquals(GunTrigger.RIGHT_CLICK, t.keys().trigger(GunAction.SHOOT));
        assertEquals(GunTrigger.LEFT_CLICK, t.keys().trigger(GunAction.SCOPE));
        assertEquals(GunTrigger.DROP, t.keys().trigger(GunAction.RELOAD));
        assertEquals(GunTrigger.SWAP_HANDS, t.keys().trigger(GunAction.SWITCH_MODE));
        assertEquals(GunTrigger.SNEAK_SWAP_HANDS, t.keys().trigger(GunAction.SWITCH_AMMO));
        assertEquals(CancelSpec.ALL, t.cancel());
        assertEquals(0, t.durability());
    }

    @Test
    void anEmptyFileIsAWorkingGunWithDefaults() {
        ConfigProblems problems = new ConfigProblems();
        GunType t = loader().read("plain.yml", yaml(""), problems);
        assertTrue(problems.isEmpty(), problems.toString());
        assertEquals("FEATHER", t.item().material());
        assertEquals("plain", t.item().model(), "the model id defaults to the gun id (plan 6.6)");
        assertEquals(FireMode.SEMI, t.shoot().mode());
        assertEquals(List.of(FireMode.SEMI), t.shoot().modes());
        assertEquals(30, t.reload().magazine());
        assertFalse(t.reload().needsAmmo());
        assertFalse(t.scope().hasScope());
        assertEquals(GunTrigger.NONE, t.keys().trigger(GunAction.SCOPE), "no scope, no scope key");
        assertEquals(GunTrigger.NONE, t.keys().trigger(GunAction.SWITCH_MODE), "one mode: the swap-hands key stays free");
        assertEquals(GunTrigger.NONE, t.keys().trigger(GunAction.SWITCH_AMMO));
    }

    @Test
    void wrongValuesAreWarningsWithSafeDefaults() {
        ConfigProblems problems = new ConfigProblems();
        GunType t = loader().read("odd.yml", yaml("""
                item:
                  material: not_an_item
                  model: "Bad Model!"
                shoot:
                  trigger: kick
                  mode: fast
                  modes: [auto, laser, semi]
                  deny-when: [swimming, dancing]
                reload:
                  magazine: -4
                  ammo: none
                scope:
                  zoom: [2, 40]
                cancel:
                  break-blocks: maybe
                durability: 1.5
                """), problems);
        assertFalse(problems.hasErrors(), problems.toString());
        assertEquals("FEATHER", t.item().material());
        assertEquals("odd", t.item().model());
        assertEquals(GunTrigger.RIGHT_CLICK, t.keys().trigger(GunAction.SHOOT));
        assertEquals(FireMode.AUTO, t.shoot().mode());
        assertEquals(List.of(FireMode.AUTO, FireMode.SEMI), t.shoot().modes());
        assertEquals(Set.of(GunSituation.SWIMMING), t.shoot().circumstances().deny());
        assertEquals(30, t.reload().magazine());
        assertFalse(t.reload().needsAmmo(), "ammo: none = needs no ammo");
        assertEquals(List.of(2.0), t.scope().zoom());
        assertTrue(t.cancel().breakBlocks());
        assertEquals(0, t.durability());
        String all = String.join("\n", problems);
        for (String expected : new String[] {"guns/odd.yml item.material: 'NOT_AN_ITEM'", "guns/odd.yml item.model",
                "guns/odd.yml shoot.trigger: 'kick' is not a key", "guns/odd.yml shoot.mode: 'fast'", "guns/odd.yml shoot.modes: 'laser'",
                "guns/odd.yml shoot.deny-when: 'dancing'", "guns/odd.yml reload.magazine: '-4'", "guns/odd.yml scope.zoom: '40'",
                "guns/odd.yml cancel.break-blocks: 'maybe'", "guns/odd.yml durability: '1.5'"}) {
            assertTrue(all.contains(expected), "missing: " + expected + "\n" + all);
        }
    }

    @Test
    void whatMakesAFileUnusableIsAnError() {
        ConfigProblems problems = new ConfigProblems();
        assertNull(loader().read("Big Gun.yml", yaml(""), problems));
        assertTrue(problems.hasErrors());
        assertTrue(problems.getFirst().contains("guns/Big Gun.yml") && problems.getFirst().contains("big-gun.yml"), problems.toString());

        ConfigProblems ammo = new ConfigProblems();
        loader().read("ak.yml", yaml("reload:\n  ammo: [light, rifle-round]\n"), ammo);
        assertEquals(List.of("guns/ak.yml reload.ammo: 'rifle-round' is not an ammo kind in ammo.yml items (add it there, or fix the name)"),
                ammo.errors());
    }

    @Test
    void theIdIsTheFileName() {
        ConfigProblems problems = new ConfigProblems();
        GunType t = loader().read("smg.yml", yaml("id: uzi\n"), problems);
        assertEquals("smg", t.id());
        assertEquals(List.of("guns/smg.yml id: 'uzi' is ignored: a gun's id is its file name ('smg')"), problems);
        Map<String, GunType> many = loader().load(new java.util.LinkedHashMap<>(Map.of("b.yml", yaml(""))), new ArrayList<>());
        assertEquals(Set.of("b"), many.keySet());
    }

    record Damage(double base) {
    }

    @Test
    void laterPhasesAddSectionsAsParts() {
        GunPart<Damage> part = new GunPart<>() {
            public Class<Damage> type() { return Damage.class; }
            public Damage read(GunReader in) { return new Damage(in.number("damage.base", 5, 0, 1000)); }
        };
        ConfigProblems problems = new ConfigProblems();
        GunType t = loader(List.of(part)).read("rifle.yml", yaml("damage:\n  base: 10.2\n"), problems);
        assertEquals(10.2, t.part(Damage.class).base());
        assertNull(t.part(String.class));
        GunType bad = loader(List.of(part)).read("rifle.yml", yaml("damage:\n  base: lots\n"), problems);
        assertEquals(5, bad.part(Damage.class).base());
        assertTrue(problems.getLast().startsWith("guns/rifle.yml damage.base: 'lots'"), problems.toString());
    }

    @Test
    void aGunFitsItsTypeAfterTheFileChanged() {
        GunType t = loader().read("rifle.yml", yaml(GunWorld.RIFLE), new ArrayList<>());
        UUID id = UUID.randomUUID();
        GunStack fine = new GunStack("rifle", id, 12, "energy", FireMode.SEMI, GunStack.UNWORN);
        assertSame(fine, t.fit(fine));
        assertEquals(GunStack.UNWORN, t.fit(fine.withDurability(0)).durability(),
                "a type that doesn't wear out carries no wear (G06 review)");
        assertEquals(30, t.fit(fine.withMagazine(99)).magazine(), "a smaller magazine cuts the rounds, never adds");
        GunStack gone = t.fit(fine.withAmmo("tnt"));
        assertEquals("light", gone.ammoId());
        assertEquals(0, gone.magazine(), "rounds of a kind the gun no longer takes are not counted as another kind");
        assertEquals(FireMode.AUTO, t.fit(fine.withMode(FireMode.BURST)).mode());
        GunStack fresh = t.newStack(id);
        assertEquals(new GunStack("rifle", id, 30, "light", FireMode.AUTO, GunStack.UNWORN, 30), fresh,
                "a new gun's magazine is free: fired, never given back as items (R2)");
    }

    // ------------------------------------------------------------------ file versions

    @Test
    void gunFilesGetTheirVersionAndTheNewSettingsOfTheBundledGun() {
        YamlConfiguration bundled = yaml("""
                config-version: 1
                display-name: "<gold>Assault Rifle"
                shoot:
                  mode: auto
                  shots-per-second: 10
                reload:
                  magazine: 30
                """);
        YamlConfiguration mine = yaml("""
                display-name: "<red>My Rifle"
                reload:
                  magazine: 45
                shoot: semi-only
                """);
        List<String> problems = new ArrayList<>();
        assertTrue(GunFiles.upgrade("rifle.yml", mine, bundled, problems));
        assertEquals(GunFiles.CURRENT, mine.getInt("config-version"));
        assertEquals("<red>My Rifle", mine.getString("display-name"), "never changes the owner's values");
        assertEquals(45, mine.getInt("reload.magazine"));
        assertEquals("semi-only", mine.get("shoot"), "a value the owner put where the bundled file has a section stays");
        assertTrue(problems.isEmpty(), problems.toString());
        assertFalse(GunFiles.upgrade("rifle.yml", mine, bundled, problems), "nothing more to add the second time");

        YamlConfiguration missing = yaml("display-name: x\n");
        GunFiles.upgrade("rifle.yml", missing, bundled, problems);
        assertEquals(10, missing.getInt("shoot.shots-per-second"));

        YamlConfiguration future = yaml("config-version: 9\n");
        GunFiles.upgrade("own.yml", future, null, problems);
        assertEquals(9, future.getInt("config-version"));
        assertTrue(problems.getLast().startsWith("guns/own.yml config-version: '9' is from a newer Ironroost-Arsenal"), problems.toString());
    }

    // ------------------------------------------------------------------ in the plugin

    @Test
    void startReadsTheGunsAndAFileGetsItsVersion() throws Exception {
        GunWorld w = new GunWorld(dir);
        assertEquals(Set.of("rifle", "sidearm"), w.guns().registry().all().keySet());
        assertTrue(Files.readString(dir.resolve("guns/sidearm.yml")).contains("config-version: " + GunFiles.CURRENT));
        assertTrue(w.platform.declaredPermissions.containsKey("ironroost.arsenal.gun.type.rifle"));
        assertTrue(Files.exists(dir.resolve("data/bundled-guns.txt")));
        assertTrue(Files.readString(dir.resolve("config.yml")).contains("model-mode: custom-model-data"),
                "config.yml gets the guns section");
    }

    @Test
    void aBrokenFileOnReloadKeepsTheGunsInUse() throws Exception {
        GunWorld w = new GunWorld(dir);
        GunType before = w.type("rifle");
        long version = w.guns().registry().version();

        GunWorld.write(dir, "rifle.yml", GunWorld.RIFLE.replace("magazine: 30", "magazine: 40").replace("[light, energy]", "[light, plasma]"));
        List<String> problems = w.core.turrets().reload();
        assertTrue(problems.stream().anyMatch(p -> p.startsWith("Reload refused")), problems.toString());
        assertSame(before, w.type("rifle"), "the rifle in use stays as it was");
        assertEquals(version, w.guns().registry().version());

        GunWorld.write(dir, "rifle.yml", GunWorld.RIFLE.replace("magazine: 30", "magazine: 40").replace("\n  model: rifle", "\n  model: rifle\n  bad: [unclosed"));
        problems = w.core.turrets().reload();
        assertTrue(problems.stream().anyMatch(p -> p.contains("guns/rifle.yml has a format error")), problems.toString());
        assertSame(before, w.type("rifle"), "a file that can't be read is refused too");

        GunWorld.write(dir, "rifle.yml", GunWorld.RIFLE.replace("magazine: 30", "magazine: 40"));
        w.core.turrets().reload();
        assertEquals(40, w.type("rifle").reload().magazine(), "fixed: the new file is used");
        assertTrue(w.guns().registry().version() > version);
    }

    @Test
    void aGunInHandFollowsTheNewFileAfterReload() {
        GunWorld w = new GunWorld(dir);
        var p = w.join("Ann");
        w.hold(p, "rifle", 0);
        assertEquals(30, w.inSlot(p, 0).magazine());
        GunWorld.write(dir, "rifle.yml", GunWorld.RIFLE.replace("magazine: 30", "magazine: 20"));
        w.core.turrets().reload();
        assertEquals(20, w.inSlot(p, 0).magazine(), "cut to the new magazine size at once (plan V09)");
    }

    @Test
    void theStatusAndTheFingerprintKnowTheGuns() {
        assertTrue(tw.sunlittown.ironroost.store.ConfigFingerprint.FOLDERS.contains("guns"));
        GunWorld w = new GunWorld(dir);
        var admin = tw.sunlittown.turrets.testkit.Mocks.admin(w.platform, "Op").with("ironroost.arsenal.command.status");
        new tw.sunlittown.ironroost.command.IronroostCommand(w.core, new tw.sunlittown.turrets.command.TurretCommand(w.core.turrets()))
                .onCommand(admin.player, null, "ars", new String[] {"status"});
        assertTrue(admin.messages.stream().anyMatch(m -> m.contains("Weapons: 2 types")), admin.messages.toString());
    }
}
