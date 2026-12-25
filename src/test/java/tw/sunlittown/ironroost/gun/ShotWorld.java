package tw.sunlittown.ironroost.gun;

import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Zombie;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * A server with the bundled guns (rifle, pistol, smg) and any extra gun files, a shooter at (0, 64, 0) looking along
 * +z, and shortcuts for the shooting tests.
 */
final class ShotWorld {

    /** A gun that shoots exactly where it points (no spread), at once, every tick: for tests that need to hit. */
    static final String AIM = """
            shoot:
              mode: semi
              projectile-speed: 100
              projectile: {range: 100, trail: ""}
            reload:
              magazine: 50
              ammo: none
            damage:
              base: 10
              armor-wear: 2
            """;

    final GunWorld w;
    final Mocks.TestPlayer ann;

    ShotWorld(Path dir, String[]... extraFiles) {
        List<String[]> files = new ArrayList<>(List.of(extraFiles));
        files.add(new String[] {"aim.yml", AIM});
        w = new GunWorld(dir, files, true);
        ann = w.join("Ann");
    }

    /** A zombie standing at a point, which bullets can hit. */
    LivingEntity zombie(double x, double y, double z) {
        LivingEntity e = Mocks.mob(Zombie.class, EntityType.ZOMBIE, x, y, z, 20);
        w.port().entities.add(e);
        return e;
    }

    /** Ann takes a new gun of this type in hand (slot 0). */
    void hold(String gun) {
        w.hold(ann, gun, 0);
    }

    GunsCore.Input pull() {
        return w.guns().keys().input(ann.player, GunTrigger.Key.RIGHT_CLICK);
    }

    GunHolder holder() {
        return w.guns().holder(ann.player);
    }

    /** The rounds left as kept in memory. */
    int rounds() {
        return holder().current().magazine();
    }

    List<tw.sunlittown.turrets.testkit.FakePlatform.DroneHit> hits() {
        return w.platform.droneHits;
    }

    void tick() {
        w.tick();
    }

    void ticks(int n) {
        w.ticks(n);
    }
}
