package tw.sunlittown.ironroost.gun;

import org.bukkit.entity.LivingEntity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.api.event.GunHitEvent;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.RetiredUnits;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** {@code damage-scale.guns}: bullets, stabs and blasts, players and mobs apart, a gun file over config.yml. */
class GunDamageScaleTest {

    @TempDir
    Path dir;
    private int worlds;

    private Path fresh() {
        return dir.resolve("w" + worlds++);
    }

    /** What one bullet of the aim gun deals to a player or a zombie. */
    private double bullet(boolean atPlayer, double players, double mobs, String... own) {
        String[][] files = own.length == 0 ? new String[0][] : new String[][] {own};
        ShotWorld s = new ShotWorld(fresh(), files);
        GunConfigs.set(s.w, "damage-scale.guns.players", players);
        GunConfigs.set(s.w, "damage-scale.guns.mobs", mobs);
        s.hold(own.length == 0 ? "aim" : "soft");
        LivingEntity target;
        if (atPlayer) {
            Mocks.TestPlayer bob = Mocks.player(s.w.platform, "Bob").at(0, 64.5, 10);
            s.w.core.playerJoined(bob.id);
            s.w.port().entities.add(bob.player);
            target = bob.player;
        } else {
            target = s.zombie(0, 64.5, 10);
        }
        s.pull();
        var hits = s.hits().stream().filter(h -> h.target() == target).toList();
        var events = s.w.platform.events(GunHitEvent.class);
        assertEquals(1, events.size());
        assertEquals(hits.stream().mapToDouble(h -> h.amount()).sum(), events.getFirst().damage(), 1e-9,
                "listeners see the scaled damage");
        assertEquals(events.getFirst().damage(), s.w.guns().firing().recentHits().getLast().damage(), 1e-9);
        return events.getFirst().damage();
    }

    @Test
    void bulletsAreScaledOnce() {
        double mob = bullet(false, 1, 1);
        double player = bullet(true, 1, 1);
        assertEquals(mob * 2, bullet(false, 0.5, 2), 1e-9);
        assertEquals(player * 0.5, bullet(true, 0.5, 2), 1e-9);
        String[] soft = {"soft.yml", ShotWorld.AIM + "damage-scale: {mobs: 3}\n"};
        assertEquals(mob * 3, bullet(false, 0.5, 2, soft), 1e-9, "the gun's own file");
        assertEquals(player * 0.5, bullet(true, 0.5, 2, soft), 1e-9, "what it leaves out follows config.yml");
    }

    @Test
    void zeroNeverAsksTheServerToHurt() {
        ShotWorld s = new ShotWorld(fresh());
        GunConfigs.set(s.w, "damage-scale.guns.mobs", 0);
        s.hold("aim");
        s.zombie(0, 64.5, 10);
        s.pull();
        assertTrue(s.hits().isEmpty());
        assertEquals(0, s.w.guns().firing().recentHits().getLast().damage());
    }

    private double stab(double mobs) {
        Path folder = fresh();
        RetiredUnits.guns(folder);
        BlastWorld b = new BlastWorld(folder, List.of());
        GunConfigs.set(b.w, "damage-scale.guns.mobs", mobs);
        LivingEntity zombie = b.zombie(0, 64, 2);
        b.hold("knife", 1);
        b.guns().keys().input(b.ann.player, GunTrigger.Key.LEFT_CLICK);
        return b.w.platform.droneHits.stream().filter(h -> h.target() == zombie).mapToDouble(h -> h.amount()).sum();
    }

    private double blast(double mobs) {
        BlastWorld b = new BlastWorld(fresh(), List.of());
        GunConfigs.set(b.w, "damage-scale.guns.mobs", mobs);
        LivingEntity zombie = b.zombie(1, 64, 0);
        b.hold("grenade", 1);
        b.w.port().look(b.ann.player, 0, 90); // dropped at the feet
        b.pull();
        assertTrue(b.untilBlast(80) > 0);
        return b.blasts().getLast().hurt().stream().filter(h -> h.target() == zombie).mapToDouble(h -> h.damage()).sum();
    }

    @Test
    void stabsAndBlastsAreScaledOnce() {
        double stab = stab(1), blast = blast(1);
        assertTrue(stab > 0 && blast > 0);
        assertEquals(stab * 0.5, stab(0.5), 1e-9);
        assertEquals(blast * 0.5, blast(0.5), 1e-9);
        assertEquals(0, blast(0));
    }
}
