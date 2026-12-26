package tw.sunlittown.turrets.command;

import tw.sunlittown.turrets.testkit.LegacyAmmo;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class CommandTest {

    @TempDir
    Path dir;
    TestCore t;
    TurretCommand cmd;
    Mocks.TestPlayer bob;
    Mocks.TestPlayer admin;
    final Command command = mock(Command.class);

    @BeforeEach
    void setUp() {
        LegacyAmmo.install(dir);
        t = new TestCore(dir);
        cmd = new TurretCommand(t.core);
        bob = Mocks.player(t.platform, "Bob");
        admin = Mocks.admin(t.platform, "Admin");
    }

    void run(Mocks.TestPlayer p, String line) {
        cmd.onCommand(p.player, command, "st", line.isEmpty() ? new String[0] : line.split(" "));
    }

    @Test
    void helpListsOnlyWhatYouMayUse() {
        run(bob, "help");
        String all = String.join("\n", bob.messages);
        assertTrue(all.contains("/st list"), all);
        for (String hidden : List.of("setlevel", "setammo", "sethealth", "remove", "tp ", "pardon", "give", "trust", "reload")) {
            assertFalse(all.contains(hidden), hidden + " in " + all);
        }
        run(admin, "help");
        String admins = String.join("\n", admin.messages);
        for (String shown : List.of("setlevel [id]", "setammo [id]", "sethealth [id]", "info", "list", "tp", "remove",
                "pardon", "types")) {
            assertTrue(admins.contains(shown), shown + " in " + admins);
        }
        for (String hidden : List.of("/st give", "/st trust", "/st reload")) {
            assertFalse(admins.contains(hidden), hidden + " in " + admins);
        }
    }

    @Test
    void withoutArgumentsAPlayerGetsTheirTurretsAndTheConsoleTheHelp() {
        Turret mine = t.place(bob, TestCore.pos(1, 64, 1));
        run(bob, "");
        assertTrue(String.join("\n", bob.messages).contains(mine.shortId()), bob.lastMessage());

        List<net.kyori.adventure.text.Component> got = new java.util.ArrayList<>();
        CommandSender console = mock(CommandSender.class, org.mockito.Mockito.withSettings().defaultAnswer(i -> {
            if (i.getMethod().getName().equals("hasPermission")) {
                return Boolean.TRUE;
            }
            if (i.getMethod().getName().equals("sendMessage") && i.getArguments().length == 1
                    && i.getArguments()[0] instanceof net.kyori.adventure.text.Component c) {
                got.add(c);
            }
            return org.mockito.Answers.RETURNS_DEFAULTS.answer(i);
        }));
        cmd.onCommand(console, command, "st", new String[0]);
        String help = got.stream().map(tw.sunlittown.turrets.config.Lang::plain).collect(java.util.stream.Collectors.joining("\n"));
        assertTrue(help.contains("/st sethealth [id]"), help);
    }

    @Test
    void theTurretLookedAtStandsInForALeftOutId() {
        Turret turret = t.place(bob, TestCore.pos(0, 64, 0));
        Turret other = t.place(bob, TestCore.pos(5, 64, 0));
        run(admin, "setlevel 3");
        assertEquals(t.msg("command.look-at-turret"), admin.lastMessage(), "looking at nothing");
        assertEquals(1, turret.level());

        admin.lookingAt = Mocks.block(turret.pos(), Material.LODESTONE);
        run(admin, "setlevel 3");
        assertEquals(3, turret.level(), admin.lastMessage());
        run(admin, "setammo 40");
        assertEquals(40, turret.ammo());
        run(admin, "sethealth 7");
        assertEquals(7, t.core.health().current(turret, t.core.types().get(turret.typeId())));
        run(admin, "sethealth full");
        assertEquals(t.core.health().max(turret, t.core.types().get(turret.typeId())), t.core.health().current(turret, t.core.types().get(turret.typeId())));

        run(admin, "setlevel " + other.shortId() + " 4");
        assertEquals(4, other.level(), "with an id it is that one, whatever is looked at");
        assertEquals(3, turret.level());

        run(admin, "setlevel");
        assertEquals(t.msg("usage.setlevel-looked", "label", "st"), admin.lastMessage());
        run(bob, "setlevel 5");
        assertEquals(t.msg("command.no-permission"), bob.lastMessage());
        assertEquals(3, turret.level());
    }

    @Test
    void theUpperHalfOfALargeTurretCountsAsLookingAtIt() {
        Turret turret = t.place(bob, TestCore.pos(0, 64, 0));
        org.bukkit.entity.Interaction upper = mock(org.bukkit.entity.Interaction.class);
        t.platform.visuals.upperHalves.put(upper, turret.id());
        org.mockito.Mockito.when(admin.player.getTargetEntity(org.mockito.ArgumentMatchers.anyInt())).thenReturn(upper);
        run(admin, "setlevel 2");
        assertEquals(2, turret.level(), "no block under the crosshair, only the upper half: " + admin.lastMessage());
        run(admin, "setammo 25");
        assertEquals(25, turret.ammo());
        run(admin, "sethealth 9");
        assertEquals(9, t.core.health().current(turret, t.core.types().get(turret.typeId())));
        run(admin, "remove");
        assertNull(t.core.turrets().byId(turret.id()), "info and remove look the same way");
    }

    @Test
    void removingATurretFarAwayLoadsItsChunkAndDropsItsAmmo() {
        var at = TestCore.pos(100, 64, 0);
        Turret turret = t.placeNew(bob, at);
        t.platform.putItem(bob.player, 0, "ARROW", null, 70);
        t.core.ammo().depositAll(bob.player, turret);
        List<Turret> told = new java.util.ArrayList<>();
        t.core.service().removalHooks.add((gone, how, by) -> told.add(gone));
        t.platform.unloadedChunks.add("world:6:0");
        run(admin, "remove " + turret.shortId());
        t.platform.runRepeating();
        assertNull(t.core.turrets().byId(turret.id()));
        assertTrue(t.platform.isLoaded(at));
        assertFalse(t.platform.blocks.containsKey(at), "its block is cleared");
        assertEquals(java.util.Map.of("ARROW", 70), t.platform.droppedTotals());
        assertEquals(List.of(turret), told);
    }

    @Test
    void normalPlayersCannotGiveOrReload() {
        run(bob, "give Bob burst");
        assertEquals(t.msg("command.no-permission"), bob.lastMessage());
        assertTrue(bob.received.isEmpty());
        run(bob, "reload");
        assertEquals(t.msg("command.no-permission"), bob.lastMessage());
    }

    @Test
    void giveHandsOutItemsInStacks() throws Exception {
        run(admin, "give Bob burst 70");
        assertEquals(t.msg("command.bad-amount", "max", 64), admin.lastMessage(), "64 at most by default");
        Files.writeString(dir.resolve("config.yml"),
                Files.readString(dir.resolve("config.yml")).replace("give-max-amount: 64", "give-max-amount: 200"));
        t.core.reload();
        run(admin, "give Bob burst 70");
        assertEquals(2, bob.received.size());
        assertEquals(64, t.platform.itemAmounts.get(bob.received.get(0)));
        assertEquals(6, t.platform.itemAmounts.get(bob.received.get(1)));
        assertNotNull(bob.lastMessage());
        run(admin, "give Bob burst 0");
        assertEquals(t.msg("command.bad-amount", "max", 200), admin.lastMessage());
        run(admin, "give Bob nope");
        assertTrue(admin.lastMessage().contains("nope"));
        run(admin, "give Nobody burst");
        assertEquals(t.msg("command.player-not-found", "player", "Nobody"), admin.lastMessage());
        run(admin, "give Bob");
        assertEquals(t.msg("usage.give", "label", "st"), admin.lastMessage());
    }

    @Test
    void listShowsOwnTurretsAndOthersNeedPermission() {
        Turret a = t.place(bob, TestCore.pos(1, 64, 1));
        t.place(admin, TestCore.pos(5, 64, 5));
        run(bob, "list");
        String out = String.join("\n", bob.messages);
        assertTrue(out.contains(a.shortId()), out);
        run(bob, "list Admin");
        assertEquals(t.msg("command.no-permission"), bob.lastMessage());
        admin.messages.clear();
        run(admin, "list all");
        assertEquals(3, admin.messages.size(), "header and two lines: " + admin.messages);
    }

    @Test
    void listPages() {
        for (int i = 0; i < 10; i++) {
            t.place(bob, TestCore.pos(i * 3, 64, 0));
        }
        bob.messages.clear();
        run(bob, "list");
        assertEquals(1 + 8 + 1, bob.messages.size(), "header, 8 lines, next-page hint");
        bob.messages.clear();
        run(bob, "list 2");
        assertEquals(1 + 2, bob.messages.size());
    }

    @Test
    void infoByIdOrByLooking() {
        Turret a = t.place(bob, TestCore.pos(1, 64, 1));
        run(bob, "info " + a.shortId());
        assertTrue(String.join("\n", bob.messages).contains(a.id().toString()));
        bob.messages.clear();
        bob.lookingAt = Mocks.block(a.pos(), Material.LODESTONE);
        run(bob, "info");
        assertTrue(String.join("\n", bob.messages).contains(a.id().toString()));
        run(bob, "info zzzzzz");
        assertEquals(t.msg("command.turret-not-found", "id", "zzzzzz"), bob.lastMessage());
        Mocks.TestPlayer eve = Mocks.player(t.platform, "Eve");
        run(eve, "info " + a.shortId());
        assertEquals(t.msg("menu.not-yours", "owner", "Bob"), eve.lastMessage());
    }

    @Test
    void adminRemoveClearsTheBlockAndTellsTheOwner() {
        Turret a = t.place(bob, TestCore.pos(1, 64, 1));
        run(admin, "remove " + a.shortId());
        assertNull(t.core.turrets().byId(a.id()));
        assertFalse(t.platform.blocks.containsKey(a.pos()));
        assertEquals(t.msg("remove.owner-notice", "id", a.shortId(), "x", 1, "y", 64, "z", 1), bob.lastMessage());
    }

    @Test
    void tpGoesToTheTurret() {
        Turret a = t.place(bob, TestCore.pos(1, 64, 1));
        run(admin, "tp " + a.shortId());
        assertEquals(List.of("Admin->" + a.pos()), t.platform.teleports);
    }

    @Test
    void reloadReadsFilesAndKeepsTurrets() throws Exception {
        Turret a = t.place(bob, TestCore.pos(1, 64, 1));
        Files.writeString(dir.resolve("turrets/burst.yml"),
                Files.readString(dir.resolve("turrets/burst.yml")).replace("range: 12", "range: 20"));
        run(admin, "reload");
        assertEquals(20, t.burst().stats(1).range());
        assertNotNull(t.core.turrets().byId(a.id()));
        assertEquals(t.msg("reload.done", "types", 8, "problems", 0), admin.lastMessage());
    }

    @Test
    void aRefusedReloadSaysSoFirstAndListsWhatToFix() throws Exception {
        // warnings ahead of the error: the refusal and the error must still be what the admin sees
        Files.writeString(dir.resolve("turrets/burst.yml"), Files.readString(dir.resolve("turrets/burst.yml"))
                .replace("    range: 12\n", "    range: 2000\n    max-targets: 1.5\n    accuracy: 7\n")
                .replace("weapon: burst", "weapon: lazer"));
        run(admin, "reload");
        List<String> errors = t.core.reloadErrors();
        assertEquals(1, errors.size(), errors.toString());
        assertEquals(t.msg("reload.refused", "problems", 1), admin.messages.get(admin.messages.size() - 2));
        assertTrue(admin.lastMessage().contains("lazer"), admin.lastMessage());
        assertEquals(12, t.burst().stats(1).range(), "nothing changed");

        Files.writeString(dir.resolve("turrets/burst.yml"),
                Files.readString(dir.resolve("turrets/burst.yml")).replace("weapon: lazer", "weapon: burst"));
        run(admin, "reload");
        assertEquals(List.of(), t.core.reloadErrors(), "a reload that went through has no refusal left over");
    }

    @Test
    void theTypeListNamesEachTypesWeapon() {
        run(admin, "types");
        assertTrue(admin.messages.stream().anyMatch(m -> m.startsWith("burst") && m.contains("LODESTONE") && m.contains("weapon burst")),
                admin.messages.toString());
        assertTrue(admin.messages.stream().noneMatch(m -> m.contains("hitscan")), "not the behavior, which 0.2.0 didn't show");
    }

    @Test
    void consoleCanUseIdCommands() {
        Turret a = t.place(bob, TestCore.pos(1, 64, 1));
        CommandSender console = mock(CommandSender.class, org.mockito.Mockito.withSettings().defaultAnswer(i ->
                i.getMethod().getName().equals("hasPermission") ? Boolean.TRUE : org.mockito.Answers.RETURNS_DEFAULTS.answer(i)));
        assertTrue(cmd.onCommand(console, command, "st", new String[]{"remove", a.shortId()}));
        assertNull(t.core.turrets().byId(a.id()));
        assertTrue(cmd.onCommand(console, command, "st", new String[]{"list", "all"}));
        assertTrue(cmd.onCommand(console, command, "st", new String[]{"give", "Bob", "burst"}));
        assertEquals(1, bob.received.size());
    }

    @Test
    void tabCompletion() {
        List<String> subs = cmd.onTabComplete(bob.player, command, "st", new String[]{""});
        assertEquals(List.of("types", "list", "info"), subs);
        assertEquals(List.of("types", "list", "info", "tp", "remove", "setlevel", "setammo", "sethealth", "pardon"),
                cmd.onTabComplete(admin.player, command, "st", new String[]{""}), "give and giveammo are /ars give");
        // hidden subcommands still complete their arguments once typed

        assertEquals(List.of("burst"), cmd.onTabComplete(admin.player, command, "st", new String[]{"give", "Bob", "b"}));
        assertTrue(cmd.onTabComplete(admin.player, command, "st", new String[]{"give", "B"}).contains("Bob"));
    }

    @Test
    void giveAmmoGivesTheItems() {
        run(admin, "giveammo Bob shell 3");
        assertEquals(java.util.Map.of("ammo:shell", 3), t.platform.receivedTotals(bob));
        assertTrue(bob.lastMessage().contains("3"), bob.lastMessage());
        run(admin, "giveammo Bob arrow 100");
        assertEquals(100, t.platform.receivedTotals(bob).get("ARROW"), "two stacks: 64 + 36");
        assertEquals(2, bob.received.stream().filter(i -> "ARROW".equals(
                t.platform.madeItems.get(i) == null ? null : t.platform.madeItems.get(i).material())).count());
        run(admin, "giveammo Bob nothing");
        assertTrue(admin.lastMessage().contains("arrow"), admin.lastMessage());
        run(bob, "giveammo Bob arrow");
        assertEquals(t.msg("command.no-permission"), bob.lastMessage());
        assertEquals(List.of("arrow", "spectral", "shell", "tnt", "light", "energy", "warhead", "guided", "fuel", "medical",
                        "shield_cell", "phase_cell", "pistol-round", "rifle-round", "shotgun-shell", "sniper-round", "rocket",
                        "iron-nugget", "copper-nugget", "infinite-box", "ammo-bag", "ammo-crate"),
                cmd.onTabComplete(admin.player, command, "st", new String[]{"giveammo", "Bob", ""}));
    }

    @Test
    void setLevelAndSetAmmo() {
        tw.sunlittown.turrets.model.Turret turret = t.place(bob, TestCore.pos(0, 64, 0));
        run(admin, "setlevel " + turret.shortId() + " 4");
        assertEquals(4, turret.level());
        run(admin, "setlevel " + turret.shortId() + " 9");
        assertEquals(4, turret.level());
        assertEquals(t.msg("command.bad-level", "max", 5), admin.lastMessage());
        run(admin, "setammo " + turret.shortId() + " 100");
        assertEquals(100, turret.ammo());
        run(admin, "setammo " + turret.shortId() + " 99999");
        assertEquals(100, turret.ammo());
        run(bob, "setlevel " + turret.shortId() + " 5");
        assertEquals(4, turret.level(), "players can't");
        assertEquals(List.of("1", "2", "3", "4", "5"),
                cmd.onTabComplete(admin.player, command, "st", new String[]{"setlevel", turret.shortId(), ""}));
    }

    @Test
    void giveCanMakeAnUpgradedItem() {
        run(admin, "give Bob burst 1 3");
        org.bukkit.inventory.ItemStack item = bob.received.getLast();
        assertEquals(3, t.platform.levelOf(item));
        run(admin, "give Bob burst 1 6");
        assertEquals(t.msg("command.bad-level", "max", 5), admin.lastMessage());
    }

    @Test
    void infoShowsAmmoAndLevel() {
        tw.sunlittown.turrets.model.Turret turret = t.placeNew(bob, TestCore.pos(0, 64, 0));
        run(bob, "info " + turret.shortId());
        String all = String.join("\n", bob.messages);
        assertTrue(all.contains("32/256"), all);
        assertTrue(all.contains("1/5"), all);
    }

    @Test
    void removingByCommandDropsTheAmmoThatWasPutIn() {
        tw.sunlittown.turrets.model.Turret turret = t.placeNew(bob, TestCore.pos(0, 64, 0));
        t.platform.putItem(bob.player, 0, "ARROW", null, 5);
        t.core.ammo().depositAll(bob.player, turret);
        run(admin, "remove " + turret.shortId());
        assertEquals(java.util.Map.of("ARROW", 5), t.platform.droppedTotals());
    }

    @Test
    void aPlayerNamedLikeAListWordSeesNobodyElsesTurrets() {
        Turret hidden = t.place(bob, TestCore.pos(1, 64, 1));
        for (String name : List.of("All", "Network")) {
            Mocks.TestPlayer p = Mocks.player(t.platform, name);
            run(p, "list " + name);
            assertEquals(t.msg("command.no-permission"), p.lastMessage());
            assertFalse(String.join("\n", p.messages).contains(hidden.shortId()));
        }
    }
}
