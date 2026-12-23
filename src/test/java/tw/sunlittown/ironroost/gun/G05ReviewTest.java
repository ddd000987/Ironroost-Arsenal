package tw.sunlittown.ironroost.gun;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.gun.pack.PackBuilder;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * G05 review: a server that ran a 1.1 test build before G05 keeps its gun files, and they still get the new base items
 * and rare fallback sounds wherever the owner left the old defaults (gun files' config-version 2); the pack never
 * silences a common vanilla sound; blocks waiting to regenerate come back when their world is unloaded, and one that
 * can't be put back doesn't stop the others.
 */
class G05ReviewTest {

    @TempDir
    Path dir;

    static String resource(String path) throws Exception {
        try (InputStream in = Objects.requireNonNull(G05ReviewTest.class.getResourceAsStream(path), path)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    static YamlConfiguration bundled(String file) throws Exception {
        try (InputStream in = Objects.requireNonNull(GunsCore.class.getResourceAsStream("/guns/" + file), file)) {
            return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
    }

    static YamlConfiguration yaml(String text) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(text);
        return y;
    }

    // ------------------------------------------------------------------ gun files from before G05

    @Test
    void aV1BundledFileGetsTheNewBaseItemAndSoundsWhereItStillHasTheOldDefaults() throws Exception {
        YamlConfiguration old = yaml(resource("/guns-v1/rifle.yml"));
        assertEquals("feather", old.getString("item.material"), "the test file is the G04 rifle");
        List<String> problems = new ArrayList<>();
        assertTrue(GunFiles.upgrade("rifle.yml", old, bundled("rifle.yml"), problems));
        assertEquals(3, old.getInt("config-version"));
        assertEquals(List.of("swimming"), old.getStringList("shoot.deny-when"), "version 3: guns fire while sprinting");
        assertEquals(1.5, old.getDouble("shoot.spread.sprinting"));
        assertEquals("iron_hoe", old.getString("item.material"));
        assertEquals(List.of("entity.zombie.attack_iron_door 1.0 1.3"), old.getStringList("effects.shoot.sounds"));
        assertEquals(List.of("block.vault.insert_item_fail 0.6 1.6"), old.getStringList("effects.empty.sounds"));
        assertEquals(List.of("block.vault.open_shutter 0.5 1.4"), old.getStringList("effects.reload-start.sounds"),
                "a sound the old file didn't have is added as before");
        assertTrue(String.join(" ", old.getInlineComments("item.material")).contains("each gun its own"),
                "the bundled line's comment comes with it");
        assertTrue(problems.isEmpty(), problems.toString());
        assertFalse(GunFiles.upgrade("rifle.yml", old, bundled("rifle.yml"), problems), "nothing more the second time");
    }

    @Test
    void aV2FileOnlyLosesTheOldSprintRuleWhereTheOwnerLeftIt() throws Exception {
        YamlConfiguration v2 = yaml("config-version: 2\nshoot:\n  deny-when: [swimming, sprinting]\n");
        assertTrue(GunFiles.upgrade("rifle.yml", v2, bundled("rifle.yml"), new ArrayList<>()));
        assertEquals(List.of("swimming"), v2.getStringList("shoot.deny-when"));

        YamlConfiguration mine = yaml("config-version: 2\nshoot:\n  deny-when: [sprinting]\n");
        assertTrue(GunFiles.upgrade("rifle.yml", mine, bundled("rifle.yml"), new ArrayList<>()));
        assertEquals(List.of("sprinting"), mine.getStringList("shoot.deny-when"), "the owner's own rule");
    }

    @Test
    void valuesTheOwnerChangedStayAndOnlyTheUntouchedOldDefaultsAreReplaced() throws Exception {
        String text = resource("/guns-v1/shotgun.yml")
                .replace("material: feather", "material: BLAZE_ROD")
                .replace("entity.generic.explode 0.8 1.6", "entity.generic.explode 0.9 1.0");
        YamlConfiguration mine = yaml(text);
        assertTrue(GunFiles.upgrade("shotgun.yml", mine, bundled("shotgun.yml"), new ArrayList<>()));
        assertEquals("BLAZE_ROD", mine.getString("item.material"), "the owner's base item");
        assertEquals(List.of("entity.generic.explode 0.9 1.0"), mine.getStringList("effects.shoot.sounds"),
                "the owner's gun sound");
        assertEquals(List.of("block.vault.insert_item_fail 0.6 1.6"), mine.getStringList("effects.empty.sounds"));
        assertEquals(List.of("block.vault.close_shutter 0.5 1.4"), mine.getStringList("effects.reload-finish.sounds"));
    }

    @Test
    void oldDefaultsAreMatchedLooselyButOnlyInBundledFilesBelowVersion2() throws Exception {
        assertTrue(GunFiles.same("minecraft:FEATHER", "feather"));
        assertTrue(GunFiles.same(List.of("  block.dispenser.fail   0.6 1.6 "), List.of("block.dispenser.fail 0.6 1.6")));
        assertTrue(GunFiles.same("block.dispenser.fail 0.6 1.6", List.of("block.dispenser.fail 0.6 1.6")));
        assertFalse(GunFiles.same(List.of("block.dispenser.fail 0.6 1.6", "x 1 1"), List.of("block.dispenser.fail 0.6 1.6")));

        // a file already at version 2: a feather there is the owner's choice
        YamlConfiguration v2 = yaml("config-version: 2\nitem:\n  material: feather\n");
        assertFalse(GunFiles.upgrade("rifle.yml", v2, bundled("rifle.yml"), new ArrayList<>()) && "iron_hoe".equals(v2.getString("item.material")));
        assertEquals("feather", v2.getString("item.material"));

        // the owner's own gun file only gets its version
        YamlConfiguration own = yaml("config-version: 1\nitem:\n  material: feather\n");
        assertTrue(GunFiles.upgrade("own.yml", own, null, new ArrayList<>()));
        assertEquals(3, own.getInt("config-version"));
        assertEquals("feather", own.getString("item.material"));
    }

    @Test
    void aServerUpgradedFromAG04BuildGetsTheNewLookAndOnlyRareSoundsSilenced() throws Exception {
        GunWorld w = PackSoundsBothTest.PackWorldWith.gun(dir, "rifle.yml", resource("/guns-v1/rifle.yml"));
        GunWorld.write(dir, "shotgun.yml", resource("/guns-v1/shotgun.yml"));
        w.core.turrets().reload();
        assertEquals("IRON_HOE", w.type("rifle").item().material());
        assertEquals("IRON_SHOVEL", w.type("shotgun").item().material());
        assertTrue(Files.readString(dir.resolve("guns/rifle.yml")).contains("config-version: 3"), "saved");
        assertTrue(Files.readString(dir.resolve("guns/shotgun.yml")).contains("material: iron_shovel"), "saved");
        assertEquals(new TreeSet<>(PackBuilder.RARE_FALLBACKS), muted(w));
        assertTrue(w.platform.warnings.stream().noneMatch(m -> m.contains("hear both")), w.platform.warnings.toString());
    }

    // ------------------------------------------------------------------ sounds both: common sounds are never silenced

    @Test
    void aCommonVanillaSoundNextToPackSoundsIsNeverSilenced() {
        GunWorld w = PackSoundsBothTest.PackWorldWith.gun(dir, "loud.yml", """
                shoot:
                  mode: semi
                reload:
                  ammo: none
                effects:
                  shoot:
                    sounds: ["entity.generic.explode 1 1"]
                    pack-sounds: ["ironroost:gun.rifle.shoot 1 1"]
                """);
        Set<String> muted = muted(w);
        assertFalse(muted.contains("minecraft:entity.generic.explode"),
                "creepers and TNT would go silent for every player with the pack");
        assertEquals(new TreeSet<>(PackBuilder.RARE_FALLBACKS), muted, "the bundled guns' rare ones still are");
        assertTrue(w.platform.warnings.stream().anyMatch(m -> m.contains("minecraft:entity.generic.explode")
                && m.contains("hear both")), w.platform.warnings.toString());
    }

    static Set<String> muted(GunWorld w) {
        byte[] mute = w.guns().pack().built().entries().get(PackBuilder.MUTE_FILE);
        Set<String> out = new TreeSet<>();
        if (mute != null) {
            JsonObject json = JsonParser.parseString(new String(mute, StandardCharsets.UTF_8)).getAsJsonObject();
            for (Map.Entry<String, ?> e : json.entrySet()) {
                out.add("minecraft:" + e.getKey());
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ regeneration

    GunExplosions.Report breakTheWall(BlastWorld b) {
        b.stoneWall(10);
        b.hold("rocket-launcher", 1);
        b.w.port().look(b.ann.player, 0, 3);
        b.pull();
        assertTrue(b.untilBlast(40) > 0, "the rocket went off");
        GunExplosions.Report r = b.blasts().getLast();
        assertTrue(r.blocksBroken() > 0);
        return r;
    }

    @Test
    void unloadingTheWorldPutsItsBrokenBlocksBackAtOnce() {
        BlastWorld b = new BlastWorld(dir, List.of("block-damage: true"));
        GunExplosions.Report r = breakTheWall(b);
        b.guns().explosions().worldUnloading(mock(World.class));
        assertEquals(r.blocksBroken(), b.guns().explosions().waitingToRegenerate(), "another world's unload changes nothing");
        b.guns().explosions().worldUnloading(b.ann.player.getWorld());
        assertEquals(0, b.guns().explosions().waitingToRegenerate());
        assertEquals(r.blocksBroken(), b.w.port().blocksRestored.size(), "all came back before the world went");
    }

    @Test
    void aBlockThatCantBePutBackDoesntStopTheOthers() {
        BlastWorld b = new BlastWorld(dir, List.of("block-damage: true"));
        GunExplosions.Report r = breakTheWall(b);
        b.w.port().restoreFailures = 1;
        assertDoesNotThrow(() -> b.ticks(400));
        assertEquals(0, b.guns().explosions().waitingToRegenerate());
        assertEquals(r.blocksBroken() - 1, b.w.port().blocksRestored.size(), "every other block came back");
        assertTrue(b.w.platform.warnings.stream().anyMatch(m -> m.contains("could not be put back")),
                b.w.platform.warnings.toString());
    }

    // ------------------------------------------------------------------ tool base items

    @Test
    void onlyPlayersPickUpGuns() {
        GunWorld w = new GunWorld(dir);
        org.bukkit.inventory.ItemStack gun = w.guns().newItem(w.type("rifle"));
        GunListener l = new GunListener(w.guns());

        org.bukkit.entity.Item dropped = org.mockito.Mockito.mock(org.bukkit.entity.Item.class);
        org.mockito.Mockito.when(dropped.getItemStack()).thenReturn(gun);
        var piglin = new org.bukkit.event.entity.EntityPickupItemEvent(mock(org.bukkit.entity.Piglin.class), dropped, 0);
        l.onMobPickup(piglin);
        assertTrue(piglin.isCancelled(), "a piglin would keep a golden-hoe gun");

        var player = new org.bukkit.event.entity.EntityPickupItemEvent(w.join("Ann").player, dropped, 0);
        l.onMobPickup(player);
        assertFalse(player.isCancelled());

        org.bukkit.entity.Item plain = org.mockito.Mockito.mock(org.bukkit.entity.Item.class);
        org.mockito.Mockito.when(plain.getItemStack()).thenReturn(w.port().plainItem("gold_ingot"));
        var gold = new org.bukkit.event.entity.EntityPickupItemEvent(mock(org.bukkit.entity.Piglin.class), plain, 0);
        l.onMobPickup(gold);
        assertFalse(gold.isCancelled(), "other items are left to the game");
    }
}
