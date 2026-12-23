package tw.sunlittown.turrets.platform;

import org.bukkit.Location;
import org.bukkit.World;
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
import tw.sunlittown.ironroost.weapon.ResolvedStats;
import tw.sunlittown.ironroost.weapon.StatValues;
import tw.sunlittown.ironroost.weapon.UnitCatalog;
import tw.sunlittown.ironroost.weapon.UnitTypeDef;
import tw.sunlittown.ironroost.weapon.WeaponDef;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.type.TurretType;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * P05: bundled turret and drone firing sound routing through {@link PackSoundRouter} in {@link BukkitPlatform},
 * covering all 13 bundled weapons yml ids and preserving custom sound/weapon configurations.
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

    private static final List<String> ALL_13_WEAPONS = List.of(
            "burst", "faf_missile", "flamethrower", "healing", "laser", "lightning",
            "machine_gun", "mortar", "rocket", "shield_generator", "siege", "slowness", "teleport"
    );

    @Test
    void allThirteenBundledWeaponsYmlResolveToUnitPackCue() throws Exception {
        for (String id : ALL_13_WEAPONS) {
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
    void customSoundBlankSoundAndCustomWeaponArePreserved() {
        TurretType.Effects customSound = new TurretType.Effects("CRIT", 0.4, "minecraft:entity.llama.spit", 0.9f, 1.1f, "", 0.6f, 1.2f);
        assertNull(BukkitPlatform.bundledUnitShootCue("burst", customSound));

        TurretType.Effects blankSound = new TurretType.Effects("CRIT", 0.4, "", 0.8f, 1.4f, "", 0.6f, 1.2f);
        assertNull(BukkitPlatform.bundledUnitShootCue("burst", blankSound));

        TurretType.Effects customWeapon = new TurretType.Effects("CRIT", 0.4, "minecraft:entity.arrow.shoot", 0.8f, 1.4f, "", 0.6f, 1.2f);
        assertNull(BukkitPlatform.bundledUnitShootCue("plasma_cannon", customWeapon));
    }

    @Test
    void droneAndTurretShootRouteConfirmedLoadedToPackCueAndOthersToVanillaInBothMode() throws Exception {
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("config.yml"), """
                config-version: 1
                guns:
                  resource-pack:
                    delivery: url
                    url: https://files.example.com/Ironroost-pack.zip
                    send-delay-ticks: 0
                    sounds: both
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
        when(plugin.getName()).thenReturn("Ironroost");
        when(plugin.getLogger()).thenReturn(Logger.getLogger("test"));
        BukkitPlatform bp = new BukkitPlatform(plugin);

        WeaponDef mgWeapon = new WeaponDef("machine_gun", "hitscan", "weapons/machine_gun.yml", new MemoryConfiguration());
        UnitTypeDef droneDef = new UnitTypeDef(UnitKind.DRONE, "heavy_mg", "drones/heavy_mg.yml", mgWeapon,
                Map.of(ResolvedStats.DEFAULT_GROUP, List.of(StatValues.BUILT_IN)), new MemoryConfiguration());
        UnitCatalog catalog = new UnitCatalog(1, Map.of("machine_gun", mgWeapon), List.of(droneDef));
        bp.unitSounds(started.guns().soundRouter(), () -> catalog);

        Location at = new Location(Mocks.WORLD, 0, 64, 0);
        TurretType.Effects mgFx = new TurretType.Effects("CRIT", 0.6, "minecraft:entity.firework_rocket.blast", 0.6f, 1.5f, "", 0.6f, 1.2f);
        bp.shoot(mgFx, "drones/heavy_mg.yml", at);

        verify(loaded.player).playSound(at, "ironroost:unit.machine_gun.shoot", 0.6f, 1.0f);
        verify(loaded.player, never()).playSound(any(org.bukkit.Location.class), eq("minecraft:entity.firework_rocket.blast"), anyFloat(), anyFloat());
        verify(vanilla.player).playSound(at, "minecraft:entity.firework_rocket.blast", 0.6f, 1.5f);
        verify(vanilla.player, never()).playSound(any(org.bukkit.Location.class), eq("ironroost:unit.machine_gun.shoot"), anyFloat(), anyFloat());

        // Custom shoot-sound override bypasses pack routing and plays world sound directly
        World world = mock(World.class);
        Location customAt = new Location(world, 0, 64, 0);
        TurretType.Effects customFx = new TurretType.Effects("CRIT", 0.6, "minecraft:entity.blaze.shoot", 0.7f, 1.1f, "", 0.6f, 1.2f);
        bp.shoot(customFx, "drones/heavy_mg.yml", customAt);
        verify(world).playSound(customAt, "minecraft:entity.blaze.shoot", 0.7f, 1.1f);
    }
}
