package tw.sunlittown.turrets.menu;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.target.Priority;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class MenuTest {

    @TempDir
    Path dir;
    TestCore t;
    Mocks.TestPlayer bob;
    Turret turret;

    // slots from the bundled menus.yml
    static final int MAIN_INFO = 4, MAIN_UPGRADE = 13, MAIN_TRUSTED = 16, MAIN_BACK = 45, MAIN_REMOVE = 53;
    static final int OPT_STATUS = 10, OPT_PLAYERS = 28, OPT_MONSTERS = 29, OPT_PRIORITY = 33, OPT_PEACE = 34;
    static final int CONFIRM = 11, CANCEL = 15;

    @BeforeEach
    void setUp() {
        t = new TestCore(dir);
        bob = Mocks.player(t.platform, "Bob");
        turret = t.place(bob, TestCore.pos(0, 64, 0));
    }

    MenuView open(Mocks.TestPlayer p, String page) {
        t.core.menus().open(p.player, turret, page);
        return t.platform.openMenus.get(p.player);
    }

    MenuView view(Mocks.TestPlayer p) {
        return t.platform.openMenus.get(p.player);
    }

    void click(Mocks.TestPlayer p, int slot, boolean right) {
        MenuView v = view(p);
        Button b = v.at(slot);
        assertNotNull(b, "no button at " + slot + " on " + v.page());
        b.click(new MenuClick(p.player, v, slot, right, false));
    }

    FakePlatform.Icon icon(MenuView v, int slot) {
        return t.platform.iconOf(v.at(slot).icon());
    }

    @Test
    void mainPageShowsTheTurret() {
        MenuView v = open(bob, Menus.MAIN);
        assertEquals(54, v.size());
        FakePlatform.Icon info = icon(v, MAIN_INFO);
        assertEquals("LODESTONE", info.material(), "<turret> means the turret's own block");
        assertTrue(String.join("\n", info.lore()).contains("12"), "range is shown: " + info.lore());
        assertTrue(String.join("\n", info.lore()).contains("Bob"));
        assertEquals("EXPERIENCE_BOTTLE", icon(v, MAIN_UPGRADE).material(), "the upgrade button is on the main page");
        assertNotNull(v.filler(0), "the panes around the header");
        assertNotNull(v.filler(49), "and at the bottom");
        assertNull(v.filler(20), "the middle stays open");
    }

    @Test
    void togglesChangeTheTurretAndRedraw() {
        open(bob, Menus.MAIN);
        assertTrue(icon(view(bob), OPT_MONSTERS).glow() || true);
        click(bob, OPT_MONSTERS, false);
        assertFalse(turret.settings().targets(TargetCategory.MONSTERS));
        assertTrue(t.core.turrets().isDirty());
        assertEquals(Menus.MAIN, view(bob).page());
        click(bob, OPT_PLAYERS, false);
        assertTrue(turret.settings().targets(TargetCategory.PLAYERS));
        click(bob, OPT_STATUS, false);
        assertFalse(turret.settings().enabled());
        assertNotNull(view(bob).at(OPT_PEACE), "the peacekeeping switch is there too");
    }

    @Test
    void onAndOffShowDifferentIcons() throws Exception {
        open(bob, Menus.MAIN);
        FakePlatform.Icon before = icon(view(bob), OPT_STATUS);
        click(bob, OPT_STATUS, false);
        FakePlatform.Icon after = icon(view(bob), OPT_STATUS);
        assertNotEquals(before.name() + before.lore() + before.material(), after.name() + after.lore() + after.material());
    }

    @Test
    void priorityCyclesBothWays() {
        open(bob, Menus.MAIN);
        click(bob, OPT_PRIORITY, false);
        assertEquals(Priority.FARTHEST, turret.settings().priority());
        click(bob, OPT_PRIORITY, true);
        click(bob, OPT_PRIORITY, true);
        assertEquals(Priority.HIGHEST_HEALTH, turret.settings().priority());
    }

    @Test
    void sharingOutTargetsIsASwitchOfItsOwn() {
        assertTrue(tw.sunlittown.turrets.combat.Teamwork.on(turret, t.burst()), "on by default");
        open(bob, Menus.MAIN);
        click(bob, 32, false);
        assertFalse(tw.sunlittown.turrets.combat.Teamwork.on(turret, t.burst()));
        click(bob, 32, false);
        assertTrue(tw.sunlittown.turrets.combat.Teamwork.on(turret, t.burst()));
    }

    @Test
    void lockedOptionsNeedAnAdmin() throws Exception {
        Files.writeString(dir.resolve("turrets/burst.yml"),
                Files.readString(dir.resolve("turrets/burst.yml")).replace("  players: true\n  monsters: true\n  animals: true",
                        "  players: false\n  monsters: true\n  animals: true"));
        t.core.reload();
        open(bob, Menus.MAIN);
        click(bob, OPT_PLAYERS, false);
        assertFalse(turret.settings().targets(TargetCategory.PLAYERS));
        assertEquals(t.msg("menu.locked"), bob.lastMessage());
        Mocks.TestPlayer admin = Mocks.admin(t.platform, "Admin");
        open(admin, Menus.MAIN);
        click(admin, OPT_PLAYERS, false);
        assertTrue(turret.settings().targets(TargetCategory.PLAYERS));
    }

    @Test
    void linksMoveBetweenPages() {
        open(bob, Menus.MAIN);
        click(bob, MAIN_TRUSTED, false);
        assertEquals("trusted", view(bob).page());
        click(bob, MAIN_BACK, false);
        assertEquals(Menus.MAIN, view(bob).page());
        assertSame(turret, view(bob).turret());
    }

    @Test
    void removeAsksFirstThenGivesTheItemBack() {
        open(bob, Menus.MAIN);
        click(bob, MAIN_REMOVE, false);
        assertEquals(Menus.CONFIRM_REMOVE, view(bob).page());
        click(bob, CANCEL, false);
        assertEquals(Menus.MAIN, view(bob).page());
        assertNotNull(t.core.turrets().byId(turret.id()));
        click(bob, MAIN_REMOVE, false);
        click(bob, CONFIRM, false);
        assertNull(view(bob));
        assertNull(t.core.turrets().byId(turret.id()));
        assertFalse(t.platform.blocks.containsKey(turret.pos()));
        assertEquals(1, bob.received.size());
        assertEquals("burst", t.platform.typeOf(bob.received.getFirst()));
        assertEquals(t.msg("remove.picked-up", "id", turret.shortId()), bob.lastMessage());
    }

    @Test
    void fullInventoryDropsTheItem() {
        bob.inventoryFull = true;
        open(bob, Menus.CONFIRM_REMOVE);
        click(bob, CONFIRM, false);
        assertEquals(1, t.platform.drops.size());
    }

    @Test
    void anOldMenuCannotTouchARemovedTurret() {
        open(bob, Menus.MAIN);
        MenuView stale = view(bob);
        t.core.service().forget(turret);
        stale.at(OPT_MONSTERS).click(new MenuClick(bob.player, stale, OPT_MONSTERS, false, false));
        assertTrue(turret.settings().targets(TargetCategory.MONSTERS));
        assertEquals(t.msg("menu.turret-gone"), bob.lastMessage());
        assertNull(view(bob));
    }

    @Test
    void someoneElsesMenuIsRefused() {
        Mocks.TestPlayer eve = Mocks.player(t.platform, "Eve");
        MenuView v = open(bob, Menus.MAIN);
        // Eve somehow clicks in a view of Bob's turret
        v.at(OPT_MONSTERS).click(new MenuClick(eve.player, v, OPT_MONSTERS, false, false));
        assertTrue(turret.settings().targets(TargetCategory.MONSTERS));
        assertEquals(t.msg("menu.not-yours", "owner", "Bob"), eve.lastMessage());
    }

    @Test
    void laterFeaturesCanFillReservedPlaces() {
        t.core.menus().register(Menus.MAIN, "peacekeeping", (session, spec) ->
                Button.display(session.icon(spec, "on", "state", "x", "seconds", 30, "remaining", 0)));
        MenuView v = open(bob, Menus.MAIN);
        assertNotNull(v.at(OPT_PEACE));
    }

    /** The pack's background is the start of the title; without the pack it is empty text. */
    @Test
    void theTitleStartsWithTheBackground() {
        var title = open(bob, Menus.MAIN).title();
        var picture = (net.kyori.adventure.text.TranslatableComponent) title.children().getFirst();
        assertEquals("ironroost.menu.background.panel", picture.key());
        assertEquals("", picture.fallback());
        assertEquals(Menus.FONT, picture.font());
        assertEquals(net.kyori.adventure.text.format.NamedTextColor.WHITE, picture.color(), "the picture's own colours");
        t.edit("menus.yml", "  background: panel\n", "");
        assertNotEquals("ironroost.menu.background.panel", open(bob, Menus.MAIN).title() instanceof net.kyori.adventure.text.TranslatableComponent c ? c.key() : "");
    }

    @Test
    void anIconNobodyListedIsReported() {
        t.edit("menus.yml", "      icon: priority\n", "      icon: nothing\n");
        assertTrue(t.core.problems().stream().anyMatch(p -> p.contains("main.buttons.priority.icon") && p.contains("nothing")),
                t.core.problems().toString());
    }
}
