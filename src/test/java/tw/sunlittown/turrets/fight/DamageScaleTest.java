package tw.sunlittown.turrets.fight;

import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Zombie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** {@code damage-scale.turrets}: applied once to what turrets deal, players and mobs apart, a type file over config.yml. */
class DamageScaleTest {

    private static final String DEFAULT = "  turrets: {players: 1.0, mobs: 1.0}";

    @TempDir
    Path dir;
    private int worlds;

    /** What one volley (and where its shells land) deals to a zombie and to a player standing beside it. */
    private double[] volley(String type, Consumer<TestCore> setUp) {
        TestCore t = new TestCore(dir.resolve("w" + worlds++));
        t.edit("weapons/siege.yml", "accuracy: 0.85", "accuracy: 1"); // a miss would move the blast
        setUp.accept(t);
        Mocks.TestPlayer owner = Mocks.player(t.platform, "Owner");
        Turret turret = t.placeType(owner, type, TestCore.pos(0, 64, 0));
        turret.settings().setTargets(TargetCategory.PLAYERS, true);
        boolean player = !type.equals("burst"); // the burst turret shoots one target: it is asked twice
        Mocks.TestPlayer bob = Mocks.player(t.platform, "Bob").at(10, 64, 0);
        Zombie zombie = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 10, 64, player ? 2 : 0, 100); // Bob is the closer one
        t.platform.entities.add(zombie);
        if (player) {
            t.platform.entities.add(bob.player);
        }
        t.fire();
        t.platform.visuals.landAll();
        double mob = dealt(t, zombie);
        double person;
        if (player) {
            person = dealt(t, bob.player);
        } else {
            t.platform.entities.remove(zombie);
            t.platform.entities.add(bob.player);
            t.platform.hits.clear();
            t.fire();
            person = dealt(t, bob.player);
        }
        return new double[] {person, mob};
    }

    private static double dealt(TestCore t, LivingEntity target) {
        List<FakePlatform.Hit> hits = t.platform.hits.stream().filter(h -> h.target() == target).toList();
        return hits.stream().mapToDouble(FakePlatform.Hit::amount).sum();
    }

    private static Consumer<TestCore> global(String values) {
        return t -> t.edit("config.yml", DEFAULT, "  turrets: " + values);
    }

    private static Consumer<TestCore> ownFile(String type, String values) {
        return t -> {
            try {
                Files.writeString(t.platform.dataFolder.resolve("turrets/" + type + ".yml"),
                        "\ndamage-scale: " + values + "\n", StandardOpenOption.APPEND);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            assertEquals(List.of(), t.core.reload().stream().filter(p -> p.contains("damage-scale")).toList());
        };
    }

    @Test
    void playersAndMobsAreScaledApartOnceForEveryKindOfHit() {
        for (String type : new String[] {"burst", "siege"}) { // a direct hit, and a blast over a mixed crowd
            double[] plain = volley(type, t -> { });
            assertTrue(plain[0] > 0 && plain[1] > 0, type);
            double[] scaled = volley(type, global("{players: 0.5, mobs: 2}"));
            assertEquals(plain[0] * 0.5, scaled[0], 1e-9, type + " to a player");
            assertEquals(plain[1] * 2, scaled[1], 1e-9, type + " to a mob");
        }
    }

    @Test
    void aTypeFileChangesWhatItNamesAndFollowsTheConfigForTheRest() {
        double[] plain = volley("burst", t -> { });
        double[] scaled = volley("burst", global("{players: 0.5, mobs: 2}").andThen(ownFile("burst", "{mobs: 3}")));
        assertEquals(plain[0] * 0.5, scaled[0], 1e-9);
        assertEquals(plain[1] * 3, scaled[1], 1e-9);
    }

    @Test
    void zeroDealsNothing() {
        double[] none = volley("siege", global("{players: 0, mobs: 0}"));
        assertEquals(0, none[0]);
        assertEquals(0, none[1]);
    }

    @Test
    void aValueOutOfRangeIsReportedAndCountsAsOne() {
        double[] plain = volley("burst", t -> { });
        double[] bad = volley("burst", t -> {
            t.edit("config.yml", DEFAULT, "  turrets: {players: -1, mobs: lots}");
            List<String> problems = t.core.reload();
            assertTrue(problems.stream().anyMatch(p -> p.contains("damage-scale.turrets.players")), problems.toString());
            assertTrue(problems.stream().anyMatch(p -> p.contains("damage-scale.turrets.mobs")), problems.toString());
        });
        assertArrayEquals(plain, bad, 1e-9);
    }
}
