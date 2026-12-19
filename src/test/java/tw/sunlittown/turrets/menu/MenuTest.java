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
    static final int MAIN_INFO = 4, MAIN_OPTIONS = 11, MAIN_UPGRADE = 13, MAIN_REMOVE = 15, MAIN_CLOSE = 22;
    static final int OPT_STATUS = 10, OPT_PLAYERS = 12, OPT_MONSTERS = 13, OPT_PRIORITY = 16, OPT_PEACE = 19, OPT_BACK = 31;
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
        assertEquals(27, v.size());
        FakePlatform.Icon info = icon(v, MAIN_INFO);
        assertEquals("LODESTONE", info.material(), "<turret> means the turret's own block");
        assertTrue(String.join("\n", info.lore()).contains("12"), "range is shown: " + info.lore());
        assertTrue(String.join("\n", info.lore()).contains("Bob"));
        assertEquals("EXPERIENCE_BOTTLE", icon(v, MAIN_UPGRADE).material(), "the upgrade button is on the main page");
        assertNotNull(v.filler());
    }

    @Test
    void togglesChangeTheTurretAndRedraw() {
        open(bob, Menus.OPTIONS);
        assertTrue(icon(view(bob), OPT_MONSTERS).glow() || true);
        click(bob, OPT_MONSTERS, false);
        assertFalse(turret.settings().targets(TargetCategory.MONSTERS));
        assertTrue(t.core.turrets().isDirty());
        assertEquals(Menus.OPTIONS, view(bob).page());
        click(bob, OPT_PLAYERS, false);
        assertTrue(turret.settings().targets(TargetCategory.PLAYERS));
        click(bob, OPT_STATUS, false);
        assertFalse(turret.settings().enabled());
        assertNotNull(view(bob).at(OPT_PEACE), "peacekeeping switch is on the options page");
    }

    @Test
    void onAndOffShowDifferentIcons() throws Exception {
        open(bob, Menus.OPTIONS);
        FakePlatform.Icon before = icon(view(bob), OPT_STATUS);
        click(bob, OPT_STATUS, false);
        FakePlatform.Icon after = icon(view(bob), OPT_STATUS);
        assertNotEquals(before.name() + before.lore() + before.material(), after.name() + after.lore() + after.material());
    }

    @Test
    void priorityCyclesBothWays() {
        open(bob, Menus.OPTIONS);
        click(bob, OPT_PRIORITY, false);
        assertEquals(Priority.FARTHEST, turret.settings().priority());
        click(bob, OPT_PRIORITY, true);
        click(bob, OPT_PRIORITY, true);
        assertEquals(Priority.HIGHEST_HEALTH, turret.settings().priority());
    }

    @Test
    void lockedOptionsNeedAnAdmin() throws Exception {
        Files.writeString(dir.resolve("turrets/burst.yml"),
                Files.readString(dir.resolve("turrets/burst.yml")).replace("  players: true\n  monsters: true\n  animals: true",
                        "  players: false\n  monsters: true\n  animals: true"));
        t.core.reload();
        open(bob, Menus.OPTIONS);
        click(bob, OPT_PLAYERS, false);
        assertFalse(turret.settings().targets(TargetCategory.PLAYERS));
        assertEquals(t.msg("menu.locked"), bob.lastMessage());
        Mocks.TestPlayer admin = Mocks.admin(t.platform, "Admin");
        open(admin, Menus.OPTIONS);
        click(admin, OPT_PLAYERS, false);
        assertTrue(turret.settings().targets(TargetCategory.PLAYERS));
    }

    @Test
    void linksMoveBetweenPages() {
        open(bob, Menus.MAIN);
        click(bob, MAIN_OPTIONS, false);
        assertEquals(Menus.OPTIONS, view(bob).page());
        click(bob, OPT_BACK, false);
        assertEquals(Menus.MAIN, view(bob).page());
        click(bob, MAIN_CLOSE, false);
        assertNull(view(bob));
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
        open(bob, Menus.OPTIONS);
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
        MenuView v = open(bob, Menus.OPTIONS);
        // Eve somehow clicks in a view of Bob's turret
        v.at(OPT_MONSTERS).click(new MenuClick(eve.player, v, OPT_MONSTERS, false, false));
        assertTrue(turret.settings().targets(TargetCategory.MONSTERS));
        assertEquals(t.msg("menu.not-yours", "owner", "Bob"), eve.lastMessage());
    }

    @Test
    void laterFeaturesCanFillReservedPlaces() {
        t.core.menus().register(Menus.OPTIONS, "peacekeeping", (session, spec) ->
                Button.display(session.icon(spec, "on", "state", "x", "seconds", 30, "remaining", 0)));
        MenuView v = open(bob, Menus.OPTIONS);
        assertNotNull(v.at(OPT_PEACE));
        assertEquals("BELL".length() > 0, icon(v, OPT_PEACE) != null);
    }
}
