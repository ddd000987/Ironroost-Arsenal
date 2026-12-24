package tw.sunlittown.turrets.platform;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.player.PlayerResourcePackStatusEvent.Status;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.ironroost.gun.pack.GunPackService;
import tw.sunlittown.ironroost.gun.pack.PackSoundRouter;
import tw.sunlittown.ironroost.gun.pack.UnitSounds;
import tw.sunlittown.ironroost.weapon.ResolvedStats;
import tw.sunlittown.ironroost.weapon.StatValues;
import tw.sunlittown.ironroost.weapon.UnitCatalog;
import tw.sunlittown.ironroost.weapon.UnitTypeDef;
import tw.sunlittown.ironroost.weapon.WeaponDef;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.type.TurretType;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bundled turret and drone firing, hit and explosion sound routing through {@link PackSoundRouter#play} in
 * {@link BukkitPlatform} and {@link BukkitVisuals}: preserves custom sound/weapon configurations, and validates all
 * bundled weapons' distinct pack clips.
 */
class BukkitPlatformUnitSoundTest {

    @TempDir
    Path dir;

    private IronroostCore started;

    @AfterEach
    void stopCore() {
        if (started != null) {
            started.stop();
            started = null;
        }
    }

    private static final List<String> ALL_WEAPONS = List.of(
            "rapid", "faf_missile", "healing", "laser", "machine_gun", "mortar", "shield_generator", "siege", "freeze"
    );

    private static final Path PACK_ROOT = Path.of("src/main/resources/resourcepack");

    @Test
    void theAntiAirGunPlaysThePiecesOfItsGrowlInOrderAndThenItsLoop() throws Exception {
        TurretType.Effects fx = TurretType.Effects.read(YamlConfiguration.loadConfiguration(
                Path.of("src/main/resources/weapons/anti_air.yml").toFile()).getConfigurationSection("effects"));
        JsonObject sounds = JsonParser.parseString(Files.readString(PACK_ROOT.resolve("assets/ironroost/sounds.json")))
                .getAsJsonObject();
        String name = "ironroost:unit.anti_air.shoot.";
        int last = 0;
        while (sounds.has("unit.anti_air.shoot." + (last + 1))) {
            last++;
        }
        for (int i = 0; i < last; i++) {
            assertEquals(name + (i + 1), UnitSounds.shootCue("anti_air", fx, i).name());
        }
        assertEquals(name + 6, UnitSounds.shootCue("anti_air", fx, last).name(), "round again after every piece");
        assertEquals(name + last, UnitSounds.shootCue("anti_air", fx, last + 11).name());
        assertEquals("ironroost:unit.anti_air.shoot", UnitSounds.shootCue("anti_air", fx, -1).name());
        assertEquals(name + "stop", UnitSounds.stopCue("anti_air", fx).name());
        assertTrue(sounds.has("unit.anti_air.shoot.stop"));
        TurretType.Effects gun = TurretType.Effects.read(YamlConfiguration.loadConfiguration(
                Path.of("src/main/resources/weapons/machine_gun.yml").toFile()).getConfigurationSection("effects"));
        assertEquals("ironroost:unit.machine_gun.shoot", UnitSounds.shootCue("machine_gun", gun, 3).name());
        assertNull(UnitSounds.stopCue("machine_gun", gun));
    }

    @Test
    void theHealingBeamHumsInPiecesUnlessItsHitSoundIsAnother() throws Exception {
        TurretType.Effects fx = TurretType.Effects.read(YamlConfiguration.loadConfiguration(
                Path.of("src/main/resources/weapons/healing.yml").toFile()).getConfigurationSection("effects"));
        JsonObject sounds = JsonParser.parseString(Files.readString(PACK_ROOT.resolve("assets/ironroost/sounds.json")))
                .getAsJsonObject();
        for (int i = 0; i < 8; i++) {
            PackSoundRouter.Cue cue = UnitSounds.humCue("healing", fx, i);
            assertEquals("ironroost:unit.healing.loop." + (i % 4 + 1), cue.name());
            assertEquals(fx.hitVolume(), cue.volume());
            assertPackEventHasExistingOgg(sounds, cue.name().substring("ironroost:".length()));
        }
        assertEquals("ironroost:unit.healing.stop", UnitSounds.stopCue("healing", fx).name());
        assertPackEventHasExistingOgg(sounds, "unit.healing.stop");
        assertNull(UnitSounds.humCue("laser", fx, 0));
        TurretType.Effects quiet = new TurretType.Effects("NONE", 0.5, fx.shootSound(), 0.8f, 1.4f, "", 0.3f, 1.6f);
        assertNull(UnitSounds.humCue("healing", quiet, 0));
        assertNull(UnitSounds.stopCue("healing", quiet));
    }

    @Test
    void allBundledWeaponsYmlResolveToUnitPackCue() throws Exception {
        for (String id : ALL_WEAPONS) {
            Path yml = Path.of("src/main/resources/weapons/" + id + ".yml");
            assertTrue(Files.exists(yml), "missing bundled weapon file: " + yml);
            YamlConfiguration cfg = YamlConfiguration.loadConfiguration(yml.toFile());
            TurretType.Effects fx = TurretType.Effects.read(cfg.getConfigurationSection("effects"));

            PackSoundRouter.Cue cue = BukkitPlatform.bundledUnitShootCue(id, fx);
            assertNotNull(cue, "bundled weapon " + id + " must resolve to a pack cue");
            assertEquals("ironroost:unit." + id + ".shoot", cue.name(), id);
            assertEquals(fx.shootVolume(), cue.volume(), 1e-6f, id);
            assertEquals(1.0f, cue.pitch(), 1e-6f, id);
        }
    }

    @Test
    void bundledHealingDroneOverrideResolvesToUnitHealingShoot() throws Exception {
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(Path.of("src/main/resources/drones/healing.yml").toFile());
        TurretType.Effects fx = TurretType.Effects.read(cfg.getConfigurationSection("effects"));
        PackSoundRouter.Cue cue = BukkitPlatform.bundledUnitShootCue("healing", fx);
        assertNotNull(cue);
        assertEquals("ironroost:unit.healing.shoot", cue.name());
        assertEquals(fx.shootVolume(), cue.volume(), 1e-6f);
        assertEquals(1.0f, cue.pitch(), 1e-6f);
    }

    @Test
    void everyBundledWeaponHasPackEventWithExistingFileAndUniqueShootClip() throws Exception {
        JsonObject sounds = JsonParser.parseString(Files.readString(
                PACK_ROOT.resolve("assets/ironroost/sounds.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        Map<String, String> shootClipOwner = new HashMap<>();

        for (String id : ALL_WEAPONS) {
            Path yml = Path.of("src/main/resources/weapons/" + id + ".yml");
            YamlConfiguration cfg = YamlConfiguration.loadConfiguration(yml.toFile());
            TurretType.Effects fx = TurretType.Effects.read(cfg.getConfigurationSection("effects"));


            // Shoot pack event must exist in sounds.json with existing OGG file(s) and unique clip per weapon
            String shootEvent = "unit." + id + ".shoot";
            assertTrue(sounds.has(shootEvent), "missing sounds.json entry: " + shootEvent);
            JsonArray shootEntries = sounds.getAsJsonObject(shootEvent).getAsJsonArray("sounds");
            assertFalse(shootEntries.isEmpty(), shootEvent + " has no sound entries");
            for (JsonElement el : shootEntries) {
                JsonObject obj = el.getAsJsonObject();
                String name = obj.get("name").getAsString();
                assertTrue(name.startsWith("ironroost:"), shootEvent + " must use ironroost: file, got " + name);
                String clip = name.substring("ironroost:".length());
                Path ogg = PACK_ROOT.resolve("assets/ironroost/sounds/" + clip + ".ogg");
                assertTrue(Files.isRegularFile(ogg), shootEvent + " missing clip file: " + ogg);
                double pitch = obj.has("pitch") ? obj.get("pitch").getAsDouble() : 1.0;
                assertTrue(pitch >= 0.5 && pitch <= 2.0, shootEvent + " pitch out of [0.5, 2.0]: " + pitch);
                String prev = shootClipOwner.putIfAbsent(clip, id);
                assertTrue(prev == null || prev.equals(id),
                        "weapons " + prev + " and " + id + " share shoot clip " + clip);
            }

            // Audible hit-sound must have an existing pack event and file
            if (fx.hitSound() != null && !fx.hitSound().isBlank()) {
                assertNotNull(UnitSounds.hitCue(id, fx), id + " hit-sound must resolve to hit cue");
                assertPackEventHasExistingOgg(sounds, "unit." + id + ".hit");
            }

            // Blast sound fallback (where configured) must have an existing pack event and file
            String behavior = cfg.getString("behavior", "");
            ConfigurationSection beh = behavior.isBlank() ? null : cfg.getConfigurationSection(behavior);
            ConfigurationSection blast = beh == null ? null : beh.getConfigurationSection("blast");
            if (blast != null) {
                String blastSound = blast.getString("sound", "");
                if (!blastSound.isBlank()) {
                    assertNotNull(UnitSounds.blastCue(id, blastSound, 1.0f), id + " blast.sound must resolve to blast cue");
                    assertPackEventHasExistingOgg(sounds, "unit." + id + ".hit");
                }
            }
        }
    }

    private static void assertPackEventHasExistingOgg(JsonObject sounds, String event) {
        assertTrue(sounds.has(event), "missing sounds.json entry: " + event);
        JsonArray entries = sounds.getAsJsonObject(event).getAsJsonArray("sounds");
        assertFalse(entries.isEmpty(), event + " has no sound entries");
        for (JsonElement el : entries) {
            JsonObject obj = el.getAsJsonObject();
            String name = obj.get("name").getAsString();
            assertTrue(name.startsWith("ironroost:"), event + " must use ironroost: file, got " + name);
            String clip = name.substring("ironroost:".length());
            Path ogg = PACK_ROOT.resolve("assets/ironroost/sounds/" + clip + ".ogg");
            assertTrue(Files.isRegularFile(ogg), event + " missing clip file: " + ogg);
            double pitch = obj.has("pitch") ? obj.get("pitch").getAsDouble() : 1.0;
            assertTrue(pitch >= 0.5 && pitch <= 2.0, event + " pitch out of [0.5, 2.0]: " + pitch);
        }
    }

    @Test
    void customSoundBlankSoundAndCustomWeaponArePreserved() {
        TurretType.Effects customSound = new TurretType.Effects("CRIT", 0.4, "minecraft:entity.llama.spit", 0.9f, 1.1f, "", 0.6f, 1.2f);
        assertNull(BukkitPlatform.bundledUnitShootCue("rapid", customSound));

        TurretType.Effects blankSound = new TurretType.Effects("CRIT", 0.4, "", 0.8f, 1.4f, "", 0.6f, 1.2f);
        assertNull(BukkitPlatform.bundledUnitShootCue("rapid", blankSound));

        TurretType.Effects customWeapon = new TurretType.Effects("CRIT", 0.4, "minecraft:entity.zombie.attack_iron_door", 0.8f, 1.4f, "", 0.6f, 1.2f);
        assertNull(BukkitPlatform.bundledUnitShootCue("plasma_cannon", customWeapon));

        TurretType.Effects customHit = new TurretType.Effects("CRIT", 0.4, "minecraft:entity.zombie.attack_iron_door", 0.8f, 1.4f, "minecraft:entity.slime.squish", 0.6f, 1.2f);
        assertNull(BukkitPlatform.bundledUnitHitCue("healing", customHit));

        assertNull(UnitSounds.blastCue("siege", "minecraft:entity.generic.explode", 1.0f));
    }

    @Test
    void shotsHitsAndBlastsPlayThePackToThoseWhoHaveIt() throws Exception {
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("config.yml"), """
                config-version: 1
                guns:
                  resource-pack:
                    delivery: none
                    assume-loaded: true
                """);
        FakePlatform fake = new FakePlatform(dir);
        started = new IronroostCore(fake, new SplittableRandom(1));
        started.start();
        Mocks.TestPlayer ann = Mocks.player(fake, "Ann");
        started.playerJoined(ann.id);
        started.guns().playerJoined(ann.player);

        JavaPlugin plugin = mock(JavaPlugin.class);
        when(plugin.namespace()).thenReturn("ironroost");
        when(plugin.getName()).thenReturn("Ironroost-Arsenal");
        when(plugin.getLogger()).thenReturn(Logger.getLogger("test"));
        BukkitPlatform bp = new BukkitPlatform(plugin);

        WeaponDef mgWeapon = new WeaponDef("machine_gun", "hitscan", "weapons/machine_gun.yml", new MemoryConfiguration());
        WeaponDef laserWeapon = new WeaponDef("laser", "laser", "weapons/laser.yml", new MemoryConfiguration());
        UnitTypeDef mgDrone = new UnitTypeDef(UnitKind.DRONE, "heavy_mg", "drones/heavy_mg.yml", mgWeapon,
                Map.of(ResolvedStats.DEFAULT_GROUP, List.of(StatValues.BUILT_IN)), new MemoryConfiguration());
        UnitTypeDef laserDrone = new UnitTypeDef(UnitKind.DRONE, "laser_drone", "drones/laser.yml", laserWeapon,
                Map.of(ResolvedStats.DEFAULT_GROUP, List.of(StatValues.BUILT_IN)), new MemoryConfiguration());
        UnitCatalog catalog = new UnitCatalog(1, Map.of("machine_gun", mgWeapon, "laser", laserWeapon),
                List.of(mgDrone, laserDrone));
        bp.unitSounds(started.guns().soundRouter(), () -> catalog);

        Location at = new Location(Mocks.WORLD, 0, 64, 0);
        fake.visuals.sounds.clear();
        TurretType.Effects mgFx = new TurretType.Effects("CRIT", 0.6, "minecraft:entity.zombie.attack_iron_door", 0.6f, 1.6f, "", 0.6f, 1.2f);
        bp.shoot(mgFx, "drones/heavy_mg.yml", at);
        assertEquals(List.of(), fake.visuals.sounds, "no vanilla sound besides");
        verify(ann.player).playSound(eq(at), eq("ironroost:unit.machine_gun.shoot"), anyFloat(), anyFloat());

        fake.visuals.sounds.clear();
        var target = Mocks.mob(org.bukkit.entity.Zombie.class, org.bukkit.entity.EntityType.ZOMBIE, 2, 64, 0, 20);
        TurretType.Effects laserFx = new TurretType.Effects("NONE", 0.4, "minecraft:entity.illusioner.cast_spell", 0.6f, 1.8f,
                "minecraft:entity.illusioner.cast_spell", 0.5f, 2.0f);
        bp.beam(laserFx, "drones/laser.yml", at, target, true);
        assertEquals(List.of(), fake.visuals.sounds, "no vanilla sound besides");
        verify(ann.player).playSound(any(Location.class), eq("ironroost:unit.laser.hit"), anyFloat(), anyFloat());

        fake.visuals.sounds.clear();
        bp.visuals().blast("siege", at, 3.0, new Visuals.BlastStyle("NONE", 0, "minecraft:entity.dragon_fireball.explode", 1.0f, 1.0f));
        assertEquals(List.of(), fake.visuals.sounds, "no vanilla sound besides");
        verify(ann.player).playSound(eq(at), eq("ironroost:unit.siege.hit"), anyFloat(), anyFloat());

        fake.visuals.sounds.clear();
        UnitTypeDef healer = new UnitTypeDef(UnitKind.DRONE, "medic", "drones/medic.yml",
                new WeaponDef("healing", "healing", "weapons/healing.yml", new MemoryConfiguration()),
                Map.of(ResolvedStats.DEFAULT_GROUP, List.of(StatValues.BUILT_IN)), new MemoryConfiguration());
        bp.unitSounds(started.guns().soundRouter(), () -> new UnitCatalog(1, Map.of("healing", healer.weapon()), List.of(healer)));
        TurretType.Effects beam = new TurretType.Effects("NONE", 0.5, "minecraft:entity.illusioner.prepare_mirror", 0.8f, 1.4f,
                "minecraft:entity.illusioner.prepare_mirror", 0.3f, 1.6f);
        bp.hum(beam, "drones/medic.yml", at, 5);
        bp.stopped(beam, "drones/medic.yml", at);
        verify(ann.player).playSound(at, "ironroost:unit.healing.loop.2", 0.3f, 1.0f);
        verify(ann.player).playSound(at, "ironroost:unit.healing.stop", 0.8f, 1.0f);
        assertEquals(List.of(), fake.visuals.sounds);

        // Custom shoot-sound override bypasses pack routing and plays world sound directly
        World world = mock(World.class);
        Location customAt = new Location(world, 0, 64, 0);
        TurretType.Effects customFx = new TurretType.Effects("CRIT", 0.6, "minecraft:entity.blaze.shoot", 0.7f, 1.1f, "", 0.6f, 1.2f);
        bp.shoot(customFx, "drones/heavy_mg.yml", customAt);
        verify(world).playSound(customAt, "minecraft:entity.blaze.shoot", 0.7f, 1.1f);
    }

    @Test
    void routesLoadedToPackCueAndDeclinedToVanilla() throws Exception {
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("config.yml"), """
                config-version: 1
                guns:
                  resource-pack:
                    delivery: url
                    url: https://files.example.com/Ironroost-Arsenal-pack.zip
                    send-delay-ticks: 0
                """);
        FakePlatform fake = new FakePlatform(dir);
        started = new IronroostCore(fake, new SplittableRandom(1));
        started.start();

        Mocks.TestPlayer loaded = Mocks.player(fake, "Loaded");
        Mocks.TestPlayer vanilla = Mocks.player(fake, "Vanilla");
        started.playerJoined(loaded.id);
        started.guns().playerJoined(loaded.player);
        started.playerJoined(vanilla.id);
        started.guns().playerJoined(vanilla.player);
        fake.runRepeating();

        started.guns().pack().statusChanged(loaded.player, GunPackService.PACK_ID, Status.SUCCESSFULLY_LOADED);
        started.guns().pack().statusChanged(vanilla.player, GunPackService.PACK_ID, Status.DECLINED);

        JavaPlugin plugin = mock(JavaPlugin.class);
        when(plugin.namespace()).thenReturn("ironroost");
        when(plugin.getName()).thenReturn("Ironroost-Arsenal");
        when(plugin.getLogger()).thenReturn(Logger.getLogger("test"));
        BukkitPlatform bp = new BukkitPlatform(plugin);

        WeaponDef mgWeapon = new WeaponDef("machine_gun", "hitscan", "weapons/machine_gun.yml", new MemoryConfiguration());
        UnitTypeDef droneDef = new UnitTypeDef(UnitKind.DRONE, "heavy_mg", "drones/heavy_mg.yml", mgWeapon,
                Map.of(ResolvedStats.DEFAULT_GROUP, List.of(StatValues.BUILT_IN)), new MemoryConfiguration());
        UnitCatalog catalog = new UnitCatalog(1, Map.of("machine_gun", mgWeapon), List.of(droneDef));
        bp.unitSounds(started.guns().soundRouter(), () -> catalog);

        Location at = new Location(Mocks.WORLD, 0, 64, 0);
        TurretType.Effects mgFx = new TurretType.Effects("CRIT", 0.6, "minecraft:entity.zombie.attack_iron_door", 0.6f, 1.6f, "", 0.6f, 1.2f);
        bp.shoot(mgFx, "drones/heavy_mg.yml", at);

        verify(loaded.player).playSound(at, "ironroost:unit.machine_gun.shoot", 0.6f, 1.0f);
        verify(loaded.player, never()).playSound(any(Location.class), eq("minecraft:entity.zombie.attack_iron_door"), anyFloat(), anyFloat());
        verify(vanilla.player).playSound(at, "minecraft:entity.zombie.attack_iron_door", 0.6f, 1.6f);
        verify(vanilla.player, never()).playSound(any(Location.class), eq("ironroost:unit.machine_gun.shoot"), anyFloat(), anyFloat());
    }
}
