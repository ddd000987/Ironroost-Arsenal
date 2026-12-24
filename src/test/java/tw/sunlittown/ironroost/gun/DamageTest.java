package tw.sunlittown.ironroost.gun;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.LivingEntity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.combat.DamageOutcome;
import tw.sunlittown.ironroost.gun.damage.DamageRules;
import tw.sunlittown.ironroost.gun.damage.DamageSpec;
import tw.sunlittown.ironroost.gun.damage.GunDamage;
import tw.sunlittown.ironroost.gun.damage.HitZone;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;

/** G02: bullet damage (WeaponMechanics' damage modifiers and dropoff), armour wear and who the hit is in the name of. */
class DamageTest {

    @TempDir
    Path dir;

    static DamageSpec rifle() {
        TreeMap<Double, Double> drop = new TreeMap<>(Map.of(10.0, -1.66, 25.0, -3.32, 50.0, -4.98));
        return new DamageSpec(10.2, Map.of(HitZone.HEAD, 2.0, HitZone.LEGS, 0.75), 3, drop, "minecraft:arrow");
    }

    @Test
    void damageIsBasePlusDropoffTimesTheZone() {
        DamageRules r = DamageRules.DEFAULTS;
        assertEquals(10.2, GunDamage.of(rifle(), r, HitZone.BODY, 5, Set.of()), 1e-9);
        assertEquals(10.2 - 1.66, GunDamage.of(rifle(), r, HitZone.BODY, 10, Set.of()), 1e-9, "from 10 blocks on");
        assertEquals(10.2 - 3.32, GunDamage.of(rifle(), r, HitZone.BODY, 30, Set.of()), 1e-9, "the entry at or below");
        assertEquals(10.2 - 4.98, GunDamage.of(rifle(), r, HitZone.BODY, 400, Set.of()), 1e-9);
        assertEquals(20.4, GunDamage.of(rifle(), r, HitZone.HEAD, 5, Set.of()), 1e-9, "the gun's own head multiplier");
        assertEquals(10.2 * 0.75, GunDamage.of(rifle(), r, HitZone.LEGS, 5, Set.of()), 1e-9);
        assertEquals(10.2 * 0.8, GunDamage.of(rifle(), r, HitZone.ARMS, 5, Set.of()), 1e-9, "config.yml's arms");
        assertEquals(10.2 * 0.5, GunDamage.of(rifle(), r, HitZone.FEET, 5, Set.of()), 1e-9, "config.yml's feet");
    }

    @Test
    void movingTargetsTakeALittleMoreAndTheRateIsKeptInBounds() {
        DamageRules r = DamageRules.DEFAULTS;
        assertEquals(10.2 * 1.05, GunDamage.of(rifle(), r, HitZone.BODY, 5, EnumSet.of(GunSituation.SPRINTING)), 1e-9);
        assertEquals(10.2 * 0.95, GunDamage.of(rifle(), r, HitZone.BODY, 5, EnumSet.of(GunSituation.SNEAKING)), 1e-9);
        assertEquals(10.2 * 1.10, GunDamage.of(rifle(), r, HitZone.BODY, 5,
                EnumSet.of(GunSituation.SPRINTING, GunSituation.IN_MIDAIR)), 1e-9);
        DamageRules capped = new DamageRules(0.5, 1.2, r.zones(), r.movement());
        assertEquals(10.2 * 1.2, GunDamage.of(rifle(), capped, HitZone.HEAD, 5, Set.of()), 1e-9, "max-rate");
        assertEquals(10.2 * 0.5, GunDamage.of(new DamageSpec(10.2, Map.of(HitZone.FEET, 0.1), 0, new TreeMap<>(), "x"),
                capped, HitZone.FEET, 5, Set.of()), 1e-9, "min-rate");
        DamageSpec weak = new DamageSpec(1, Map.of(), 0, new TreeMap<>(Map.of(0.0, -5.0)), "x");
        assertEquals(0, GunDamage.of(weak, r, HitZone.BODY, 1, Set.of()), "never below 0");
    }

    @Test
    void armourWearsOverTheZoneHitWithTheVanillaChance() {
        assertEquals("HEAD", GunDamage.armorSlot(HitZone.HEAD));
        assertEquals("CHEST", GunDamage.armorSlot(HitZone.BODY));
        assertEquals("CHEST", GunDamage.armorSlot(HitZone.ARMS));
        assertEquals("LEGS", GunDamage.armorSlot(HitZone.LEGS));
        assertEquals("FEET", GunDamage.armorSlot(HitZone.FEET));
        assertTrue(GunDamage.wears(0, 0.999), "no unbreaking: always");
        assertTrue(GunDamage.wears(3, 0.69));
        assertFalse(GunDamage.wears(3, 0.71), "unbreaking III: 0.6 + 0.4 / 4 = 70 %");
    }

    @Test
    void theSectionsAreReadWithWarnings() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("damage.base", 7.5);
        y.set("damage.head", 3);
        y.set("damage.dropoff", List.of("10 -1", "far -2", "20"));
        y.set("damage.armor-wear", -1);
        List<String> problems = new ArrayList<>();
        DamageSpec d = DamageSpec.PART.read(new GunReader("guns/x.yml", y, problems));
        assertEquals(7.5, d.base());
        assertEquals(3.0, d.zones().get(HitZone.HEAD));
        assertNull(d.zones().get(HitZone.BODY));
        assertEquals(Map.of(10.0, -1.0), d.dropoff());
        assertEquals(0, d.armorWear());
        assertEquals("minecraft:arrow", d.type());
        assertEquals(3, problems.size(), problems.toString());

        YamlConfiguration c = new YamlConfiguration();
        c.set("min-rate", 0.2);
        c.set("max-rate", 0.1);
        c.set("zones.head", 4);
        c.set("moving-targets.sprinting", "lots");
        List<String> p2 = new ArrayList<>();
        DamageRules r = DamageRules.read(c, p2);
        assertEquals(0.2, r.minRate());
        assertEquals(0.2, r.maxRate(), "never below min-rate");
        assertEquals(4.0, r.zones().get(HitZone.HEAD));
        assertEquals(0.05, r.movement().get(GunSituation.SPRINTING));
        assertEquals(2, p2.size(), p2.toString());
        assertTrue(p2.getFirst().startsWith("config.yml guns.damage."), p2.toString());
    }

    @Test
    void aHitIsDealtInTheShootersNameAsTheGunsDamageType() {
        ShotWorld s = new ShotWorld(dir);
        LivingEntity zombie = s.zombie(0, 64.5, 10);
        s.hold("aim");
        s.pull();
        assertEquals(1, s.hits().size());
        var hit = s.hits().getFirst();
        assertSame(zombie, hit.target());
        assertSame(s.ann.player, hit.attacker(), "kills and protection plugins see the player");
        assertEquals("minecraft:arrow", hit.damageType());
        assertEquals(10.0, hit.amount(), 1e-9, "a body hit at 9.7 blocks: base 10, no dropoff");
        assertEquals(List.of(zombie.getUniqueId(), zombie.getUniqueId()), s.w.port().cooldownsCleared,
                "the hurt cooldown is cleared before and after, so the next bullet counts");
        assertEquals(List.of("CHEST 2"), s.w.port().armorWorn);
    }

    @Test
    void aHitAnotherPluginCancelledWearsNoArmour() {
        ShotWorld s = new ShotWorld(dir);
        s.zombie(0, 64.5, 10);
        s.w.platform.damageOutcome = e -> DamageOutcome.CANCELLED;
        s.hold("aim");
        s.pull();
        assertTrue(s.w.port().armorWorn.isEmpty());
        assertEquals(DamageOutcome.CANCELLED, s.w.guns().firing().recentHits().getLast().result().outcome());
    }

    @Test
    void theBundledRifleLosesDamageFarAway() {
        ShotWorld s = new ShotWorld(dir);
        GunType rifle = s.w.type("rifle");
        DamageSpec d = rifle.part(DamageSpec.class);
        DamageRules r = s.w.guns().firing().settings().damage();
        assertEquals(14.0, GunDamage.of(d, r, HitZone.HEAD, 5, Set.of()), 1e-9, "close head shot");
        assertTrue(GunDamage.of(d, r, HitZone.BODY, 60, Set.of()) < GunDamage.of(d, r, HitZone.BODY, 5, Set.of()));
        assertEquals(1.5, r.zones().get(HitZone.HEAD), "config.yml's head multiplier");
    }
}
