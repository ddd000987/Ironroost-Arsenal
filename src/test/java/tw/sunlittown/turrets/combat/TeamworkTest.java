package tw.sunlittown.turrets.combat;

import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Zombie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Turrets of one owner sharing out their targets. */
class TeamworkTest {

    @TempDir
    Path dir;
    TestCore t;
    Mocks.TestPlayer owner;

    @BeforeEach
    void setUp() {
        t = new TestCore(dir, () -> 0L);
        owner = Mocks.player(t.platform, "Owner");
    }

    private Turret turret(Mocks.TestPlayer who, String type, int z) {
        return t.placeType(who, type, TestCore.pos(0, 64, z));
    }

    private Zombie zombie(double x, double health) {
        Zombie z = Mocks.mob(Zombie.class, EntityType.ZOMBIE, x, 65, 0.5, health);
        t.platform.entities.add(z);
        return z;
    }

    private LivingEntity aim(Turret turret) {
        return t.core.ticker().runtime(turret).lock().first();
    }

    @Test
    void withEnoughTargetsEachHasItsOwnAndKeepsIt() {
        List<Turret> all = List.of(turret(owner, "machine_gun", 0), turret(owner, "machine_gun", 2), turret(owner, "rapid", 4));
        zombie(10, 20);
        zombie(11, 20);
        zombie(12, 20);
        t.core.ticker().runTicks(40);
        List<LivingEntity> first = all.stream().map(this::aim).toList();
        assertEquals(3, new HashSet<>(first).size(), "" + first);
        for (int i = 0; i < 100; i++) {
            t.core.ticker().runTicks(1);
            assertEquals(first, all.stream().map(this::aim).toList(), "nobody swaps");
        }
    }

    @Test
    void withFewTargetsTheyShootTogetherWithoutSwapping() {
        List<Turret> all = List.of(turret(owner, "machine_gun", 0), turret(owner, "machine_gun", 2), turret(owner, "machine_gun", 4));
        zombie(10, 20);
        zombie(11, 20);
        t.core.ticker().runTicks(40);
        List<LivingEntity> first = all.stream().map(this::aim).toList();
        assertEquals(2, new HashSet<>(first).size());
        assertFalse(first.contains(null), "nobody is idle");
        for (int i = 0; i < 100; i++) {
            t.core.ticker().runTicks(1);
            assertEquals(first, all.stream().map(this::aim).toList());
        }
    }

    @Test
    void whatTakesALotOrIsCloseIsShotByAll() {
        List<Turret> all = List.of(turret(owner, "machine_gun", 0), turret(owner, "machine_gun", 2));
        zombie(12, 20);
        Zombie big = zombie(10, 5000);
        t.core.ticker().runTicks(40);
        assertEquals(Set.of(big), new HashSet<>(all.stream().map(this::aim).toList()));
        Zombie close = zombie(4, 20);
        t.core.ticker().runTicks(60);
        assertEquals(Set.of(close), new HashSet<>(all.stream().map(this::aim).toList()));
    }

    @Test
    void someoneElsesTurretFreezingAndTheSwitchDontCount() {
        Zombie near = zombie(10, 20);
        zombie(12, 20);
        Turret mine = turret(owner, "machine_gun", 0);
        Turret freeze = turret(owner, "freeze", 2);
        Turret other = turret(Mocks.player(t.platform, "Other"), "machine_gun", 4);
        t.core.ticker().runTicks(40);
        List<LivingEntity> aims = new ArrayList<>(List.of(aim(mine), aim(freeze), aim(other)));
        assertEquals(Set.of(near), new HashSet<>(aims));
        Turret second = turret(owner, "machine_gun", 6);
        Teamwork.set(second, false);
        Teamwork.set(mine, false);
        t.core.ticker().runTicks(40);
        assertSame(near, aim(second));
        assertSame(near, aim(mine));
    }
}
