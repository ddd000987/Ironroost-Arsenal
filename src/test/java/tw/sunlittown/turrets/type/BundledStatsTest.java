package tw.sunlittown.turrets.type;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.testkit.TestCore;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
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
            for (int l = 1; l <= ty.maxLevel(); l++) {
                LevelStats s = ty.stats(l);
                sb.append(ty.id()).append('|').append(l).append('|').append(s.range()).append('|').append(s.damage()).append('|')
                        .append(s.cooldownTicks()).append('|').append(s.maxTargets()).append('|').append(s.accuracy()).append('|')
                        .append(new TreeMap<>(s.extra())).append('\n');
            }
            sb.append(ty.id()).append("|fx|").append(ty.effects()).append('|').append(ty.damageType()).append('|')
                    .append(sorted(ty.targeting())).append('|').append(ty.muzzleHeight()).append('\n');
            sb.append(ty.id()).append("|rules|").append(t.core.siege().rules(ty)).append('|').append(t.core.slowness().rules(ty))
                    .append('|').append(t.core.healing().rules(ty)).append('\n');
            sb.append(ty.id()).append("|ammo|").append(t.core.ammo().rules(ty)).append('\n');
        }
        String expected;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("golden/bundled-turrets-0.2.0.txt")) {
            expected = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertEquals(expected, sb.toString());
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
