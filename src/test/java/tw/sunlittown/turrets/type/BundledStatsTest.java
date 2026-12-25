package tw.sunlittown.turrets.type;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.testkit.TestCore;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Each bundled turret is split turret file into a weapon (weapons/) and a turret type (turrets/). Every
 * rule a turret ends up with must be what the single file of Ironroost-Arsenal 0.2.0 gave it. The expected text was
 * printed by the same code from 0.2.0's bundled files (golden/bundled-turrets-0.2.0.txt).
 */
class BundledStatsTest {

    @Test
    void theSplitFilesGiveEveryTurretTheSameRulesAsBefore(@TempDir Path dir) throws Exception {
        TestCore t = new TestCore(dir);
        StringBuilder sb = new StringBuilder();
        for (TurretType ty : t.core.types().all()) {
            if (NEW_TYPES.contains(ty.id())) {
                continue;
            }
            sb.append(ty.id()).append("|fx|").append(ty.effects()).append('|').append(ty.damageType()).append('|')
                    .append(sorted(ty.targeting())).append('|').append(ty.muzzleHeight()).append('\n');
            sb.append(ty.id()).append("|rules|").append(t.core.siege().rules(ty).toString().replace("direct=false, muzzleParticle=NONE, ", "")
                    .replaceAll("look=\\w+, ", ""))
                    .append('|').append(t.core.healing().rules(ty).toString()
                            .replaceAll("targets=HealTargets\\[(who=Who\\[[^\\]]*\\]), ownerFirst=false, locked=\\[\\]\\]", "$1")
                            .replaceAll(", radius=[^\\]]*, hearts=true", "")).append('\n');
            sb.append(ty.id()).append("|ammo|").append(t.core.ammo().rules(ty)).append('\n');
        }
        String expected;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("golden/bundled-turrets-0.2.0.txt")) {
            expected = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertEquals(changedSince(expected), sb.toString());
    }

    /** Turrets 0.2.0 didn't have. */
    private static final java.util.Set<String> NEW_TYPES = java.util.Set.of("rapid", "machine_gun", "freeze", "anti_air", "rivet");

    /** Turret type -> its sounds in 0.2.0 and now. */
    private static final Map<String, List<String[]>> SOUNDS = Map.of(
            "burst", List.of(new String[] {"entity.arrow.shoot", "entity.zombie.attack_iron_door"},
                    new String[] {"entity.arrow.hit", "block.vault.insert_item_fail"}),
            "healing", List.of(new String[] {"block.amethyst_block.chime", "entity.illusioner.prepare_mirror"},
                    new String[] {"entity.experience_orb.pickup", "entity.illusioner.prepare_mirror"}),
            "siege", List.<String[]>of(new String[] {"entity.generic.explode", "entity.dragon_fireball.explode"}));

    /** The sample with what was changed on purpose since: the numbers of the levels, sounds, muzzles and ammo kinds. */
    static String changedSince(String sample) {
        StringBuilder out = new StringBuilder();
        for (String line : sample.split("\n", -1)) {
            String[] f = line.split("\\|", -1);
            if (f[0].equals("slowness")) {
                continue; // it became the freeze turret, with an attack of its own
            }
            line = line.replaceFirst("\\|Rules\\[effect=SLOWNESS[^\\]]*\\]", ""); // the same for every other turret
            if (f.length > 4 && f[1].matches("\\d+")) {
                continue; // the balance has changed since (ReleaseChecksTest)
            }
            if (f.length > 1 && f[1].equals("fx")) {
                line = line.substring(0, line.lastIndexOf('|')) + "|1.65"; // the muzzle of the large turrets (1.2)
                line = line.replaceFirst("]", f[0].equals("siege") ? ", flash=1.7, light=15, smoke=0]" : ", flash=0.0, light=0, smoke=0]");
            }
            // the sounds the resource pack may silence (gun/pack/UnitSounds): the looks and numbers are the same
            for (String[] sound : SOUNDS.getOrDefault(f[0], List.of())) {
                line = line.replace("minecraft:" + sound[0] + ",", "minecraft:" + sound[1] + ",");
            }
            if (f[0].equals("healing")) { // a beam that is always on since
                line = line.replace("HAPPY_VILLAGER", "tracer #5CFF8A")
                        .replace("shootVolume=0.8", "shootVolume=1.2").replace("hitVolume=0.3", "hitVolume=0.45"); // and louder
            }
            if (f[0].equals("burst")) {
                line = line.replace("hitPitch=1.2", "hitPitch=1.5");
            }
            if (f[0].equals("siege")) { // its shells fly faster since 1.1
                line = line.replace("speed=0.8, minFlightTicks=10", "speed=1.3, minFlightTicks=8")
                        .replace("item=FIRE_CHARGE", "item=LIGHTNING_ROD") // and nose first
                        .replace("shootVolume=0.5", "shootVolume=0.75").replace(" volume=1.0", " volume=1.4"); // and louder
            }
            if (f.length > 1 && f[1].equals("ammo")) {
                // each weapon takes exactly one of the six kinds since; the numbers are the same
                String kind = f[0].equals("burst") ? "rifle-round" : f[0].equals("siege") ? "heavy-shell" : "energy-cell";
                line = line.replaceFirst("order=\\[[^\\]]+\\]", "order=[" + kind + "]");
            }
            out.append(line).append('\n');
        }
        return out.substring(0, out.length() - 1);
    }

    /**
     * The targeting rules with their map and set in name order (their own order changes from run to run). The two
     * newer settings (keep-target, excluded-regions) aren't in the 0.2.0 sample; the bundled files leave them at
     * their defaults (off, none), which is checked here instead.
     */
    static String sorted(tw.sunlittown.ironroost.target.Targeting x) {
        assertFalse(x.keepTarget());
        assertFalse(x.airborneOnly());
        assertTrue(x.splitTargets());
        assertTrue(x.excludedRegions().values().stream().allMatch(java.util.Set::isEmpty), x.excludedRegions().toString());
        return x.toString()
                .replace(", airborneOnly=false, splitTargets=true", "")
                .replace(", keepTarget=false, excludedRegions=" + x.excludedRegions(), "")
                .replace("categoryOverrides=" + x.categoryOverrides(), "categoryOverrides=" + new TreeMap<>(x.categoryOverrides()))
                .replace("excludedEntityTypes=" + x.excludedEntityTypes(), "excludedEntityTypes=" + new java.util.TreeSet<>(x.excludedEntityTypes()));
    }

    @Test
    void theSharedCatalogHasTheSameNumbers(@TempDir Path dir) {
        TestCore t = new TestCore(dir);
        for (TurretType ty : t.core.types().all()) {
            for (int l = 1; l <= ty.maxLevel(); l++) {
                var r = t.core.catalog().stats(tw.sunlittown.ironroost.core.UnitKind.TURRET, ty.id(), "default", l);
                assertEquals(ty.stats(l), LevelStats.of(r.values()), ty.id() + " level " + l);
                assertEquals(ty.weapon().id(), r.weaponId());
                assertEquals(ty.attack(), r.behavior());
            }
        }
    }
}
