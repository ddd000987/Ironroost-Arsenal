package tw.sunlittown.turrets.ammo;

import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Zombie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.ammo.AmmoCatalog;
import tw.sunlittown.turrets.combat.AttackBehavior;
import tw.sunlittown.turrets.combat.FireContext;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.List;
import java.util.random.RandomGenerator;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Plan section 4.3: what a volley costs. Rounds are set aside before firing, only shots really fired are paid for,
 * the rest is given back, and the old "pay per target after the volley" is gone, so nothing is paid twice.
 */
class ActionCostTest {

    @TempDir
    Path dir;

    /** Hands out the given numbers for accuracy rolls, then 0 (a hit). */
    static RandomGenerator rolls(double... values) {
        ArrayDeque<Double> q = new ArrayDeque<>();
        for (double v : values) {
            q.add(v);
        }
        return new RandomGenerator() {
            public long nextLong() { return 0; }
            public double nextDouble() { return q.isEmpty() ? 0 : q.poll(); }
        };
    }

    static Zombie zombie(TestCore t, double x) {
        Zombie z = Mocks.mob(Zombie.class, EntityType.ZOMBIE, x, 64, 0, 1000);
        t.platform.entities.add(z);
        return z;
    }

    long shots(TestCore t) {
        return t.platform.effects.stream().filter(e -> e.startsWith("hit ") || e.startsWith("miss ")).count();
    }

    /** A03: two rounds a shot, five rounds, three targets in range; the first shot hits, the second misses. */
    @Test
    void aVolleyIsCutToWhatCanBePaidAndAMissIsStillPaidFor() {
        TestCore t = new TestCore(dir, rolls(0.1, 0.9));
        t.edit("weapons/burst.yml", "rounds-per-shot: 1", "rounds-per-shot: 2");
        t.edit("weapons/burst.yml", "accuracy: 1.0\n", "accuracy: 0.5\n");
        t.edit("weapons/burst.yml", "  max-targets: 1\n", "  max-targets: 3\n");
        Mocks.TestPlayer bob = Mocks.player(t.platform, "Bob");
        Turret turret = t.placeNew(bob, TestCore.pos(0, 64, 0));
        t.core.ammo().setByCommand(turret, 5);
        LivingEntity first = zombie(t, 2);
        LivingEntity second = zombie(t, 3);
        LivingEntity third = zombie(t, 4);
        t.fire();
        assertEquals(2, shots(t), "only two shots can be paid for");
        assertEquals(List.of("hit burst", "miss burst"), t.platform.effects.stream().filter(e -> e.contains(" burst") && !e.startsWith("shoot")).toList());
        assertEquals(1, t.platform.hits.size(), "the miss has no hit effects");
        assertSame(first, t.platform.hits.getFirst().target());
        assertTrue(t.platform.hits.stream().noneMatch(h -> h.target() == second || h.target() == third));
        assertEquals(1, turret.ammo(), "two shots of two rounds, the miss too");
        assertFalse(turret.ammoAccount().busy(), "nothing stays set aside");

        t.platform.effects.clear();
        t.fire();
        assertEquals(0, shots(t), "1 round is less than a shot");
        assertEquals(1, turret.ammo());
    }

    /** Section 4.3's example: 5 rounds, 2 a shot, two set aside; the first is fired, the second can't be: 3 left. */
    @Test
    void aShotThatCouldntBeFiredIsGivenBack() {
        TestCore t = new TestCore(dir);
        t.core.weapons().registerBehavior(new AttackBehavior() {
            public String id() { return "first-only"; }
            public int fire(FireContext ctx) {
                ctx.effects().beam(ctx.type(), ctx.muzzle(), ctx.targets().getFirst(), true);
                ctx.fired(); // the second shot is never made
                return 1;
            }
        });
        t.edit("weapons/burst.yml", "behavior: hitscan", "behavior: first-only");
        t.edit("weapons/burst.yml", "rounds-per-shot: 1", "rounds-per-shot: 2");
        t.edit("weapons/burst.yml", "  max-targets: 1\n", "  max-targets: 2\n");
        Turret turret = t.placeNew(Mocks.player(t.platform, "Bob"), TestCore.pos(0, 64, 0));
        t.core.ammo().setByCommand(turret, 5);
        zombie(t, 2);
        zombie(t, 3);
        t.fire();
        assertEquals(3, turret.ammo(), "paid 2, the other 2 set aside were given back");
        assertFalse(turret.ammoAccount().busy());
    }

    /** A volley that breaks half way pays for what it fired before breaking, and the turret isn't left stuck. */
    @Test
    void aVolleyThatFailsHalfWayPaysForWhatItFired() {
        TestCore t = new TestCore(dir);
        boolean[] broken = {true};
        t.core.weapons().registerBehavior(new AttackBehavior() {
            public String id() { return "breaks"; }
            public int fire(FireContext ctx) {
                ctx.fired();
                if (broken[0]) {
                    throw new IllegalStateException("broke after the first shot");
                }
                ctx.fired();
                return 2;
            }
        });
        t.edit("weapons/burst.yml", "behavior: hitscan", "behavior: breaks");
        t.edit("weapons/burst.yml", "  max-targets: 1\n", "  max-targets: 2\n");
        Turret turret = t.placeNew(Mocks.player(t.platform, "Bob"), TestCore.pos(0, 64, 0));
        zombie(t, 2);
        zombie(t, 3);
        t.fire();
        assertEquals(31, turret.ammo(), "the first shot was fired before it broke: paid for; the second wasn't");
        assertFalse(turret.ammoAccount().busy(), "the turret isn't left busy");
        broken[0] = false;
        t.fire();
        assertEquals(29, turret.ammo(), "it fires again normally");
    }

    /** A shell is paid for once when it is launched, however many it hits where it lands. */
    @Test
    void aShellIsPaidForOnceWhateverItHits() {
        TestCore t = new TestCore(dir);
        t.edit("weapons/siege.yml", "accuracy: 0.85\n", "accuracy: 1.0\n");
        t.edit("weapons/siege.yml", "rounds-per-shot: 1", "rounds-per-shot: 2");
        Turret turret = t.placeType(Mocks.player(t.platform, "Bob"), "siege", TestCore.pos(0, 64, 0));
        t.core.ammo().setByCommand(turret, 5);
        for (int i = 0; i < 4; i++) {
            zombie(t, 10 + i * 0.3);
        }
        t.fire();
        assertEquals(3, turret.ammo(), "paid when launched");
        t.platform.visuals.landAll();
        assertEquals(4, t.platform.hits.size(), "it hurt all four");
        assertEquals(3, turret.ammo(), "and cost nothing more");
    }

    /** A04: infinite ammo never changes the rounds and never goes below zero; switched off, rounds are used again. */
    @Test
    void infiniteAmmoUsesNothing() {
        TestCore t = new TestCore(dir);
        Mocks.TestPlayer bob = Mocks.player(t.platform, "Bob");
        Turret empty = t.placeNew(bob, TestCore.pos(0, 64, 0));
        t.core.ammo().setByCommand(empty, 0);
        t.core.ammo().setInfinite(empty, true);
        zombie(t, 2);
        for (int i = 0; i < 100; i++) {
            t.fire();
        }
        assertEquals(100, shots(t));
        assertEquals(0, empty.ammo());
        t.core.ammo().setInfinite(empty, false);
        t.platform.effects.clear();
        t.fire();
        assertEquals(0, shots(t), "switched off with no rounds: it stops");

        Turret seven = t.placeNew(bob, TestCore.pos(30, 64, 0));
        t.core.ammo().setByCommand(seven, 7);
        t.core.ammo().setInfinite(seven, true);
        zombie(t, 32);
        for (int i = 0; i < 20; i++) {
            t.fire();
        }
        assertEquals(7, seven.ammo());
        t.core.ammo().setInfinite(seven, false);
        t.fire();
        assertEquals(6, seven.ammo(), "back to using rounds");
        assertEquals(6, seven.ammoAccount().get(AmmoCatalog.FREE));
    }

    /** The old "pay per target after the volley" hook is gone: one volley at two targets is paid for once. */
    @Test
    void nothingIsPaidTwice() {
        TestCore t = new TestCore(dir);
        t.edit("weapons/burst.yml", "  max-targets: 1\n", "  max-targets: 2\n");
        Turret turret = t.placeNew(Mocks.player(t.platform, "Bob"), TestCore.pos(0, 64, 0));
        zombie(t, 2);
        zombie(t, 3);
        t.fire();
        assertEquals(30, turret.ammo());
        assertTrue(t.core.hooks().afterFire.stream().noneMatch(a -> a.id().equals("ammo")));
        assertTrue(t.core.hooks().chargers.stream().anyMatch(c -> c.id().equals("ammo")));
    }
}
