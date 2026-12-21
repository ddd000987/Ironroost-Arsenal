package tw.sunlittown.ironroost.gun;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.gun.damage.HitZone;
import tw.sunlittown.ironroost.gun.damage.HitZones;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** G02: hit zones (WeaponMechanics' HitHandler#getDamagePoint and its Entity_Hitboxes table). */
class HitboxTest {

    @TempDir
    Path dir;

    static HitZones bundled() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new InputStreamReader(
                HitboxTest.class.getClassLoader().getResourceAsStream("gun-hitboxes.yml"), StandardCharsets.UTF_8));
        return HitZones.read(y.getConfigurationSection("hitboxes"), null, new ArrayList<>());
    }

    static final BoundingBox ZOMBIE = new BoundingBox(-0.3, 0, -0.3, 0.3, 2.0, 0.3);
    static final Vector FRONT_SHOT = new Vector(0, 0, -1); // flying at a zombie that faces +z
    static final Vector FACING_Z = new Vector(0, 0, 1);

    HitZone zombieAt(double y, Vector shot) {
        return bundled().zone("ZOMBIE", ZOMBIE, new Vector(0, y, 0.3), shot, FACING_Z);
    }

    @Test
    void aZombieIsCutFromTheTopDown() {
        // zombie: head 0.25, body 0.375, legs 0.25, feet 0.125 of a 2-block box
        assertEquals(HitZone.HEAD, zombieAt(1.9, FRONT_SHOT));
        assertEquals(HitZone.HEAD, zombieAt(1.51, FRONT_SHOT));
        assertEquals(HitZone.BODY, zombieAt(1.49, FRONT_SHOT));
        assertEquals(HitZone.BODY, zombieAt(0.76, FRONT_SHOT));
        assertEquals(HitZone.LEGS, zombieAt(0.74, FRONT_SHOT));
        assertEquals(HitZone.LEGS, zombieAt(0.26, FRONT_SHOT));
        assertEquals(HitZone.FEET, zombieAt(0.24, FRONT_SHOT));
        assertEquals(HitZone.FEET, zombieAt(0.0, FRONT_SHOT));
    }

    @Test
    void aBodyShotFromTheSideIsAnArm() {
        assertEquals(HitZone.ARMS, zombieAt(1.2, new Vector(1, 0, 0)), "square from the side");
        assertEquals(HitZone.ARMS, zombieAt(1.2, new Vector(1, 0, 0.5)), "less than 60 degrees from square");
        assertEquals(HitZone.BODY, zombieAt(1.2, new Vector(1, 0, 1.2)), "more from the front");
        assertEquals(HitZone.BODY, zombieAt(1.2, new Vector(0, 0, 1)), "from behind");
        assertEquals(HitZone.HEAD, zombieAt(1.9, new Vector(1, 0, 0)), "only body hits become arms");
    }

    @Test
    void aFourLeggedAnimalsHeadIsTheFrontOfItsBox() {
        HitZones t = bundled();
        BoundingBox cow = new BoundingBox(-0.45, 0, -0.45, 0.45, 1.4, 0.45);
        Vector up = new Vector(0, 1.2, 0);
        assertEquals(HitZone.HEAD, t.zone("COW", cow, up.clone().setZ(0.45), FRONT_SHOT, FACING_Z), "its front face");
        assertEquals(HitZone.HEAD, t.zone("COW", cow, up.clone().setZ(0.3), FRONT_SHOT, FACING_Z), "within 0.2 of it");
        assertEquals(HitZone.BODY, t.zone("COW", cow, up.clone().setZ(0.1), FRONT_SHOT, FACING_Z));
        assertEquals(HitZone.BODY, t.zone("COW", cow, up.clone().setZ(-0.45), new Vector(0, 0, 1), FACING_Z), "its back");
        assertEquals(HitZone.LEGS, t.zone("COW", cow, new Vector(0, 0.3, 0.1), FRONT_SHOT, FACING_Z), "cow: body 0.5, legs 0.45");
    }

    @Test
    void theBundledTableIsWeaponMechanicsAndCoversThePlayer() {
        HitZones t = bundled();
        HitZones.Shape player = t.shape("PLAYER");
        assertEquals(new HitZones.Shape(0.25, 0.375, 0.25, 0.125, true, false), player);
        assertEquals(t.shape("player"), t.shape("Player"), "any case");
        assertEquals(HitZones.Shape.ALL_BODY, t.shape("UNKNOWN_MOB"));
        assertEquals(HitZone.BODY, t.zone("UNKNOWN_MOB", ZOMBIE, new Vector(0, 1.95, 0.3), FRONT_SHOT, FACING_Z),
                "an entity not in the table is all body");
        assertTrue(t.shape("spider").horizontal());
    }

    @Test
    void configYmlChangesOneTypeAndAWrongOneIsAllBody() {
        YamlConfiguration over = new YamlConfiguration();
        over.set("zombie.head", 0.5);
        over.set("zombie.body", 0.25);
        over.set("creeper.head", 0.9);
        List<String> problems = new ArrayList<>();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new InputStreamReader(
                HitboxTest.class.getClassLoader().getResourceAsStream("gun-hitboxes.yml"), StandardCharsets.UTF_8));
        HitZones t = HitZones.read(y.getConfigurationSection("hitboxes"), over, problems);
        assertEquals(HitZones.Shape.ALL_BODY, t.shape("zombie"), "0.5 + 0.25 + 0.25 + 0.125 isn't 1: all body");
        assertEquals(HitZones.Shape.ALL_BODY, t.shape("creeper"));
        assertEquals(2, problems.size(), problems.toString());
        assertTrue(problems.getFirst().startsWith("config.yml guns.hitboxes."), problems.toString());
    }

    @Test
    void inGameAHeadShotAndALegShotAreTold() {
        ShotWorld s = new ShotWorld(dir);
        // eyes at 65.62; a zombie (1.8 tall) standing at y 64 is hit in the head, one standing at y 65.3 in the legs
        s.zombie(0, 64, 10);
        s.hold("aim");
        s.pull();
        assertEquals(HitZone.HEAD, s.w.guns().firing().recentHits().getLast().zone());
        s.w.port().entities.clear();
        s.zombie(0, 65.3, 10);
        s.tick();
        s.pull();
        assertEquals(HitZone.LEGS, s.w.guns().firing().recentHits().getLast().zone());
    }
}
