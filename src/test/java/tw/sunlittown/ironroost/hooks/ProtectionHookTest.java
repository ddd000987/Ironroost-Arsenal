package tw.sunlittown.ironroost.hooks;

import me.angeschossen.lands.api.StubState;
import me.angeschossen.lands.api.flags.type.Flags;
import me.angeschossen.lands.api.flags.type.RoleFlag;
import me.angeschossen.lands.api.land.Area;
import me.angeschossen.lands.api.land.Land;
import me.angeschossen.lands.api.player.LandPlayer;
import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import org.bukkit.Location;
import org.bukkit.entity.Cow;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Zombie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.target.Relation;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.turrets.combat.TargetSelector;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.FakeHook;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The shared protection hook (plan 3.2 ProtectionHook, 5.2, 7.3): with no protection plugin at all, with each one
 * alone (WorldGuard, Towny, Lands, GriefPrevention), with several, while one fails, and when one is required. The
 * Lands and GriefPrevention hooks are also run against stand-ins of their APIs (only in the tests, never in the jar);
 * the real plugins haven't been tried.
 */
class ProtectionHookTest {

    @TempDir
    Path dir;
    TestCore t;
    Mocks.TestPlayer owner;
    Mocks.TestPlayer alice;
    Turret turret;

    @BeforeEach
    void setUp() {
        t = new TestCore(dir);
        owner = Mocks.player(t.platform, "Owner");
        alice = Mocks.player(t.platform, "Alice").at(5, 64, 0);
        turret = t.place(owner, TestCore.pos(0, 64, 0));
        turret.settings().setTargets(TargetCategory.PLAYERS, true);
        t.platform.entities.add(alice.player);
    }

    List<LivingEntity> targets() {
        var stats = t.burst().stats(1);
        return new TargetSelector(t.platform, t.core.filters()).select(turret, t.burst(), stats,
                t.platform.muzzle(turret.pos(), t.burst().muzzleHeight()), 10);
    }

    FakeHook hook(String name) {
        FakeHook h = new FakeHook(name);
        t.platform.extraHooks.add(h);
        t.core.reload();
        return h;
    }

    // ------------------------------------------------------------------ none installed

    @Test
    void withNoProtectionPluginTheGeneralRulesApply() {
        assertTrue(t.core.protection().active().isEmpty(), "nothing installed");
        assertTrue(targets().contains(alice.player), "players can be shot where the world allows PvP");
        t.platform.noPvpWorlds.add("world");
        assertFalse(targets().contains(alice.player), "the world's own pvp setting counts");
        Zombie z = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 3, 64, 0, 20);
        t.platform.entities.add(z);
        assertTrue(targets().contains(z), "mobs are shot as usual");
        assertEquals(List.of(), t.core.protection().missingRequired());
    }

    // ------------------------------------------------------------------ each alone

    @Test
    void eachPluginsNoPvpAreasAreRespectedAndCanBeSwitchedOff() throws Exception {
        record Plugin(String name, String key, Runnable install, Runnable deny, Runnable uninstall) { }
        List<Plugin> plugins = List.of(
                new Plugin("WorldGuard", "worldguard", () -> t.platform.regions.installed = true,
                        () -> t.platform.regions.denyPvp(5, 0), () -> {
                            t.platform.regions.installed = false;
                            t.platform.regions.pvpOffColumns.clear();
                        }),
                new Plugin("Towny", "towny", () -> t.platform.townyInstalled = true,
                        () -> t.platform.towns.pvpOff.add(TestCore.pos(5, 64, 0)), () -> {
                            t.platform.townyInstalled = false;
                            t.platform.towns.pvpOff.clear();
                        }),
                new Plugin("Lands", "lands", () -> hook("Lands"),
                        () -> ((FakeHook) t.platform.extraHooks.getFirst()).denyPvp(5, 0), () -> {
                            t.platform.extraHooks.clear();
                            t.core.reload();
                        }),
                new Plugin("GriefPrevention", "griefprevention", () -> hook("GriefPrevention"),
                        () -> ((FakeHook) t.platform.extraHooks.getFirst()).denyPvp(5, 0), () -> {
                            t.platform.extraHooks.clear();
                            t.core.reload();
                        }));
        for (Plugin p : plugins) {
            p.install().run();
            assertTrue(t.core.protection().has(p.name()), p.name());
            assertTrue(targets().contains(alice.player), p.name() + ": PvP allowed there");
            p.deny().run();
            assertFalse(targets().contains(alice.player), p.name() + ": no PvP where she stands");
            t.edit("config.yml", "  " + p.key() + ": true\n  # ", "  " + p.key() + ": false\n  # ");
            assertTrue(targets().contains(alice.player), p.name() + ": its no-PvP areas switched off");
            t.edit("config.yml", "  " + p.key() + ": false\n  # ", "  " + p.key() + ": true\n  # ");
            p.uninstall().run();
            assertTrue(targets().contains(alice.player), p.name() + ": gone again");
        }
    }

    @Test
    void theSpotTheShotComesFromCountsToo() {
        FakeHook lands = hook("Lands");
        lands.denyPvp(0, 0); // the turret stands in no-PvP land
        assertFalse(targets().contains(alice.player));
    }

    // ------------------------------------------------------------------ several

    @Test
    void withSeveralPluginsAnyRefusalWins() {
        FakeHook lands = new FakeHook("Lands");
        FakeHook gp = new FakeHook("GriefPrevention");
        t.platform.extraHooks.add(lands);
        t.platform.extraHooks.add(gp);
        t.platform.regions.installed = true;
        t.core.reload();
        assertTrue(targets().contains(alice.player));
        gp.denyPvp(5, 0);
        assertFalse(targets().contains(alice.player), "GriefPrevention says no, the others yes");
        gp.noPvp.clear();
        t.platform.regions.denyPvp(5, 0);
        assertFalse(targets().contains(alice.player), "WorldGuard says no");
    }

    // ------------------------------------------------------------------ failing and required

    @Test
    void aPluginThatFailsSparesPlayersKeepsShootingMobsAndWarnsNowAndThen() {
        FakeHook lands = hook("Lands");
        Zombie z = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 3, 64, 0, 20);
        t.platform.entities.add(z);
        lands.failing = true;
        int before = t.platform.warnings.size();
        for (int i = 0; i < 10; i++) {
            assertFalse(targets().contains(alice.player), "Lands can't be asked: leave players alone");
            assertTrue(targets().contains(z), "mobs don't depend on it");
        }
        assertEquals(before + 1, t.platform.warnings.size(), "one warning, not one per check");
        t.platform.now += ProtectionHooks.WARN_EVERY_MILLIS;
        targets();
        assertEquals(before + 2, t.platform.warnings.size(), "again a minute later");
        lands.failing = false;
        assertTrue(targets().contains(alice.player));
    }

    @Test
    void aRequiredPluginThatIsMissingSparesPlayersUntilItIsThere() {
        t.edit("config.yml", "  required-plugins: []", "  required-plugins: [Lands]");
        assertEquals(List.of("lands"), t.core.protection().missingRequired());
        assertFalse(targets().contains(alice.player));
        hook("Lands");
        assertTrue(targets().contains(alice.player));
        assertEquals(List.of(), t.core.protection().missingRequired());
    }

    @Test
    void anUnknownRequiredPluginIsReportedAndStillRequired() throws Exception {
        java.nio.file.Files.writeString(dir.resolve("config.yml"), java.nio.file.Files.readString(dir.resolve("config.yml"))
                .replace("  required-plugins: []", "  required-plugins: [Fortress]"));
        List<String> problems = t.core.reload();
        assertTrue(problems.stream().anyMatch(p -> p.contains("Fortress")), problems.toString());
        assertFalse(targets().contains(alice.player), "it stays required: nobody can be sure players are safe");
    }

    // ------------------------------------------------------------------ claimed animals, regions, friends

    @Test
    void claimedAnimalsAreSparedUnlessSwitchedOff() {
        turret.settings().setTargets(TargetCategory.ANIMALS, true);
        Cow cow = Mocks.mob(Cow.class, EntityType.COW, 3, 64, 0, 10);
        t.platform.entities.add(cow);
        FakeHook gp = hook("GriefPrevention");
        assertTrue(targets().contains(cow));
        gp.protectedAnimals.add(cow.getUniqueId());
        assertFalse(targets().contains(cow), "in a claim where the owner has no container trust");
        t.edit("config.yml", "  # Don't hurt animals in claims where the owner has no container trust (as GriefPrevention itself protects them)\n  protect-claimed-animals: true",
                "  # Don't hurt animals in claims where the owner has no container trust (as GriefPrevention itself protects them)\n  protect-claimed-animals: false");
        assertTrue(targets().contains(cow));
    }

    @Test
    void worldGuardRegionsCanKeepAGroupOut() {
        t.edit("config.yml", "    players: []\n    monsters: []", "    players: [Spawn]\n    monsters: []");
        assertTrue(targets().contains(alice.player), "without WorldGuard, regions don't exist");
        t.platform.regions.installed = true;
        assertTrue(targets().contains(alice.player), "not in the region");
        t.platform.regions.region(5, 0, "spawn");
        assertFalse(targets().contains(alice.player), "in the spawn region");
        Zombie z = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 5, 64, 1, 20);
        t.platform.regions.region(5, 1, "spawn");
        t.platform.entities.add(z);
        assertTrue(targets().contains(z), "only players are kept out");
        t.edit("config.yml", "    players: [Spawn]", "    players: [__global__]");
        alice.at(7, 64, 0);
        assertFalse(targets().contains(alice.player), "__global__: everywhere");
        t.platform.regions.failing = true;
        t.edit("config.yml", "    players: [__global__]", "    players: [spawn]");
        assertFalse(targets().contains(alice.player), "regions can't be read: play safe");
    }

    @Test
    void landsMembersAreFriends() {
        FakeHook lands = hook("Lands");
        lands.relate(owner.id, alice.id, Relation.SAME_TOWN);
        assertFalse(targets().contains(alice.player), "trusted in the same land");
        t.edit("config.yml", "  protect-same-land: true", "  protect-same-land: false");
        assertTrue(targets().contains(alice.player));
        lands.relate(owner.id, alice.id, Relation.SAME_NATION);
        assertFalse(targets().contains(alice.player), "the same nation");
    }

    // ------------------------------------------------------------------ the reflection hooks against API stand-ins

    static final class Logs extends Handler {
        final List<String> lines = new ArrayList<>();
        public void publish(LogRecord r) { lines.add(r.getLevel() + " " + r.getMessage()); }
        public void flush() { }
        public void close() { }
    }

    static Logger logger(Logs logs) {
        Logger l = Logger.getLogger("hooks-test-" + UUID.randomUUID());
        l.setUseParentHandlers(false);
        l.addHandler(logs);
        return l;
    }

    @Test
    void theLandsHookCallsLandsPublicApi() {
        RoleFlag attackPlayer = new RoleFlag() { };
        RoleFlag attackAnimal = new RoleFlag() { };
        Flags.ATTACK_PLAYER = attackPlayer;
        Flags.ATTACK_ANIMAL = attackAnimal;
        UUID ownerId = UUID.randomUUID(), member = UUID.randomUUID(), nationMate = UUID.randomUUID();
        Set<String> deniedFor = new HashSet<>(); // "flag|x"
        Area area = (player, flag) -> !(player.equals(ownerId) && deniedFor.contains((flag == attackPlayer ? "pvp" : "animal")));
        StubLand land = new StubLand(Set.of(ownerId, member));
        StubLand neighbour = new StubLand(Set.of(nationMate));
        StubLand ownersOther = new StubLand(Set.of(ownerId));
        me.angeschossen.lands.api.nation.Nation nation = () -> List.of(neighbour, ownersOther);
        neighbour.nation = nation;
        Map<UUID, LandPlayer> players = new HashMap<>();
        players.put(member, () -> List.of(land));
        players.put(nationMate, () -> List.of(neighbour));
        boolean[] fail = {false};
        StubState.current = new me.angeschossen.lands.api.LandsIntegration() {
            public Area getArea(Location location) {
                if (fail[0]) throw new IllegalStateException("Lands is broken");
                return location.getBlockX() == 5 ? area : null;
            }
            public LandPlayer getLandPlayer(UUID id) { return players.get(id); }
        };
        long[] now = {0};
        Logs logs = new Logs();
        LandsHook hook = LandsHook.create(getClass().getClassLoader(), null, logger(logs), () -> now[0]);
        assertNotNull(hook, logs.lines.toString());
        Location inLand = new Location(Mocks.WORLD, 5, 64, 0), wild = new Location(Mocks.WORLD, 9, 64, 0);
        assertEquals(ProtectionHook.Answer.ALLOW, hook.pvp(ownerId, inLand));
        deniedFor.add("pvp");
        assertEquals(ProtectionHook.Answer.DENY, hook.pvp(ownerId, inLand), "the owner's role may not attack players");
        assertEquals(ProtectionHook.Answer.ALLOW, hook.pvp(ownerId, wild), "the wilderness is not Lands' business");
        Cow cow = Mocks.mob(Cow.class, EntityType.COW, 5, 64, 0, 10);
        assertEquals(ProtectionHook.Answer.ALLOW, hook.harmAnimal(ownerId, cow));
        deniedFor.add("animal");
        assertEquals(ProtectionHook.Answer.DENY, hook.harmAnimal(ownerId, cow));
        assertEquals(Relation.SAME_TOWN, hook.relation(ownerId, member));
        assertEquals(Relation.SAME_NATION, hook.relation(ownerId, nationMate));
        assertEquals(Relation.NONE, hook.relation(ownerId, UUID.randomUUID()), "a player Lands doesn't know");

        fail[0] = true;
        assertEquals(ProtectionHook.Answer.UNKNOWN, hook.pvp(ownerId, inLand));
        assertTrue(hook.failing());
        fail[0] = false;
        assertEquals(ProtectionHook.Answer.UNKNOWN, hook.pvp(ownerId, inLand), "waits a minute before asking again");
        now[0] += LandsHook.RETRY_MILLIS;
        assertEquals(ProtectionHook.Answer.DENY, hook.pvp(ownerId, inLand));
        assertEquals(1, logs.lines.stream().filter(l -> l.startsWith("WARNING")).count(), logs.lines.toString());
    }

    static final class StubLand implements Land {
        final Set<UUID> trusted;
        me.angeschossen.lands.api.nation.Nation nation;
        StubLand(Set<UUID> trusted) { this.trusted = trusted; }
        public boolean isTrusted(UUID uuid) { return trusted.contains(uuid); }
        public me.angeschossen.lands.api.nation.Nation getNation() { return nation; }
    }

    @Test
    void theGriefPreventionHookCallsItsPublicClasses() {
        GriefPrevention gp = new GriefPrevention();
        GriefPrevention.instance = gp;
        Claim claim = new Claim();
        gp.dataStore.claims.put("5,0", claim);
        UUID ownerId = UUID.randomUUID();
        long[] now = {0};
        Logs logs = new Logs();
        GriefPreventionHook hook = GriefPreventionHook.create(getClass().getClassLoader(), logger(logs), () -> now[0]);
        assertNotNull(hook, logs.lines.toString());
        Location inClaim = new Location(Mocks.WORLD, 5, 64, 0), outside = new Location(Mocks.WORLD, 9, 64, 0);
        assertEquals(ProtectionHook.Answer.ALLOW, hook.pvp(ownerId, inClaim));
        claim.pvpSafe = true;
        assertEquals(ProtectionHook.Answer.DENY, hook.pvp(ownerId, inClaim), "a claim kept free of PvP");
        assertEquals(ProtectionHook.Answer.ALLOW, hook.pvp(ownerId, outside));
        gp.pvpRules = false;
        assertEquals(ProtectionHook.Answer.ALLOW, hook.pvp(ownerId, inClaim), "PvP left to the world's own setting");
        Cow cow = Mocks.mob(Cow.class, EntityType.COW, 5, 64, 0, 10);
        assertEquals(ProtectionHook.Answer.DENY, hook.harmAnimal(ownerId, cow), "no container trust in the claim");
        claim.containerTrusted.add(ownerId);
        assertEquals(ProtectionHook.Answer.ALLOW, hook.harmAnimal(ownerId, cow));
        gp.dataStore.failure = new IllegalStateException("broken");
        assertEquals(ProtectionHook.Answer.UNKNOWN, hook.harmAnimal(ownerId, cow));
        assertTrue(hook.failing());
    }

    @Test
    void theWorldGuardBridgeReadsPvpAndRegionIds() {
        com.sk89q.worldguard.protection.regions.RegionQuery.REGIONS.clear();
        com.sk89q.worldguard.protection.regions.RegionQuery.NO_PVP.clear();
        com.sk89q.worldguard.protection.regions.RegionQuery.failure = null;
        long[] now = {0};
        Logs logs = new Logs();
        var bridge = tw.sunlittown.turrets.platform.WorldGuardBridge.create(getClass().getClassLoader(), logger(logs), () -> now[0]);
        assertTrue(bridge.active(), logs.lines.toString());
        Location spawn = new Location(Mocks.WORLD, 5, 64, 0), wild = new Location(Mocks.WORLD, 9, 64, 0);
        com.sk89q.worldguard.protection.regions.RegionQuery.REGIONS.put(5, List.of("Spawn", "market"));
        assertEquals(Set.of("spawn", "market"), bridge.regionIds(spawn), "ids in lower case");
        assertEquals(Set.of(), bridge.regionIds(wild));
        assertFalse(bridge.pvpOff(spawn));
        com.sk89q.worldguard.protection.regions.RegionQuery.NO_PVP.add(5);
        assertTrue(bridge.pvpOff(spawn));
        assertFalse(bridge.failing());

        // the hook the shared rules use, and the rule that keeps a group out of regions, read the real bridge
        ProtectionHook hook = tw.sunlittown.turrets.platform.BridgeHooks.worldGuard(() -> bridge);
        assertEquals(ProtectionHook.Answer.DENY, hook.pvp(owner.id, spawn));
        assertEquals(Set.of("spawn", "market"), hook.regionIds(spawn));

        com.sk89q.worldguard.protection.regions.RegionQuery.failure = new IllegalStateException("broken");
        assertNull(bridge.regionIds(spawn), "can't be read: unknown, not empty");
        assertTrue(bridge.failing());
        assertEquals(ProtectionHook.Answer.UNKNOWN, hook.pvp(owner.id, wild), "failing: unknown, players are spared");
        assertEquals(1, logs.lines.stream().filter(l -> l.startsWith("WARNING")).count(), "warned once: " + logs.lines);
        com.sk89q.worldguard.protection.regions.RegionQuery.failure = null;
        now[0] += 61_000;
        assertEquals(Set.of("spawn", "market"), bridge.regionIds(spawn), "tries again after a minute");
        assertFalse(bridge.failing());
        assertTrue(logs.lines.stream().anyMatch(l -> l.contains("works again")), logs.lines.toString());
        com.sk89q.worldguard.protection.regions.RegionQuery.REGIONS.clear();
        com.sk89q.worldguard.protection.regions.RegionQuery.NO_PVP.clear();
    }

    // ------------------------------------------------------------------ G05: build checks for gun explosions

    @Test
    void theWorldGuardBridgeChecksBuildingAndExplosionsForTheOnlinePlayer() {
        com.sk89q.worldguard.protection.regions.RegionQuery.NO_BUILD.clear();
        com.sk89q.worldguard.protection.regions.RegionQuery.failure = null;
        Logs logs = new Logs();
        UUID builder = UUID.randomUUID(), stranger = UUID.randomUUID(), offline = UUID.randomUUID();
        org.bukkit.entity.Player b = org.mockito.Mockito.mock(org.bukkit.entity.Player.class);
        org.mockito.Mockito.when(b.getUniqueId()).thenReturn(builder);
        org.bukkit.entity.Player s = org.mockito.Mockito.mock(org.bukkit.entity.Player.class);
        org.mockito.Mockito.when(s.getUniqueId()).thenReturn(stranger);
        Map<UUID, org.bukkit.entity.Player> online = Map.of(builder, b, stranger, s);
        long[] now = {0};
        var bridge = tw.sunlittown.turrets.platform.WorldGuardBridge.create(getClass().getClassLoader(), logger(logs),
                () -> now[0], online::get);
        assertTrue(logs.lines.stream().noneMatch(l -> l.startsWith("WARNING")), logs.lines.toString());
        Location spot = new Location(Mocks.WORLD, 5, 64, 0);
        com.sk89q.worldguard.protection.regions.RegionQuery.NO_BUILD.add("5|" + stranger);
        assertEquals(Boolean.TRUE, bridge.canBuild(builder, spot));
        assertEquals(Boolean.FALSE, bridge.canBuild(stranger, spot), "not a member of the region");
        assertNull(bridge.canBuild(offline, spot), "WorldGuard judges the online player: unknown, nothing breaks");
        assertEquals(1, com.sk89q.worldguard.protection.regions.RegionQuery.lastBuildFlags.length);
        assertSame(com.sk89q.worldguard.protection.flags.Flags.OTHER_EXPLOSION,
                com.sk89q.worldguard.protection.regions.RegionQuery.lastBuildFlags[0],
                "the region's other-explosion flag counts too");
        ProtectionHook hook = tw.sunlittown.turrets.platform.BridgeHooks.worldGuard(() -> bridge);
        assertEquals(ProtectionHook.Answer.DENY, hook.build(stranger, spot));
        assertEquals(ProtectionHook.Answer.UNKNOWN, hook.build(offline, spot));
        com.sk89q.worldguard.protection.regions.RegionQuery.failure = new IllegalStateException("broken");
        assertNull(bridge.canBuild(builder, spot));
        assertEquals(ProtectionHook.Answer.UNKNOWN, hook.build(builder, spot), "failing: nothing breaks");
        com.sk89q.worldguard.protection.regions.RegionQuery.failure = null;
        com.sk89q.worldguard.protection.regions.RegionQuery.NO_BUILD.clear();
    }

    @Test
    void theLandsAndGriefPreventionHooksCheckBuilding() {
        RoleFlag breakFlag = new RoleFlag() { };
        Flags.BLOCK_BREAK = breakFlag;
        UUID member = UUID.randomUUID(), stranger = UUID.randomUUID();
        Area area = (player, flag) -> flag != breakFlag || player.equals(member);
        StubState.current = new me.angeschossen.lands.api.LandsIntegration() {
            public Area getArea(Location location) { return location.getBlockX() == 5 ? area : null; }
            public LandPlayer getLandPlayer(UUID id) { return null; }
        };
        Logs logs = new Logs();
        LandsHook lands = LandsHook.create(getClass().getClassLoader(), null, logger(logs), () -> 0);
        assertNotNull(lands, logs.lines.toString());
        Location inside = new Location(Mocks.WORLD, 5, 64, 0), wild = new Location(Mocks.WORLD, 9, 64, 0);
        assertEquals(ProtectionHook.Answer.ALLOW, lands.build(member, inside));
        assertEquals(ProtectionHook.Answer.DENY, lands.build(stranger, inside), "no block-break flag in the land");
        assertEquals(ProtectionHook.Answer.ALLOW, lands.build(stranger, wild), "the wilderness is not Lands' business");

        GriefPrevention gp = new GriefPrevention();
        GriefPrevention.instance = gp;
        Claim claim = new Claim();
        gp.dataStore.claims.put("5,0", claim);
        claim.buildTrusted.add(member);
        GriefPreventionHook hook = GriefPreventionHook.create(getClass().getClassLoader(), logger(logs), () -> 0);
        assertNotNull(hook, logs.lines.toString());
        assertEquals(ProtectionHook.Answer.ALLOW, hook.build(member, inside));
        assertEquals(ProtectionHook.Answer.DENY, hook.build(stranger, inside), "no build trust in the claim");
        assertEquals(ProtectionHook.Answer.ALLOW, hook.build(stranger, wild), "outside every claim");
    }

    @Test
    void buildRefusalIsAnyPluginsNoAndFailingOrMissingPluginsRefuse() {
        FakeHook wg = new FakeHook("WorldGuard"), towny = new FakeHook("Towny");
        UUID p = UUID.randomUUID();
        ProtectionHooks hooks = new ProtectionHooks(List.of(wg, towny), ProtectionHooks.Settings.DEFAULTS, w -> true,
                logger(new Logs()), () -> 0);
        Location at = new Location(Mocks.WORLD, 3, 64, 4);
        assertNull(hooks.buildRefusal(p, at));
        towny.noBuild.add("3,4");
        assertEquals("towny", hooks.buildRefusal(p, at));
        towny.noBuild.clear();
        wg.failing = true;
        assertEquals("worldguard-failing", hooks.buildRefusal(p, at), "a plugin that can't answer: nothing breaks");
        wg.failing = false;
        var required = new ProtectionHooks.Settings(true, true, Set.of(), Set.of("lands"), Map.of(), Set.of(), Set.of());
        ProtectionHooks needsLands = new ProtectionHooks(List.of(wg), required, w -> true, logger(new Logs()), () -> 0);
        assertEquals("protection-required", needsLands.buildRefusal(p, at));
        assertNull(ProtectionHooks.none(logger(new Logs())).buildRefusal(p, at), "no protection plugin at all");
    }

    @Test
    void hooksForPluginsWhoseApiDoesntFitAreLeftOut() {
        ClassLoader empty = new ClassLoader(null) { };
        Logs logs = new Logs();
        assertNull(LandsHook.create(empty, null, logger(logs), () -> 0));
        assertNull(GriefPreventionHook.create(empty, logger(logs), () -> 0));
        assertFalse(tw.sunlittown.turrets.platform.WorldGuardBridge.create(empty, logger(logs), () -> 0).active());
        assertEquals(3, logs.lines.stream().filter(l -> l.startsWith("WARNING") && l.contains("doesn't match")).count(), logs.lines.toString());
        // and without a server, looking them up finds nothing
        assertNull(LandsHook.find(null, logger(logs)));
        assertNull(GriefPreventionHook.find(logger(logs)));
    }

    @Test
    void theMainCodeNeverLinksAgainstOptionalPlugins() throws Exception {
        List<String> found = new ArrayList<>();
        try (var files = java.nio.file.Files.walk(Path.of("src/main/java"))) {
            for (Path f : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                for (String line : java.nio.file.Files.readAllLines(f)) {
                    String l = line.trim();
                    if (l.startsWith("import ") && (l.contains("me.angeschossen") || l.contains("me.ryanhamshire")
                            || l.contains("com.sk89q") || l.contains("com.palmergames"))) {
                        found.add(f.getFileName() + ": " + l);
                    }
                }
            }
        }
        assertEquals(List.of(), found);
    }
}
