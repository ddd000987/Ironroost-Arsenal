package tw.sunlittown.turrets.type;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tw.sunlittown.turrets.platform.Visuals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Turret files from before the large turrets get the new look, unless their owner chose a look of their own. */
class TurretFilesTest {

    private static YamlConfiguration yaml(String text) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(text);
        return y;
    }

    private static YamlConfiguration bundled(String name) throws Exception {
        return yaml(Files.readString(Path.of("src/main/resources/turrets/" + name)));
    }

    private static YamlConfiguration old(String item, String height, String scale, String muzzle) throws Exception {
        return yaml("muzzle-height: " + muzzle + "\nhead:\n  item: " + item + "\n  item-model: \"\"\n  height: " + height
                + "\n  scale: " + scale + "\n");
    }

    @ParameterizedTest
    @CsvSource({"burst.yml,CROSSBOW,0.5,1.2", "siege.yml,DISPENSER,0.5,1.4", "healing.yml,GOLDEN_APPLE,0.45,1.2",
            "slowness.yml,BLUE_ICE,0.45,1.2"})
    void anUntouchedFileGetsTheLargeLookOnce(String name, String item, String scale, String muzzle) throws Exception {
        YamlConfiguration y = old(item, "1.3", scale, muzzle);
        assertTrue(TurretFiles.upgrade(name, y, bundled(name), new ArrayList<>()));
        assertEquals(Visuals.HeadStyle.LARGE_HEIGHT, y.getDouble("head.height"));
        assertEquals(Visuals.HeadStyle.LARGE_SCALE, y.getDouble("head.scale"));
        assertEquals(1.65, y.getDouble("muzzle-height"));
        assertEquals(TurretFiles.CURRENT, y.getInt("config-version"));

        y.set("head.height", 1.3); // the owner wants the small one back
        y.set("head.scale", Double.parseDouble(scale));
        assertFalse(TurretFiles.upgrade(name, y, bundled(name), new ArrayList<>()));
        assertEquals(1.3, y.getDouble("head.height"));
    }

    @Test
    void whatTheOwnerChangedStays() throws Exception {
        YamlConfiguration size = old("CROSSBOW", "1.3", "0.8", "1.2");
        assertTrue(TurretFiles.upgrade("burst.yml", size, bundled("burst.yml"), new ArrayList<>()));
        assertEquals(0.8, size.getDouble("head.scale"));
        assertEquals(1.3, size.getDouble("head.height"));
        assertEquals(1.2, size.getDouble("muzzle-height"));

        YamlConfiguration item = old("SKELETON_SKULL", "1.3", "0.5", "1.2");
        TurretFiles.upgrade("burst.yml", item, bundled("burst.yml"), new ArrayList<>());
        assertEquals(1.3, item.getDouble("head.height"));

        YamlConfiguration muzzle = old("CROSSBOW", "1.3", "0.5", "2.0");
        TurretFiles.upgrade("burst.yml", muzzle, bundled("burst.yml"), new ArrayList<>());
        assertEquals(1.65, muzzle.getDouble("head.height"));
        assertEquals(2.0, muzzle.getDouble("muzzle-height"));
    }

    @Test
    void aBundledTurretIsSoldFromNowOnUnlessTheOwnerDecidedOtherwise() throws Exception {
        YamlConfiguration y = old("CROSSBOW", "1.3", "0.5", "1.2");
        TurretFiles.upgrade("burst.yml", y, bundled("burst.yml"), new ArrayList<>());
        assertTrue(y.getBoolean("shop.enabled"));
        assertEquals(150, y.getInt("shop.cost.money"));

        y.set("shop", null); // deleted to stop selling it
        assertFalse(TurretFiles.upgrade("burst.yml", y, bundled("burst.yml"), new ArrayList<>()));
        assertFalse(y.contains("shop"));

        YamlConfiguration own = old("CROSSBOW", "1.3", "0.5", "1.2");
        own.set("shop.cost.items.DIAMOND", 5);
        TurretFiles.upgrade("burst.yml", own, bundled("burst.yml"), new ArrayList<>());
        assertEquals(5, own.getInt("shop.cost.items.DIAMOND"));
        assertFalse(own.contains("shop.cost.money"));
    }

    @Test
    void theOwnersOwnFilesAreNotTouched() throws Exception {
        YamlConfiguration y = old("CROSSBOW", "1.3", "0.5", "1.2");
        String before = y.saveToString();
        assertFalse(TurretFiles.upgrade("mine.yml", y, null, new ArrayList<>()));
        assertEquals(before, y.saveToString());
    }

    @Test
    void aBadVersionIsReportedAndRepaired() throws Exception {
        YamlConfiguration y = old("CROSSBOW", "1.3", "0.5", "1.2");
        y.set("config-version", "two");
        List<String> problems = new ArrayList<>();
        assertTrue(TurretFiles.upgrade("burst.yml", y, bundled("burst.yml"), problems));
        assertEquals(1, problems.size());
        assertEquals(2, y.getInt("config-version"));
    }
}
