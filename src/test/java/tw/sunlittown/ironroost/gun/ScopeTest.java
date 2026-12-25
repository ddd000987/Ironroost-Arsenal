package tw.sunlittown.ironroost.gun;

import net.kyori.adventure.text.Component;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.command.IronroostCommand;
import tw.sunlittown.ironroost.gun.scope.ZoomMethod;
import tw.sunlittown.turrets.command.TurretCommand;
import tw.sunlittown.turrets.config.Lang;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Scopes: zoom levels, the shoot delay after zooming in, zooming out after a shot, every way a
 * zoom ends, night vision, and the zoom method: the attribute way without PacketEvents, PacketEvents when it is there,
 * falling back when it goes away, and the walk speed way.
 */
class ScopeTest {

    @TempDir
    Path dir;

    /** A scope with night vision and two levels. */
    static final String NIGHT = """
            shoot:
              mode: semi
            reload:
              magazine: 5
              ammo: none
            scope:
              zoom: [2, 3]
              night-vision: true
            """;

    ShotWorld world(String... extra) {
        List<String[]> files = new ArrayList<>();
        files.add(new String[] {"night.yml", NIGHT});
        for (int i = 0; i + 1 < extra.length; i += 2) {
            files.add(new String[] {extra[i], extra[i + 1]});
        }
        return new ShotWorld(dir, files.toArray(new String[0][]));
    }

    static GunsCore.Input scopeKey(ShotWorld s) {
        return s.w.guns().keys().input(s.ann.player, GunTrigger.Key.LEFT_CLICK);
    }

    static double view(ShotWorld s) {
        return s.w.port().zoomOf(s.ann.player);
    }

    /** Sets a config.yml value and reloads the files. */
    static void config(ShotWorld s, String path, Object value) {
        try {
            Path c = s.w.platform.dataFolder().resolve("config.yml");
            YamlConfiguration y = YamlConfiguration.loadConfiguration(c.toFile());
            y.set(path, value);
            y.save(c.toFile());
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        s.w.core.turrets().reload();
        assertTrue(s.w.core.turrets().reloadErrors().isEmpty(), s.w.core.turrets().reloadErrors().toString());
    }

    @Test
    void eachPressZoomsFurtherAndThePressAfterTheLastZoomsOut() {
        ShotWorld s = world();
        s.hold("sniper");
        assertEquals(GunsCore.Input.HANDLED, scopeKey(s));
        assertEquals(1.5, view(s));
        s.tick();
        scopeKey(s);
        assertEquals(4.0, view(s), "the sniper's second level");
        s.tick();
        scopeKey(s);
        assertEquals(10.0, view(s), "and third");
        s.tick();
        scopeKey(s);
        assertEquals(0.0, view(s), "then out");
        assertFalse(s.holder().zooming());
        assertEquals(List.of("Ann:1.5:attribute", "Ann:4.0:attribute", "Ann:10.0:attribute", "Ann:0.0:attribute"),
                s.w.port().zoomCalls, "without PacketEvents the attribute way is used (the user's decision D3)");
    }

    @Test
    void aOneLevelScopeTogglesAndZoomingSetsTheSituation() {
        ShotWorld s = world();
        s.hold("rifle");
        scopeKey(s);
        assertEquals(1.5, view(s));
        assertTrue(s.holder().situations(s.ann.player, s.holder().current()).contains(GunSituation.ZOOMING));
        s.tick();
        scopeKey(s);
        assertEquals(0.0, view(s));
    }

    @Test
    void theGunWaitsAfterZoomingInBeforeItFires() {
        ShotWorld s = world();
        s.hold("sniper");
        scopeKey(s);
        s.tick();
        s.pull();
        assertEquals(5, s.rounds(), "scope.shoot-delay-after-ticks: 16");
        s.ticks(16);
        s.pull();
        assertEquals(4, s.rounds());
    }

    @Test
    void theSniperZoomsOutAfterEveryShotAndWaitsBeforeZoomingInAgain() {
        ShotWorld s = world();
        s.hold("sniper");
        scopeKey(s);
        s.ticks(17);
        s.pull();
        assertEquals(4, s.rounds());
        assertEquals(0.0, view(s), "scope.unscope-after-shot");
        s.tick();
        scopeKey(s);
        assertEquals(0.0, view(s), "not before the gun is ready again (and the lever is worked)");
        s.ticks(30);
        scopeKey(s);
        assertEquals(1.5, view(s));
    }

    @Test
    void aReloadEndsTheZoomAndNoZoomStartsDuringIt() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("rifle");
        r.pull();
        r.tick();
        r.ammo("rifle-round", 5);
        ShotWorld s = r.s;
        s.ticks(10);
        scopeKey(s);
        assertEquals(1.5, view(s));
        r.tick();
        r.reloadKey();
        assertTrue(r.holder().reloading());
        assertEquals(0.0, view(s), "WeaponMechanics zooms out when a reload starts");
        r.tick();
        scopeKey(s);
        assertEquals(0.0, view(s));
    }

    @Test
    void anotherSlotDeathLeavingAndStoppingEndTheZoom() {
        ShotWorld s = world();
        s.hold("rifle");
        scopeKey(s);
        s.w.port().select(s.ann.player, 3);
        s.w.guns().keys().slotChanged(s.ann.player, 3);
        assertEquals(0.0, view(s), "another slot");
        s.w.port().select(s.ann.player, 0);
        s.w.guns().keys().slotChanged(s.ann.player, 0);
        s.tick();
        scopeKey(s);
        assertEquals(1.5, view(s));
        when(s.ann.player.isDead()).thenReturn(true);
        s.w.guns().hands().died(s.ann.player, new ArrayList<>());
        assertEquals(0.0, view(s), "death");
        when(s.ann.player.isDead()).thenReturn(false);
        s.w.guns().keys().slotChanged(s.ann.player, 0);
        s.tick();
        scopeKey(s);
        assertEquals(1.5, view(s));
        s.w.guns().playerLeft(s.ann.player);
        assertEquals(0.0, view(s), "leaving: undone before the player's data is saved");
        s.w.guns().playerJoined(s.ann.player);
        assertTrue(s.w.port().restored.contains("Ann"), "joining undoes what a crash may have left");
        s.w.guns().keys().slotChanged(s.ann.player, 0);
        s.tick();
        scopeKey(s);
        assertEquals(1.5, view(s));
        s.w.core.stop();
        assertEquals(0.0, view(s), "the plugin stopping");
    }

    @Test
    void startingToSprintEndsTheZoomAndSprintingDeniesIt() {
        ShotWorld s = world();
        s.hold("rifle");
        scopeKey(s);
        when(s.ann.player.isSprinting()).thenReturn(true);
        s.tick();
        assertEquals(0.0, view(s), "deny-when is checked while zoomed: sprinting would widen a packet zoom anyway");
        s.tick();
        scopeKey(s);
        assertEquals(0.0, view(s));
    }

    @Test
    void zoomingAndSneakingNarrowTheSpreadAndJumpingWidensIt() {
        ShotWorld s = world();
        s.hold("rifle");
        var spread = s.w.type("rifle").shoot().fire().spread();
        GunHolder h = s.holder();
        double standing = spread.spreadFor(h.situations(s.ann.player, h.current()));
        scopeKey(s);
        double zoomed = spread.spreadFor(h.situations(s.ann.player, h.current()));
        s.ann.sneaking = true;
        double both = spread.spreadFor(h.situations(s.ann.player, h.current()));
        s.ann.sneaking = false;
        s.tick();
        scopeKey(s);
        s.w.port().motion.put(s.ann.id, new Motion(0, 66, 0, false, true));
        s.tick();
        double midair = spread.spreadFor(h.situations(s.ann.player, h.current()));
        assertEquals(standing * 0.5, zoomed, 1e-12);
        assertEquals(standing * 0.25, both, 1e-12);
        assertEquals(standing * 1.5, midair, 1e-12);
    }

    @Test
    void aNightVisionScopeGivesNightVisionUnlessConfigSaysNo() {
        ShotWorld s = world();
        s.hold("night");
        scopeKey(s);
        assertTrue(s.w.port().night.contains(s.ann.id));
        s.ticks(40);
        assertTrue(s.w.port().kept >= 2, "kept topped up while zoomed");
        scopeKey(s);
        assertEquals(3.0, view(s));
        assertTrue(s.w.port().night.contains(s.ann.id));
        s.tick();
        scopeKey(s);
        assertFalse(s.w.port().night.contains(s.ann.id), "zooming out takes it away");
        config(s, "guns.zoom.night-vision", false);
        s.hold("night");
        s.tick();
        scopeKey(s);
        assertEquals(2.0, view(s));
        assertFalse(s.w.port().night.contains(s.ann.id), "guns.zoom.night-vision: false");
        s.w.guns().keys().slotChanged(s.ann.player, 0);
        s.hold("rifle");
        s.tick();
        scopeKey(s);
        assertFalse(s.w.port().night.contains(s.ann.id), "a scope without night vision");
    }

    @Test
    void withPacketEventsScopesUseItAndNothingIsCapped() {
        ShotWorld s = world();
        assertEquals(ZoomMethod.ATTRIBUTE, s.w.guns().scoping().method());
        assertTrue(s.w.guns().scoping().cappedGuns().contains("sniper (1.5, 4→1.82, 10→1.82)"),
                s.w.guns().scoping().cappedGuns().toString());
        s.w.port().packetEvents = true;
        s.w.core.turrets().reload();
        assertEquals(ZoomMethod.PACKETEVENTS, s.w.guns().scoping().method(), "auto picks PacketEvents when it is there");
        assertTrue(s.w.guns().scoping().cappedGuns().isEmpty());
        s.hold("sniper");
        scopeKey(s);
        assertEquals("Ann:1.5:packetevents", s.w.port().zoomCalls.getLast());
    }

    @Test
    void packetEventsGoingAwayEndsTheZoomAndFallsBackAndComingBackSwitchesAgain() {
        ShotWorld s = world();
        s.w.port().packetEvents = true;
        s.w.core.turrets().reload();
        s.hold("rifle");
        scopeKey(s);
        assertEquals(1.5, view(s));
        List<String> logged = new ArrayList<>();
        s.w.platform.logger().addHandler(new java.util.logging.Handler() {
            public void publish(java.util.logging.LogRecord r) {
                logged.add(r.getMessage());
            }
            public void flush() { }
            public void close() { }
        });
        s.w.port().packetEvents = false;
        s.w.guns().zoomPluginChanged();
        assertEquals(0.0, view(s), "no view stays zoomed");
        assertEquals("Ann:0.0:packetevents", s.w.port().zoomCalls.getLast(), "ended by the method that zoomed it");
        assertFalse(s.holder().zooming());
        assertEquals(ZoomMethod.ATTRIBUTE, s.w.guns().scoping().method());
        assertTrue(logged.stream().anyMatch(m -> m.contains("slowing the player down") && m.contains("PacketEvents is not installed")),
                logged.toString());
        s.tick();
        scopeKey(s);
        assertEquals("Ann:1.5:attribute", s.w.port().zoomCalls.getLast());
        s.w.port().packetEvents = true;
        s.w.guns().zoomPluginChanged();
        assertEquals(0.0, view(s));
        assertEquals("Ann:0.0:attribute", s.w.port().zoomCalls.getLast(), "the slowdown is taken off first");
        assertEquals(ZoomMethod.PACKETEVENTS, s.w.guns().scoping().method());
    }

    @Test
    void thePacketEventsMethodFallsBackWithoutItAndTheWalkSpeedMethodCanBeChosen() {
        ShotWorld s = world("gap.yml", """
                shoot: {mode: semi}
                reload: {magazine: 5, ammo: none}
                scope: {zoom: [2]}
                """);
        config(s, "guns.zoom.method", "packetevents");
        assertEquals(ZoomMethod.ATTRIBUTE, s.w.guns().scoping().method());
        config(s, "guns.zoom.method", "walkspeed");
        assertEquals(ZoomMethod.WALKSPEED, s.w.guns().scoping().method());
        assertEquals(List.of("gap (2→1.67)", "night (2→1.67, 3)"), s.w.guns().scoping().cappedGuns(),
                "the walk speed way can't give 1.67 to 2.5x; every bundled scope level is reachable");
        config(s, "guns.zoom.method", "binoculars");
        assertEquals(ZoomMethod.ATTRIBUTE, s.w.guns().scoping().method(), "a wrong value is auto");
        assertTrue(s.w.platform.warnings.stream().anyMatch(m -> m.contains("guns.zoom.method")), s.w.platform.warnings.toString());
    }

    @Test
    void statusSaysHowScopesZoomAndWhichAreCapped() {
        ShotWorld s = world();
        IronroostCommand cmd = new IronroostCommand(s.w.core, new TurretCommand(s.w.core.turrets()));
        ConsoleCommandSender console = mock(ConsoleCommandSender.class);
        when(console.hasPermission(org.mockito.ArgumentMatchers.anyString())).thenReturn(true);
        List<String> out = new ArrayList<>();
        doAnswer(i -> out.add(Lang.plain(i.getArgument(0)))).when(console).sendMessage(any(Component.class));
        cmd.onCommand(console, null, "ars", new String[] {"status"});
        String all = String.join("\n", out);
        assertTrue(all.contains("Aim zoom: by slowing the player down"), all);
        assertTrue(all.contains("sniper (1.5, 4→1.82, 10→1.82)"), all);
        s.w.port().packetEvents = true;
        s.w.core.turrets().reload();
        out.clear();
        cmd.onCommand(console, null, "ars", new String[] {"status"});
        all = String.join("\n", out);
        assertTrue(all.contains("Aim zoom: through PacketEvents"), all);
        assertFalse(all.contains("zoom less than set"), all);
    }

    @Test
    void theGunsSwitchedOffEndEveryZoom() {
        ShotWorld s = world();
        s.hold("rifle");
        scopeKey(s);
        config(s, "guns.enabled", false);
        assertEquals(0.0, view(s));
    }
}
