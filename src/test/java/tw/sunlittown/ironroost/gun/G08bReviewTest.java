package tw.sunlittown.ironroost.gun;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.turrets.testkit.Mocks;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** G08b review: gaps found while checking the acceptance matrix (V11, V12). */
class G08bReviewTest {

    @TempDir
    Path dir;

    /** A thrown item that does not explode: each throw uses up one from the stack, and it flies as a slow bullet. */
    static final String DART = """
            item:
              stack-size: 16
            shoot:
              mode: semi
              delay-between-shots: 0
              consume-item: true
              projectile-speed: 10
              projectile: {range: 500, trail: ""}
            reload:
              trigger: none
              magazine: 1
              ammo: none
            """;

    @Test
    void v11AThrownItemThatDoesntExplodeIsNotUsedUpWhenNoBulletCanFlyOrWait() throws IOException {
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("config.yml"), "config-version: 1\nguns:\n  max-projectiles-in-air: 1\n");
        GunWorld w = new GunWorld(dir, List.<String[]>of(new String[] {"dart.yml", DART}));
        Mocks.TestPlayer ann = w.join("Ann");
        ItemStack darts = w.hold(ann, "dart", 0);
        w.port().amounts.put(darts, 5);
        for (int i = 0; i < 3; i++) {
            w.guns().input(ann.player, GunTrigger.Key.RIGHT_CLICK);
            w.tick();
        }
        var f = w.guns().firing().flights();
        assertEquals(1, f.flying(), "one flies");
        assertEquals(1, f.waiting(), "one waits");
        assertEquals(3, w.port().amountAt(ann.player, 0),
                "two darts went; the third throw had no room and used nothing (it was used up for nothing before)");
    }

    @Test
    void v12IronroostIsEnabledBeforeHuskSyncSoItsQuitListenerRunsFirst() throws IOException {
        // HuskSync's quit listener is LOWEST by default too; among LOWEST listeners the plugin enabled first runs
        // first, so the magazine is on the item before HuskSync saves the inventory for the next server
        List<String> before;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("plugin.yml")) {
            assertNotNull(in);
            before = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                    new java.io.InputStreamReader(in, StandardCharsets.UTF_8)).getStringList("loadbefore");
        }
        assertTrue(before.contains("HuskSync"), "plugin.yml loadbefore: " + before);
    }
}
