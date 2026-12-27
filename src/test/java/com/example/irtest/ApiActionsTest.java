package com.example.irtest;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Cow;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Zombie;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.IronroostApiImpl;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.ironroost.PlayerListener;
import tw.sunlittown.ironroost.ammo.AmmoAccount;
import tw.sunlittown.ironroost.ammo.AmmoCatalog;
import tw.sunlittown.ironroost.api.IronroostApi;
import tw.sunlittown.ironroost.api.TargetRule;
import tw.sunlittown.ironroost.api.UnitView;
import tw.sunlittown.ironroost.api.event.DroneSummonEvent;
import tw.sunlittown.ironroost.api.event.GunHitEvent;
import tw.sunlittown.ironroost.api.event.TurretPlaceEvent;
import tw.sunlittown.ironroost.api.event.TurretPrePlaceEvent;
import tw.sunlittown.ironroost.api.event.UnitDamageEvent;
import tw.sunlittown.ironroost.api.event.UnitHitEvent;
import tw.sunlittown.ironroost.api.event.UnitKillEvent;
import tw.sunlittown.ironroost.combat.DamageOutcome;
import tw.sunlittown.ironroost.drone.Drone;
import tw.sunlittown.ironroost.gun.GunTrigger;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.turrets.listener.TurretListener;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.SplittableRandom;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Used as another plugin would: the new events, a protection provider, a target rule and the actions. */
class ApiActionsTest {

    @TempDir
    Path dir;
    FakePlatform platform;
    IronroostCore core;
    IronroostApi api;
    ExampleAddon addon;
    ArenaProtection arena;
    Plugin plugin;
    boolean enabled = true;
    Mocks.TestPlayer ann, bob;

    @BeforeEach
    void setUp() throws Exception {
        platform = new FakePlatform(dir);
        Files.createDirectories(dir.resolve("guns"));
        Files.writeString(dir.resolve("guns").resolve("aim.yml"), ApiGunTest.AIM);
        core = new IronroostCore(platform, new SplittableRandom(1));
        core.start();
        core.turrets().hooks().pointed = (turret, type, muzzle, target) -> true;
        api = new IronroostApiImpl(core);
        addon = new ExampleAddon(api);
        platform.eventListeners.add(e -> ExternalApiTest.deliver(addon, e));
        arena = new ArenaProtection("Arena");
        plugin = mock(Plugin.class);
        when(plugin.isEnabled()).thenAnswer(i -> enabled);
        when(plugin.getLogger()).thenReturn(Logger.getLogger("arena"));
        ann = join("Ann");
        bob = join("Bob");
        bob.at(5, 64, 0);
        platform.entities.add(bob.player);
    }

    Mocks.TestPlayer join(String name) {
        Mocks.TestPlayer p = Mocks.player(platform, name);
        core.playerJoined(p.id);
        return p;
    }

    // ------------------------------------------------------------------ helpers

    Turret turret(int x, int z) {
        var type = core.turrets().types().get("burst");
        BlockPos at = new BlockPos("world", x, 64, z);
        platform.putBlock(at, type.block());
        Turret t = core.turrets().service().place(ann.player, type, at);
        core.turrets().ammo().setByCommand(t, 100);
        return t;
    }

    void fire() {
        core.turrets().ticker().readyAll();
        core.turrets().ticker().run();
    }

    Zombie zombie(double x, double z) {
        Zombie e = Mocks.mob(Zombie.class, EntityType.ZOMBIE, x, 64, z, 20);
        platform.entities.add(e);
        return e;
    }

    long hitsOn(LivingEntity e) {
        return platform.hits.stream().filter(h -> h.target() == e).count();
    }

    Drone drone(Mocks.TestPlayer p, String type) {
        assertTrue(core.drones().unlock(p.player, type).ok());
        return core.drones().player(p.id).drone(type);
    }

    void ticks(int n) {
        for (int i = 0; i < n; i++) {
            platform.runRepeating();
        }
    }

    BlockPlaceEvent place(TurretListener listener, Mocks.TestPlayer p, BlockPos at) {
        var type = core.turrets().types().get("burst");
        BlockPlaceEvent e = new BlockPlaceEvent(Mocks.block(at, Material.valueOf(type.block())), mock(BlockState.class),
                mock(Block.class), platform.create(type, 1), p.player, true);
        listener.onPlace(e);
        if (!e.isCancelled()) {
            listener.onPlaced(e);
        }
        return e;
    }

    void config(String from, String to) throws IOException {
        Path f = dir.resolve("config.yml");
        String text = Files.readString(f);
        assertTrue(text.contains(from), from);
        Files.writeString(f, text.replace(from, to));
        core.turrets().reload();
    }

    boolean register() {
        return api.registerProtection(plugin, arena);
    }

    // ------------------------------------------------------------------ events

    @Test
    void aTurretCanBeStoppedBeforeItIsPlaced() {
        TurretListener listener = new TurretListener(core.turrets());
        BlockPos at = new BlockPos("world", 20, 64, 20);
        addon.closed = true;
        assertTrue(place(listener, ann, at).isCancelled());
        assertNull(core.turrets().turrets().at(at));
        assertTrue(ann.messages.getLast().contains("stopped by another plugin"), ann.messages.toString());
        assertTrue(platform.events(TurretPlaceEvent.class).isEmpty());

        addon.closed = false;
        platform.events.clear();
        assertFalse(place(listener, ann, at).isCancelled());
        TurretPrePlaceEvent e = platform.events(TurretPrePlaceEvent.class).getFirst();
        assertEquals(1, platform.events(TurretPrePlaceEvent.class).size(), "once, not at the second check too");
        assertEquals("burst", e.type());
        assertEquals(1, e.level());
        assertSame(ann.player, e.player());
        assertEquals(20, e.location().getBlockX());
        assertNotNull(core.turrets().turrets().at(at));

        platform.events.clear();
        assertTrue(place(listener, ann, at).isCancelled(), "occupied: refused by the rules");
        core.turrets().service().checkPlace(ann.player, core.turrets().types().get("burst"), new BlockPos("world", 40, 64, 40));
        assertTrue(platform.events(TurretPrePlaceEvent.class).isEmpty(), "not for refusals or mere questions");
    }

    @Test
    void aDroneCanBeKeptFromComingOut() throws Exception {
        config("summon-cooldown-seconds: 0", "summon-cooldown-seconds: 60");
        drone(ann, "machine_gun");
        drone(ann, "laser");
        addon.closed = true;
        assertEquals("summon-stopped", core.drones().summon(ann.player, "machine_gun").key());
        assertTrue(api.activeDrone(ann.id).isEmpty());
        addon.closed = false;
        assertTrue(core.drones().summon(ann.player, "machine_gun").ok(), "no cooldown was started");

        platform.now += 61_000;
        addon.closed = true;
        platform.events.clear();
        assertEquals("summon-stopped", core.drones().summon(ann.player, "laser").key());
        assertEquals("machine_gun", api.activeDrone(ann.id).orElseThrow().type(), "the one out stays out");
        DroneSummonEvent e = platform.events(DroneSummonEvent.class).getFirst();
        assertEquals("laser", e.drone().type());
        assertFalse(e.drone().active());
        assertEquals(DroneSummonEvent.Reason.ASKED, e.reason());
        assertEquals(1, platform.events(DroneSummonEvent.class).size());

        core.playerLeft(ann.id);
        platform.players.remove(ann.id);
        platform.players.put(ann.id, ann.player);
        ann.messages.clear();
        platform.events.clear();
        core.playerJoined(ann.id);
        ticks(2);
        assertEquals(DroneSummonEvent.Reason.RETURNED, platform.events(DroneSummonEvent.class).getFirst().reason());
        assertEquals(1, platform.events(DroneSummonEvent.class).size());
        assertTrue(api.activeDrone(ann.id).isEmpty());
        assertTrue(ann.messages.isEmpty(), "they didn't ask: " + ann.messages);
    }

    @Test
    void aTurretsHitCanBeChangedOrRefused() {
        Turret t = turret(0, 0);
        Zombie z = zombie(3, 3);
        fire();
        ticks(10);
        double normal = platform.hits.getFirst().amount();
        UnitDamageEvent e = addon.damage.getFirst();
        assertEquals(t.id(), e.unit().unitId());
        assertSame(z, e.target());
        assertEquals(normal, e.damage(), 1e-9);
        assertEquals(platform.hits.size(), addon.damage.size(), "once for each hit");
        e.setDamage(Double.NaN);
        e.setDamage(-1);
        assertEquals(normal, e.damage(), 1e-9, "not a damage");

        platform.hits.clear();
        addon.damage.clear();
        addon.damageFactor = 0.5;
        fire();
        ticks(10);
        assertEquals(normal / 2, platform.hits.getFirst().amount(), 1e-9);

        platform.hits.clear();
        addon.damage.clear();
        addon.heard.clear();
        platform.events.clear();
        platform.damageOutcome = x -> DamageOutcome.KILLED;
        addon.damageFactor = 0;
        long had = t.ammo();
        fire();
        ticks(10);
        assertFalse(addon.damage.isEmpty());
        assertTrue(platform.hits.isEmpty(), "no damage");
        assertTrue(t.ammo() < had, "the shots are still paid");
        assertTrue(platform.events(UnitHitEvent.class).isEmpty());
        assertTrue(platform.events(UnitKillEvent.class).isEmpty());
    }

    @Test
    void aDronesHitCanBeRefused() {
        Drone d = drone(ann, "machine_gun");
        core.drones().addAmmo(d.id(), "rifle-round", 100);
        assertTrue(core.drones().summon(ann.player, "machine_gun").ok());
        Zombie z = zombie(4, 4);
        addon.damageFactor = 0;
        ticks(40);
        assertFalse(addon.damage.isEmpty());
        assertEquals(d.id(), addon.damage.getFirst().unit().unitId());
        assertSame(z, addon.damage.getFirst().target());
        assertTrue(platform.droneHits.isEmpty(), "nothing reached the server");
        assertTrue(platform.events(UnitHitEvent.class).isEmpty());
        addon.damageFactor = 1;
        addon.damage.clear();
        ticks(40);
        assertFalse(platform.droneHits.isEmpty());
        assertEquals(platform.droneHits.size(), addon.damage.size(), "once for each hit");
    }

    @Test
    void aTurretsHitOnADroneCanBeRefused() {
        Drone d = drone(bob, "machine_gun");
        assertTrue(core.drones().summon(bob.player, "machine_gun").ok());
        var body = platform.bodies.alive().getFirst();
        ArmorStand stand = Mocks.mob(ArmorStand.class, EntityType.ARMOR_STAND, 5, 65, 0, 20);
        when(stand.getUniqueId()).thenReturn(body.id);
        platform.entities.add(stand);
        Turret t = turret(0, 0);
        addon.damageFactor = 0;
        core.drones().hits().airThreats(a -> ((tw.sunlittown.turrets.combat.AntiAirAttack.AirDrone) a).hit(t, 2));
        assertSame(stand, addon.damage.getFirst().target());
        assertEquals(t.id(), addon.damage.getFirst().unit().unitId());
        assertEquals(0, d.damageTaken());
        addon.damageFactor = 2;
        core.drones().hits().airThreats(a -> ((tw.sunlittown.turrets.combat.AntiAirAttack.AirDrone) a).hit(t, 2));
        assertEquals(4, d.damageTaken(), 1e-9);
    }

    // ------------------------------------------------------------------ protection

    @Test
    void namesAreTakenOnlyOnce() {
        assertFalse(api.registerProtection(plugin, new ArenaProtection("worldguard")));
        assertFalse(api.registerProtection(plugin, new ArenaProtection(" ")));
        assertTrue(register());
        assertFalse(api.registerProtection(plugin, new ArenaProtection("ARENA")));
        assertTrue(core.turrets().protection().has("arena"));
        core.turrets().reload();
        assertTrue(core.turrets().protection().has("arena"), "kept over a reload");
        assertEquals(List.of("Arena"), core.turrets().protectionAddons());
        enabled = false;
        assertFalse(core.turrets().protection().has("arena"));
        assertEquals(List.of(), core.turrets().protectionAddons());
        PluginDisableEvent disabled = mock(PluginDisableEvent.class);
        when(disabled.getPlugin()).thenReturn(plugin);
        new PlayerListener(core).onDisable(disabled);
        enabled = true;
        assertFalse(core.turrets().protection().has("arena"), "gone for good");
        assertTrue(register(), "it can be added again");
    }

    @Test
    void turretsDronesAndGunsFollowTheProvider() throws Exception {
        assertTrue(register());
        Turret t = turret(0, 0);
        t.settings().setTargets(TargetCategory.PLAYERS, true);
        fire();
        assertTrue(hitsOn(bob.player) > 0);
        arena.safe = at -> at.getX() >= 4;
        platform.hits.clear();
        fire();
        assertEquals(0, hitsOn(bob.player), "no PvP where he stands");
        assertNotNull(core.turrets().protection().pvpRefusal(ann.id, bob.location));
        assertNotNull(core.turrets().protection().buildRefusal(ann.id, bob.location), "nor blocks broken");

        Drone d = drone(ann, "machine_gun");
        core.drones().addAmmo(d.id(), "rifle-round", 100);
        d.setTargets(TargetCategory.PLAYERS, true);
        d.setTargets(TargetCategory.MONSTERS, false);
        assertTrue(core.drones().summon(ann.player, "machine_gun").ok());
        ticks(40);
        assertTrue(platform.droneHits.isEmpty(), "drones too");
        arena.safe = at -> false;
        ticks(40);
        assertFalse(platform.droneHits.isEmpty());

        core.drones().deactivate(ann.player);
        core.guns().playerJoined(ann.player);
        ItemStack gun = core.guns().newItem(core.guns().registry().get("aim"));
        platform.guns.put(ann.player, 0, gun);
        platform.guns.select(ann.player, 0);
        core.guns().keys().slotChanged(ann.player, 0);
        bob.at(0, 64, 10);
        platform.guns.entities.add(bob.player);
        arena.safe = at -> at.getZ() > 8;
        shoot();
        assertTrue(platform.events(GunHitEvent.class).isEmpty(), "a gun doesn't reach into the arena");
        arena.safe = at -> false;
        shoot();
        assertFalse(platform.events(GunHitEvent.class).isEmpty());
    }

    void shoot() {
        ticks(20);
        core.guns().keys().input(ann.player, GunTrigger.Key.RIGHT_CLICK);
        ticks(4);
    }

    @Test
    void theProvidersClaimsFriendsAndRegionsCountAndDisablingEndsThem() throws Exception {
        Turret t = turret(0, 0);
        t.settings().setTargets(TargetCategory.PLAYERS, true);
        t.settings().setTargets(TargetCategory.ANIMALS, true);
        t.settings().setTargets(TargetCategory.MONSTERS, false);
        Cow cow = Mocks.mob(Cow.class, EntityType.COW, 3, 64, 0, 10);
        platform.entities.add(cow);
        config("  turrets: []\n", "  turrets: [arena]\n");
        config("    players: []\n    monsters: []", "    players: [ARENA]\n    monsters: []");
        arena.arena = at -> at.getX() >= 4;
        assertTrue(core.turrets().reload().stream().anyMatch(x -> x.contains("no-use-regions.turrets")),
                "nothing knows regions yet");

        assertTrue(register());
        assertTrue(core.turrets().reload().stream().noneMatch(x -> x.contains("no-use-regions")));
        fire();
        assertEquals(0, hitsOn(bob.player), "excluded-regions");
        assertTrue(hitsOn(cow) > 0);
        assertNotNull(core.turrets().service().checkPlace(ann.player, core.turrets().types().get("burst"),
                new BlockPos("world", 30, 64, 0)), "no-use-regions");

        arena.arena = at -> false;
        arena.pets.add(cow.getUniqueId());
        arena.clan.add(ann.id);
        arena.clan.add(bob.id);
        platform.hits.clear();
        fire();
        assertEquals(0, hitsOn(cow), "claimed");
        assertEquals(0, hitsOn(bob.player), "friend");
        assertTrue(core.turrets().protection().hasTowns());
        assertFalse(core.turrets().health().mayHurt(bob.player, t, core.turrets().types().get("burst")));

        enabled = false;
        fire();
        assertTrue(hitsOn(cow) + hitsOn(bob.player) > 0, "gone with its plugin");
        assertTrue(core.turrets().health().mayHurt(bob.player, t, core.turrets().types().get("burst")));
    }

    @Test
    void aProviderThatThrowsSparesPlayersAndBreaksNothing() {
        assertTrue(register());
        Turret t = turret(0, 0);
        t.settings().setTargets(TargetCategory.PLAYERS, true);
        Zombie z = zombie(3, 3);
        arena.broken = true;
        fire();
        assertEquals(0, hitsOn(bob.player));
        assertTrue(hitsOn(z) > 0, "mobs are shot as usual");
        assertNotNull(core.turrets().protection().buildRefusal(ann.id, bob.location));
        assertNull(core.turrets().protection().regionIds(bob.location));
    }

    @Test
    void itCanBeARequiredPlugin() throws Exception {
        config("  required-plugins: []", "  required-plugins: [Arena]");
        assertNotNull(core.turrets().protection().pvpRefusal(ann.id, bob.location));
        assertTrue(register());
        assertNull(core.turrets().protection().pvpRefusal(ann.id, bob.location));
        assertTrue(core.turrets().reload().stream().noneMatch(x -> x.contains("required-plugins")));
    }

    // ------------------------------------------------------------------ target rules

    @Test
    void turretsAndDronesAskTheRuleBeforeTheyFire() {
        List<TargetRule.Attempt> asked = new java.util.ArrayList<>();
        boolean[] calm = {true};
        assertTrue(api.registerTargetRule(plugin, a -> {
            asked.add(a);
            return !(calm[0] && a.target() == bob.player);
        }));
        Turret t = turret(0, 0);
        t.settings().setTargets(TargetCategory.PLAYERS, true);
        long ammo = t.ammo();
        fire();
        assertEquals(0, hitsOn(bob.player), "spared");
        assertEquals(ammo, t.ammo(), "and no ammo is spent on him");
        TargetRule.Attempt a = asked.getFirst();
        assertEquals(t.id(), a.unitId());
        assertEquals(ann.id, a.owner());
        assertEquals(UnitView.Kind.TURRET, a.kind());
        assertEquals("burst", a.type());
        assertFalse(a.ordered());
        assertTrue(a.range() > 0 && a.from().distance(bob.location) <= a.range() + 1);

        Zombie z = zombie(4, 3);
        fire();
        assertTrue(hitsOn(z) > 0, "others are still attacked");
        platform.entities.remove(z);
        core.turrets().reload();
        platform.hits.clear();
        fire();
        assertEquals(0, hitsOn(bob.player), "kept over a reload");
        calm[0] = false;
        fire();
        assertTrue(hitsOn(bob.player) > 0, "asked again for every shot");

        calm[0] = true;
        asked.clear();
        Drone d = drone(ann, "machine_gun");
        core.drones().addAmmo(d.id(), "rifle-round", 100);
        d.setTargets(TargetCategory.PLAYERS, true);
        assertTrue(core.drones().summon(ann.player, "machine_gun").ok());
        ticks(40);
        assertTrue(platform.droneHits.isEmpty(), "drones too");
        assertTrue(asked.stream().anyMatch(x -> x.kind() == UnitView.Kind.DRONE && x.unitId().equals(d.id())));
        calm[0] = false;
        ticks(40);
        assertFalse(platform.droneHits.isEmpty());
    }

    @Test
    void theGuidesPeacekeepingExampleWorks() {
        Peacekeeping peace = new Peacekeeping();
        assertTrue(api.registerTargetRule(plugin, peace));
        Turret t = turret(0, 0);
        t.settings().setTargets(TargetCategory.PLAYERS, true);
        fire();
        assertEquals(0, hitsOn(bob.player), "he has attacked nobody");
        peace.onTurretHit(new tw.sunlittown.ironroost.api.event.TurretDamageEvent(api.unit(t.id()).orElseThrow(), bob.player,
                tw.sunlittown.ironroost.api.event.TurretDamageEvent.Cause.MELEE, 1));
        fire();
        assertTrue(hitsOn(bob.player) > 0, "he hit a turret");
    }

    @Test
    void anyRuleCanSpareAndABrokenOneSpares() {
        Turret t = turret(0, 0);
        t.settings().setTargets(TargetCategory.PLAYERS, true);
        assertTrue(api.registerTargetRule(plugin, a -> true));
        fire();
        assertTrue(hitsOn(bob.player) > 0);
        assertTrue(api.registerTargetRule(plugin, a -> {
            throw new IllegalStateException("broken");
        }));
        platform.hits.clear();
        fire();
        assertEquals(0, hitsOn(bob.player), "it can't tell, so he is left alone");
    }

    @Test
    void rulesGoWithTheirPlugin() {
        assertFalse(api.registerTargetRule(null, a -> false));
        assertFalse(api.registerTargetRule(plugin, null));
        assertTrue(api.registerTargetRule(plugin, a -> false));
        Turret t = turret(0, 0);
        t.settings().setTargets(TargetCategory.PLAYERS, true);
        fire();
        assertEquals(0, hitsOn(bob.player));
        enabled = false;
        assertFalse(api.registerTargetRule(plugin, a -> false), "a plugin that is off adds none");
        PluginDisableEvent disabled = mock(PluginDisableEvent.class);
        when(disabled.getPlugin()).thenReturn(plugin);
        new PlayerListener(core).onDisable(disabled);
        enabled = true;
        fire();
        assertTrue(hitsOn(bob.player) > 0, "gone for good");
    }

    // ------------------------------------------------------------------ actions

    @Test
    void itemsAreMadeAsTheGiveCommandsMakeThem() {
        ItemStack first = api.createGun("rifle").orElseThrow(), second = api.createGun("rifle").orElseThrow();
        assertEquals(30, api.gun(first).orElseThrow().magazine());
        assertNotEquals(api.gun(first).orElseThrow().gunId(), api.gun(second).orElseThrow().gunId(), "each its own");
        assertTrue(api.createGun("nothing").isEmpty());
        assertTrue(api.createGun(null).isEmpty());

        ItemStack burst = api.createTurret("burst", 2).orElseThrow();
        assertEquals("burst", platform.typeOf(burst));
        assertFalse(platform.isUsed(burst), "brand new: it gets its starting ammo");
        assertTrue(api.createTurret("burst", 0).isEmpty());
        assertTrue(api.createTurret("burst", 99).isEmpty());
        assertTrue(api.createTurret("nothing", 1).isEmpty());

        assertTrue(api.createAmmo("rifle-round", 16).isPresent());
        assertTrue(api.createAmmo("rifle-round", 0).isEmpty());
        assertTrue(api.createAmmo("rifle-round", 65).isEmpty());
        assertTrue(api.createAmmo("nothing", 1).isEmpty());
        assertTrue(api.createAmmo(AmmoCatalog.FREE, 1).isEmpty());
    }

    @Test
    void unitsGetLevelsAndAmmoThatCantBeTakenOutAsItems() {
        Turret t = turret(0, 0);
        core.turrets().ammo().setByCommand(t, 0);
        assertTrue(api.setTurretLevel(t.id(), 2));
        assertEquals(2, t.level());
        assertFalse(api.setTurretLevel(t.id(), 0));
        assertFalse(api.setTurretLevel(t.id(), 99));
        assertFalse(api.setTurretLevel(UUID.randomUUID(), 1));

        long capacity = api.unit(t.id()).orElseThrow().capacity();
        assertFalse(api.addAmmo(t.id(), "nothing", 5));
        assertFalse(api.addAmmo(t.id(), "rifle-round", 0));
        assertFalse(api.addAmmo(UUID.randomUUID(), "rifle-round", 5));
        String kind = core.turrets().ammo().rules(core.turrets().types().get("burst")).order().getFirst();
        assertTrue(api.addAmmo(t.id(), kind, Long.MAX_VALUE));
        assertEquals(capacity, t.ammo());
        assertFalse(api.addAmmo(t.id(), kind, 1), "full");
        assertEquals(List.of(new AmmoAccount.Entry(AmmoCatalog.FREE, capacity, false)), t.ammoAccount().entries());

        Drone d = drone(ann, "machine_gun");
        assertTrue(api.addAmmo(d.id(), "rifle-round", 10));
        assertEquals(List.of(new AmmoAccount.Entry(AmmoCatalog.FREE, 10, false)), d.ammo().entries());
        assertEquals(10, api.unit(d.id()).orElseThrow().ammo());
    }

    @Test
    void dronesAreUnlockedLockedAndLevelledOnlineAndOffline() {
        assertTrue(api.unlockDrone(ann.id, "machine_gun").join());
        assertFalse(api.unlockDrone(ann.id, "machine_gun").join(), "already");
        assertFalse(api.unlockDrone(ann.id, "nothing").join());
        assertFalse(api.unlockDrone(UUID.randomUUID(), "machine_gun").join(), "nobody here knows them");
        assertTrue(api.setDroneLevel(ann.id, "machine_gun", 2).join());
        assertFalse(api.setDroneLevel(ann.id, "machine_gun", 0).join());
        assertEquals(2, api.drones(ann.id).getFirst().level());
        assertTrue(ann.messages.isEmpty(), "silent: " + ann.messages);
        assertTrue(api.lockDrone(ann.id, "machine_gun").join());
        assertFalse(api.lockDrone(ann.id, "machine_gun").join());

        UUID away = UUID.randomUUID();
        platform.known.put("away", new Platform.KnownPlayer(away, "Away"));
        platform.holdAsync = true;
        var done = api.unlockDrone(away, "laser");
        assertFalse(done.isDone(), "waits for the database");
        platform.holdAsync = false;
        platform.heldAsync.forEach(Runnable::run);
        assertTrue(done.join());
        assertTrue(api.setDroneLevel(away, "laser", 2).join());
        Mocks.TestPlayer back = new Mocks.TestPlayer("Away", away);
        platform.players.put(away, back.player);
        core.playerJoined(away);
        UnitView laser = api.drones(away).getFirst();
        assertEquals("laser", laser.type());
        assertEquals(2, laser.level());
    }

    @Test
    void theActionsAreForTheMainThread() {
        platform.offMain = true;
        assertThrows(IllegalStateException.class, () -> api.createGun("rifle"));
        assertThrows(IllegalStateException.class, () -> api.addAmmo(UUID.randomUUID(), "rifle-round", 1));
        assertThrows(IllegalStateException.class, () -> api.unlockDrone(ann.id, "machine_gun"));
        assertThrows(IllegalStateException.class, () -> register());
    }
}
