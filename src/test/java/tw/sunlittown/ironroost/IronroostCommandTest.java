package tw.sunlittown.ironroost;

import org.bukkit.command.Command;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.command.IronroostCommand;
import tw.sunlittown.turrets.command.TurretCommand;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.List;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class IronroostCommandTest {

    @TempDir
    Path dir;
    FakePlatform platform;
    IronroostCore core;
    IronroostCommand cmd;
    Mocks.TestPlayer bob;
    Mocks.TestPlayer admin;
    final Command command = mock(Command.class);

    @org.junit.jupiter.api.AfterEach
    void stopCore() {
        if (core != null) core.stop();
    }

    @BeforeEach
    void setUp() {
        platform = new FakePlatform(dir);
        core = new IronroostCore(platform, new SplittableRandom(1));
        core.start();
        cmd = new IronroostCommand(core, new TurretCommand(core.turrets()));
        bob = Mocks.player(platform, "Bob");
        admin = Mocks.admin(platform, "Admin");
    }

    void run(Mocks.TestPlayer p, String line) {
        cmd.onCommand(p.player, command, "ars", line.isEmpty() ? new String[0] : line.split(" "));
    }

    @Test
    void helpShowsTheRootCommandsAndHidesReloadFromPlayers() {
        run(bob, "help");
        String all = String.join("\n", bob.messages);
        assertTrue(all.contains("/ars turret"), all);
        assertTrue(all.contains("/drone"), all);
        assertTrue(all.contains("/ars shop"), all);
        assertFalse(all.contains("/ars reload"), all);
        run(admin, "help");
        assertTrue(String.join("\n", admin.messages).contains("/ars reload"));
    }

    @Test
    void turretCommandsRunUnderIrTurretWithThatLabelInTheirHelp() {
        run(bob, "turret help");
        String all = String.join("\n", bob.messages);
        assertTrue(all.contains("/ars turret list"), all);
    }

    @Test
    void reloadNeedsThePermission() {
        run(bob, "reload");
        assertTrue(bob.lastMessage().contains(tw.sunlittown.turrets.config.Lang.plain(core.turrets().lang().get("command.no-permission"))), bob.lastMessage());
        run(admin, "reload");
        assertFalse(admin.lastMessage().contains(tw.sunlittown.turrets.config.Lang.plain(core.turrets().lang().get("command.no-permission"))));
    }

    @Test
    void anUnknownSubcommandPointsToHelp() {
        run(bob, "dance");
        assertTrue(bob.lastMessage().contains("/ars help"), bob.lastMessage());
    }

    @Test
    void tabCompletionOffersOnlyWhatTheSenderMayUse() {
        assertEquals(List.of("help", "shop", "turret", "drone"), cmd.onTabComplete(bob.player, command, "ars", new String[] {""}));
        assertEquals(List.of("help", "shop", "turret", "drone", "give", "reload"),
                cmd.onTabComplete(admin.player, command, "ars", new String[] {""}));
        assertEquals(List.of("turret"), cmd.onTabComplete(bob.player, command, "ars", new String[] {"tu"}));
        // the gun command is only there for the pack: guns are bought in the shop and given by /ars give
        assertEquals(List.of(), cmd.onTabComplete(bob.player, command, "ars", new String[] {"gun", ""}));
        assertEquals(List.of(), cmd.onTabComplete(bob.player, command, "ars", new String[] {"gun", "pack", ""}));
        assertTrue(cmd.onTabComplete(bob.player, command, "ars", new String[] {"gun", "shop", ""}).isEmpty());
        assertTrue(cmd.onTabComplete(admin.player, command, "ars", new String[] {"gun", "give", "Bob", ""}).contains("rifle"),
                "a hidden subcommand's arguments still complete");
        assertTrue(cmd.onTabComplete(bob.player, command, "ars", new String[] {"turret", ""}).contains("list"));
        assertFalse(cmd.onTabComplete(bob.player, command, "ars", new String[] {"turret", ""}).contains("give"));
    }

    @Test
    void helpShowsTheGunAndDroneLinesByTheSameRuleAsTabCompletion() {
        bob.denied.add("ironroost.arsenal.drone.use");
        run(bob, "help");
        String all = String.join("\n", bob.messages);
        assertFalse(all.contains("/ars gun"), all);
        assertFalse(all.contains("/drone"), all);
        assertTrue(all.contains("/ars shop"), "turrets and ammo are sold whatever else is denied: " + all);
        assertTrue(all.contains("/ars turret"), all);
        bob.messages.clear();
        bob.with("ironroost.arsenal.gun.command.pack");
        run(bob, "help");
        assertTrue(String.join("\n", bob.messages).contains("/ars gun pack"), "a pack admin gets the pack command");
        assertTrue(cmd.onTabComplete(bob.player, command, "ars", new String[] {""}).contains("gun"));
    }

    @Test
    void helpShowsPlayersAdminsAndTheConsoleTheirCommands() {
        run(bob, "help");
        String players = String.join("\n", bob.messages);
        for (String hidden : List.of("/ars give", "/ars reload", "/ars status", "migrate-storage", "/ars gun", "/ars ammo",
                "/ars menu", "turret help", "drone help")) {
            assertFalse(players.contains(hidden), hidden + " in " + players);
        }
        assertEquals(6, bob.messages.size(), "header, help, menu, shop, turret, drone: " + players);

        run(admin.with("ironroost.arsenal.command.status"), "help");
        String admins = String.join("\n", admin.messages);
        for (String shown : List.of("/ars shop", "/ars give", "/ars reload", "/ars status", "/ars turret help", "/ars drone help")) {
            assertTrue(admins.contains(shown), shown + " in " + admins);
        }
        assertFalse(admins.contains("migrate-storage"), admins);

        List<String> said = new java.util.ArrayList<>();
        org.bukkit.command.ConsoleCommandSender console = console(said);
        cmd.onCommand(console, command, "ars", new String[] {"help"});
        String consoles = String.join("\n", said);
        for (String shown : List.of("/ars turret help", "/ars drone help", "/ars give", "/ars reload", "/ars status",
                "migrate-storage", "/ars gun pack")) {
            assertTrue(consoles.contains(shown), shown + " in " + consoles);
        }
        assertFalse(consoles.contains("/ars shop"), consoles);
        assertEquals(List.of("help", "turret", "drone", "give", "gun", "reload", "status", "migrate-storage"),
                cmd.onTabComplete(console, command, "ars", new String[] {""}));
        said.clear();
        cmd.onCommand(console, command, "ars", new String[] {"drone", "help"});
        assertTrue(said.stream().anyMatch(l -> l.contains("/ars drone lock")), said.toString());
        assertTrue(said.stream().noneMatch(l -> l.contains("/ars drone unlock") || l.contains("activate")), said.toString());
    }

    /** A console that may do everything and keeps what it is told. */
    private static org.bukkit.command.ConsoleCommandSender console(List<String> said) {
        return mock(org.bukkit.command.ConsoleCommandSender.class, org.mockito.Mockito.withSettings().defaultAnswer(i -> {
            if (i.getMethod().getName().equals("hasPermission")) {
                return Boolean.TRUE;
            }
            if (i.getMethod().getName().equals("sendMessage") && i.getArguments().length == 1
                    && i.getArguments()[0] instanceof net.kyori.adventure.text.Component c) {
                said.add(tw.sunlittown.turrets.config.Lang.plain(c));
            }
            return org.mockito.Answers.RETURNS_DEFAULTS.answer(i);
        }));
    }

    // ------------------------------------------------------------------ /ars give

    @Test
    void giveHandsOutEachKind() {
        core.playerJoined(bob.id);
        admin.with(tw.sunlittown.ironroost.gun.GunCommand.PERM_GIVE_AMMO);
        run(admin, "give Bob turret burst 2");
        assertEquals(1, bob.received.size(), admin.lastMessage());
        assertEquals("burst", platform.itemTypes.get(bob.received.getFirst()));
        assertEquals(2, platform.itemAmounts.get(bob.received.getFirst()));

        run(admin, "give Bob gun rifle");
        var guns = platform.guns.given.getOrDefault(bob.id, List.of());
        assertEquals(1, guns.size(), admin.lastMessage());
        assertEquals("rifle", platform.guns.data.get(guns.getFirst()).typeId());

        run(admin, "give Bob ammo pistol-round 5");
        assertEquals(5, platform.receivedTotals(bob).get("ammo:pistol-round"), admin.lastMessage());

        run(admin, "give Bob ammo infinite-box");
        assertEquals(1, platform.receivedTotals(bob).get("ammo:infinite-box"), admin.lastMessage());

        run(admin, "give Bob drone machine_gun");
        assertTrue(core.drones().player(bob.id).drones().stream().anyMatch(d -> d.unlocked()), admin.lastMessage());
    }

    @Test
    void vouchersAreGivenOnlyWhileTheyAreOn() {
        run(admin, "voucher give Bob 70");
        assertNull(platform.receivedTotals(bob).get("ammo:voucher"));
        admin.with(IronroostCommand.VOUCHER_PERMISSION);
        run(admin, "voucher give Bob 70");
        assertTrue(admin.lastMessage().contains("vouchers are off"), admin.lastMessage());

        platform.wallet.active = false;
        core.turrets().purse().serverStarted();
        run(admin, "voucher give Bob 70");
        assertEquals(70, platform.receivedTotals(bob).get("ammo:voucher"), admin.lastMessage());
        run(admin, "voucher give Bob 0");
        run(admin, "voucher give Bob many");
        run(admin, "voucher give Nobody 1");
        assertEquals(70, platform.receivedTotals(bob).get("ammo:voucher"));
    }

    @Test
    void giveNeedsThePermissionOfTheOldCommandOfThatKind() {
        core.playerJoined(bob.id);
        String no = tw.sunlittown.turrets.config.Lang.plain(core.turrets().lang().get("command.no-permission"));
        run(bob, "give Bob turret burst");
        assertTrue(bob.lastMessage().contains(no), bob.lastMessage());
        assertTrue(bob.received.isEmpty());
        for (String[] kind : new String[][] {{"gun", "rifle", "ironroost.arsenal.gun.command.give"},
                {"turret", "burst", "ironroost.arsenal.turret.command.give"},
                {"drone", "machine_gun", "ironroost.arsenal.drone.command.unlock"},
                {"ammo", "pistol-round", "ironroost.arsenal.turret.command.giveammo"}}) {
            Mocks.TestPlayer some = Mocks.player(platform, "Some" + kind[0]);
            for (String other : List.of("ironroost.arsenal.gun.command.give", "ironroost.arsenal.turret.command.give",
                    "ironroost.arsenal.drone.command.unlock", "ironroost.arsenal.turret.command.giveammo")) {
                if (!other.equals(kind[2])) {
                    some.with(other);
                }
            }
            run(some, "give Bob " + kind[0] + " " + kind[1]);
            assertTrue(some.lastMessage().contains(no), kind[0] + ": " + some.lastMessage());
            assertTrue(bob.received.isEmpty(), kind[0]);
            assertTrue(platform.receivedTotals(bob).isEmpty(), kind[0]);
            assertTrue(platform.guns.given.getOrDefault(bob.id, List.of()).isEmpty(), kind[0]);
            assertFalse(cmd.onTabComplete(some.player, command, "ars", new String[] {"give", "Bob", ""}).contains(kind[0]));
            assertTrue(cmd.onTabComplete(some.player, command, "ars", new String[] {"give", "Bob", kind[0], ""}).isEmpty());
        }
        assertTrue(core.drones().player(bob.id).drones().stream().noneMatch(d -> d.unlocked()));
    }

    @Test
    void giveAmmoWithOnlyTheGunPermissionRunsTheGunAmmoCommand() {
        Mocks.TestPlayer some = Mocks.player(platform, "Gunner").with(tw.sunlittown.ironroost.gun.GunCommand.PERM_GIVE_AMMO);
        run(some, "give Bob ammo rifle-round 7");
        assertEquals(7, platform.receivedTotals(bob).get("ammo:rifle-round"), some.lastMessage());
        bob.received.clear();
        run(some, "gun ammo Bob pistol-round 7");
        assertEquals(7, platform.receivedTotals(bob).get("ammo:pistol-round"), "the old command gives every kind");
        run(some, "give Bob ammo pistol-round 7");
        assertEquals(14, platform.receivedTotals(bob).get("ammo:pistol-round"), "so /ars give does no more and no less");
    }

    @Test
    void giveWithBadArgumentsOrNamesGivesNothing() {
        core.playerJoined(bob.id);
        for (String line : List.of("give", "give Bob", "give Bob turret", "give Bob thing burst", "give Bob drone machine_gun 2",
                "give Bob turret burst 1 2")) {
            run(admin, line);
            assertTrue(admin.lastMessage().contains("/ars give <player>"), line + ": " + admin.lastMessage());
        }
        for (String line : List.of("give Bob turret nothing", "give Bob gun nothing", "give Bob drone nothing",
                "give Bob ammo nothing", "give Nobody turret burst", "give Nobody gun rifle")) {
            int before = admin.messages.size();
            run(admin, line);
            assertTrue(admin.messages.size() > before, line + " says why");
        }
        assertTrue(bob.received.isEmpty());
        assertTrue(platform.receivedTotals(bob).isEmpty());
        assertTrue(core.drones().player(bob.id).drones().stream().noneMatch(d -> d.unlocked()));
    }

    @Test
    void giveCompletesThePlayerTheKindAndTheName() {
        admin.with(tw.sunlittown.ironroost.gun.GunCommand.PERM_GIVE_AMMO);
        assertTrue(cmd.onTabComplete(admin.player, command, "ars", new String[] {"give", "B"}).contains("Bob"));
        assertEquals(List.of("gun", "turret", "drone", "ammo"),
                cmd.onTabComplete(admin.player, command, "ars", new String[] {"give", "Bob", ""}));
        assertTrue(cmd.onTabComplete(admin.player, command, "ars", new String[] {"give", "Bob", "gun", "ri"}).contains("rifle"));
        assertEquals(List.of("burst"), cmd.onTabComplete(admin.player, command, "ars", new String[] {"give", "Bob", "turret", "bu"}));
        assertTrue(cmd.onTabComplete(admin.player, command, "ars", new String[] {"give", "Bob", "drone", ""}).contains("machine_gun"));
        assertTrue(cmd.onTabComplete(admin.player, command, "ars", new String[] {"give", "Bob", "ammo", ""}).contains("pistol-round"));
        assertTrue(cmd.onTabComplete(bob.player, command, "ars", new String[] {"give", ""}).isEmpty());
    }

    @Test
    void anUnknownGunSubcommandPointsToGunHelp() {
        run(bob, "gun dance");
        assertTrue(bob.lastMessage().contains("/ars gun help"), bob.lastMessage());
    }

    @Test
    void theAmmoListTellsGunAdminsHowToGiveGunAmmo() {
        admin.with(tw.sunlittown.ironroost.gun.GunCommand.PERM_GIVE_AMMO);
        run(admin, "ammo");
        String all = String.join("\n", admin.messages);
        assertTrue(all.contains("/ars turret giveammo"), all);
        assertTrue(all.contains("/ars gun ammo"), all);
        run(bob, "ammo");
        assertFalse(String.join("\n", bob.messages).contains("giveammo"));
        assertFalse(String.join("\n", bob.messages).contains("/ars gun ammo"));
    }

    @Test
    void droneHelpShowsPlayerLinesOnlyToThoseWhoMayUseDrones() {
        run(bob, "drone help");
        String all = String.join("\n", bob.messages);
        assertFalse(all.contains("/ars drone activate"), "the menus do that: " + all);
        assertTrue(all.contains("/ars drone list"), "everyone may list their own drones: " + all);
        bob.messages.clear();
        bob.denied.add("ironroost.arsenal.drone.use");
        run(bob, "drone help");
        all = String.join("\n", bob.messages);
        assertFalse(all.contains("/ars drone activate"), all);
        assertFalse(all.contains("/ars drone list"), all);
    }

    @Test
    void listingYourOwnDronesNeedsDroneUse() {
        bob.denied.add("ironroost.arsenal.drone.use");
        run(bob, "drone list");
        assertTrue(bob.lastMessage().contains(tw.sunlittown.turrets.config.Lang.plain(
                core.turrets().lang().get("drone.no-permission", "type", ""))), bob.lastMessage());
    }

    @Test
    void oneCommandKeepsTheTrustedListForTurretsDronesAndGuns() {
        core.turrets().trust().keeper(tw.sunlittown.turrets.rule.TrustBook.Keeper.NONE);
        var trust = core.turrets().trust();
        run(bob, "trust");
        assertTrue(bob.lastMessage().contains("/ars trust"), bob.lastMessage());
        run(bob, "trust Admin");
        java.util.UUID boss = trust.of(bob.id).keySet().iterator().next();
        assertEquals("Admin", trust.of(bob.id).get(boss));
        run(bob, "trusted");
        assertTrue(bob.lastMessage().contains("Admin"), bob.lastMessage());
        assertEquals(List.of("Admin"), cmd.onTabComplete(bob.player, command, "ars", new String[] {"untrust", ""}));
        run(bob, "untrust admin");
        assertTrue(trust.of(bob.id).isEmpty());
        bob.denied.add("ironroost.arsenal.command.trust");
        run(bob, "trust Admin");
        assertTrue(trust.of(bob.id).isEmpty());
    }

    @Test
    void aControllerFromTheConsoleWithoutAPlayerShowsTheUsage() {
        org.bukkit.command.ConsoleCommandSender console = mock(org.bukkit.command.ConsoleCommandSender.class);
        org.mockito.Mockito.when(console.hasPermission(org.mockito.ArgumentMatchers.anyString())).thenReturn(true);
        cmd.onCommand(console, command, "ars", new String[] {"drone", "controller"});
        var said = org.mockito.ArgumentCaptor.forClass(net.kyori.adventure.text.Component.class);
        org.mockito.Mockito.verify(console).sendMessage(said.capture());
        String text = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(said.getValue());
        assertTrue(text.contains("/ars drone controller [player]"), text);
    }
}
