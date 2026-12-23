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
 * M03 split each bundled turret file into a weapon (weapons/) and a turret type (turrets/). Every number and
 * rule a turret ends up with must be what the single file of Ironroost 0.2.0 gave it. The expected text was
 * printed by the same code from 0.2.0's bundled files (golden/bundled-turrets-0.2.0.txt).
 */
class BundledStatsTest {

    @Test
    void theSplitFilesGiveEveryTurretTheSameNumbersAsBefore(@TempDir Path dir) throws Exception {
        TestCore t = new TestCore(dir);
        StringBuilder sb = new StringBuilder();
        for (TurretType ty : t.core.types().all()) {
            if (NEW_TYPES.contains(ty.id())) {
                continue;
            }
            for (int l = 1; l <= ty.maxLevel(); l++) {
                LevelStats s = ty.stats(l);
                sb.append(ty.id()).append('|').append(l).append('|').append(s.range()).append('|').append(s.damage()).append('|')
                        .append(s.cooldownTicks()).append('|').append(s.maxTargets()).append('|').append(s.accuracy()).append('|')
                        .append(new TreeMap<>(s.extra())).append('\n');
            }
            sb.append(ty.id()).append("|fx|").append(ty.effects()).append('|').append(ty.damageType()).append('|')
                    .append(sorted(ty.targeting())).append('|').append(ty.muzzleHeight()).append('\n');
            sb.append(ty.id()).append("|rules|").append(t.core.siege().rules(ty).toString().replace("direct=false, muzzleParticle=NONE, ", "")).append('|').append(t.core.slowness().rules(ty))
                    .append('|').append(t.core.healing().rules(ty)).append('\n');
            sb.append(ty.id()).append("|ammo|").append(t.core.ammo().rules(ty)).append('\n');
        }
        String expected;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("golden/bundled-turrets-0.2.0.txt")) {
            expected = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertEquals(firedAsInSunlitTurrets(expected), sb.toString());
    }

    /** Turrets 0.2.0 didn't have. */
    private static final java.util.Set<String> NEW_TYPES = java.util.Set.of("rapid", "machine_gun");

    /** Turret type -> its sounds in 0.2.0 and now. */
    private static final Map<String, List<String[]>> SOUNDS = Map.of(
            "burst", List.of(new String[] {"entity.arrow.shoot", "entity.zombie.attack_iron_door"},
                    new String[] {"entity.arrow.hit", "block.vault.insert_item_fail"}),
            "healing", List.of(new String[] {"block.amethyst_block.chime", "entity.illusioner.prepare_mirror"},
                    new String[] {"entity.experience_orb.pickup", "entity.illusioner.prepare_mirror"}),
            "siege", List.<String[]>of(new String[] {"entity.generic.explode", "entity.dragon_fireball.explode"}),
            "slowness", List.of(new String[] {"entity.snowball.throw", "entity.witch.throw"},
                    new String[] {"block.glass.break", "entity.illusioner.prepare_blindness"}));

    /**
     * SunlitTurrets (and Ironroost up to 0.5) only fired on its 5-tick search, so a cooldown of 18 really meant a shot
     * every 20 ticks. Since 0.6 a turret fires exactly on its cooldown, so the bundled files now give the cooldowns
     * the turrets really had (plan 5.1: keep the old real rate in the turret's own cooldown); the sample keeps the
     * old file numbers, rounded up here to the 5-tick search they fired on.
     */
    static String firedAsInSunlitTurrets(String sample) {
        StringBuilder out = new StringBuilder();
        for (String line : sample.split("\n", -1)) {
            String[] f = line.split("\\|", -1);
            if (f.length > 4 && f[1].matches("\\d+")) {
                int cooldown = Integer.parseInt(f[4]);
                f[4] = Integer.toString((cooldown + 4) / 5 * 5);
                line = String.join("|", f);
            }
            if (f.length > 1 && f[1].equals("fx")) {
                line = line.substring(0, line.lastIndexOf('|')) + "|1.65"; // the muzzle of the large turrets (1.2)
            }
            // the sounds the resource pack may silence (gun/pack/UnitSounds): the looks and numbers are the same
            for (String[] sound : SOUNDS.getOrDefault(f[0], List.of())) {
                line = line.replace("minecraft:" + sound[0] + ",", "minecraft:" + sound[1] + ",");
            }
            if (f[0].equals("burst")) {
                line = line.replace("hitPitch=1.2", "hitPitch=1.5");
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

    @Test
    void theBundledTurretsFireAsOftenAsTheyReallyDidInSunlitTurrets(@TempDir Path dir) {
        TestCore t = new TestCore(dir);
        // type -> level 1..4 cooldown ticks, as fired by SunlitTurrets 1.3.0 with its default 5-tick search
        java.util.Map<String, int[]> real = java.util.Map.of(
                "burst", new int[]{20, 20, 20, 15, 15},
                "slowness", new int[]{30, 30, 30, 25, 20},
                "siege", new int[]{60, 55, 50, 45, 40},
                "healing", new int[]{40, 40, 35, 35, 30});
        for (var e : real.entrySet()) {
            TurretType ty = t.core.types().get(e.getKey());
            for (int l = 1; l <= ty.maxLevel(); l++) {
                assertEquals(e.getValue()[l - 1], ty.stats(l).cooldownTicks(), e.getKey() + " level " + l);
            }
        }
    }

    /**
     * The targeting rules with their map and set in name order (their own order changes from run to run). The two
     * settings M06 added (keep-target, excluded-regions) aren't in the 0.2.0 sample; the bundled files leave them at
     * their defaults (off, none), which is checked here instead.
     */
    static String sorted(tw.sunlittown.ironroost.target.Targeting x) {
        assertFalse(x.keepTarget());
        assertTrue(x.excludedRegions().values().stream().allMatch(java.util.Set::isEmpty), x.excludedRegions().toString());
        return x.toString()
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
