package tw.sunlittown.ironroost.gun;

import org.bukkit.Location;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Players without the pack hear vanilla sounds and tell the guns apart by their items; the pack never changes a sound
 * of the game itself.
 */
class PackSoundsTest {

    @TempDir
    Path dir;

    private final List<IronroostCore> started = new ArrayList<>();

    @AfterEach
    void stopCores() {
        Throwable failure = null;
        for (int i = started.size() - 1; i >= 0; i--) {
            try {
                started.get(i).stop();
            } catch (Throwable t) {
                if (failure == null) {
                    failure = t;
                } else {
                    failure.addSuppressed(t);
                }
            }
        }
        started.clear();
        if (failure instanceof RuntimeException e) {
            throw e;
        }
        if (failure instanceof Error e) {
            throw e;
        }
    }

    private GunWorld start(String... resourcePack) {
        return track(PackWorld.start(dir, resourcePack));
    }

    private GunWorld track(GunWorld w) {
        started.add(w.core);
        return w;
    }

    @Test
    void thePackLeavesTheGamesOwnSoundsAlone() {
        GunWorld w = start("delivery: none");
        assertFalse(w.guns().pack().built().entries().containsKey("assets/minecraft/sounds.json"),
                "players with the pack still hear a wither or a witch attack");
    }

    @Test
    void eachBundledGunHasItsOwnVanillaItemAndNoneIsAFeather() {
        GunWorld w = start("delivery: none");
        Set<String> seen = new HashSet<>();
        for (String id : List.of("rifle", "pistol", "smg", "shotgun", "sniper", "lmg", "grenade", "rocket-launcher")) {
            String m = w.type(id).item().material();
            assertNotEquals("FEATHER", m, id);
            assertTrue(seen.add(m), id + " shares " + m + " with another gun");
        }
    }

    @Test
    void everyBundledGunIsHeardWhenAReloadStartsAndEnds() {
        GunWorld w = start("delivery: none");
        int guns = 0;
        for (GunType type : w.guns().registry().types()) {
            PackSounds pack = type.part(PackSounds.class);
            if (type.reload() == null || pack == null || !pack.byEffect().containsKey("reload-finish")) {
                continue;
            }
            guns++;
            assertTrue(pack.byEffect().containsKey("reload-start"), type.id() + " with the pack");
            assertFalse(type.part(ReloadEffects.class).start().isEmpty(), type.id() + " without the pack");
            assertFalse(type.part(ReloadEffects.class).finish().isEmpty(), type.id() + " without the pack");
        }
        assertTrue(guns >= 9, "guns checked: " + guns);
    }

    @Test
    void emptyPackSoundsPlaysVanilla() {
        GunWorld w = track(PackWorldWith.only(dir, new String[] {"empty-pack.yml", """
                shoot:
                  mode: semi
                reload:
                  ammo: none
                effects:
                  shoot:
                    sounds: ["block.vault.open_shutter 1 1"]
                    pack-sounds: []
                """}));
        GunType gun = w.type("empty-pack");
        w.platform.visuals.sounds.clear();
        w.guns().sounds().sound(gun, "shoot", new Location(Mocks.WORLD, 1, 64, 1), gun.part(ShotEffects.class).shoot());
        assertEquals(List.of("minecraft:block.vault.open_shutter"), w.platform.visuals.sounds);
    }
    /** {@link PackWorld} with one extra gun file. */
    static final class PackWorldWith {
        static GunWorld gun(Path dir, String file, String text) {
            try {
                Files.createDirectories(dir);
                Files.writeString(dir.resolve("config.yml"), "config-version: 1\nguns:\n  resource-pack:\n    delivery: none\n");
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
            return new GunWorld(dir, java.util.List.<String[]>of(new String[] {file, text}), true);
        }

        static GunWorld only(Path dir, String[]... guns) {
            try {
                Files.createDirectories(dir);
                Files.writeString(dir.resolve("config.yml"), "config-version: 1\nguns:\n  resource-pack:\n    delivery: none\n");
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
            return new GunWorld(dir, java.util.List.of(guns), false);
        }
    }
}
