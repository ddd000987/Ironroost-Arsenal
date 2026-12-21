package tw.sunlittown.ironroost.gun;

import org.bukkit.entity.Bat;
import org.bukkit.entity.Cow;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Wolf;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.platform.TownBridge.Relation;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.testkit.FakeHook;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

/**
 * G02: guns and the protection rules (plan 5.2) with no protection plugin at all and with each one alone (WorldGuard,
 * Towny, Lands, GriefPrevention, the world's own pvp setting): players in a no-PvP area are spared, mobs are still hit;
 * friendly fire; claimed animals.
 */
class ProtectionGunTest {

    @TempDir
    Path dir;
    ShotWorld s;
    Mocks.TestPlayer bob;
    LivingEntity zombie;

    @BeforeEach
    void setUp() {
        s = new ShotWorld(dir);
        bob = Mocks.player(s.w.platform, "Bob").at(0, 64.5, 10);
        s.w.core.playerJoined(bob.id);
        s.w.port().entities.add(bob.player);
        s.hold("aim");
    }

    /** One shot at Bob, then one at a zombie in the same spot; what was hit. */
    boolean[] shootBobThenZombie() {
        s.w.platform.droneHits.clear();
        s.pull();
        boolean bobHit = s.hits().stream().anyMatch(h -> h.target() == bob.player);
        s.w.port().entities.remove(bob.player);
        zombie = s.zombie(0, 64.5, 10);
        s.tick();
        s.pull();
        boolean zombieHit = s.hits().stream().anyMatch(h -> h.target() == zombie);
        return new boolean[] {bobHit, zombieHit};
    }

    void reload() {
        s.w.core.turrets().reload();
    }

    @Test
    void withNoProtectionPluginBothAreHit() {
        boolean[] hit = shootBobThenZombie();
        assertTrue(hit[0], "players can be shot where nothing says no");
        assertTrue(hit[1]);
    }

    @Test
    void worldGuardsNoPvpAreaSparesPlayersOnly() {
        s.w.platform.regions.installed = true;
        s.w.platform.regions.denyPvp(0, 10);
        reload();
        boolean[] hit = shootBobThenZombie();
        assertFalse(hit[0], "WorldGuard says no PvP where Bob stands");
        assertTrue(hit[1], "mobs are still hit there");
        assertEquals("worldguard", s.w.guns().firing().recentHits().stream()
                .filter(h -> h.target() == bob.player).findFirst().orElseThrow().refusal());
    }

    @Test
    void aNoPvpAreaWhereTheShooterStandsCountsToo() {
        s.w.platform.regions.installed = true;
        s.w.platform.regions.denyPvp(0, 0);
        reload();
        assertFalse(shootBobThenZombie()[0], "shooting out of a no-PvP area");
    }

    @Test
    void townysPvpOffTownSparesPlayers() {
        s.w.platform.townyInstalled = true;
        s.w.platform.towns.pvpOff.add(new BlockPos("world", 0, 64, 10));
        reload();
        boolean[] hit = shootBobThenZombie();
        assertFalse(hit[0]);
        assertTrue(hit[1]);
    }

    @Test
    void landsAndGriefPreventionEachSparePlayers() {
        for (String plugin : new String[] {"Lands", "GriefPrevention"}) {
            s.w.platform.extraHooks.clear();
            s.w.platform.extraHooks.add(new FakeHook(plugin).denyPvp(0, 10));
            reload();
            s.w.port().entities.removeIf(e -> e != bob.player);
            if (!s.w.port().entities.contains(bob.player)) {
                s.w.port().entities.add(bob.player);
            }
            boolean[] hit = shootBobThenZombie();
            assertFalse(hit[0], plugin);
            assertTrue(hit[1], plugin);
            s.tick();
        }
    }

    @Test
    void theWorldsOwnPvpSettingCounts() {
        s.w.platform.noPvpWorlds.add("world");
        reload();
        boolean[] hit = shootBobThenZombie();
        assertFalse(hit[0]);
        assertTrue(hit[1]);
    }

    @Test
    void aFailingPluginSparesPlayersUntilItWorks() {
        FakeHook lands = new FakeHook("Lands");
        lands.failing = true;
        s.w.platform.extraHooks.add(lands);
        reload();
        assertFalse(shootBobThenZombie()[0]);
    }

    @Test
    void friendlyFireOffSparesTheShootersTownAndFriends() throws Exception {
        s.w.platform.townyInstalled = true;
        s.w.platform.towns.townOf.put(s.ann.id, "a");
        s.w.platform.towns.townOf.put(bob.id, "a");
        reload();
        assertFalse(shootBobThenZombie()[0], "same town");

        s.w.platform.towns.townOf.put(bob.id, "b");
        s.w.platform.towns.relate("a", "b", Relation.ALLY);
        s.w.port().entities.clear();
        s.w.port().entities.add(bob.player);
        s.tick();
        assertFalse(shootBobThenZombie()[0], "allies");

        s.w.platform.towns.townOf.remove(bob.id);
        s.w.core.drones().player(s.ann.id).friends().put(bob.id, "Bob");
        s.w.port().entities.clear();
        s.w.port().entities.add(bob.player);
        s.tick();
        assertFalse(shootBobThenZombie()[0], "on Ann's friends list");

        Path config = dir.resolve("config.yml");
        Files.writeString(config, Files.readString(config).replace("friendly-fire: false", "friendly-fire: true"));
        reload();
        assertTrue(s.w.guns().firing().settings().friendlyFire());
        s.w.port().entities.clear();
        s.w.port().entities.add(bob.player);
        s.tick();
        assertTrue(shootBobThenZombie()[0], "friendly fire on");
    }

    @Test
    void claimedAnimalsAreSpared() {
        FakeHook gp = new FakeHook("GriefPrevention");
        s.w.platform.extraHooks.add(gp);
        reload();
        s.w.port().entities.clear();
        LivingEntity cow = Mocks.mob(Cow.class, EntityType.COW, 0, 64.5, 10, 10);
        s.w.port().entities.add(cow);
        gp.protectedAnimals.add(cow.getUniqueId());
        s.pull();
        assertTrue(s.hits().isEmpty(), "a claimed cow");
        gp.protectedAnimals.clear();
        s.tick();
        s.pull();
        assertEquals(1, s.hits().size(), "an unclaimed cow");
    }

    @Test
    void aSparedPlayerStopsTheBulletAndWearsNothing() {
        s.w.platform.regions.installed = true;
        s.w.platform.regions.denyPvp(0, 10);
        reload();
        LivingEntity behind = s.zombie(0, 64.5, 20);
        s.pull();
        assertTrue(s.hits().isEmpty(), "Bob stands in front: the bullet stops at him, no damage");
        assertTrue(s.w.port().armorWorn.isEmpty());
        assertFalse(s.w.guns().firing().recentHits().isEmpty());
        assertNotSame(behind, s.w.guns().firing().recentHits().getLast().target());
    }

    @Test
    void claimedBatsAndWaterMobsAreSparedLikeAnimals() {
        FakeHook gp = new FakeHook("GriefPrevention");
        s.w.platform.extraHooks.add(gp);
        reload();
        s.w.port().entities.clear();
        LivingEntity bat = Mocks.mob(Bat.class, EntityType.BAT, 0, 64.5, 10, 6);
        s.w.port().entities.add(bat);
        gp.protectedAnimals.add(bat.getUniqueId());
        s.pull();
        assertTrue(s.hits().isEmpty(), "a bat in a claim is spared, as drones spare it");
        assertEquals("griefprevention", s.w.guns().firing().recentHits().getLast().refusal());
    }

    @Test
    void friendlyFireOffSparesTheShootersPetsAndTheirFriendsPets() throws Exception {
        s.w.port().entities.clear();
        Wolf wolf = Mocks.mob(Wolf.class, EntityType.WOLF, 0, 64.5, 10, 8);
        s.w.port().entities.add(wolf);
        when(wolf.getOwnerUniqueId()).thenReturn(s.ann.id);
        s.pull();
        assertTrue(s.hits().isEmpty(), "Ann's own wolf");
        assertEquals("own-pet", s.w.guns().firing().recentHits().getLast().refusal());

        when(wolf.getOwnerUniqueId()).thenReturn(bob.id);
        s.tick();
        s.pull();
        assertEquals(1, s.hits().size(), "a stranger's wolf is hit, as in vanilla");

        s.w.core.drones().player(s.ann.id).friends().put(bob.id, "Bob");
        s.w.platform.droneHits.clear();
        s.tick();
        s.pull();
        assertTrue(s.hits().isEmpty(), "the wolf of someone on Ann's friends list");

        Path config = dir.resolve("config.yml");
        Files.writeString(config, Files.readString(config).replace("friendly-fire: false", "friendly-fire: true"));
        reload();
        when(wolf.getOwnerUniqueId()).thenReturn(s.ann.id);
        s.tick();
        s.pull();
        assertEquals(1, s.hits().size(), "friendly fire on: even her own wolf");
    }

    @Test
    void aShooterWhoDiedOrLeftDealsNothingWithBulletsStillInTheAir() {
        ShotWorld slow = new ShotWorld(dir.resolve("slow"), new String[] {"slow.yml", """
                shoot:
                  mode: semi
                  projectile-speed: 20
                  projectile: {range: 100, gravity: 0, drag: 1, trail: ""}
                reload:
                  magazine: 50
                  ammo: none
                damage:
                  base: 10
                """});
        slow.hold("slow");
        LivingEntity zombie = slow.zombie(0, 64.5, 10);
        slow.pull();
        assertTrue(slow.hits().isEmpty(), "the bullet is still flying");
        when(slow.ann.player.isValid()).thenReturn(false); // Ann died
        slow.ticks(20);
        assertTrue(slow.hits().isEmpty(), "no hit without a living shooter to deal it in the name of");

        when(slow.ann.player.isValid()).thenReturn(true);
        slow.ticks(10);
        slow.pull();
        slow.ticks(20);
        assertEquals(1, slow.hits().size());
        assertSame(zombie, slow.hits().getFirst().target());
        assertSame(slow.ann.player, slow.hits().getFirst().attacker());
    }
}
