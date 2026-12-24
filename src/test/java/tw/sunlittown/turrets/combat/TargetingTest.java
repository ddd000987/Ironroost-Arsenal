package tw.sunlittown.turrets.combat;

import tw.sunlittown.ironroost.target.Categorizer;
import tw.sunlittown.ironroost.target.TargetContext;
import tw.sunlittown.ironroost.target.TargetFilter;

import org.bukkit.GameMode;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Cow;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Squid;
import org.bukkit.entity.Villager;
import org.bukkit.entity.Wolf;
import org.bukkit.entity.Zombie;
import org.bukkit.metadata.MetadataValue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.target.Targeting;
import tw.sunlittown.ironroost.target.Priority;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TargetingTest {

    @TempDir
    Path dir;
    TestCore t;
    Mocks.TestPlayer owner;
    Turret turret;

    @BeforeEach
    void setUp() {
        t = new TestCore(dir);
        owner = Mocks.player(t.platform, "Owner");
        turret = t.place(owner, TestCore.pos(0, 64, 0));
    }

    List<LivingEntity> select() {
        return new TargetSelector(t.platform, t.core.filters()).select(turret, t.burst(), t.burst().stats(1),
                t.platform.muzzle(turret.pos(), t.burst().muzzleHeight()));
    }

    <T extends LivingEntity> T spawn(Class<T> kind, EntityType type, double x, double z, double health) {
        T e = Mocks.mob(kind, type, x, 64, z, health);
        t.platform.entities.add(e);
        return e;
    }

    @Test
    void groupsAreWorkedOutFromTheMobKind() {
        Targeting d = Targeting.DEFAULTS;
        assertEquals(TargetCategory.PLAYERS, Categorizer.of(owner.player, d));
        assertEquals(TargetCategory.MONSTERS, Categorizer.of(Mocks.mob(Zombie.class, EntityType.ZOMBIE, 0, 0, 0, 20), d));
        assertEquals(TargetCategory.ANIMALS, Categorizer.of(Mocks.mob(Cow.class, EntityType.COW, 0, 0, 0, 10), d));
        assertEquals(TargetCategory.ANIMALS, Categorizer.of(Mocks.mob(Squid.class, EntityType.SQUID, 0, 0, 0, 10), d));
        assertEquals(TargetCategory.OTHERS, Categorizer.of(Mocks.mob(Villager.class, EntityType.VILLAGER, 0, 0, 0, 20), d));
        // config.yml's default list puts golems with "others" and leaves armor stands out entirely
        Targeting configured = t.core.settings().targeting();
        assertEquals(TargetCategory.OTHERS, Categorizer.of(Mocks.mob(IronGolem.class, EntityType.IRON_GOLEM, 0, 0, 0, 100), configured));
        assertNull(Categorizer.of(Mocks.mob(ArmorStand.class, EntityType.ARMOR_STAND, 0, 0, 0, 20), configured));
    }

    @Test
    void onlyChosenGroupsInRange() {
        Zombie near = spawn(Zombie.class, EntityType.ZOMBIE, 3, 0, 20);
        spawn(Cow.class, EntityType.COW, 2, 0, 10);
        spawn(Zombie.class, EntityType.ZOMBIE, 13, 0, 20); // just outside 12 blocks
        assertEquals(List.of(near), select());
        turret.settings().setTargets(TargetCategory.MONSTERS, false);
        assertEquals(List.of(), select());
        turret.settings().setTargets(TargetCategory.ANIMALS, true);
        assertEquals(1, select().size());
        assertInstanceOf(Cow.class, select().getFirst());
    }

    @Test
    void priorityPicksTheRightTarget() {
        Zombie close = spawn(Zombie.class, EntityType.ZOMBIE, 2, 0, 18);
        Zombie far = spawn(Zombie.class, EntityType.ZOMBIE, 10, 0, 15);
        Zombie weak = spawn(Zombie.class, EntityType.ZOMBIE, 6, 0, 3);
        Zombie strong = spawn(Zombie.class, EntityType.ZOMBIE, 7, 0, 40);
        assertEquals(List.of(close), select());
        turret.settings().setPriority(Priority.FARTHEST);
        assertEquals(List.of(far), select());
        turret.settings().setPriority(Priority.LOWEST_HEALTH);
        assertEquals(List.of(weak), select());
        turret.settings().setPriority(Priority.HIGHEST_HEALTH);
        assertEquals(List.of(strong), select());
    }

    @Test
    void ownerAndOwnersPetsAreSafe() {
        turret.settings().setTargets(TargetCategory.PLAYERS, true);
        turret.settings().setTargets(TargetCategory.ANIMALS, true);
        owner.at(2, 64, 0);
        Wolf pet = spawn(Wolf.class, EntityType.WOLF, 3, 0, 20);
        when(pet.getOwnerUniqueId()).thenReturn(owner.id);
        assertEquals(List.of(), select());
        Mocks.TestPlayer stranger = Mocks.player(t.platform, "Stranger").at(4, 64, 0);
        t.platform.entities.add(stranger.player);
        t.platform.entities.add(owner.player);
        assertEquals(List.of(stranger.player), select());
    }

    @Test
    void playersInCreativeSpectatorOrWithBypassAreSkipped() {
        turret.settings().setTargets(TargetCategory.PLAYERS, true);
        Mocks.TestPlayer p = Mocks.player(t.platform, "P").at(4, 64, 0);
        t.platform.entities.add(p.player);
        assertEquals(1, select().size());
        p.gameMode = GameMode.CREATIVE;
        assertEquals(0, select().size());
        p.gameMode = GameMode.SPECTATOR;
        assertEquals(0, select().size());
        p.gameMode = GameMode.SURVIVAL;
        p.with("ironroost.arsenal.bypass");
        assertEquals(0, select().size());
    }

    @Test
    void invisibleAndVanishedAreSkipped() {
        turret.settings().setTargets(TargetCategory.PLAYERS, true);
        Zombie z = spawn(Zombie.class, EntityType.ZOMBIE, 3, 0, 20);
        when(z.isInvisible()).thenReturn(true);
        assertEquals(0, select().size());
        Mocks.TestPlayer p = Mocks.player(t.platform, "Hidden").at(4, 64, 0);
        t.platform.entities.add(p.player);
        MetadataValue v = mock(MetadataValue.class);
        when(v.asBoolean()).thenReturn(true);
        when(p.player.hasMetadata("vanished")).thenReturn(true);
        when(p.player.getMetadata("vanished")).thenReturn(List.of(v));
        assertEquals(0, select().size());
    }

    @Test
    void wallsBlockTheShot() {
        Zombie hidden = spawn(Zombie.class, EntityType.ZOMBIE, 2, 0, 20);
        Zombie seen = spawn(Zombie.class, EntityType.ZOMBIE, 5, 0, 20);
        t.platform.behindWalls.add(hidden);
        assertEquals(List.of(seen), select(), "a closer zombie behind a wall is passed over");
    }

    @Test
    void severalTargetsAndCustomFilters() {
        spawn(Zombie.class, EntityType.ZOMBIE, 2, 0, 20);
        Zombie b = spawn(Zombie.class, EntityType.ZOMBIE, 4, 0, 20);
        spawn(Zombie.class, EntityType.ZOMBIE, 6, 0, 20);
        // a later feature can add a rule; here: never shoot the second zombie
        t.core.filters().register(new TargetFilter() {
            public String id() { return "test"; }
            public int order() { return 500; }
            public boolean expensive() { return false; }
            public boolean allows(TargetContext c) { return c.candidate() != b; }
        });
        assertEquals(1, select().size());
        assertNotEquals(b, select().getFirst());
        t.core.filters().unregister("test");
        assertEquals(1, select().size());
    }

    @Test
    void namedMobsCanBeLeftAlone() throws Exception {
        java.nio.file.Files.writeString(dir.resolve("config.yml"),
                java.nio.file.Files.readString(dir.resolve("config.yml")).replace("ignore-named-mobs: false", "ignore-named-mobs: true"));
        t.core.reload();
        Zombie named = spawn(Zombie.class, EntityType.ZOMBIE, 3, 0, 20);
        when(named.customName()).thenReturn(net.kyori.adventure.text.Component.text("Bob"));
        assertEquals(0, select().size());
    }

    // ------------------------------------------------------------------ M06: T01 and the shared rules

    @Test
    void picksTheVisibleAllowedTargetOverACloserHiddenOneAndAFriend() {
        // T01: behind a wall at 3 blocks, in sight at 6, and a trusted player at 2
        turret.settings().setTargets(TargetCategory.PLAYERS, true);
        Zombie hidden = spawn(Zombie.class, EntityType.ZOMBIE, 3, 0, 20);
        Zombie seen = spawn(Zombie.class, EntityType.ZOMBIE, 6, 0, 20);
        t.platform.behindWalls.add(hidden);
        Mocks.TestPlayer friend = Mocks.player(t.platform, "Friend").at(2, 64, 0);
        t.platform.entities.add(friend.player);
        tw.sunlittown.turrets.rule.TrustedList.add(turret, friend.id, "Friend");
        assertEquals(List.of(seen), select());
        t.core.ticker().run();
        assertEquals(1, t.platform.hits.size());
        assertSame(seen, t.platform.hits.getFirst().target());
    }

    @Test
    void aCrowdBehindWallsCantHideTheOneInSightForever() {
        // T01: the 24 closest (and 6 more) are behind walls; the one in sight is 31st. Each search checks at most 24
        // for walls and the next one carries on where it stopped, so it is found by the second search.
        for (int i = 0; i < 30; i++) {
            Zombie z = spawn(Zombie.class, EntityType.ZOMBIE, 1 + i * 0.3, 0, 20);
            t.platform.behindWalls.add(z);
        }
        Zombie seen = spawn(Zombie.class, EntityType.ZOMBIE, 11, 0, 20);
        t.platform.sightChecks = 0;
        t.core.ticker().run();
        assertEquals(24, t.platform.sightChecks, "one search checks at most 24");
        assertTrue(t.platform.hits.isEmpty());
        t.core.ticker().runTicks(5);
        assertEquals(1, t.platform.hits.size(), "the next search goes on from the 25th");
        assertSame(seen, t.platform.hits.getFirst().target());
        assertTrue(t.platform.sightChecks <= 24 * 3, "each search stays within its budget: " + t.platform.sightChecks);
        t.core.ticker().runTicks(20);
        assertEquals(2, t.platform.hits.size(), "and keeps shooting it");
    }

    @Test
    void tiesAreBrokenTheSameWayEveryTime() {
        Zombie a = spawn(Zombie.class, EntityType.ZOMBIE, 4, 0, 20);
        Zombie b = spawn(Zombie.class, EntityType.ZOMBIE, -3, 0, 20); // the muzzle is at x 0.5: both 3.5 away
        LivingEntity first = select().getFirst();
        for (int i = 0; i < 20; i++) {
            java.util.Collections.reverse(t.platform.entities);
            assertSame(first, select().getFirst(), "same distance: the smaller id wins, whatever the order found");
        }
        assertSame(a.getUniqueId().compareTo(b.getUniqueId()) < 0 ? a : b, first);
    }

    @Test
    void theSharedRulesKnowNothingOfTurrets() throws Exception {
        // drones (M07) use the same rules: the target and hooks packages never touch turret classes
        java.util.List<String> found = new java.util.ArrayList<>();
        for (String dir : new String[] {"target", "hooks", "combat"}) {
            try (var files = java.nio.file.Files.walk(java.nio.file.Path.of("src/main/java/tw/sunlittown/ironroost", dir))) {
                for (var f : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                    for (String line : java.nio.file.Files.readAllLines(f)) {
                        String l = line.trim();
                        if (!l.startsWith("*") && !l.startsWith("//") && (l.contains("tw.sunlittown.turrets.") || l.contains("BlockPos"))) {
                            found.add(dir + "/" + f.getFileName() + ": " + l);
                        }
                    }
                }
            }
        }
        assertEquals(List.of(), found);
    }
}
