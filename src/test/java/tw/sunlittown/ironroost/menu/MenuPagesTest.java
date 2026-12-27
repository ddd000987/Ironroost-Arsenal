package tw.sunlittown.ironroost.menu;

import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.ironroost.command.IronroostCommand;
import tw.sunlittown.ironroost.store.UnitRepository.TurretSummary;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.turrets.command.TurretCommand;
import tw.sunlittown.turrets.menu.Button;
import tw.sunlittown.turrets.menu.MenuClick;
import tw.sunlittown.turrets.menu.MenuView;
import tw.sunlittown.turrets.menu.Menus;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/** Going from any page to any other, the lists, the settings of every turret, and the admin pages. */
class MenuPagesTest {

    @TempDir
    Path dir;

    FakePlatform platform;
    IronroostCore core;
    IronroostCommand cmd;
    Mocks.TestPlayer ann;
    Mocks.TestPlayer admin;
    final Command command = mock(Command.class);
    YamlConfiguration layout;

    @BeforeEach
    void setUp() {
        platform = new FakePlatform(dir);
        core = new IronroostCore(platform, new SplittableRandom(1));
        core.start();
        cmd = new IronroostCommand(core, new TurretCommand(core.turrets()));
        ann = join(Mocks.player(platform, "Ann"));
        admin = join(Mocks.admin(platform, "Boss"));
        admin.with("ironroost.arsenal.command.status", "ironroost.arsenal.gun.command.pack", "ironroost.arsenal.gun.command.giveammo");
        layout = YamlConfiguration.loadConfiguration(new InputStreamReader(
                MenuPagesTest.class.getClassLoader().getResourceAsStream("menus.yml"), StandardCharsets.UTF_8));
    }

    @AfterEach
    void stop() {
        core.stop();
    }

    Mocks.TestPlayer join(Mocks.TestPlayer p) {
        core.playerJoined(p.id);
        core.guns().playerJoined(p.player);
        return p;
    }

    void run(Mocks.TestPlayer p, String line) {
        cmd.onCommand(p.player, command, "ars", line.isEmpty() ? new String[0] : line.split(" "));
    }

    String page(Mocks.TestPlayer p) {
        MenuView v = platform.openMenus.get(p.player);
        return v == null ? null : v.page();
    }

    Button button(Mocks.TestPlayer p, String id) {
        return platform.openMenus.get(p.player).at(layout.getInt(page(p) + ".buttons." + id + ".slot", -1));
    }

    List<Button> entries(Mocks.TestPlayer p) {
        MenuView v = platform.openMenus.get(p.player);
        return Menus.slots(layout.get(v.page() + ".buttons.entries.slots")).stream().map(v::at).filter(b -> b != null).toList();
    }

    FakePlatform.Icon icon(Button b) {
        return platform.icons.get(b.icon());
    }

    void click(Mocks.TestPlayer p, Button b, boolean right, boolean shift) {
        MenuView v = platform.openMenus.get(p.player);
        assertNotNull(b, "a button on " + v.page());
        b.click(new MenuClick(p.player, v, v.slotOf(b), right, shift));
    }

    void click(Mocks.TestPlayer p, String id) {
        assertNotNull(button(p, id), id + " on " + page(p));
        click(p, button(p, id), false, false);
    }

    /** Clicks the list's entry whose name or description has this text. */
    void pick(Mocks.TestPlayer p, String text) {
        for (Button b : entries(p)) {
            if (icon(b).name().contains(text) || icon(b).material().contains(text)) {
                click(p, b, false, false);
                return;
            }
        }
        fail(text + " is not on " + page(p) + ": " + entries(p).stream().map(b -> icon(b).name()).toList());
    }

    Turret burst(Mocks.TestPlayer owner, int x, int y, int z) {
        return burst(owner, new BlockPos("world", x, y, z));
    }

    Turret burst(Mocks.TestPlayer owner, BlockPos pos) {
        var type = core.turrets().types().get("burst");
        platform.putBlock(pos, type.block());
        return core.turrets().service().place(owner.player, type, pos);
    }

    String last(Mocks.TestPlayer p) {
        return p.messages.getLast();
    }

    // ------------------------------------------------------------------ moving around

    /** Questions have yes and no. */
    static final Set<String> APART = Set.of("confirm-remove", "upgrade-confirm", "admin-confirm");

    /** The pages of menus.yml (its first section is the shared icons). */
    List<String> pages() {
        return layout.getKeys(false).stream().filter(k -> !k.equals("icons")).toList();
    }

    @Test
    void theSamePartIsInTheSamePlaceOnEveryPage() {
        java.util.Map<String, Integer> places = java.util.Map.of("back", 45, "home", 46, "prev", 48, "next", 50, "info", 49);
        for (String page : pages()) {
            int rows = layout.getInt(page + ".rows");
            assertTrue(rows == 6 || rows == 3, page);
            assertEquals(rows == 3, "small".equals(layout.getString(page + ".background")), page);
            places.forEach((id, slot) -> {
                String at = page + ".buttons." + id + ".slot";
                if (layout.contains(at) && !(page.equals("upgrade") && id.equals("next"))) {
                    int want = rows == 3 ? slot - 27 : slot;
                    // the thing a page is about is on top; a list says how it works between the arrows
                    assertTrue(layout.getInt(at) == want || id.equals("info") && layout.getInt(at) == 4, at);
                }
            });
            if ("list".equals(layout.getString(page + ".background"))) {
                assertEquals(28, Menus.slots(layout.get(page + ".buttons.entries.slots")).size(), page);
            }
        }
    }

    @Test
    void oneIconMeansOneThing() {
        Set<String> used = new java.util.HashSet<>();
        for (String page : pages()) {
            var buttons = layout.getConfigurationSection(page + ".buttons");
            for (String id : buttons.getKeys(false)) {
                for (String key : buttons.getConfigurationSection(id).getKeys(false)) {
                    if (key.equals("icon") || key.startsWith("icon-")) {
                        String icon = buttons.getString(id + "." + key);
                        assertTrue(layout.contains("icons." + icon), page + "." + id + "." + key + ": " + icon);
                        used.add(icon);
                    }
                }
            }
        }
        assertEquals(layout.getConfigurationSection("icons").getKeys(false), used, "no icon is left over");
    }

    @Test
    void everyPageHasAWayBackAndAWayHome() {
        List<String> missing = new ArrayList<>();
        for (String page : pages()) {
            if (APART.contains(page) || page.equals("home")) { // the first page
                continue;
            }
            for (String id : List.of("back", "home")) {
                if (!layout.contains(page + ".buttons." + id) || !core.turrets().menus().factories(page).containsKey(id)) {
                    missing.add(page + " " + id);
                }
            }
        }
        assertEquals(List.of(), missing);
    }

    /** A button in menus.yml nobody registered would silently not be there. */
    @Test
    void everyButtonInTheLayoutDoesSomething() {
        List<String> missing = new ArrayList<>();
        for (String page : pages()) {
            for (String id : layout.getConfigurationSection(page + ".buttons").getKeys(false)) {
                if (!layout.contains(page + ".buttons." + id + ".slots")
                        && !core.turrets().menus().factories(page).containsKey(id)) {
                    missing.add(page + "." + id);
                }
            }
        }
        assertEquals(List.of(), missing);
    }

    @Test
    void backGoesWhereThePlayerCameFrom() {
        run(ann, "");
        click(ann, "drones");
        click(ann, "shop");
        assertEquals("drone-shop", page(ann));
        click(ann, "tab-ammo");
        click(ann, "tab-guns");
        click(ann, "back");
        assertEquals("drones", page(ann), "the tabs are one place");
        click(ann, "trusted");
        click(ann, "add");
        click(ann, "back");
        click(ann, "back");
        click(ann, "back");
        assertEquals("home", page(ann));
        click(ann, "settings");
        click(ann, "trusted");
        click(ann, "back");
        assertEquals("settings", page(ann), "the trusted list was opened from the settings this time");
        click(ann, "trusted");
        click(ann, "add");
        click(ann, "home");
        assertEquals("home", page(ann));
        run(ann, "shop ammo");
        click(ann, "back");
        assertEquals("home", page(ann), "opened by a command: to the page above");
    }

    @Test
    void theWayBackIsNotRememberedWithoutEnd() {
        run(ann, "");
        for (int i = 0; i < 100; i++) {
            click(ann, "settings");
            MenuView v = platform.openMenus.get(ann.player);
            assertTrue(v.before().depth() <= 32);
            core.turrets().menus().build(ann.player, null, "settings");
            click(ann, "back");
        }
        assertEquals("home", page(ann));
    }

    @Test
    void aTurretsOwnPagesGoBackToTheTurret() {
        Turret t = burst(ann, 1, 64, 1);
        core.turrets().menus().open(ann.player, t, Menus.MAIN);
        assertNull(button(ann, "back"), "opened at its block there is nothing to go back to");
        click(ann, "trusted");
        click(ann, "add");
        click(ann, "back");
        click(ann, "back");
        assertEquals("main", page(ann));
        assertSame(t, platform.openMenus.get(ann.player).turret());
        click(ann, "ammo");
        assertEquals("ammo", page(ann));
        click(ann, "back");
        assertEquals("main", page(ann));
        click(ann, "remove");
        click(ann, "cancel");
        assertEquals("main", page(ann));
        assertNull(button(ann, "back"), "the way back is not the question");
        click(ann, "home");
        assertEquals("home", page(ann));
    }

    // ------------------------------------------------------------------ the player's turrets

    @Test
    void theTurretListSaysWhereEachOneIs() {
        run(ann, "turret");
        run(ann, "");
        click(ann, "turrets");
        assertEquals(1, entries(ann).size());
        assertEquals("You have no turrets", icon(entries(ann).getFirst()).name());

        ann.location = new Location(Mocks.WORLD, 0.5, 64, 0.5);
        burst(ann, 0, 64, -200);
        burst(ann, 30, 64, 0);
        burst(ann, new BlockPos("nether", 5, 70, 5));
        burst(admin, 8, 64, 8);
        run(ann, "");
        click(ann, "turrets");
        List<Button> mine = entries(ann);
        assertEquals(3, mine.size(), "only Ann's");
        String near = String.join("\n", icon(mine.getFirst()).lore());
        assertTrue(near.contains("30 64 0") && near.contains("30 blocks (east)"), near);
        String north = String.join("\n", icon(mine.get(1)).lore());
        assertTrue(north.contains("0 64 -200") && north.contains("200 blocks (north)"), north);
        String nether = String.join("\n", icon(mine.get(2)).lore());
        assertTrue(nether.contains("nether") && nether.contains("5 70 5") && !nether.contains("Distance"), nether);
        assertEquals("LODESTONE", icon(mine.getFirst()).material());

        click(ann, mine.getFirst(), false, false);
        assertTrue(last(ann).contains("world 30 64 0") && last(ann).contains("(east)"), last(ann));
        assertEquals("turrets", page(ann), "the menu stays open");
        click(ann, mine.get(2), false, false);
        assertTrue(last(ann).contains("nether 5 70 5") && !last(ann).contains("away"), last(ann));
    }

    @Test
    void directionsGoRoundTheCompass() {
        Location at = new Location(Mocks.WORLD, 0.5, 64, 0.5);
        int[][] to = {{0, -9}, {9, -9}, {9, 0}, {9, 9}, {0, 9}, {-9, 9}, {-9, 0}, {-9, -9}, {1, 0}};
        List<String> found = new ArrayList<>();
        for (int[] d : to) {
            found.add(TurretCards.direction(at, new BlockPos("world", d[0], 80, d[1])));
        }
        assertEquals(List.of("n", "ne", "e", "se", "s", "sw", "w", "nw", "here"), found);
    }

    @Test
    void turretsOnOtherServersAreReadInTheBackgroundAndShownWhenTheyArrive() {
        int[] reads = {0};
        TurretCards cards = core.mainMenus().cards();
        cards.reader = () -> () -> {
            reads[0]++;
            return List.of(new TurretSummary(UUID.randomUUID(), "burst", ann.id, "Ann", 2, "survival", "world", 7, 8, 9),
                    new TurretSummary(UUID.randomUUID(), "burst", admin.id, "Boss", 1, "survival", "world", 1, 2, 3));
        };
        platform.holdAsync = true;
        run(ann, "");
        click(ann, "turrets");
        assertEquals("You have no turrets", icon(entries(ann).getFirst()).name());
        platform.holdAsync = false;
        platform.heldAsync.forEach(Runnable::run);
        platform.heldAsync.clear();
        assertEquals(1, entries(ann).size());
        String lore = String.join("\n", icon(entries(ann).getFirst()).lore());
        assertTrue(lore.contains("survival") && lore.contains("7 8 9"), lore);
        click(ann, entries(ann).getFirst(), false, false);
        assertTrue(last(ann).contains("survival") && last(ann).contains("7 8 9"), last(ann));
        click(ann, "back");
        assertEquals("home", page(ann), "drawing the page again kept its way back");
        click(ann, "turrets");
        assertEquals(1, reads[0], "not read again at every click");
        platform.now += TurretCards.REFRESH_MILLIS;
        click(ann, "back");
        click(ann, "turrets");
        assertEquals(2, reads[0]);
    }

    // ------------------------------------------------------------------ settings

    @Test
    void oneSwitchChangesEveryTurretOfThePlayer() {
        Turret a = burst(ann, 1, 64, 1);
        Turret b = burst(ann, 9, 64, 9);
        Turret other = burst(admin, 20, 64, 20);
        a.settings().setEnabled(false);
        run(ann, "");
        click(ann, "settings");
        assertTrue(icon(button(ann, "all-status")).name().contains("some on"), icon(button(ann, "all-status")).name());
        click(ann, "all-status");
        assertTrue(a.settings().enabled() && b.settings().enabled(), "some on: a click turns all on");
        click(ann, "all-status");
        assertFalse(a.settings().enabled() || b.settings().enabled());
        assertTrue(other.settings().enabled(), "not someone else's");
        assertTrue(last(ann).contains("2"), last(ann));
        boolean before = a.settings().targets(TargetCategory.ANIMALS);
        click(ann, "all-target-animals");
        assertEquals(!before, a.settings().targets(TargetCategory.ANIMALS));
        assertEquals(!before, b.settings().targets(TargetCategory.ANIMALS));
        click(ann, "all-peacekeeping");
        assertTrue(core.turrets().rules().isPeacekeeping(a) && core.turrets().rules().isPeacekeeping(b));
    }

    @Test
    void thePackTheServerSendsIsSwitchedOffInTheSettings() throws Exception {
        java.nio.file.Path config = dir.resolve("config.yml");
        java.nio.file.Files.writeString(config, java.nio.file.Files.readString(config)
                .replace("    delivery: none\n    url: \"\"", "    delivery: url\n    url: \"https://files.example.com/pack.zip\""));
        core.turrets().reload();
        assertTrue(core.guns().pack().sending());
        run(ann, "");
        click(ann, "settings");
        assertTrue(icon(button(ann, "pack")).name().contains("Server resource pack: on"), icon(button(ann, "pack")).name());
        click(ann, "pack");
        assertTrue(icon(button(ann, "pack")).name().contains("Server resource pack: off"), icon(button(ann, "pack")).name());
        assertTrue(core.guns().pack().ownPack(ann.id));
        click(ann, "pack");
        assertTrue(icon(button(ann, "pack")).name().contains("Server resource pack: on"), icon(button(ann, "pack")).name());
        assertFalse(core.guns().pack().ownPack(ann.id));
    }

    @Test
    void whoUsesTheModsPackIsToldWhereToChangeIt() {
        core.guns().pack().companionJoined(ann.player, "vanilla", "");
        run(ann, "");
        click(ann, "settings");
        FakePlatform.Icon icon = icon(button(ann, "pack"));
        assertTrue(icon.name().contains("from the mod"), icon.name());
        assertTrue(icon.lore().toString().contains("Resource Packs"), icon.lore().toString());
        assertEquals(Button.Kind.SHOWN, button(ann, "pack").kind());
        core.guns().pack().companionJoined(ann.player, "", "");
        run(ann, "");
        click(ann, "settings");
        assertTrue(icon(button(ann, "pack")).name().contains("not installed"), icon(button(ann, "pack")).name());
    }

    @Test
    void thePackSwitchShowsWhatThePlayerHearsAndIsSaved() {
        run(ann, "");
        click(ann, "settings");
        assertTrue(icon(button(ann, "pack")).name().contains("not installed"), icon(button(ann, "pack")).name());
        click(ann, "pack");
        assertTrue(last(ann).contains("resource pack installed"), last(ann));
        assertFalse(icon(button(ann, "pack")).name().contains("not installed"), icon(button(ann, "pack")).name());
        assertTrue(core.guns().pack().usesPackSounds(ann.id));
        click(ann, "pack");
        assertTrue(icon(button(ann, "pack")).name().contains("not installed"), icon(button(ann, "pack")).name());
        assertFalse(core.guns().pack().usesPackSounds(ann.id));
    }

    @Test
    void withoutTurretsTheSwitchesSaySo() {
        run(ann, "");
        click(ann, "settings");
        click(ann, "all-status");
        assertTrue(last(ann).contains("no turrets"), last(ann));
        assertEquals("settings", page(ann));
    }

    @Test
    void theTrustedListIsOneAndTheSameFromEverywhere() {
        Turret a = burst(ann, 1, 64, 1);
        var trust = core.turrets().trust();
        UUID away = UUID.randomUUID();
        platform.known.put("gone", new Platform.KnownPlayer(away, "Gone"));
        run(ann, "");
        click(ann, "settings");
        click(ann, "trusted");
        click(ann, "add");
        pick(ann, "Boss");
        assertTrue(trust.trusts(ann.id, admin.id));
        assertTrue(entries(ann).isEmpty(), "nobody else is online");

        click(ann, "by-name");
        platform.answer.accept(" gone ");
        assertTrue(trust.trusts(ann.id, away));
        assertEquals("trusted-add", page(ann), "the page is back after typing");
        click(ann, "by-name");
        platform.answer.accept("nobody");
        assertTrue(last(ann).contains("nobody"), last(ann));
        click(ann, "by-name");
        platform.answer.accept(null);
        assertEquals("trusted-add", page(ann), "and after cancelling");

        run(ann, "drone menu");
        click(ann, "trusted");
        assertEquals("trusted", page(ann));
        assertEquals(2, entries(ann).size());
        core.turrets().menus().open(ann.player, a, Menus.MAIN);
        click(ann, "trusted");
        pick(ann, "Gone");
        assertFalse(trust.trusts(ann.id, away));
        assertTrue(trust.trusts(ann.id, admin.id));
        assertEquals(1, entries(ann).size());
    }

    @Test
    void aParkedDroneIsMovedFromItsPage() {
        core.drones().unlock(ann.player, "machine_gun");
        core.drones().summon(ann.player, "machine_gun");
        run(ann, "drone");
        assertEquals("drone", page(ann));
        assertNull(button(ann, "move"), "it follows");
        click(ann, "park");
        ann.location = new Location(Mocks.WORLD, 5, 64, 5);
        int before = ann.messages.size();
        click(ann, "move");
        assertTrue(ann.messages.size() > before);
        assertEquals("drone", page(ann));
    }

    // ------------------------------------------------------------------ admin pages

    @Test
    void playersHaveNoAdminPage() {
        run(ann, "");
        assertNull(button(ann, "admin"));
        burst(admin, 1, 64, 1);
        core.turrets().menus().open(ann.player, null, "admin-turrets");
        assertTrue(entries(ann).isEmpty(), "nor anything on its pages");
        core.turrets().menus().open(ann.player, null, "admin");
        for (String id : List.of("give", "turrets", "drones", "pardon", "prune", "status", "pack", "rebuild", "reload")) {
            assertNull(button(ann, id), id);
        }
        core.turrets().menus().open(ann.player, null, "admin-give", 0, "Ann|gun|1|1");
        assertTrue(entries(ann).isEmpty());
    }

    @Test
    void someoneWithOnePermissionSeesOnlyThatButton() {
        ann.with("ironroost.arsenal.turret.command.pardon");
        run(ann, "");
        click(ann, "admin");
        assertNotNull(button(ann, "pardon"));
        for (String id : List.of("give", "turrets", "drones", "prune", "status", "pack", "rebuild", "reload")) {
            assertNull(button(ann, id), id);
        }
        click(ann, "pardon");
        pick(ann, "Boss");
        assertTrue(last(ann).contains("Boss"), last(ann));
    }

    @Test
    void thingsAreGivenInTheAmountAndLevelChosen() {
        run(admin, "");
        click(admin, "admin");
        click(admin, "give");
        pick(admin, "Ann");
        assertEquals("admin-give", page(admin));
        click(admin, entries(admin).getFirst(), false, false);
        assertEquals(1, platform.guns.given.get(ann.id).size(), "a gun");

        click(admin, "kind-turret");
        click(admin, "amount");
        click(admin, "level");
        ann.received.clear();
        pick(admin, "LODESTONE");
        assertEquals(1, ann.received.size());
        assertEquals("burst", platform.itemTypes.get(ann.received.getFirst()));
        assertEquals(5, platform.itemAmounts.get(ann.received.getFirst()));
        assertEquals("admin-give", page(admin), "another click gives again");

        click(admin, "kind-ammo");
        assertNull(button(admin, "level"));
        ann.received.clear();
        click(admin, entries(admin).getFirst(), false, false);
        assertFalse(ann.received.isEmpty());

        click(admin, "kind-drone");
        assertNull(button(admin, "amount"), "a drone is unlocked, not counted");
        assertEquals(core.drones().types().size(), entries(admin).size());
        click(admin, entries(admin).getFirst(), false, false);
        assertEquals(1, core.drones().player(ann.id).drones().stream().filter(d -> d.unlocked()).count());
        int before = admin.messages.size();
        click(admin, "controller");
        assertTrue(admin.messages.size() > before);
        click(admin, "back");
        assertEquals("admin-give-player", page(admin), "the settings on the page are no places of their own");
    }

    @Test
    void anAdminLooksAfterAnyTurret() {
        Turret t = burst(ann, 3, 64, 4);
        burst(admin, 30, 64, 40);
        run(admin, "");
        click(admin, "admin");
        click(admin, "turrets");
        assertEquals(2, entries(admin).size());
        click(admin, "owners");
        pick(admin, "Ann");
        assertEquals("admin-turrets", page(admin));
        assertEquals(1, entries(admin).size());
        click(admin, entries(admin).getFirst(), false, false);
        assertEquals("admin-turret", page(admin));

        click(admin, "level");
        assertEquals(2, t.level());
        click(admin, button(admin, "level"), true, false);
        assertEquals(1, t.level());
        click(admin, button(admin, "level"), true, false);
        assertEquals(1, t.level(), "not below 1");
        click(admin, button(admin, "level"), false, true);
        platform.answer.accept("3");
        assertEquals(3, t.level());
        assertEquals("admin-turret", page(admin));

        click(admin, "ammo");
        long cap = core.turrets().ammo().capacity(t, core.turrets().types().get("burst"));
        assertEquals(cap, t.ammo());
        click(admin, button(admin, "ammo"), true, false);
        assertEquals(0, t.ammo());
        click(admin, button(admin, "ammo"), false, true);
        platform.answer.accept("12");
        assertEquals(12, t.ammo());

        core.turrets().health().set(t, 3);
        click(admin, "health");
        assertEquals(core.turrets().health().max(t, core.turrets().types().get("burst")),
                core.turrets().health().current(t, core.turrets().types().get("burst")), 1e-6);

        click(admin, "open");
        assertEquals("main", page(admin));
        core.turrets().menus().open(admin.player, null, "admin-turrets");
        pick(admin, "Burst");
        click(admin, "tp");
        assertNull(page(admin), "the menu closes");
        assertEquals(1, platform.teleports.size());
    }

    @Test
    void removingATurretAsksFirstAndGoesBackToTheList() {
        Turret t = burst(ann, 3, 64, 4);
        run(admin, "");
        click(admin, "admin");
        click(admin, "turrets");
        click(admin, entries(admin).getFirst(), false, false);
        click(admin, "remove");
        assertEquals("admin-confirm", page(admin));
        click(admin, "cancel");
        assertEquals("admin-turret", page(admin));
        assertNotNull(core.turrets().turrets().byId(t.id()));
        click(admin, "remove");
        click(admin, "confirm");
        assertNull(core.turrets().turrets().byId(t.id()));
        assertEquals("admin-turrets", page(admin));
        assertEquals("No turrets", icon(entries(admin).getFirst()).name());
        click(admin, "back");
        assertEquals("admin", page(admin));
    }

    @Test
    void aTurretGoneMeanwhileIsNotChanged() {
        Turret t = burst(ann, 3, 64, 4);
        run(admin, "");
        click(admin, "admin");
        click(admin, "turrets");
        click(admin, entries(admin).getFirst(), false, false);
        run(ann, "turret remove " + t.id());
        cmd.onCommand(admin.player, command, "ars", new String[] {"turret", "remove", t.id().toString()});
        click(admin, "level");
        assertEquals("admin-turrets", page(admin));
        assertTrue(last(admin).contains("has been removed"), last(admin));
    }

    @Test
    void aPlayersDronesAreUnlockedLevelledAndGrouped() {
        run(admin, "");
        click(admin, "admin");
        click(admin, "drones");
        pick(admin, "Ann");
        assertEquals("admin-drones", page(admin));
        assertEquals(core.drones().types().size(), entries(admin).size());
        click(admin, entries(admin).getFirst(), false, false);
        String type = core.drones().types().keySet().iterator().next();
        assertNull(button(admin, "lock"));
        click(admin, "unlock");
        assertTrue(core.drones().player(ann.id).drone(type).unlocked());
        assertNull(button(admin, "unlock"));
        click(admin, "level");
        assertEquals(2, core.drones().player(ann.id).drone(type).level());
        click(admin, "lock");
        assertFalse(core.drones().player(ann.id).drone(type).unlocked());
        click(admin, "back");
        click(admin, "group");
        click(admin, "by-name");
        platform.answer.accept("vip");
        assertEquals("vip", core.drones().player(ann.id).savedGroup());
        pick(admin, "default");
        assertEquals("default", core.drones().player(ann.id).savedGroup());
        click(admin, "back");
        assertEquals("admin-drones", page(admin));
    }

    @Test
    void aPlayerWhoIsNotHereIsPickedByName() {
        UUID away = UUID.randomUUID();
        platform.known.put("gone", new Platform.KnownPlayer(away, "Gone"));
        run(admin, "");
        click(admin, "admin");
        click(admin, "drones");
        click(admin, "by-name");
        platform.answer.accept("nobody");
        assertEquals("admin-drone-player", page(admin));
        click(admin, "by-name");
        platform.answer.accept("gone");
        assertEquals("admin-drones", page(admin));
        click(admin, entries(admin).getFirst(), false, false);
        assertNotNull(button(admin, "unlock"));
        assertNotNull(button(admin, "lock"), "its state isn't known here");
        click(admin, "unlock");
        assertTrue(last(admin).contains("Gone"), last(admin));
        click(admin, "level");
        platform.answer.accept("2");
        assertTrue(last(admin).contains("2"), last(admin));
    }

    @Test
    void theAdminPageShowsTheStatusAndLooksAfterThePlugin() {
        run(admin, "");
        click(admin, "admin");
        assertTrue(icon(button(admin, "status")).lore().size() > 5);
        int before = admin.messages.size();
        click(admin, "status");
        assertTrue(admin.messages.size() > before + 5, "all of it in the chat");
        before = admin.messages.size();
        click(admin, "reload");
        assertTrue(admin.messages.size() > before);
        assertEquals("admin", page(admin));
        click(admin, "prune");
        assertTrue(last(admin).contains("0"), last(admin));
        assertFalse(icon(button(admin, "pack")).lore().isEmpty());
        click(admin, "rebuild");
        assertEquals("admin-confirm", page(admin));
        before = admin.messages.size();
        click(admin, "confirm");
        assertTrue(admin.messages.size() > before);
        assertEquals("admin", page(admin));
    }
}
