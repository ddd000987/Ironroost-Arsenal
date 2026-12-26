package tw.sunlittown.ironroost.gun;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.TranslatableComponent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.text.UnitDescriptions;
import tw.sunlittown.turrets.config.Lang;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The plugin's weapons, ammo, turrets and drones go out translatable; a name set in the owner's files stays fixed. */
class PackNamesTest {

    @TempDir
    Path dir;
    private GunWorld w;

    @AfterEach
    void stop() {
        w.core.stop();
    }

    private static void key(String expected, Component c) {
        assertEquals("ironroost." + expected, assertInstanceOf(TranslatableComponent.class, c, expected).key());
    }

    private static void fixed(String expected, Component c) {
        assertInstanceOf(TextComponent.class, c, expected);
        assertEquals(expected, Lang.plain(c));
    }

    private Component ammoName() {
        var ammo = w.core.turrets().ammo();
        return ammo.name(ammo.catalog().get("rifle-round"), w.core.turrets().lang());
    }

    private Component turretName() {
        return w.core.turrets().lang().typeName(w.core.turrets().types().get("rapid"));
    }

    private Component droneName() {
        return w.core.drones().typeName(w.core.drones().type("laser"));
    }

    private void add(String file, String after, String line) throws IOException {
        Path p = dir.resolve(file);
        String text = Files.readString(p);
        assertTrue(text.contains(after), file + " has " + after);
        Files.writeString(p, text.replaceFirst(java.util.regex.Pattern.quote(after),
                java.util.regex.Matcher.quoteReplacement(after + "\n" + line)));
    }

    @Test
    void theBundledTypesAreTranslatable() {
        w = new GunWorld(dir, List.of(), true);
        key("gun-types.rifle.name", w.guns().name(w.type("rifle")));
        key("gun-types.rifle.lore.1", UnitDescriptions.gunFlavour(w.type("rifle"), w.core.turrets().lang()).get(0));
        key("ammo-items.rifle-round.name", ammoName());
        key("turret-types.rapid.name", turretName());
        key("turret-types.rapid.lore.1", w.core.turrets().lang().typeLore(w.core.turrets().types().get("rapid")).get(0));
        key("drone-types.laser.name", droneName());
        key("drone-types.laser.lore.1", UnitDescriptions.droneFlavour(w.core.drones().type("laser"), w.core.turrets().lang()).get(0));
        assertEquals(w.core.turrets().lang().raw("gun-types.rifle.name").replaceAll("<[^>]*>", ""),
                Lang.plain(w.guns().name(w.type("rifle"))), "placeholders read the neutral text");
    }

    @Test
    void aNameOrLoreTheOwnerSetsStaysFixed() throws IOException {
        w = new GunWorld(dir, List.of(), true);
        add("guns/rifle.yml", "config-version: 1", "display-name: \"<gold>My Rifle\"");
        add("turrets/rapid.yml", "id: rapid", "display-name: \"My Turret\"\nlore: [\"Mine\"]");
        add("drones/laser.yml", "id: laser", "display-name: \"My Drone\"\nlore: [\"Mine\"]");
        add("ammo.yml", "  rifle-round:", "    display-name: \"My Ammo\"");
        w.core.turrets().reload();
        fixed("My Rifle", w.guns().name(w.type("rifle")));
        fixed("My Turret", turretName());
        fixed("Mine", w.core.turrets().lang().typeLore(w.core.turrets().types().get("rapid")).get(0));
        fixed("My Drone", droneName());
        fixed("Mine", UnitDescriptions.droneFlavour(w.core.drones().type("laser"), w.core.turrets().lang()).get(0));
        fixed("My Ammo", ammoName());
    }
}
