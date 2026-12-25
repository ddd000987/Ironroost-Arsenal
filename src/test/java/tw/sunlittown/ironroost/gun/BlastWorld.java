package tw.sunlittown.ironroost.gun;

import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Zombie;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.BoundingBox;
import tw.sunlittown.ironroost.gun.explode.BlockSpot;
import tw.sunlittown.turrets.testkit.Mocks;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * A server with the bundled guns (grenade and rocket launcher included) and any extra gun files, a flat floor whose
 * top is at y = 64, and Ann at (0, 64, 0) looking along +z. {@code guns:} lines go into config.yml before the start.
 */
final class BlastWorld {

    final GunWorld w;
    final Mocks.TestPlayer ann;

    BlastWorld(Path dir, List<String> gunsConfig, String[]... extraFiles) {
        StringBuilder sb = new StringBuilder("config-version: 1\nguns:\n");
        for (String line : gunsConfig) {
            sb.append("  ").append(line).append('\n');
        }
        try {
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("config.yml"), sb.toString());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        w = new GunWorld(dir, new ArrayList<>(List.of(extraFiles)), true);
        w.port().walls.add(new BoundingBox(-60, 60, -60, 60, 64, 60)); // the ground
        ann = w.join("Ann");
    }

    GunsCore guns() {
        return w.guns();
    }

    /** A zombie standing at a point. */
    LivingEntity zombie(double x, double y, double z) {
        LivingEntity e = Mocks.mob(Zombie.class, EntityType.ZOMBIE, x, y, z, 20);
        w.port().entities.add(e);
        return e;
    }

    /** Ann takes a gun of this type in hand (slot 0); with {@code amount} > 1, that many in one stack. */
    ItemStack hold(String gun, int amount) {
        ItemStack item = w.hold(ann, gun, 0);
        if (amount > 1) {
            w.port().amounts.put(item, amount);
        }
        return item;
    }

    GunsCore.Input pull() {
        return guns().keys().input(ann.player, GunTrigger.Key.RIGHT_CLICK);
    }

    void ticks(int n) {
        w.ticks(n);
    }

    List<GunExplosions.Report> blasts() {
        return guns().explosions().recent();
    }

    /** A wall of stone blocks across the path at this z, x -3..3 and y 64..67. */
    void stoneWall(int z) {
        for (int x = -3; x <= 3; x++) {
            for (int y = 64; y <= 67; y++) {
                w.port().stone(x, y, z);
            }
        }
    }

    boolean stoneAt(int x, int y, int z) {
        return w.port().blocks.containsKey(new BlockSpot(x, y, z));
    }

    /** Ticks until an explosion happens (at most {@code max}); the ticks it took, or -1. */
    int untilBlast(int max) {
        int before = blasts().size();
        for (int i = 1; i <= max; i++) {
            w.tick();
            if (blasts().size() > before) {
                return i;
            }
        }
        return -1;
    }
}
