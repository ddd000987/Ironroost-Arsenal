package tw.sunlittown.ironroost.drone;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.gun.pack.PackSoundRouter;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atMost;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Flying a drone by hand: getting on and off, how it flies, and that its pilot always gets back into their body. */
class DronePilotsTest {

    @TempDir
    Path dir;

    DroneWorld w;
    Mocks.TestPlayer ann;
    ActiveDrone a;
    FakePlatform.FakeSeats seats;
    PilotListener events;

    @BeforeEach
    void setUp() {
        w = new DroneWorld(dir);
        seats = w.platform.seats;
        ann = w.join("Ann");
        when(ann.player.isOnGround()).thenReturn(true);
        w.unlock(ann);
        a = w.summon(ann);
        w.platform.giveController(ann.player, false);
        events = new PilotListener(w.drones());
    }

    private String start() {
        return w.drones().pilots().start(ann.player).key();
    }

    private boolean flies() {
        return w.drones().pilots().flies(ann.player);
    }

    private static DroneSeats.Keys keys(boolean forward, boolean up, boolean down) {
        return new DroneSeats.Keys(forward, false, false, false, up, down);
    }

    @Test
    void itFliesWhereThePlayerLooksAtItsSpeedAndStopsInHalfASecond() {
        assertEquals("pilot.started", start());
        Location from = a.body().location();
        seats.keys = keys(true, false, false);
        w.ticks(40);
        Location mid = a.body().location();
        w.ticks(20);
        Location to = a.body().location();
        assertEquals(8, to.getZ() - mid.getZ(), 0.05, "eight blocks a second, to the south, where Ann looks");
        assertEquals(from.getX(), to.getX(), 1e-9);
        assertEquals(from.getY(), to.getY(), 1e-9);
        assertEquals(to.getZ(), seats.eyes.getZ(), 1e-9, "Ann's eyes are at the drone");
        seats.keys = DroneSeats.Keys.NONE;
        w.ticks(10);
        double z = a.body().location().getZ();
        w.ticks(20);
        assertEquals(z, a.body().location().getZ(), 0.2);
        assertTrue(ann.bars.getLast().contains("Distance"), ann.bars.getLast());
    }

    @Test
    void keysHeldWhileGettingOnDoNothingUntilTheyAreLetGo() {
        seats.keys = keys(false, false, true);
        start();
        double y = a.body().location().getY();
        w.ticks(20);
        assertEquals(y, a.body().location().getY(), 1e-9);
        seats.keys = DroneSeats.Keys.NONE;
        w.ticks(1);
        seats.keys = keys(false, false, true);
        w.ticks(5);
        assertTrue(a.body().location().getY() < y);
        seats.keys = keys(false, true, false);
        w.ticks(20);
        assertTrue(a.body().location().getY() > y);
    }

    @Test
    void itNeedsTheControllerADroneAndFirmGround() {
        w.platform.handItems.clear();
        assertEquals("pilot.no-controller", start());
        w.platform.giveController(ann.player, true);
        assertEquals("pilot.no-controller", start(), "not in the off hand");
        w.platform.giveController(ann.player, false);
        when(ann.player.isOnGround()).thenReturn(false);
        assertEquals("pilot.stand", start());
        when(ann.player.isOnGround()).thenReturn(true);
        w.drones().pilots().hurt(ann.player);
        assertEquals("pilot.hurt", start());
        w.ticks(101);
        w.drones().outages().shutDown(((FakePlatform.FakeBody) a.body()).tag, null, 20);
        assertEquals("no-power", start());
        w.ticks(30);
        seats.refuses = true;
        assertEquals("pilot.cant", start());
        assertNotEquals(ActiveDrone.Mode.MANUAL, a.mode());
        seats.refuses = false;
        w.drones().deactivate(ann.player);
        assertEquals("controller.no-drone", start());
        w.edit("config.yml", "  pilot:\n    enabled: true", "  pilot:\n    enabled: false");
        assertEquals("pilot.off", start());
    }

    @Test
    void whateverEndsTheFlightBringsThePlayerBack() {
        start();
        PlayerSwapHandItemsEvent f = mock(PlayerSwapHandItemsEvent.class);
        when(f.getPlayer()).thenReturn(ann.player);
        events.onSwapHands(f);
        verify(f).setCancelled(true);
        assertBack("F");

        start();
        w.platform.handItems.clear();
        w.ticks(1);
        assertBack("the controller is gone");
        w.platform.giveController(ann.player, false);

        start();
        seats.taken = false;
        w.ticks(1);
        assertBack("something took her off");
        seats.taken = true;

        start();
        PlayerTeleportEvent t = mock(PlayerTeleportEvent.class);
        when(t.getPlayer()).thenReturn(ann.player);
        events.onTeleport(t);
        assertBack("teleported");

        start();
        w.drones().outages().shutDown(((FakePlatform.FakeBody) a.body()).tag, null, 20);
        w.ticks(1);
        assertBack("no power");
        w.ticks(30);

        start();
        w.drones().retract(w.drones().player(ann.id), null);
        w.ticks(1);
        assertFalse(flies());
        assertEquals(seats.boarded, seats.left);

        a = w.summon(ann);
        start();
        w.core.stop();
        assertFalse(flies());
        assertEquals(seats.boarded, seats.left, "the plugin stops");
    }

    private void assertBack(String why) {
        assertFalse(flies(), why);
        assertEquals(seats.boarded, seats.left, why);
        assertNotEquals(ActiveDrone.Mode.MANUAL, a.mode(), why);
    }

    @Test
    void beyondItsReachThePlayerIsBackAndWarnedBefore() {
        start();
        seats.keys = keys(true, false, false);
        w.ticks(310);
        assertTrue(flies());
        assertTrue(ann.bars.stream().anyMatch(s -> s.contains("Distance 11")));
        w.ticks(30);
        assertFalse(flies());
        assertEquals(1, seats.left);
    }

    @Test
    void aWallStopsItAndARegionKeepsItOut() {
        start();
        double z = a.body().location().getZ();
        w.platform.bodies.blocked = (from, to) -> to.getZ() > z + 2;
        seats.keys = keys(true, false, false);
        w.ticks(40);
        assertEquals(z + 2, a.body().location().getZ(), 0.41);
        w.platform.bodies.blocked = (from, to) -> false;
        w.platform.eventListeners.add(e -> {
            if (e instanceof PlayerMoveEvent m && m.getTo().getZ() > z + 5) {
                m.setCancelled(true);
            }
        });
        w.ticks(60);
        assertTrue(a.body().location().getZ() <= z + 6, "asked at every new block");
        assertTrue(flies());
    }

    @Test
    void whatHitsTheBodyBringsThePlayerBackAndHurtsThem() {
        start();
        Mannequin figure = mock(Mannequin.class);
        when(figure.getLocation()).thenReturn(DroneWorld.at(0, 64, 0));
        seats.figure = figure;
        EntityDamageEvent e = hurt(figure, EntityDamageEvent.DamageCause.ENTITY_EXPLOSION, 6);
        events.onDamage(e);
        verify(e).setCancelled(true);
        assertFalse(flies());
        verify(ann.player).damage(org.mockito.ArgumentMatchers.eq(6.0), any(DamageSource.class));
    }

    @Test
    void aCommandThatKillsTheFigureBringsThePlayerBackUnhurt() {
        start();
        Mannequin figure = mock(Mannequin.class);
        seats.figure = figure;
        EntityDamageEvent e = hurt(figure, EntityDamageEvent.DamageCause.KILL, Float.MAX_VALUE);
        events.onDamage(e);
        verify(e).setCancelled(true);
        assertBack("/kill @e[type=!player]");
        verify(ann.player, org.mockito.Mockito.never()).damage(anyDouble(), any(DamageSource.class));
    }

    @Test
    void nobodyKeepsAPlayerOutOfTheirBodyButTheyMayKeepThemFromTheDrone() {
        PlayerTeleportEvent back = teleport(true);
        seats.returning = ann.id;
        events.onReturn(back);
        verify(back).setCancelled(false);

        PlayerTeleportEvent free = teleport(false);
        events.onReturn(free);
        verify(free, org.mockito.Mockito.never()).setCancelled(org.mockito.ArgumentMatchers.anyBoolean());

        PlayerTeleportEvent there = teleport(true);
        seats.returning = null;
        events.onReturn(there);
        verify(there, org.mockito.Mockito.never()).setCancelled(org.mockito.ArgumentMatchers.anyBoolean());
    }

    private PlayerTeleportEvent teleport(boolean cancelled) {
        PlayerTeleportEvent e = mock(PlayerTeleportEvent.class);
        when(e.getPlayer()).thenReturn(ann.player);
        when(e.isCancelled()).thenReturn(cancelled);
        return e;
    }

    @Test
    void switchingItOffEndsAFlight() {
        start();
        w.edit("config.yml", "  pilot:\n    enabled: true", "  pilot:\n    enabled: false");
        w.ticks(1);
        assertBack("off for every type");
        w.edit("config.yml", "  pilot:\n    enabled: false", "  pilot:\n    enabled: true");
        assertEquals("pilot.started", start());
        w.edit("drones/machine_gun.yml", "id: machine_gun", "id: machine_gun\npilot: {enabled: false}");
        w.ticks(1);
        assertBack("off for this type");
    }

    @Test
    void aPilotWhoLeavesIsBackBeforeTheyAreSavedAndGetsTheirDroneAgain() {
        start();
        PlayerQuitEvent quit = mock(PlayerQuitEvent.class);
        when(quit.getPlayer()).thenReturn(ann.player);
        events.onQuit(quit);
        assertBack("left");
        w.leave(ann);
        assertFalse(a.body().valid());

        w.rejoin(ann);
        ItemStack[] carried = {w.platform.held(ann.player, false), null};
        PlayerInventory inventory = ann.player.getInventory();
        when(inventory.getContents()).thenReturn(carried);
        PlayerJoinEvent join = mock(PlayerJoinEvent.class);
        when(join.getPlayer()).thenReturn(ann.player);
        w.platform.frames.clear();
        events.onJoin(join);
        assertEquals(java.util.List.of(ann.player), seats.broughtHome, "in case the server crashed");
        assertEquals(java.util.List.of(DroneItems.Frame.NONE), w.platform.frames);
        ActiveDrone again = w.drones().activeOf(ann.player);
        assertNotNull(again);
        assertEquals(ActiveDrone.Mode.FOLLOW, again.mode());
        assertFalse(flies());
    }

    @Test
    void aPilotWhoDiesOrBecomesASpectatorIsBack() {
        start();
        PlayerGameModeChangeEvent creative = mock(PlayerGameModeChangeEvent.class);
        when(creative.getPlayer()).thenReturn(ann.player);
        when(creative.getNewGameMode()).thenReturn(GameMode.CREATIVE);
        events.onGameMode(creative);
        assertTrue(flies());
        PlayerGameModeChangeEvent spectator = mock(PlayerGameModeChangeEvent.class);
        when(spectator.getPlayer()).thenReturn(ann.player);
        when(spectator.getNewGameMode()).thenReturn(GameMode.SPECTATOR);
        events.onGameMode(spectator);
        assertBack("a spectator");

        start();
        PlayerDeathEvent death = mock(PlayerDeathEvent.class);
        when(death.getPlayer()).thenReturn(ann.player);
        when(death.getDrops()).thenReturn(new java.util.ArrayList<>());
        events.onDeath(death);
        assertBack("dead");
        assertEquals(java.util.List.of(ann.player), seats.forgotten);
    }

    @Test
    void aDroneWhoseChunkUnloadsGetsANewBodyAndItsPilotIsBack() {
        start();
        ((FakePlatform.FakeBody) a.body()).valid = false;
        w.ticks(2);
        assertFalse(flies());
        assertEquals(seats.boarded, seats.left);
        ActiveDrone fresh = w.drones().activeOf(ann.player);
        assertNotNull(fresh);
        assertNotSame(a, fresh);
        assertTrue(fresh.body().valid());
        assertNotEquals(ActiveDrone.Mode.MANUAL, fresh.mode());
    }

    @Test
    void whatHitsThePlayerAtTheDroneDoesntHurtThemButHungerDoes() {
        start();
        EntityDamageEvent wall = hurt(ann.player, EntityDamageEvent.DamageCause.SUFFOCATION, 1);
        events.onDamage(wall);
        verify(wall).setCancelled(true);
        assertTrue(flies());
        EntityDamageEvent hunger = hurt(ann.player, EntityDamageEvent.DamageCause.STARVATION, 1);
        events.onDamage(hunger);
        verify(hunger, org.mockito.Mockito.never()).setCancelled(true);
        assertFalse(flies());
        verify(ann.player, org.mockito.Mockito.never()).damage(anyDouble(), any(DamageSource.class));
    }

    private static EntityDamageEvent hurt(LivingEntity who, EntityDamageEvent.DamageCause cause, double damage) {
        EntityDamageEvent e = mock(EntityDamageEvent.class);
        when(e.getEntity()).thenReturn(who);
        when(e.getCause()).thenReturn(cause);
        when(e.getDamage()).thenReturn(damage);
        when(e.getDamageSource()).thenReturn(mock(DamageSource.class));
        return e;
    }

    @Test
    void nobodysUnitsTargetThePlayerAtTheirDrone() {
        Mocks.TestPlayer bob = w.join("Bob");
        bob.at(0, 64, 0);
        when(bob.player.getType()).thenReturn(EntityType.PLAYER);
        w.unlock(bob);
        ActiveDrone b = w.summon(bob);
        assertTrue(may(b, bob, ann.player));
        start();
        assertFalse(may(b, bob, ann.player));
    }

    private boolean may(ActiveDrone b, Mocks.TestPlayer owner, Player target) {
        PlayerDrones s = w.drones().player(owner.id);
        var stats = w.drones().stats(s, b.drone());
        return w.drones().ticker().mayLock(s, b, w.drones().type("machine_gun"), stats, target, w.drones().weapon(stats)).allowed();
    }

    @Test
    void theMenuOffersItOnlyWithAControllerInHand() {
        assertTrue(w.drones().pilots().offered(ann.player, a));
        w.platform.handItems.clear();
        assertFalse(w.drones().pilots().offered(ann.player, a));
    }

    private java.util.List<String> heard(PackSoundRouter pack, DronesCore.Answer answer) {
        clearInvocations(pack, ann.player);
        w.drones().control().tell(ann.player, answer);
        var plain = org.mockito.ArgumentCaptor.forClass(PackSoundRouter.Cue.class);
        var packed = org.mockito.ArgumentCaptor.forClass(PackSoundRouter.Cue.class);
        verify(pack, atMost(1)).playPrivate(eq(ann.player), plain.capture(), packed.capture());
        if (!packed.getAllValues().isEmpty()) {
            return java.util.List.of(plain.getValue().name(), packed.getValue().name());
        }
        var own = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(ann.player).playSound(any(org.bukkit.Location.class), own.capture(), anyFloat(), anyFloat());
        return own.getAllValues();
    }

    @Test
    void theControllerHasSoundsOfThePack() {
        PackSoundRouter pack = mock(PackSoundRouter.class);
        w.drones().pilots().sounds(pack);
        String pling = "minecraft:block.note_block.pling", chime = "minecraft:block.note_block.chime";
        assertEquals(java.util.List.of(pling, "ironroost:controller.mark"), heard(pack, DronesCore.Answer.ok("controller.sent")));
        assertEquals(java.util.List.of(chime, "ironroost:controller.recall"), heard(pack, DronesCore.Answer.ok("controller.recalled")));
        for (String back : java.util.List.of("controller.came-back", "controller.lost")) {
            assertEquals(java.util.List.of(chime, "ironroost:controller.return"), heard(pack, DronesCore.Answer.no(back)), back);
        }
        for (String locked : java.util.List.of("controller.locked", "controller.healing", "controller.shielding")) {
            assertEquals(java.util.List.of("minecraft:block.note_block.bit", "ironroost:controller.lock"),
                    heard(pack, DronesCore.Answer.ok(locked)), locked);
        }
        assertEquals(java.util.List.of("minecraft:block.note_block.bass", "ironroost:controller.refused"),
                heard(pack, DronesCore.Answer.no("controller.no-drone")));
        w.edit("config.yml", pling, "minecraft:block.bell.use");
        assertEquals(java.util.List.of("minecraft:block.bell.use"), heard(pack, DronesCore.Answer.ok("controller.sent")),
                "a sound the server chose is what everybody hears");
    }

    @Test
    void aPilotWithThePackLooksThroughALensThatTurnsRedInDanger() {
        PackSoundRouter pack = mock(PackSoundRouter.class);
        w.drones().pilots().sounds(pack);
        start();
        assertEquals(java.util.List.of(), w.platform.frames, "not without the pack");
        w.drones().pilots().stop(ann.player, "ended");
        when(pack.hasPack(ann.player)).thenReturn(true);
        start();
        w.ticks(3);
        assertEquals(java.util.List.of(DroneItems.Frame.CALM), w.platform.frames);
        a.drone().setDamageTaken(w.drones().maxHealth(w.drones().player(ann.id), a.drone()) * 0.8);
        w.ticks(25);
        w.drones().pilots().stop(ann.player, "ended");
        assertEquals(java.util.List.of(DroneItems.Frame.CALM, DroneItems.Frame.ALERT, DroneItems.Frame.NONE), w.platform.frames);
        w.edit("config.yml", "    lens-frame: true", "    lens-frame: false");
        w.platform.frames.clear();
        start();
        assertEquals(java.util.List.of(), w.platform.frames);
    }

    @Test
    void itTakesThePermissionAndATypeThatAllowsIt() {
        ann.permissions.remove(DronesCore.PERM_PILOT);
        assertEquals("pilot.no-permission", start());
        assertFalse(w.drones().pilots().offered(ann.player, a));
        ann.with(DronesCore.PERM_PILOT);
        w.edit("drones/machine_gun.yml", "id: machine_gun", "id: machine_gun\npilot: {enabled: false}");
        assertEquals("pilot.not-this", start());
        assertFalse(w.drones().pilots().offered(ann.player, a));
    }

    @Test
    void noUnitAimsAtTheFigureAPilotLeftBehind() {
        Mocks.TestPlayer bob = w.join("Bob");
        w.unlock(bob);
        w.summon(bob);
        w.platform.giveController(bob.player, false);
        Mannequin figure = Mocks.mob(Mannequin.class, org.bukkit.entity.EntityType.MANNEQUIN, 4, 64, 0, 20);
        assertEquals("controller.locked", w.drones().control().lock(bob.player, figure).key(), "any other mannequin");
        start();
        seats.figure = figure;
        assertEquals("controller.refused", w.drones().control().lock(bob.player, figure).key());
    }
}
