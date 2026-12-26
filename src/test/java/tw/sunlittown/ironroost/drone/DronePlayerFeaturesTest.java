package tw.sunlittown.ironroost.drone;

import tw.sunlittown.turrets.testkit.LegacyAmmo;
import net.kyori.adventure.text.Component;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Zombie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.command.CommandAliases;
import tw.sunlittown.ironroost.command.IronroostCommand;
import tw.sunlittown.ironroost.api.event.DroneBuyEvent;
import tw.sunlittown.ironroost.api.event.DroneDataLoadedEvent;
import tw.sunlittown.ironroost.api.event.UnitFireEvent;
import tw.sunlittown.ironroost.api.event.UnitHitEvent;
import tw.sunlittown.ironroost.api.event.UnitKillEvent;
import tw.sunlittown.ironroost.api.event.UnitUpgradeEvent;
import tw.sunlittown.ironroost.combat.DamageOutcome;
import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.ironroost.weapon.ResolvedStats;
import tw.sunlittown.turrets.command.TurretCommand;
import tw.sunlittown.turrets.menu.MenuView;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * The players' side of drones: levels, buying, upgrading, repairing, the prices of
 * actions, permission groups, the swap-hands key, warnings, kills, peacekeeping, moving a parked drone, the server's
 * limit, admin changes for offline players, and the events other plugins hear. Money goes through the fake Vault
 * economy; "without Vault" is the same economy switched off.
 */
class DronePlayerFeaturesTest {

    @TempDir
    Path dir;

    @BeforeEach
    void legacyAmmo() {
        LegacyAmmo.install(dir);
    }

    private static String last(Mocks.TestPlayer p) {
        return String.valueOf(p.lastMessage());
    }

    // ------------------------------------------------------------------ levels

    @Test
    void eachLevelStartsFromTheOneBelowAndHasItsPrice() {
        DroneWorld w = new DroneWorld(dir);
        var catalog = w.core.catalog();
        assertEquals(3, w.drones().type("machine_gun").def().maxLevel("default"));
        ResolvedStats mg2 = catalog.stats(UnitKind.DRONE, "machine_gun", "default", 2);
        assertEquals(14, mg2.range());
        assertEquals(320, mg2.maxAmmo(0));
        assertEquals(60, mg2.health(0));
        assertEquals(5, mg2.values().damage());
        assertEquals(4, mg2.cooldownTicks(), "the weapon's");
        ResolvedStats mortar3 = catalog.stats(UnitKind.DRONE, "mortar", "default", 3);
        assertEquals(6, mortar3.values().extra().get("splash-radius"), "a level may set a number of its weapon's section");
        DronePrices prices = w.drones().prices(w.drones().type("mortar"));
        assertTrue(prices.shopEnabled());
        assertEquals(1, prices.shop().size());
        assertEquals(900, ((tw.sunlittown.turrets.upgrade.MoneyCost) prices.level("default", tw.sunlittown.ironroost.weapon.UpgradeTrack.LEVEL, 3).cost().getFirst()).amount());
        assertTrue(w.core.turrets().problems().stream().noneMatch(p -> p.contains("drones/")), w.core.turrets().problems().toString());
    }

    @Test
    void eachLevelWearsItsOwnHead() {
        DroneWorld w = new DroneWorld(dir);
        DroneType mg = w.drones().type("machine_gun");
        assertNotEquals(mg.look("default", 1).headTexture(), mg.look("default", 2).headTexture());
        assertEquals(mg.look("default", 2), mg.look("default", 9), "past the top level: the top level's looks");
        assertEquals(mg.look("default", 1), mg.look("vip", 1), "a group the type doesn't have uses default");
    }

    // ------------------------------------------------------------------ buying

    @Test
    void buyingPaysTheShopPriceAndUnlocksTheType() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Buyer");
        w.platform.wallet.set(p.player, 250);
        DronesCore.Answer a = w.drones().buy(p.player, "machine_gun");
        assertTrue(a.ok(), a.key());
        assertEquals(100, w.platform.wallet.balance(p.player));
        Drone d = w.drones().player(p.id).drone("machine_gun");
        assertTrue(d.unlocked());
        assertEquals(1, d.level());
        assertEquals("shop.cant-afford", w.drones().buy(p.player, "machine_gun").key());
        assertEquals(100, w.platform.wallet.balance(p.player), "a second one costs the same");
        assertEquals(1, w.platform.events(DroneBuyEvent.class).size());
    }

    @Test
    void buyingWithoutVaultOrWithoutEnoughMoneyChangesNothing() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Poor");
        w.platform.wallet.set(p.player, 50);
        assertEquals("shop.cant-afford", w.drones().buy(p.player, "laser").key());
        w.edit("config.yml", "enabled: auto", "enabled: false"); // no vouchers either
        w.platform.wallet.active = false;
        w.platform.wallet.set(p.player, 5000);
        assertEquals("shop.payment-unavailable", w.drones().buy(p.player, "laser").key(), "never free without an economy");
        assertNull(w.drones().player(p.id).drone("laser"));
        assertTrue(w.core.turrets().reload().stream().anyMatch(x -> x.contains("drone prices in money")),
                "the server owner is told at start and reload");
    }

    @Test
    void anItemPriceWorksWithoutVault() {
        DroneWorld w = new DroneWorld(dir);
        w.edit("drones/laser.yml", "  cost:\n    money: 150\n", "  cost:\n    items:\n      DIAMOND: 2\n");
        w.platform.wallet.active = false;
        Mocks.TestPlayer p = w.join("Miner");
        w.platform.putItem(p.player, 0, "DIAMOND", null, 3);
        assertTrue(w.drones().buy(p.player, "laser").ok());
        assertEquals(1, w.platform.carried(p.player, "DIAMOND", null));
    }

    @Test
    void aTypeNotSoldOrDeniedCanNotBeBoughtAndACancelledBuyTakesNothing() {
        DroneWorld w = new DroneWorld(dir);
        w.edit("drones/faf_missile.yml", "shop:\n  enabled: true", "shop:\n  enabled: false");
        Mocks.TestPlayer p = w.join("Buyer");
        w.platform.wallet.set(p.player, 1000);
        assertEquals("shop.not-sold", w.drones().buy(p.player, "faf_missile").key());
        p.denied.add("ironroost.arsenal.drone.shop.laser");
        assertEquals("shop.no-permission", w.drones().buy(p.player, "laser").key(), "denying one type wins over shop.all");
        w.platform.eventListeners.add(e -> {
            if (e instanceof DroneBuyEvent b) {
                b.setCancelled(true);
            }
        });
        assertEquals("shop.cancelled", w.drones().buy(p.player, "mortar").key());
        assertEquals(1000, w.platform.wallet.balance(p.player));
        assertNull(w.drones().player(p.id).drone("mortar"));
    }

    @Test
    void aDroneDestroyedAndLockedCanBeBoughtAgainAndKeepsItsRow() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p);
        UUID id = d.id();
        d.setUnlocked(false);
        w.platform.wallet.set(p.player, 150);
        assertTrue(w.drones().buy(p.player, "machine_gun").ok());
        assertSame(d, w.drones().player(p.id).drone("machine_gun"));
        assertEquals(id, d.id());
        assertTrue(d.unlocked());
    }

    // ------------------------------------------------------------------ upgrading

    @Test
    void upgradingPaysTheNextLevelAndAnOutDroneGetsItsNewLooksAndHealth() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p);
        ActiveDrone before = w.summon(p);
        d.setDamageTaken(10);
        w.platform.wallet.set(p.player, 1200);
        DronesCore.Answer a = w.drones().upgrade(p.player, null);
        assertTrue(a.ok(), a.key());
        assertEquals(2, d.level());
        assertEquals(500, w.platform.wallet.balance(p.player));
        PlayerDrones s = w.drones().player(p.id);
        assertEquals(60, w.drones().maxHealth(s, d));
        assertEquals(50, d.health(60), "damage taken stays: the new maximum adds health");
        ActiveDrone after = w.drones().activeOf(p.player);
        assertNotSame(before, after, "a new body with the level's head");
        assertEquals(w.drones().type("machine_gun").look("default", 2).headTexture(),
                w.platform.bodies.spawned.getLast().look.headTexture());
        w.platform.wallet.set(p.player, 900);
        assertTrue(w.drones().upgrade(p.player, null).ok());
        assertEquals("upgrade.max-level", w.drones().upgrade(p.player, null).key());
        UnitUpgradeEvent e = w.platform.events(UnitUpgradeEvent.class).getFirst();
        assertEquals(2, e.toLevel());
        assertEquals(d.id(), e.unit().unitId());
    }

    @Test
    void upgradeRefusalsTakeNothing() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p, "laser");
        w.platform.wallet.set(p.player, 500);
        assertEquals("upgrade.cant-afford", w.drones().upgrade(p.player, "laser").key());
        w.platform.wallet.active = false;
        assertEquals("upgrade.payment-unavailable", w.drones().upgrade(p.player, "laser").key());
        w.platform.wallet.active = true;
        w.platform.wallet.set(p.player, 5000);
        p.denied.add("ironroost.arsenal.drone.upgrade");
        assertEquals("upgrade.no-permission", w.drones().upgrade(p.player, "laser").key());
        p.denied.clear();
        w.edit("drones/laser.yml", "      2:\n        range: 14", "      2:\n        permission: \"vip.laser\"\n        range: 14");
        assertEquals("upgrade.level-permission", w.drones().upgrade(p.player, "laser").key());
        p.with("vip.laser");
        w.platform.eventListeners.add(e -> {
            if (e instanceof UnitUpgradeEvent u) {
                u.setCancelled(true);
            }
        });
        assertEquals("upgrade.cancelled", w.drones().upgrade(p.player, "laser").key());
        assertEquals(1, d.level());
        assertEquals(5000, w.platform.wallet.balance(p.player));
    }

    @Test
    void upgradingForFreeNeedsThePermission() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot").with("ironroost.arsenal.drone.upgrade.free");
        Drone d = w.unlock(p, "shield_generator");
        w.platform.wallet.active = false;
        assertTrue(w.drones().upgrade(p.player, "shield_generator").ok());
        assertTrue(w.drones().upgrade(p.player, "shield_generator").ok());
        assertEquals(3, d.level());
    }

    @Test
    void aLevelSetsItsOwnRegen() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p, "laser");
        PlayerDrones s = w.drones().player(p.id);
        w.drones().setLevel(s, d, 3);
        w.summon(p, "laser");
        d.setDamageTaken(10);
        w.ticks(20 * 11 + 25); // level 3: 4 health every 10 seconds
        assertEquals(6, d.damageTaken(), 0.001);
    }

    // ------------------------------------------------------------------ repairing

    @Test
    void repairIsOffByDefaultAndCostsMoneyPerHealthWhenOn() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p);
        d.setDamageTaken(20);
        assertEquals("repair.disabled", w.drones().repair(p.player, null).key());
        w.edit("config.yml", "  repair:\n    enabled: false\n    # Price per health point (0 = free); money needs",
                "  repair:\n    enabled: true\n    # Price per health point (0 = free); money needs");
        w.platform.wallet.set(p.player, 1000);
        assertTrue(w.drones().repair(p.player, null).ok());
        assertEquals(800, w.platform.wallet.balance(p.player), "10 per health");
        assertEquals(0, d.damageTaken());
        assertEquals("repair.full", w.drones().repair(p.player, null).key());
    }

    @Test
    void aRepairWaitsAfterAHitAndPaysForWhatTheMoneyCovers() {
        DroneWorld w = new DroneWorld(dir);
        w.edit("config.yml", "  repair:\n    enabled: false\n    # Price per health point (0 = free); money needs",
                "  repair:\n    enabled: true\n    # Price per health point (0 = free); money needs");
        Mocks.TestPlayer p = w.join("Pilot");
        Mocks.TestPlayer enemy = w.join("Enemy");
        Drone d = w.unlock(p);
        ActiveDrone a = w.summon(p);
        assertTrue(w.drones().hits().bodyHit(new DroneBodies.Tag(d.id(), a.generation(), p.id), enemy.player, 1));
        w.platform.wallet.set(p.player, 1000);
        assertEquals("repair.recently-hit", w.drones().repair(p.player, null).key());
        w.platform.now += 11_000;
        d.setDamageTaken(30);
        w.platform.wallet.set(p.player, 125);
        DronesCore.Answer r = w.drones().repair(p.player, null);
        assertEquals("repair.done-partial", r.key());
        assertEquals(18, d.damageTaken(), 0.001, "12 points for 120");
        assertEquals(5, w.platform.wallet.balance(p.player));
    }

    // ------------------------------------------------------------------ actions that cost something

    @Test
    void parkingCostsWhatTheTypeAsksAndFollowingAgainIsFree() {
        DroneWorld w = new DroneWorld(dir);
        w.edit("drones/machine_gun.yml", "\nshop:\n",
                "\ncosts:\n  park:\n    money: 35\nshop:\n");
        Mocks.TestPlayer p = w.join("Pilot");
        w.unlock(p);
        ActiveDrone a = w.summon(p);
        w.platform.wallet.set(p.player, 30);
        assertEquals("cost.cant-afford", w.drones().park(p.player).key());
        assertEquals(ActiveDrone.Mode.FOLLOW, a.mode());
        w.platform.wallet.set(p.player, 45);
        assertEquals("parked", w.drones().park(p.player).key());
        assertEquals(10, w.platform.wallet.balance(p.player));
        assertEquals("unparked", w.drones().park(p.player).key());
        assertEquals(10, w.platform.wallet.balance(p.player));
        p.with("ironroost.arsenal.drone.costs.free");
        assertEquals("parked", w.drones().park(p.player).key());
        assertEquals(10, w.platform.wallet.balance(p.player));
    }

    @Test
    void anUnknownActionInCostsIsReported() {
        DroneWorld w = new DroneWorld(dir);
        List<String> problems = w.edit("drones/laser.yml", "\nshop:\n", "\ncosts:\n  dance:\n    money: 35\nshop:\n");
        assertTrue(problems.stream().anyMatch(x -> x.contains("costs.dance")), problems.toString());
    }

    // ------------------------------------------------------------------ groups

    @Test
    void aPermissionGroupGivesThatGroupsNumbersAndAnAdminSetGroupIsKept() {
        DroneWorld w = new DroneWorld(dir);
        w.edit("config.yml", "  permission-groups: []", "  permission-groups: [vip]");
        w.edit("drones/machine_gun.yml", "groups:\n  default:\n", "groups:\n  vip:\n    levels:\n      1:\n        range: 20\n  default:\n");
        Mocks.TestPlayer p = w.join("Vip");
        Drone d = w.unlock(p);
        PlayerDrones s = w.drones().player(p.id);
        assertEquals(12, w.drones().stats(s, d).range());
        p.with("ironroost.arsenal.drone.group.vip");
        w.ticks(21);
        assertEquals("vip", s.group());
        assertEquals(20, w.drones().stats(s, d).range());
        assertEquals("default", s.savedGroup(), "a permission group is never saved");
        assertEquals(1, w.drones().type("machine_gun").def().maxLevel("vip"));
        // a type without the group uses its default group
        Drone laser = w.unlock(p, "laser");
        assertEquals(12, w.drones().stats(s, laser).range());
    }

    @Test
    void aBadGroupNameOrWarningIsReported() {
        DroneWorld w = new DroneWorld(dir);
        List<String> problems = w.edit("config.yml", "  permission-groups: []", "  permission-groups: [\"VIP Gold\"]");
        assertTrue(problems.stream().anyMatch(x -> x.contains("drones.permission-groups")), problems.toString());
        problems = w.edit("config.yml", "    low-health: [60, 30, 20, 10]", "    low-health: [60, 130]");
        assertTrue(problems.stream().anyMatch(x -> x.contains("warnings.low-health")), problems.toString());
        assertEquals(List.of(60), w.drones().settings().players().healthWarnings());
    }

    // ------------------------------------------------------------------ the swap-hands key

    @Test
    void theKeyBringsOutTheLastDroneAndPutsItAway() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        w.unlock(p);
        assertNull(w.drones().hotkey(p.player), "off by default: the key swaps items as usual");
        hotkeyOn(w);
        assertEquals("summoned", w.drones().hotkey(p.player).key(), "the only drone");
        assertEquals("deactivated", w.drones().hotkey(p.player).key());
        w.unlock(p, "laser");
        assertEquals("summoned", w.drones().hotkey(p.player).key(), "the one used last");
        assertEquals("machine_gun", w.drones().activeOf(p.player).drone().typeId());
        w.drones().hotkey(p.player);
        w.drones().player(p.id).drone("machine_gun").setUnlocked(false);
        assertEquals("summoned", w.drones().hotkey(p.player).key());
        assertEquals("laser", w.drones().activeOf(p.player).drone().typeId());
    }

    private static void hotkeyOn(DroneWorld w) {
        w.edit("config.yml", "  hotkey:\n    enabled: false", "  hotkey:\n    enabled: true");
    }

    @Test
    void aPlayerWithNoDroneKeepsTheKeysUsualUse() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Nobody");
        hotkeyOn(w);
        assertNull(w.drones().hotkey(p.player));
        w.unlock(p);
        w.unlock(p, "laser");
        w.drones().player(p.id).drone("laser"); // two drones and none used yet
        assertEquals("hotkey.choose", w.drones().hotkey(p.player).key());
    }

    // ------------------------------------------------------------------ warnings

    @Test
    void lowHealthAndLowAmmoAreToldOnceEachUntilTheDroneIsAboveAgain() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p);
        w.give(d, "light", 5); // 160 rounds, full
        w.summon(p);
        w.ticks(21);
        int before = p.messages.size();
        d.setDamageTaken(20); // 50%
        w.ticks(21);
        assertTrue(p.messages.stream().skip(before).anyMatch(m -> m.contains("50%")), p.messages.toString());
        int now = p.messages.size();
        w.ticks(40);
        assertEquals(now, p.messages.size(), "told once");
        d.setDamageTaken(0);
        w.ticks(21);
        d.setDamageTaken(20);
        w.ticks(21);
        assertTrue(p.messages.size() > now, "again after it was above");
        d.ammo().load(List.of());
        int beforeAmmo = p.messages.size();
        w.ticks(21);
        String ammoMsg = tw.sunlittown.turrets.config.Lang.plain(w.core.turrets().lang().get("drone.out-of-ammo", "type", ""));
        assertTrue(p.messages.stream().skip(beforeAmmo).anyMatch(m -> m.contains(ammoMsg)),
                p.messages.toString());
    }

    @Test
    void thresholdIsTheLowestWarningAtOrAboveNow() {
        assertEquals(101, DroneUpkeep.threshold(List.of(60, 30, 10), 61));
        assertEquals(60, DroneUpkeep.threshold(List.of(60, 30, 10), 60));
        assertEquals(30, DroneUpkeep.threshold(List.of(60, 30, 10), 15));
        assertEquals(10, DroneUpkeep.threshold(List.of(60, 30, 10), 0));
    }

    // ------------------------------------------------------------------ hits and kills

    @Test
    void aKillIsTheDronesOnceAndOtherPluginsHearOfShotsHitsAndKills() {
        DroneWorld w = new DroneWorld(dir);
        w.edit("config.yml", "  commands:\n    # Allow type: command in on-hit of turrets/ (runs commands as the console)",
                "  commands:\n    # Allow type: command in on-hit of turrets/ (runs commands as the console)");
        w.edit("config.yml", "    enabled: false\n    # Most such commands per second", "    enabled: true\n    # Most such commands per second");
        w.edit("drones/machine_gun.yml", "id: machine_gun\n", "id: machine_gun\ncommands:\n  on-kill:\n    - \"give {owner} emerald 1\"\n");
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p);
        w.give(d, "light", 1);
        w.summon(p);
        Zombie z = w.zombie(5, 64, 0);
        w.platform.damageOutcome = e -> DamageOutcome.KILLED;
        w.platform.onDamage = () -> w.dead.add(z);
        w.ticks(30);
        assertEquals(1, w.platform.events(UnitKillEvent.class).size());
        assertEquals(z, w.platform.events(UnitKillEvent.class).getFirst().victim());
        assertFalse(w.platform.events(UnitHitEvent.class).isEmpty());
        assertFalse(w.platform.events(UnitFireEvent.class).isEmpty());
        assertTrue(w.platform.actions.commands.contains("give Pilot emerald 1"), w.platform.actions.commands.toString());
        verify(p.player, atLeastOnce()).sendActionBar(any(Component.class));
    }

    @Test
    void aCancelledHitIsNoHitAndNoKill() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p);
        w.give(d, "light", 1);
        w.summon(p);
        w.zombie(5, 64, 0);
        w.platform.damageOutcome = e -> DamageOutcome.CANCELLED;
        w.ticks(30);
        assertTrue(w.platform.events(UnitHitEvent.class).isEmpty());
        assertTrue(w.platform.events(UnitKillEvent.class).isEmpty());
    }

    // ------------------------------------------------------------------ peacekeeping

    @Test
    void aPeacekeepingDroneShootsOnlyPlayersWhoAttackedFirst() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Keeper");
        Mocks.TestPlayer other = w.join("Other").at(5, 64, 0);
        w.platform.entities.add(other.player);
        Drone d = w.unlock(p);
        assertEquals("players.first", w.drones().orders().setPlayers(p.player, null, PlayerTargets.FIRST).key());
        w.summon(p);
        w.ticks(30);
        assertEquals(0, w.droneShotsAt(other.player), "a player who attacked nobody");
        Mocks.TestPlayer victim = w.join("Victim").at(6, 64, 0);
        w.core.turrets().rules().recordAttack(other.player, victim.player);
        w.give(d, "light", 8);
        w.ticks(30);
        assertTrue(w.droneShotsAt(other.player) > 0, "they attacked first");
        assertEquals(PlayerTargets.FIRST, w.drones().orders().playerTargets(d));
        assertEquals("players.on", w.drones().orders().setTarget(p.player, null, TargetCategory.PLAYERS, true).key());
        assertEquals(PlayerTargets.ON, w.drones().orders().playerTargets(d));
        assertEquals("players.off", w.drones().orders().setTarget(p.player, null, TargetCategory.PLAYERS, false).key());
        assertEquals(PlayerTargets.OFF, w.drones().orders().playerTargets(d));
    }

    @Test
    void newDronesKeepThePeaceWhenTheServerSaysSo() {
        DroneWorld w = new DroneWorld(dir);
        w.edit("config.yml", "  peacekeeping-default: false", "  peacekeeping-default: true");
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p);
        assertEquals(PlayerTargets.OFF, w.drones().orders().playerTargets(d), "no players at all until its owner says so");
        w.edit("config.yml", "  player-can-toggle: true", "  player-can-toggle: false");
        assertEquals(PlayerTargets.FIRST, w.drones().orders().nextPlayers(p.player, d, false));
        assertEquals("peacekeeping.no-toggle", w.drones().orders().setPlayers(p.player, null, PlayerTargets.ON).key());
        assertEquals("players.first", w.drones().orders().setTarget(p.player, null, TargetCategory.PLAYERS, true).key());
        assertEquals(PlayerTargets.OFF, w.drones().orders().nextPlayers(p.player, d, false), "never all players");
        Mocks.TestPlayer admin = Mocks.admin(w.platform, "Admin");
        assertEquals(PlayerTargets.ON, w.drones().orders().nextPlayers(admin.player, d, false));
    }

    // ------------------------------------------------------------------ moving, the limit, pruning

    @Test
    void aParkedDroneCanBeBroughtToItsOwner() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        w.unlock(p);
        ActiveDrone a = w.summon(p);
        assertEquals("move.not-parked", w.drones().move(p.player).key());
        w.drones().park(p.player);
        p.at(40, 64, 40);
        assertEquals("move.moved", w.drones().move(p.player).key());
        ActiveDrone moved = w.drones().activeOf(p.player);
        assertNotSame(a, moved);
        assertEquals(ActiveDrone.Mode.PARK, moved.mode());
        assertTrue(moved.body().location().distance(p.location) < 4);
    }

    @Test
    void theServersLimitCountsEveryonesDrones() {
        DroneWorld w = new DroneWorld(dir);
        w.edit("config.yml", "  max-out: 0", "  max-out: 1");
        Mocks.TestPlayer a = w.join("A");
        Mocks.TestPlayer b = w.join("B");
        w.unlock(a);
        w.unlock(b);
        w.summon(a);
        assertEquals("server-full", w.drones().summon(b.player, "machine_gun").key());
        w.unlock(a, "laser");
        assertTrue(w.drones().summon(a.player, "laser").ok(), "switching your own drone doesn't add one");
        b.with("ironroost.arsenal.drone.bypass.limit");
        assertTrue(w.drones().summon(b.player, "machine_gun").ok());
    }

    @Test
    void pruneKeepsDronesThatAreOut() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        w.unlock(p);
        w.summon(p);
        w.drones().prune();
        assertTrue(w.drones().activeOf(p.player).body().valid());
    }

    // ------------------------------------------------------------------ admin changes, online and offline

    @Test
    void anAdminUnlocksLevelsAndGroupsAnOfflinePlayerInTheDatabase() {
        DroneWorld w = new DroneWorld(dir);
        UUID id = UUID.randomUUID();
        w.platform.known.put("away", new Platform.KnownPlayer(id, "Away"));
        java.util.List<DronesCore.Answer> answers = new java.util.ArrayList<>();
        w.drones().admin().apply("Away", new DroneAdmin.Edit(DroneAdmin.Edit.Kind.UNLOCK, "laser", null), answers::add);
        w.drones().admin().apply("Away", new DroneAdmin.Edit(DroneAdmin.Edit.Kind.SET_LEVEL, "laser", "9"), answers::add);
        w.drones().admin().apply("Away", new DroneAdmin.Edit(DroneAdmin.Edit.Kind.GROUP, null, "vip"), answers::add);
        w.drones().admin().apply("Away", new DroneAdmin.Edit(DroneAdmin.Edit.Kind.UNLOCK, "laser", null), answers::add);
        w.drones().admin().apply("Away", new DroneAdmin.Edit(DroneAdmin.Edit.Kind.LOCK, "mortar", null), answers::add);
        assertEquals(List.of("admin.unlocked-offline", "admin.level-set", "admin.group-set", "already-unlocked", "not-unlocked"),
                answers.stream().map(DronesCore.Answer::key).toList());
        // they join: everything is there
        Mocks.TestPlayer p = new Mocks.TestPlayer("Away", id);
        p.with(Mocks.DEFAULT_PERMS);
        w.rejoin(p);
        PlayerDrones s = w.drones().player(id);
        assertTrue(s.ready());
        Drone laser = s.drone("laser");
        assertTrue(laser.unlocked());
        assertEquals(3, laser.level(), "kept within its levels");
        assertEquals("vip", s.savedGroup());
    }

    @Test
    void anAdminChangeOfAnOnlinePlayerHappensInMemory() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Here");
        w.unlock(p);
        java.util.List<DronesCore.Answer> answers = new java.util.ArrayList<>();
        w.drones().admin().apply("Here", new DroneAdmin.Edit(DroneAdmin.Edit.Kind.SET_LEVEL, "machine_gun", "2"), answers::add);
        w.drones().admin().apply("Here", new DroneAdmin.Edit(DroneAdmin.Edit.Kind.GROUP, null, "mvp"), answers::add);
        w.drones().admin().apply("Nobody", new DroneAdmin.Edit(DroneAdmin.Edit.Kind.GROUP, null, "mvp"), answers::add);
        assertEquals(List.of("admin.level-set", "admin.group-set", "unknown-player"), answers.stream().map(DronesCore.Answer::key).toList());
        assertEquals(2, w.drones().player(p.id).drone("machine_gun").level());
        assertEquals("mvp", w.drones().player(p.id).group());
    }

    // ------------------------------------------------------------------ the data-loaded event

    @Test
    void otherPluginsHearWhenAPlayersDroneDataIsLoaded() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        w.unlock(p);
        w.leave(p);
        w.rejoin(p);
        List<DroneDataLoadedEvent> loaded = w.platform.events(DroneDataLoadedEvent.class);
        assertEquals(2, loaded.size());
        assertEquals(1, loaded.getLast().drones().size());
        assertEquals("machine_gun", loaded.getLast().drones().getFirst().type());
    }
    // ------------------------------------------------------------------ /drone

    private static String slashDrone(DroneWorld w, Mocks.TestPlayer p, boolean short_) {
        IronroostCommand ir = new IronroostCommand(w.core, new TurretCommand(w.core.turrets()));
        w.platform.openMenus.remove(p.player);
        if (short_) {
            ir.shortcut("drone").onCommand(p.player, mock(Command.class), "drone", new String[0]);
        } else {
            ir.onCommand(p.player, mock(Command.class), "ars", new String[] {"drone"});
        }
        MenuView v = w.platform.openMenus.get(p.player);
        return v == null ? null : v.page() + (v.context() == null ? "" : " " + v.context());
    }

    @Test
    void slashDroneOpensThePageOfTheDroneInUse() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        assertEquals("drone-shop", slashDrone(w, p, true), "no drone yet");
        Drone first = w.unlock(p, "machine_gun");
        w.unlock(p, "laser");
        assertEquals("drone machine_gun", slashDrone(w, p, true), "never used one: the first");
        w.summon(p, "laser");
        assertEquals("drone laser", slashDrone(w, p, true), "the one that is out");
        assertEquals("drone laser", slashDrone(w, p, false));
        w.drones().deactivate(p.player);
        assertEquals("drone laser", slashDrone(w, p, true), "the one used last");
        w.drones().lock(p.player, "laser");
        assertEquals("drone " + first.typeId(), slashDrone(w, p, true), "the last used is not theirs any more");
        p.denied.add(DronesCore.PERM_USE);
        assertNull(slashDrone(w, p, true));
    }

    @Test
    void slashDroneTakesTheArgumentsOfIrDroneAndTheConsoleGetsHelp() {
        DroneWorld w = new DroneWorld(dir);
        Mocks.TestPlayer p = w.join("Pilot");
        w.unlock(p, "laser");
        IronroostCommand ir = new IronroostCommand(w.core, new TurretCommand(w.core.turrets()));
        TabExecutor drone = ir.shortcut("drone");
        drone.onCommand(p.player, mock(Command.class), "drone", new String[] {"activate", "laser"});
        assertNotNull(w.drones().activeOf(p.player));
        drone.onCommand(p.player, mock(Command.class), "drone", new String[] {"menu"});
        assertEquals("drones", w.platform.openMenus.get(p.player).page());
        for (String[] args : List.of(new String[] {""}, new String[] {"activate", ""}, new String[] {"b"})) {
            String[] full = new String[args.length + 1];
            full[0] = "drone";
            System.arraycopy(args, 0, full, 1, args.length);
            assertEquals(ir.onTabComplete(p.player, mock(Command.class), "ars", full),
                    drone.onTabComplete(p.player, mock(Command.class), "drone", args));
        }
        CommandSender console = mock(ConsoleCommandSender.class);
        drone.onCommand(console, mock(Command.class), "drone", new String[0]);
        verify(console, atLeastOnce()).sendMessage(any(Component.class));

        YamlConfiguration c = new YamlConfiguration();
        c.set("enabled", true);
        c.set("drone", List.of("drone", "bd"));
        List<String> warnings = new ArrayList<>();
        assertEquals(Map.of("st", "turret", "turret", "turret", "turrets", "turret", "bd", "drone"),
                CommandAliases.plan(c, "drone"::equals, warnings), "plugin.yml's /drone is not registered twice");
        assertTrue(warnings.isEmpty(), warnings.toString());
    }

}
