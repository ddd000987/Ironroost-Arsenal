package tw.sunlittown.ironroost.gun;

import org.bukkit.inventory.ItemStack;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.ironroost.testkit.FakeGunPort;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.SplittableRandom;

/** The whole plugin on a fake server with gun files written before it starts, and shortcuts for the gun tests. */
final class GunWorld {

    /**
     * A rifle as plan 6.2 writes it (the parts G01 reads; ammo kinds from the bundled ammo.yml). Its scope denies nothing
     * ({@code deny-when: []}), so the bundled rifle's scope deny-when (G04) is not merged into it.
     */
    static final String RIFLE = """
            config-version: 2
            display-name: "<gold>Assault Rifle"
            item:
              material: feather
              model: rifle
              lore: ["<gray>Fully automatic."]
            shoot:
              trigger: right-click
              deny-when: [sprinting, swimming]
              mode: auto
              modes: [auto, semi]
            reload:
              trigger: drop
              magazine: 30
              ammo: [light, energy]
            scope:
              trigger: left-click
              zoom: [1.5]
              deny-when: []
            """;

    /**
     * A pistol with one mode, one ammo kind and no scope: its swap-hands key is free. Named {@code sidearm} so the
     * bundled pistol (G02) is not merged into it.
     */
    static final String PISTOL = """
            display-name: "<yellow>Pistol"
            shoot:
              mode: semi
            reload:
              magazine: 12
              ammo: light
            """;

    final FakePlatform platform;
    final IronroostCore core;

    GunWorld(Path dir) {
        this(dir, List.of(new String[] {"rifle.yml", RIFLE}, new String[] {"sidearm.yml", PISTOL}));
    }

    GunWorld(Path dir, List<String[]> files) {
        this(dir, files, false);
    }

    /**
     * @param bundled true to let the bundled guns (rifle, pistol, smg) be written as on a new server; false keeps the
     *                guns folder to {@code files} (the bundled guns count as offered already)
     */
    GunWorld(Path dir, List<String[]> files, boolean bundled) {
        platform = new FakePlatform(dir);
        platform.opensPorts = Boolean.TRUE.equals(PackWorld.OPEN_PORTS.get());
        if (!bundled) {
            // the test guns take kinds (light, energy…) the bundled ammo.yml doesn't have
            tw.sunlittown.turrets.testkit.LegacyAmmo.installKinds(dir);
            try {
                Files.createDirectories(dir.resolve("data"));
                Files.write(dir.resolve("data").resolve("bundled-guns.txt"), GunsCore.BUNDLED_GUNS);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        for (String[] f : files) {
            write(dir, f[0], f[1]);
        }
        core = new IronroostCore(platform, new SplittableRandom(1));
        core.start();
    }

    static void write(Path dir, String file, String text) {
        try {
            Files.createDirectories(dir.resolve("guns"));
            Files.writeString(dir.resolve("guns").resolve(file), text);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    GunsCore guns() {
        return core.guns();
    }

    FakeGunPort port() {
        return platform.guns;
    }

    GunType type(String id) {
        return guns().registry().get(id);
    }

    Mocks.TestPlayer join(String name) {
        Mocks.TestPlayer p = Mocks.player(platform, name);
        core.playerJoined(p.id);
        guns().playerJoined(p.player);
        return p;
    }

    /** Puts a new gun of this type in the player's hotbar slot and selects it. */
    ItemStack hold(Mocks.TestPlayer p, String gun, int slot) {
        ItemStack item = guns().newItem(type(gun));
        port().put(p.player, slot, item);
        port().select(p.player, slot);
        guns().slotChanged(p.player, slot);
        return item;
    }

    GunStack inSlot(Mocks.TestPlayer p, int slot) {
        return port().gunAt(p.player, slot);
    }

    void tick() {
        platform.runRepeating();
    }

    void ticks(int n) {
        for (int i = 0; i < n; i++) {
            tick();
        }
    }

    long now() {
        return core.clock().now();
    }
}
