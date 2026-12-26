package tw.sunlittown.turrets.rule;

import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Villager;
import org.bukkit.entity.Wolf;
import org.bukkit.entity.Zombie;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.combat.TargetSelector;
import tw.sunlittown.turrets.combat.CombatHooks;
import tw.sunlittown.turrets.listener.RuleListener;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.TownBridge;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

/** Peacekeeping, trusted lists, owner offline, Towny (with a stand-in), worlds, limits, spacing and area protection. */
class RulesTest {

    @TempDir
    Path dir;
    TestCore t;
    RuleBook rules;
    Mocks.TestPlayer owner;
    Mocks.TestPlayer alice;
    Mocks.TestPlayer bob;
    Turret turret;

    @BeforeEach
    void setUp() {
        t = new TestCore(dir);
        rules = t.core.rules();
        owner = Mocks.player(t.platform, "Owner");
        alice = Mocks.player(t.platform, "Alice").at(5, 64, 0);
        bob = Mocks.player(t.platform, "Bob").at(0, 64, 5);
        turret = t.place(owner, TestCore.pos(0, 64, 0));
        turret.settings().setTargets(TargetCategory.PLAYERS, true);
        t.platform.entities.add(alice.player);
        t.platform.entities.add(bob.player);
    }

    void config(String from, String to) throws Exception {
        String s = Files.readString(dir.resolve("config.yml"));
        assertTrue(s.contains(from), "config.yml has " + from);
        Files.writeString(dir.resolve("config.yml"), s.replace(from, to));
        List<String> problems = t.core.reload();
        assertTrue(problems.isEmpty(), problems.toString());
    }

    void typeFile(String from, String to) throws Exception {
        Path p = dir.resolve("turrets").resolve("burst.yml");
        String s = Files.readString(p);
        assertTrue(s.contains(from), "burst.yml has " + from);
        Files.writeString(p, s.replace(from, to));
        List<String> problems = t.core.reload();
        assertTrue(problems.isEmpty(), problems.toString());
    }

    /** Every entity the turret would be willing to shoot (no cap on how many it shoots at once). */
    List<LivingEntity> targets(Turret tu) {
        var stats = t.burst().stats(tu.level());
        var muzzle = t.platform.muzzle(tu.pos(), t.burst().muzzleHeight());
        List<LivingEntity> out = new ArrayList<>();
        for (LivingEntity e : t.platform.nearby(muzzle, stats.range())) {
            var ctx = new tw.sunlittown.ironroost.target.TargetContext(new tw.sunlittown.turrets.combat.TurretShooter(tu, t.burst(), stats), e,
                    tw.sunlittown.ironroost.target.Categorizer.of(e, t.burst().targeting()),
                    TargetSelector.aimPoint(e).distanceSquared(muzzle), muzzle);
            if (t.core.filters().cheapRejection(ctx) == null && t.core.filters().expensiveRejection(ctx) == null) {
                out.add(e);
            }
        }
        return out;
    }

    List<LivingEntity> targets() {
        return targets(turret);
    }

    String deny(Mocks.TestPlayer p, BlockPos pos) {
        var d = t.core.service().checkPlace(p.player, t.burst(), pos);
        return d == null ? null : d.langKey();
    }

    boolean canFire(Turret tu) {
        for (CombatHooks.FireGate g : t.core.hooks().gates) {
            if (!g.canFire(tu, t.burst())) {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ peacekeeping

    @Test
    void peacekeepingIsOffUntilSwitchedOnAndIsSaved() {
        assertFalse(rules.isPeacekeeping(turret));
        assertTrue(targets().contains(alice.player));
        rules.setPeacekeeping(turret, true);
        assertTrue(rules.isPeacekeeping(turret));
        assertEquals("on", turret.data().get(RuleBook.PEACE_KEY));
        assertFalse(targets().contains(alice.player), "a calm player is left alone");
    }

    @Test
    void monstersAreStillShotInPeacekeeping() {
        rules.setPeacekeeping(turret, true);
        Zombie z = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 3, 64, 3, 20);
        t.platform.entities.add(z);
        assertTrue(targets().contains(z));
    }

    @Test
    void whoeverAttacksFirstIsShotForThirtySeconds() {
        rules.setPeacekeeping(turret, true);
        rules.recordAttack(alice.player, bob.player);
        List<LivingEntity> now = targets();
        assertTrue(now.contains(alice.player), "Alice started the fight");
        assertFalse(now.contains(bob.player), "Bob was the one attacked");
        rules.recordAttack(bob.player, alice.player);
        assertFalse(targets().contains(bob.player), "hitting back doesn't count by default");
        t.platform.now += 29_000;
        assertTrue(targets().contains(alice.player));
        t.platform.now += 2_000;
        assertFalse(targets().contains(alice.player), "after 30 seconds she is calm again");
    }

    @Test
    void retaliationCanBeMadeToCount() throws Exception {
        config("retaliation-counts: false", "retaliation-counts: true");
        rules.setPeacekeeping(turret, true);
        rules.recordAttack(alice.player, bob.player);
        rules.recordAttack(bob.player, alice.player);
        assertTrue(targets().contains(bob.player));
    }

    @Test
    void hittingBackDoesNotTurnTheAttackersNextHitIntoRetaliation() {
        rules.setPeacekeeping(turret, true);
        rules.recordAttack(alice.player, bob.player);
        t.platform.now += 1_000;
        rules.recordAttack(bob.player, alice.player);
        t.platform.now += 20_000;
        rules.recordAttack(alice.player, bob.player);
        t.platform.now += 14_000; // 35 seconds after her first hit, 14 after her second
        assertTrue(targets().contains(alice.player), "her second hit still counts");
        assertFalse(targets().contains(bob.player), "he only hit back");
    }

    @Test
    void hittingSomeoneWhoAttackedYourTurretIsRetaliation() {
        rules.setPeacekeeping(turret, true);
        Turret bobs = t.place(bob, TestCore.pos(3, 64, 3));
        rules.recordTurretAttack(alice.player, bobs);
        rules.recordAttack(bob.player, alice.player);
        assertFalse(targets().contains(bob.player), "he was defending his turret");
        assertTrue(targets().contains(alice.player), "she started it");
    }

    @Test
    void shootingBackAtAnAttackersTurretDoesNotExcuseTheAttacker() {
        rules.setPeacekeeping(turret, true);
        Turret bobs = t.place(bob, TestCore.pos(3, 64, 3));
        rules.recordAttack(bob.player, alice.player);
        rules.recordTurretAttack(alice.player, bobs);
        assertTrue(targets().contains(alice.player), "hitting a turret still counts");
        t.platform.now += 20_000;
        rules.recordAttack(bob.player, alice.player);
        t.platform.now += 14_000;
        assertTrue(targets().contains(bob.player), "he started it, and his second hit counts too");
    }

    @Test
    void onlyFightsNearTheTurretCountUnlessSetOtherwise() throws Exception {
        rules.setPeacekeeping(turret, true);
        Mocks.TestPlayer far = Mocks.player(t.platform, "Far").at(500, 64, 500);
        rules.recordAttack(alice.player, far.player);
        assertFalse(targets().contains(alice.player), "the victim was far outside the range");
        config("only-in-range: true", "only-in-range: false");
        rules.setPeacekeeping(turret, true);
        rules.recordAttack(alice.player, far.player);
        assertTrue(targets().contains(alice.player));
    }

    @Test
    void dangerousItemsInEitherHandCount() throws Exception {
        rules.setPeacekeeping(turret, true);
        t.platform.hold(alice.player, "FLINT_AND_STEEL", false);
        t.platform.hold(bob.player, "TNT", true);
        List<LivingEntity> now = targets();
        assertTrue(now.contains(alice.player));
        assertTrue(now.contains(bob.player));
        t.platform.hold(alice.player, "BREAD", false);
        assertFalse(targets().contains(alice.player));
        config("off-hand: true", "off-hand: false");
        rules.setPeacekeeping(turret, true);
        assertFalse(targets().contains(bob.player), "off hand no longer checked");
    }

    @Test
    void hittingTheTurretCountsButNotForItsOwnerOrTrusted() {
        rules.setPeacekeeping(turret, true);
        rules.recordTurretAttack(owner.player, turret);
        t.core.trust().add(turret.owner(), bob.id, "Bob");
        rules.recordTurretAttack(bob.player, turret);
        t.core.trust().remove(turret.owner(), bob.id);
        assertFalse(targets().contains(bob.player));
        rules.recordTurretAttack(alice.player, turret);
        assertTrue(targets().contains(alice.player));
    }

    @Test
    void attacksOnPetsAndVillagersCountOnlyWhenSwitchedOn() throws Exception {
        rules.setPeacekeeping(turret, true);
        Wolf pet = Mocks.mob(Wolf.class, EntityType.WOLF, 2, 64, 2, 8);
        when(pet.getOwnerUniqueId()).thenReturn(bob.id);
        Villager v = Mocks.mob(Villager.class, EntityType.VILLAGER, 2, 64, 2, 20);
        rules.recordAttack(alice.player, pet);
        rules.recordAttack(alice.player, v);
        assertFalse(targets().contains(alice.player));
        config("tamed-pets: false", "tamed-pets: true");
        rules.setPeacekeeping(turret, true);
        rules.recordAttack(alice.player, pet);
        assertTrue(targets().contains(alice.player));
    }

    @Test
    void pardonForgetsEarlierFights() {
        rules.setPeacekeeping(turret, true);
        rules.recordAttack(alice.player, bob.player);
        rules.tracker().clear(alice.id);
        assertFalse(targets().contains(alice.player));
    }

    @Test
    void eachTypeCanHaveItsOwnPeacekeeping() throws Exception {
        typeFile("peacekeeping: {}", "peacekeeping:\n  default-on: true\n  aggression-seconds: 5");
        Turret fresh = t.place(owner, TestCore.pos(40, 64, 40));
        assertTrue(rules.isPeacekeeping(fresh), "this type starts in peacekeeping");
        assertEquals(5, rules.rules("burst").peacekeeping().aggressionSeconds());
        assertEquals(30, Peacekeeping.DEFAULTS.aggressionSeconds());
    }

    @Test
    void peacekeepingButtonFlipsTheTurretAndCanBeLocked() throws Exception {
        t.core.menus().open(owner.player, turret, "main");
        var v = t.platform.openMenus.get(owner.player);
        int slot = 34; // menus.yml main.peacekeeping
        v.at(slot).click(new tw.sunlittown.turrets.menu.MenuClick(owner.player, v, slot, false, false));
        assertTrue(rules.isPeacekeeping(turret));
        config("player-can-toggle: true", "player-can-toggle: false");
        t.core.menus().open(owner.player, turret, "main");
        v = t.platform.openMenus.get(owner.player);
        v.at(slot).click(new tw.sunlittown.turrets.menu.MenuClick(owner.player, v, slot, false, false));
        assertTrue(rules.isPeacekeeping(turret), "locked for players");
    }


    // ------------------------------------------------------------------ trusted

    @Test
    void trustedPlayersAndTheirPetsAreNeverShot() {
        t.core.trust().add(turret.owner(), alice.id, "Alice");
        Wolf pet = Mocks.mob(Wolf.class, EntityType.WOLF, 2, 64, 2, 8);
        when(pet.getOwnerUniqueId()).thenReturn(alice.id);
        t.platform.entities.add(pet);
        turret.settings().setTargets(TargetCategory.ANIMALS, true);
        List<LivingEntity> now = targets();
        assertFalse(now.contains(alice.player));
        assertTrue(now.contains(bob.player));
        assertFalse(now.contains(pet));
    }

    @Test
    void menuAddsAndRemovesTrustedPlayersAcrossPages() {
        for (int i = 0; i < 50; i++) {
            Mocks.player(t.platform, "P" + String.format("%02d", i));
        }
        t.core.menus().open(owner.player, turret, "trusted-add");
        var v = t.platform.openMenus.get(owner.player);
        // first entry is Alice (names are sorted); the owner is not offered
        assertEquals("Alice", t.platform.iconOf(v.at(10).icon()).name());
        v.at(10).click(new tw.sunlittown.turrets.menu.MenuClick(owner.player, v, 10, false, false));
        assertTrue(t.core.trust().trusts(turret.owner(), alice.id));
        assertTrue(owner.lastMessage().contains("Alice"));
        // Alice is no longer offered
        t.core.menus().open(owner.player, turret, "trusted-add");
        v = t.platform.openMenus.get(owner.player);
        assertEquals("Bob", t.platform.iconOf(v.at(10).icon()).name());
        int next = 50; // menus.yml trusted-add.next
        v.at(next).click(new tw.sunlittown.turrets.menu.MenuClick(owner.player, v, next, false, false));
        v = t.platform.openMenus.get(owner.player);
        assertNotNull(v.at(10), "second page has players");
        // the list page shows Alice with her head, and a click removes her
        t.core.menus().open(owner.player, turret, "trusted");
        v = t.platform.openMenus.get(owner.player);
        assertTrue(t.platform.iconOf(v.at(10).icon()).material().startsWith("PLAYER_HEAD"));
        v.at(10).click(new tw.sunlittown.turrets.menu.MenuClick(owner.player, v, 10, false, false));
        assertFalse(t.core.trust().trusts(turret.owner(), alice.id));
    }

    @Test
    void oneListCountsForEveryTurretOfThePlayerAlsoNewOnes() {
        t.platform.known.put("carol", new tw.sunlittown.turrets.platform.Platform.KnownPlayer(java.util.UUID.randomUUID(), "Carol"));
        UUID carol = t.platform.known.get("carol").id();
        assertTrue(t.core.trustEdits().add(owner.player, "Carol"), "offline players too");
        assertTrue(t.core.trustEdits().add(owner.player, "Alice"));
        assertTrue(t.core.trust().trusts(owner.id, carol));
        Turret later = t.place(owner, TestCore.pos(30, 64, 30));
        assertTrue(t.core.trust().trusts(later.owner(), alice.id));
        assertFalse(t.core.trust().trusts(alice.id, owner.id), "it doesn't go both ways");
        assertFalse(t.core.trustEdits().add(owner.player, "Alice"), "already there");
        assertFalse(t.core.trustEdits().add(owner.player, "Nobody"));
        assertTrue(owner.lastMessage().contains("Nobody"), owner.lastMessage());
        assertTrue(t.core.trustEdits().remove(owner.player, "carol"));
        assertFalse(t.core.trust().trusts(owner.id, carol));
    }

    @Test
    void trustedListHasAMaximum() throws Exception {
        config("max-entries: 100", "max-entries: 1");
        assertTrue(t.core.trustEdits().add(owner.player, "Alice"));
        assertFalse(t.core.trustEdits().add(owner.player, "Bob"));
        assertEquals(1, t.core.trust().of(owner.id).size());
    }

    @Test
    void permissionsGiveTheTrustedListItsOwnSize() throws Exception {
        config("max-entries: 100", "max-entries: 1");
        owner.with("ironroost.arsenal.trust.limit.vip");
        assertEquals(1, t.core.trustEdits().max(owner.player), "no tiers in the file: the permission means nothing");
        config("  tiers: {}", "  tiers: {VIP: 2, mvp: 3, staff: -1}");
        assertEquals(1, t.core.trustEdits().max(alice.player), "without a tier's permission");
        assertEquals(2, t.core.trustEdits().max(owner.player));
        assertEquals(Boolean.FALSE, t.platform.declaredPermissions.get("ironroost.arsenal.trust.limit.staff"));
        owner.with("ironroost.arsenal.trust.limit.mvp");
        assertEquals(3, t.core.trustEdits().max(owner.player), "the highest");
        owner.with("ironroost.arsenal.trust.limit.staff");
        assertEquals(-1, t.core.trustEdits().max(owner.player));
        assertTrue(t.core.trustEdits().add(owner.player, "Alice"));
        assertTrue(t.core.trustEdits().add(owner.player, "Bob"));
        t.core.trustEdits().show(owner.player);
        assertTrue(owner.lastMessage().contains("2/∞"), owner.lastMessage());
    }

    @Test
    void aTrustedListOverItsSizeStaysButTakesNobodyMore() throws Exception {
        config("  tiers: {}", "  tiers: {vip: 2}");
        config("max-entries: 100", "max-entries: 0");
        owner.with("ironroost.arsenal.trust.limit.vip");
        assertTrue(t.core.trustEdits().add(owner.player, "Alice"));
        assertTrue(t.core.trustEdits().add(owner.player, "Bob"));
        owner.permissions.remove("ironroost.arsenal.trust.limit.vip");
        assertFalse(t.core.trustEdits().add(owner.player, "Nobody"));
        t.core.trustEdits().remove(owner.player, "Bob");
        assertFalse(t.core.trustEdits().add(owner.player, "Bob"));
        assertEquals(1, t.core.trust().of(owner.id).size());
        assertTrue(t.core.trust().trusts(owner.id, alice.id));
    }

    @Test
    void switchedOffNobodyIsTrustedAndTheListStays() throws Exception {
        t.core.trust().add(owner.id, alice.id, "Alice");
        config("trusted:\n  # false = nobody is trusted, and the lists can't be seen or changed (they stay saved)\n  enabled: true",
                "trusted:\n  enabled: false");
        assertFalse(t.core.trust().trusts(owner.id, alice.id));
        assertTrue(targets().contains(alice.player));
        assertFalse(t.core.trustEdits().add(owner.player, "Bob"));
        assertEquals(1, t.core.trust().of(owner.id).size());
    }

    @Test
    void onlyTheOwnerSeesTheTrustedButtonOfATurret() throws Exception {
        t.core.trust().add(owner.id, alice.id, "Alice");
        config("can-open-menu: false", "can-open-menu: true");
        t.core.menus().open(alice.player, turret, "main");
        assertNull(t.platform.openMenus.get(alice.player).at(16));
        t.core.menus().open(owner.player, turret, "main");
        assertNotNull(t.platform.openMenus.get(owner.player).at(16));
    }

    @Test
    void trustedPlayersCanBeAllowedToOpenTheMenu() throws Exception {
        t.core.trust().add(turret.owner(), alice.id, "Alice");
        assertFalse(t.core.service().mayManage(alice.player, turret));
        config("can-open-menu: false", "can-open-menu: true");
        assertTrue(t.core.service().mayManage(alice.player, turret));
    }

    // ------------------------------------------------------------------ owner offline

    @Test
    void ownerOfflineStopsFiringAfterTheGraceTime() throws Exception {
        assertTrue(canFire(turret));
        config("stop-firing: false", "stop-firing: true");
        config("grace-seconds: 0", "grace-seconds: 10");
        t.platform.players.remove(owner.id);
        rules.ownerLeft(owner.id);
        assertTrue(canFire(turret), "still within the grace time");
        t.platform.now += 11_000;
        assertFalse(canFire(turret));
        t.platform.players.put(owner.id, owner.player);
        rules.ownerJoined(owner.id);
        assertTrue(canFire(turret));
    }

    @Test
    void ownerOfflineIsOffByDefault() {
        t.platform.players.remove(owner.id);
        assertTrue(canFire(turret));
    }

    // ------------------------------------------------------------------ Towny

    @Test
    void withoutTownyTheTownRulesDoNothing() {
        assertFalse(t.platform.towns().active());
        assertNull(deny(alice, TestCore.pos(100, 64, 100)));
        assertSame(TownBridge.NONE, t.platform.towns());
    }

    @Test
    void townyPlacementModes() throws Exception {
        t.platform.townyInstalled = true;
        var towns = t.platform.towns;
        BlockPos inMine = TestCore.pos(100, 64, 100), inOther = TestCore.pos(200, 64, 200), wild = TestCore.pos(300, 64, 300);
        towns.townAt.put(inMine, "sun");
        towns.townAt.put(inOther, "moon");
        towns.townOf.put(alice.id, "sun");
        assertNull(deny(alice, inMine));
        assertEquals("place.towny-own-town", deny(alice, inOther));
        assertEquals("place.towny-own-town", deny(alice, wild));
        config("placement: OWN_TOWN", "placement: OWN_TOWN_OR_WILDERNESS");
        assertNull(deny(alice, wild));
        assertEquals("place.towny-other-town", deny(alice, inOther));
        config("placement: OWN_TOWN_OR_WILDERNESS", "placement: ANY_TOWN");
        assertNull(deny(alice, inOther));
        assertEquals("place.towny-any-town", deny(alice, wild));
        config("placement: ANY_TOWN", "placement: ANYWHERE");
        assertNull(deny(alice, wild));
        alice.with(RuleBook.PERM_BYPASS_TOWNY);
        config("placement: ANYWHERE", "placement: OWN_TOWN");
        assertNull(deny(alice, wild), "bypass permission");
    }

    @Test
    void townyPlotOwnerRule() throws Exception {
        t.platform.townyInstalled = true;
        var towns = t.platform.towns;
        BlockPos plot = TestCore.pos(100, 64, 100);
        towns.townAt.put(plot, "sun");
        towns.townOf.put(alice.id, "sun");
        towns.plotOwner.put(plot, bob.id);
        assertNull(deny(alice, plot));
        config("require-own-plot: false", "require-own-plot: true");
        assertEquals("place.towny-plot", deny(alice, plot));
    }

    @Test
    void townyNeverShootsTownmatesOrAllies() throws Exception {
        t.platform.townyInstalled = true;
        var towns = t.platform.towns;
        towns.townOf.put(owner.id, "sun");
        towns.townOf.put(alice.id, "sun");
        towns.townOf.put(bob.id, "moon");
        assertFalse(targets().contains(alice.player));
        assertTrue(targets().contains(bob.player));
        towns.relate("sun", "moon", TownBridge.Relation.ALLY);
        assertFalse(targets().contains(bob.player));
        config("protect-allies: true", "protect-allies: false");
        assertTrue(targets().contains(bob.player));
        towns.relate("sun", "moon", TownBridge.Relation.SAME_NATION);
        assertFalse(targets().contains(bob.player));
        towns.active = false;
        assertTrue(targets().contains(alice.player), "Towny not working: no town rules");
    }

    @Test
    void townyBridgeFindsNothingWhenTownyIsMissing() {
        // there is no server in tests, so looking Towny up must quietly give the empty bridge
        assertSame(TownBridge.NONE, tw.sunlittown.turrets.platform.TownyBridge.find(java.util.logging.Logger.getLogger("t")));
    }

    // ------------------------------------------------------------------ worlds

    @Test
    void blacklistedWorldsRefuseTurretsAndStopOldOnes() throws Exception {
        config("  list: []", "  list: [world]");
        assertEquals("place.blocked-world", deny(alice, TestCore.pos(100, 64, 100)));
        assertFalse(canFire(turret));
        config("stop-existing-turrets: true", "stop-existing-turrets: false");
        assertTrue(canFire(turret));
        alice.with(RuleBook.PERM_BYPASS_WORLD);
        assertNull(deny(alice, TestCore.pos(100, 64, 100)));
    }

    @Test
    void whitelistOnlyAllowsListedWorlds() throws Exception {
        config("mode: BLACKLIST", "mode: WHITELIST");
        config("  list: []", "  list: [world_nether]");
        assertEquals("place.blocked-world", deny(alice, TestCore.pos(100, 64, 100)));
        assertNull(deny(alice, new BlockPos("world_nether", 100, 64, 100)));
    }

    // ------------------------------------------------------------------ limits

    @Test
    void playersHaveALimitThatPermissionsRaise() throws Exception {
        config("default: 10", "default: 2");
        t.place(alice, TestCore.pos(100, 64, 100));
        assertNull(deny(alice, TestCore.pos(200, 64, 200)));
        t.place(alice, TestCore.pos(200, 64, 200));
        assertEquals("place.limit", deny(alice, TestCore.pos(300, 64, 300)));
        alice.with("ironroost.arsenal.turret.limit.vip");
        assertEquals(20, rules.limitOf(alice.player));
        assertNull(deny(alice, TestCore.pos(300, 64, 300)));
        alice.with("ironroost.arsenal.turret.limit.unlimited");
        assertEquals(-1, rules.limitOf(alice.player));
    }

    @Test
    void typeAndChunkLimits() throws Exception {
        typeFile("max-per-player: -1", "max-per-player: 1");
        t.place(alice, TestCore.pos(100, 64, 100));
        assertEquals("place.limit-type", deny(alice, TestCore.pos(200, 64, 200)));
        typeFile("max-per-player: 1", "max-per-player: -1");
        config("max-per-chunk: -1", "max-per-chunk: 1");
        assertEquals("place.limit-chunk", deny(bob, TestCore.pos(110, 64, 110)), "same 16x16 chunk as Alice's");
        assertNull(deny(bob, TestCore.pos(140, 64, 140)));
    }

    @Test
    void permissionsGiveATypeItsOwnLimit() throws Exception {
        t.place(alice, TestCore.pos(100, 64, 100));
        alice.with("ironroost.arsenal.turret.limit.vip");
        assertNull(deny(alice, TestCore.pos(200, 64, 200)), "no tiers in the type file");
        typeFile("max-per-player: -1", "max-per-player: 1");
        assertEquals("place.limit-type", deny(alice, TestCore.pos(200, 64, 200)));
        typeFile("tiers: {}", "tiers: {vip: 2, mvp: 3, staff: -1}");
        assertNull(deny(alice, TestCore.pos(200, 64, 200)));
        alice.permissions.remove("ironroost.arsenal.turret.limit.vip");
        assertEquals("place.limit-type", deny(alice, TestCore.pos(200, 64, 200)), "without the permission");
        assertEquals(Boolean.FALSE, t.platform.declaredPermissions.get("ironroost.arsenal.turret.limit.staff"));
        alice.with("ironroost.arsenal.turret.limit.vip", "ironroost.arsenal.turret.limit.mvp");
        t.place(alice, TestCore.pos(200, 64, 200));
        assertNull(deny(alice, TestCore.pos(300, 64, 300)), "the highest");
        t.place(alice, TestCore.pos(300, 64, 300));
        var no = t.core.service().checkPlace(alice.player, t.burst(), TestCore.pos(400, 64, 400));
        assertEquals("place.limit-type", no.langKey());
        assertEquals(3, no.placeholders()[1], "the message shows the player's own number");
        alice.with("ironroost.arsenal.turret.limit.staff");
        assertNull(deny(alice, TestCore.pos(400, 64, 400)));
        config("default: 10", "default: 1");
        alice.permissions.remove("ironroost.arsenal.turret.limit.vip");
        config("vip: 20", "vip: 1");
        alice.permissions.remove("ironroost.arsenal.turret.limit.mvp");
        assertEquals("place.limit", deny(alice, TestCore.pos(400, 64, 400)), "the overall limit still counts");
    }

    @Test
    void aTierNameWithOtherSignsIsReported() throws Exception {
        t.edit("config.yml", "  tiers: {}", "  tiers: {\"v p\": 2}");
        Path p = dir.resolve("turrets").resolve("burst.yml");
        Files.writeString(p, Files.readString(p).replace("tiers: {}", "tiers: {\"v p\": 2}"));
        List<String> problems = t.core.reload();
        assertTrue(problems.stream().anyMatch(x -> x.startsWith("config.yml trusted.tiers.v p:")), problems.toString());
        assertTrue(problems.stream().anyMatch(x -> x.startsWith("turrets/burst placement.tiers.v p:")), problems.toString());
    }

    // ------------------------------------------------------------------ spacing

    @Test
    void turretsMustKeepTheirDistance() throws Exception {
        assertEquals("place.too-close", deny(alice, TestCore.pos(2, 64, 0)));
        assertNull(deny(alice, TestCore.pos(3, 64, 0)));
        config("only-same-owner: false", "only-same-owner: true");
        assertNull(deny(alice, TestCore.pos(2, 64, 0)), "Alice may be near someone else's turret");
        assertEquals("place.too-close", deny(owner, TestCore.pos(2, 64, 0)));
        owner.with(RuleBook.PERM_BYPASS_SPACING);
        assertNull(deny(owner, TestCore.pos(2, 64, 0)));
    }

    // ------------------------------------------------------------------ area around a turret

    @Test
    void othersCantBuildOrDigRightNextToATurret() {
        BlockPos beside = TestCore.pos(1, 64, 0), under = TestCore.pos(0, 63, 0), away = TestCore.pos(2, 64, 0);
        assertSame(turret, rules.protectingFrom(alice.player, beside, true));
        assertSame(turret, rules.protectingFrom(alice.player, under, false));
        assertNull(rules.protectingFrom(alice.player, away, true));
        assertNull(rules.protectingFrom(owner.player, beside, true), "the owner may");
        t.core.trust().add(turret.owner(), alice.id, "Alice");
        assertNull(rules.protectingFrom(alice.player, beside, false), "trusted players may");
        bob.with(RuleBook.PERM_BYPASS_AREA);
        assertNull(rules.protectingFrom(bob.player, beside, true));
        assertTrue(rules.terrainProtected(under));
        assertFalse(rules.terrainProtected(turret.pos()), "the turret block itself has its own rules");
    }

    @Test
    void listenerCancelsBreakingAndExplosionsNearATurret() {
        RuleListener l = new RuleListener(t.core);
        Block under = Mocks.block(TestCore.pos(0, 63, 0), Material.STONE);
        BlockBreakEvent br = mock(BlockBreakEvent.class);
        when(br.getBlock()).thenReturn(under);
        when(br.getPlayer()).thenReturn(alice.player);
        l.onBreak(br);
        verify(br).setCancelled(true);
        assertFalse(alice.messages.isEmpty());

        Block far = Mocks.block(TestCore.pos(9, 64, 9), Material.STONE);
        BlockBreakEvent ok = mock(BlockBreakEvent.class);
        when(ok.getBlock()).thenReturn(far);
        when(ok.getPlayer()).thenReturn(alice.player);
        l.onBreak(ok);
        verify(ok, never()).setCancelled(true);

        Block beside = Mocks.block(TestCore.pos(1, 64, 0), Material.DIRT);
        ItemStack dirt = mock(ItemStack.class);
        BlockPlaceEvent pl = mock(BlockPlaceEvent.class);
        when(pl.getBlockPlaced()).thenReturn(beside);
        when(pl.getPlayer()).thenReturn(bob.player);
        when(pl.getItemInHand()).thenReturn(dirt);
        l.onPlace(pl);
        verify(pl).setCancelled(true);

        EntityExplodeEvent ex = mock(EntityExplodeEvent.class);
        List<Block> blocks = new ArrayList<>(List.of(under, far));
        when(ex.blockList()).thenReturn(blocks);
        l.onEntityExplode(ex);
        assertEquals(List.of(far), blocks);
    }

    @Test
    void listenerRecordsHitsBetweenPlayers() {
        RuleListener l = new RuleListener(t.core);
        rules.setPeacekeeping(turret, true);
        var ev = mock(org.bukkit.event.entity.EntityDamageByEntityEvent.class);
        when(ev.getDamager()).thenReturn(alice.player);
        when(ev.getEntity()).thenReturn(bob.player);
        var src = mock(org.bukkit.damage.DamageSource.class);
        when(src.getCausingEntity()).thenReturn(alice.player);
        when(ev.getDamageSource()).thenReturn(src);
        l.onHit(ev);
        assertTrue(targets().contains(alice.player));
    }

    @Test
    void bundledRuleSettingsLoadWithoutProblems() {
        RulesConfig c = rules.config();
        assertTrue(c.peacekeeping().enabled());
        assertFalse(c.peacekeeping().defaultOn());
        assertEquals(30, c.peacekeeping().aggressionSeconds());
        assertEquals(java.util.Set.of("FLINT_AND_STEEL", "TNT", "LAVA_BUCKET", "FIRE_CHARGE", "END_CRYSTAL", "RESPAWN_ANCHOR"),
                java.util.Set.copyOf(c.peacekeeping().items()));
        assertEquals(10, c.limits().defaultMax());
        assertEquals(3, c.spacing().minDistance());
        assertFalse(c.ownerOffline().stopFiring());
        assertEquals(RulesConfig.TownPlacement.OWN_TOWN, c.towny().placement());
    }

    @Test
    void badRuleSettingsAreReportedNotFatal() throws Exception {
        String s = Files.readString(dir.resolve("config.yml"));
        Files.writeString(dir.resolve("config.yml"), s.replace("aggression-seconds: 30", "aggression-seconds: -5")
                .replace("placement: OWN_TOWN", "placement: SOMEWHERE"));
        List<String> problems = t.core.reload();
        assertEquals(2, problems.size(), problems.toString());
        assertEquals(1, rules.config().peacekeeping().aggressionSeconds(), "out-of-range numbers are pulled back in");
    }

    // ------------------------------------------------------------------ peacekeeping through every path

    @Test
    void peacekeepingCantBeGotRoundByAimingByHand() {
        rules.setPeacekeeping(turret, true);
        var ticker = t.core.ticker();
        assertEquals("peacekeeping", ticker.aim(turret, alice.player).reason(), "a calm player can't be picked by hand");
        rules.recordAttack(alice.player, bob.player);
        assertTrue(ticker.aim(turret, alice.player).allowed(), "she started a fight");
        ticker.run();
        assertEquals(1, t.platform.hits.stream().filter(h -> h.target() == alice.player).count());

        // a region plugin that can't be asked: players are left alone, the lock ends
        t.platform.regions.installed = true;
        t.platform.regions.failing = true;
        ticker.runTicks(40);
        assertEquals(1, t.platform.hits.stream().filter(h -> h.target() == alice.player).count(), "region query failed");
        assertFalse(ticker.aim(turret, alice.player).allowed());
        t.platform.regions.failing = false;
        assertTrue(ticker.aim(turret, alice.player).allowed());

        // the anger runs out, or she is pardoned: the hand-picked lock ends too
        t.platform.now += 31_000;
        ticker.runTicks(40);
        assertEquals(1, t.platform.hits.stream().filter(h -> h.target() == alice.player).count(),
                "no shot once she calmed down");
        assertFalse(ticker.aimedByHand(turret) && ticker.runtime(turret).lock().manual() != null, "the lock ended");
        assertEquals("peacekeeping", ticker.aim(turret, alice.player).reason());
        rules.recordAttack(alice.player, bob.player);
        assertTrue(ticker.aim(turret, alice.player).allowed());
        rules.tracker().clear(alice.id);
        assertFalse(ticker.aim(turret, alice.player).allowed(), "pardoned");
    }

    @Test
    void townRelationsChangingEndPeacekeepingFightsToo() {
        rules.setPeacekeeping(turret, true);
        rules.recordAttack(alice.player, bob.player);
        assertTrue(targets().contains(alice.player));
        t.platform.townyInstalled = true;
        t.platform.towns.townOf.put(owner.id, "sun");
        t.platform.towns.townOf.put(alice.id, "sun");
        assertFalse(targets().contains(alice.player), "she joined the owner's town: protected, angry or not");
    }

    @Test
    void aRequiredProtectionPluginThatIsMissingSparesPlayersButNotMobs() throws Exception {
        org.bukkit.entity.Zombie z = Mocks.mob(org.bukkit.entity.Zombie.class, org.bukkit.entity.EntityType.ZOMBIE, 3, 64, 0, 20);
        t.platform.entities.add(z);
        assertTrue(targets().contains(alice.player));
        int warnings = t.platform.warnings.size();
        config("  required-plugins: []", "  required-plugins: [WorldGuard]");
        assertTrue(t.platform.warnings.size() > warnings, "the console is told at once");
        assertFalse(targets().contains(alice.player));
        assertTrue(targets().contains(z), "mobs are still shot");
        assertEquals(List.of("worldguard"), t.core.protection().missingRequired());
        t.platform.regions.installed = true;
        assertTrue(targets().contains(alice.player), "WorldGuard is there now");
    }

    @Test
    void theLimitPerTypeIsOffWithTheOtherLimits() throws Exception {
        typeFile("max-per-player: -1", "max-per-player: 1");
        assertEquals("place.limit-type", deny(owner, TestCore.pos(300, 64, 300)));
        config("limits:\n  enabled: true", "limits:\n  enabled: false");
        assertNull(deny(owner, TestCore.pos(300, 64, 300)));
    }

    @Test
    void anOpenMenuDoesntGetAroundALockedPeacekeepingSwitch() throws Exception {
        t.core.menus().open(owner.player, turret, "main");
        var v = t.platform.openMenus.get(owner.player);
        boolean before = rules.isPeacekeeping(turret);
        config("player-can-toggle: true", "player-can-toggle: false");
        v.at(34).click(new tw.sunlittown.turrets.menu.MenuClick(owner.player, v, 34, false, false));
        assertEquals(before, rules.isPeacekeeping(turret));
    }
}
