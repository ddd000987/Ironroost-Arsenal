package tw.sunlittown.turrets.combat;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Cow;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Zombie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.ironroost.target.TargetPolicy;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.TownBridge;
import tw.sunlittown.turrets.rule.TrustedList;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * What a turret aims at between scans, and the checks just before every shot (plan 5.2 steps 6 and 7, acceptance
 * T02 and T03). Aiming by hand is the API drones' controllers will use (M07); it follows every rule automatic
 * targeting follows.
 */
class LockTest {

    @TempDir
    Path dir;
    TestCore t;
    Mocks.TestPlayer owner;
    Turret turret;
    final List<String> lost = new ArrayList<>();

    @BeforeEach
    void setUp() {
        t = new TestCore(dir);
        owner = Mocks.player(t.platform, "Owner");
        turret = t.place(owner, TestCore.pos(0, 64, 0));
        turret.settings().setTargets(TargetCategory.PLAYERS, true);
        t.core.ticker().lockListeners.add((tu, target, reason) -> lost.add(reason));
    }

    long hitsOn(Object target) {
        return t.platform.hits.stream().filter(h -> h.target() == target).count();
    }

    Mocks.TestPlayer stranger(String name, double x) {
        Mocks.TestPlayer p = Mocks.player(t.platform, name).at(x, 64, 0);
        t.platform.entities.add(p.player);
        return p;
    }

    /** Runs the loop until just after the turret's next shot is due (its cooldown is 20 ticks). */
    void nextShot() {
        t.core.ticker().runTicks(20);
    }

    // ------------------------------------------------------------------ T02: aiming by hand follows every rule

    @Test
    void aimingByHandRefusesWhoTheRulesProtect() {
        Mocks.TestPlayer trusted = stranger("Trusted", 3);
        TrustedList.add(turret, trusted.id, "Trusted");
        t.platform.townyInstalled = true;
        Mocks.TestPlayer townmate = stranger("Townmate", 4);
        Mocks.TestPlayer ally = stranger("Ally", 5);
        t.platform.towns.townOf.put(owner.id, "sun");
        t.platform.towns.townOf.put(townmate.id, "sun");
        t.platform.towns.townOf.put(ally.id, "moon");
        t.platform.towns.relate("sun", "moon", TownBridge.Relation.ALLY);
        Mocks.TestPlayer creative = stranger("Creative", 6);
        creative.gameMode = GameMode.CREATIVE;
        Mocks.TestPlayer spectator = stranger("Spectator", 6);
        spectator.gameMode = GameMode.SPECTATOR;
        Mocks.TestPlayer immune = stranger("Immune", 6).with("ironroost.arsenal.bypass");
        owner.at(2, 64, 0);
        Cow cow = Mocks.mob(Cow.class, EntityType.COW, 3, 64, 0, 10); // animals are off
        Zombie far = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 13, 64, 0, 20); // range 12

        long ammoBefore = turret.ammo();
        assertRefused(owner.player, "owner");
        assertRefused(trusted.player, "trusted");
        assertRefused(townmate.player, "relations");
        assertRefused(ally.player, "relations");
        assertRefused(creative.player, "game-mode");
        assertRefused(spectator.player, "game-mode");
        assertRefused(immune.player, "bypass");
        assertRefused(cow, "category");
        assertRefused(far, "range");
        t.core.ticker().runTicks(60);
        assertTrue(t.platform.hits.isEmpty(), "nothing was shot");
        assertEquals(ammoBefore, turret.ammo(), "nothing was paid");

        Mocks.TestPlayer enemy = stranger("Enemy", 7);
        assertTrue(t.core.ticker().aim(turret, enemy.player).allowed());
        t.core.ticker().run();
        assertEquals(1, hitsOn(enemy.player));
        assertEquals(ammoBefore - 1, turret.ammo());
    }

    void assertRefused(LivingEntity target, String reason) {
        TargetPolicy.Verdict v = t.core.ticker().aim(turret, target);
        assertFalse(v.allowed(), String.valueOf(target));
        assertEquals(reason, v.reason(), String.valueOf(target));
        assertFalse(t.core.ticker().aimedByHand(turret), "a refused target isn't locked");
    }

    // ------------------------------------------------------------------ T03: a lock ends the moment it must

    @Test
    void aTargetPickedByHandIsDroppedAtOnceWhenItMayNoLongerBeShot() {
        World other = mock(World.class);
        when(other.getName()).thenReturn("other");
        List<Case> cases = List.of(
                new Case("trusted", p -> TrustedList.add(turret, p.id, p.player.getName())),
                new Case("valid", p -> when(p.player.isDead()).thenReturn(true)),
                new Case("range", p -> p.location = new Location(other, 4, 64, 0)),
                new Case("invisible", p -> when(p.player.isInvisible()).thenReturn(true)),
                new Case("no-pvp", p -> {
                    t.platform.regions.installed = true;
                    t.platform.regions.denyPvp(4, 0);
                }));
        int n = 0;
        for (Case c : cases) {
            Mocks.TestPlayer p = stranger("P" + n++, 4);
            Zombie zombie = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 6, 64, 0, 20);
            t.platform.entities.add(zombie);
            lost.clear();
            t.platform.hits.clear();
            assertTrue(t.core.ticker().aim(turret, p.player).allowed(), c.reason());
            nextShot();
            assertEquals(1, hitsOn(p.player), c.reason());
            c.change().accept(p);
            nextShot();
            nextShot();
            assertEquals(1, hitsOn(p.player), c.reason() + ": no shot after it became safe");
            assertEquals(List.of(c.reason()), lost, c.reason());
            assertEquals(0, hitsOn(zombie), c.reason() + ": a hand-picked lock never swaps to another target by itself");
            t.core.ticker().clearAim(turret);
            nextShot();
            assertEquals(1, hitsOn(zombie), c.reason() + ": back to automatic");
            t.platform.entities.remove(zombie);
            t.platform.entities.remove(p.player);
            t.platform.regions.installed = false;
            t.platform.regions.pvpOffColumns.clear();
        }
    }

    record Case(String reason, Consumer<Mocks.TestPlayer> change) {
    }

    @Test
    void aWallOnlyPausesALockForAMoment() {
        Zombie zombie = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 4, 64, 0, 20);
        t.platform.entities.add(zombie);
        assertTrue(t.core.ticker().aim(turret, zombie).allowed());
        t.core.ticker().run();
        assertEquals(1, hitsOn(zombie));
        t.platform.behindWalls.add(zombie);
        t.core.ticker().runTicks(25); // the shot is due at 20: the wall holds it back
        assertEquals(1, hitsOn(zombie), "never through the wall");
        assertSame(zombie, t.core.ticker().runtime(turret).lock().manual(), "still locked");
        t.platform.behindWalls.remove(zombie);
        t.core.ticker().run();
        assertEquals(2, hitsOn(zombie), "shoots again as soon as it is seen");

        t.platform.behindWalls.add(zombie);
        t.core.ticker().runTicks(60);
        assertEquals(2, hitsOn(zombie));
        assertNull(t.core.ticker().runtime(turret).lock().manual(), "hidden longer than 20 ticks: let go");
        assertEquals(List.of("hidden"), lost);
    }

    @Test
    void wallsAppearingBetweenScansStopTheNextShot() {
        // a fast weapon reuses its lock between scans; the check before the shot still sees the wall
        t.edit("weapons/burst.yml", "cooldown-ticks: 20", "cooldown-ticks: 2");
        Zombie zombie = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 4, 64, 0, 20);
        t.platform.entities.add(zombie);
        t.core.ticker().run();
        assertEquals(1, hitsOn(zombie));
        t.platform.behindWalls.add(zombie);
        t.core.ticker().runTicks(2);
        assertEquals(1, hitsOn(zombie), "no shot through the wall, though the lock was fresh");
    }

    @Test
    void anAutomaticLockSwitchesAtOnceWhenItsTargetBecomesSafe() {
        Mocks.TestPlayer p = stranger("Near", 3);
        Zombie zombie = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 8, 64, 0, 20);
        t.platform.entities.add(zombie);
        t.core.ticker().run();
        assertEquals(1, hitsOn(p.player), "the closest first");
        TrustedList.add(turret, p.id, "Near");
        nextShot();
        assertEquals(1, hitsOn(p.player));
        assertEquals(1, hitsOn(zombie), "the next shot goes to the other target, without waiting for a scan");
        assertTrue(lost.isEmpty(), "only hand-picked locks are reported");
    }

    @Test
    void keepTargetStaysOnTheSameTargetWhileItIsAllowed() {
        t.edit("config.yml", "  keep-target: false", "  keep-target: true");
        Zombie first = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 8, 64, 0, 20);
        t.platform.entities.add(first);
        t.core.ticker().run();
        assertEquals(1, hitsOn(first));
        Zombie closer = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 3, 64, 0, 20);
        t.platform.entities.add(closer);
        nextShot();
        assertEquals(2, hitsOn(first), "keeps its target although a closer one came");
        assertEquals(0, hitsOn(closer));
        t.edit("config.yml", "  keep-target: true", "  keep-target: false");
        nextShot();
        assertEquals(1, hitsOn(closer), "without it, the closest every time");
    }

    @Test
    void aimingByHandOutlastsAReload() {
        Zombie zombie = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 4, 64, 0, 20);
        Zombie closer = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 2, 64, 0, 20);
        t.platform.entities.add(zombie);
        t.platform.entities.add(closer);
        assertTrue(t.core.ticker().aim(turret, zombie).allowed());
        t.core.ticker().run();
        t.core.reload();
        assertTrue(t.core.ticker().aimedByHand(turret), "the new loop knows");
        nextShot();
        assertEquals(2, hitsOn(zombie));
        assertEquals(0, hitsOn(closer));
    }
}
