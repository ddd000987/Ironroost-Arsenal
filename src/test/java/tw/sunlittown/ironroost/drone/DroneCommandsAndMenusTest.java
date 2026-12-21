package tw.sunlittown.ironroost.drone;

import org.bukkit.command.Command;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.command.CommandAliases;
import tw.sunlittown.ironroost.command.IronroostCommand;
import tw.sunlittown.turrets.command.TurretCommand;
import tw.sunlittown.turrets.menu.Button;
import tw.sunlittown.turrets.menu.MenuClick;
import tw.sunlittown.turrets.menu.MenuView;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/** M09: the drone commands, the menus that do the same with clicks, and the optional command aliases. */
class DroneCommandsAndMenusTest {

    @TempDir
    Path dir;

    private final Command command = mock(Command.class);

    private IronroostCommand cmd(DroneWorld w) {
        return new IronroostCommand(w.core, new TurretCommand(w.core.turrets()));
    }

    private static void run(IronroostCommand cmd, Command command, Mocks.TestPlayer p, String line) {
        cmd.onCommand(p.player, command, "ir", line.isEmpty() ? new String[0] : line.split(" "));
    }

    private static MenuView open(DroneWorld w, Mocks.TestPlayer p) {
        return w.platform.openMenus.get(p.player);
    }

    private static void click(DroneWorld w, Mocks.TestPlayer p, int slot, boolean right) {
        MenuView v = open(w, p);
        Button b = v.at(slot);
        assertNotNull(b, "a button at " + slot + " of " + v.page());
        b.click(new MenuClick(p.player, v, slot, right, false));
    }

    @Test
    void irWithNoArgumentsOpensTheHomeMenuAndItLeadsToDronesAndTheShop() {
        DroneWorld w = new DroneWorld(dir);
        IronroostCommand cmd = cmd(w);
        Mocks.TestPlayer p = w.join("Pilot");
        run(cmd, command, p, "");
        assertEquals("home", open(w, p).page());
        click(w, p, 12, false); // G06 moved the home buttons one slot left to make room for the gun shop at 16
        assertEquals("drones", open(w, p).page());
        click(w, p, 30, false);
        assertEquals("drone-shop", open(w, p).page());
        click(w, p, 31, false);
        assertEquals("drones", open(w, p).page(), "back from the shop: the player's drones");
    }

    @Test
    void theShopMenuBuysWithAClick() {
        DroneWorld w = new DroneWorld(dir);
        IronroostCommand cmd = cmd(w);
        Mocks.TestPlayer p = w.join("Pilot");
        w.platform.wallet.set(p.player, 150);
        run(cmd, command, p, "shop");
        assertEquals("drone-shop", open(w, p).page());
        click(w, p, 10, false); // the first type sold
        assertEquals(50, w.platform.wallet.balance(p.player));
        assertEquals(1, w.drones().player(p.id).drones().stream().filter(Drone::unlocked).count());
        assertEquals("drone-shop", open(w, p).page(), "the page stays open, now showing it owned");
    }

    @Test
    void theDronesMenuBringsOutWithALeftClickAndOpensTheDronesPageWithARightClick() {
        DroneWorld w = new DroneWorld(dir);
        IronroostCommand cmd = cmd(w);
        Mocks.TestPlayer p = w.join("Pilot");
        Drone d = w.unlock(p);
        run(cmd, command, p, "drone menu");
        assertEquals("drones", open(w, p).page());
        click(w, p, 10, false);
        assertNotNull(w.drones().activeOf(p.player));
        click(w, p, 10, false);
        assertNull(w.drones().activeOf(p.player), "a second click puts it away");
        click(w, p, 10, true);
        assertEquals("drone", open(w, p).page());
        assertEquals("machine_gun", open(w, p).context());
        w.platform.wallet.set(p.player, 1000);
        click(w, p, 15, false); // upgrade
        assertEquals(2, d.level());
        assertEquals("drone", open(w, p).page());
        click(w, p, 24, false); // peacekeeping
        assertTrue(w.drones().peacekeeping(d));
    }

    @Test
    void playerCommandsBuyUpgradeAndMove() {
        DroneWorld w = new DroneWorld(dir);
        IronroostCommand cmd = cmd(w);
        Mocks.TestPlayer p = w.join("Pilot");
        w.platform.wallet.set(p.player, 2000);
        run(cmd, command, p, "drone buy laser");
        assertTrue(w.drones().player(p.id).drone("laser").unlocked());
        run(cmd, command, p, "drone upgrade laser");
        assertEquals(2, w.drones().player(p.id).drone("laser").level());
        run(cmd, command, p, "drone activate laser");
        run(cmd, command, p, "drone park");
        run(cmd, command, p, "drone move");
        assertEquals(ActiveDrone.Mode.PARK, w.drones().activeOf(p.player).mode());
    }

    @Test
    void adminCommandsAreForAdminsAndTabCompletionShowsOnlyWhatYouMayUse() {
        DroneWorld w = new DroneWorld(dir);
        IronroostCommand cmd = cmd(w);
        Mocks.TestPlayer p = w.join("Pilot");
        Mocks.TestPlayer admin = Mocks.admin(w.platform, "Admin");
        w.core.playerJoined(admin.id);
        w.unlock(p);
        run(cmd, command, p, "drone setlevel Pilot machine_gun 2");
        assertEquals(1, w.drones().player(p.id).drone("machine_gun").level());
        run(cmd, command, admin, "drone setlevel Pilot machine_gun 2");
        assertEquals(2, w.drones().player(p.id).drone("machine_gun").level());
        run(cmd, command, admin, "drone group Pilot vip");
        assertEquals("vip", w.drones().player(p.id).savedGroup());
        int before = admin.messages.size();
        run(cmd, command, admin, "drone list Pilot");
        assertTrue(admin.messages.size() > before);

        List<String> player = cmd.onTabComplete(p.player, command, "ir", new String[] {"drone", ""});
        assertTrue(player.containsAll(List.of("buy", "upgrade", "repair", "move", "peacekeeping", "shop", "menu")), player.toString());
        assertFalse(player.contains("setlevel"));
        assertFalse(player.contains("prune"));
        List<String> forAdmin = cmd.onTabComplete(admin.player, command, "ir", new String[] {"drone", ""});
        assertTrue(forAdmin.containsAll(List.of("setlevel", "group", "unlock", "prune")), forAdmin.toString());
        List<String> types = cmd.onTabComplete(p.player, command, "ir", new String[] {"drone", "buy", "la"});
        assertEquals(List.of("laser"), types);
    }

    @Test
    void ammoListsTheAmmoKinds() {
        DroneWorld w = new DroneWorld(dir);
        IronroostCommand cmd = cmd(w);
        Mocks.TestPlayer p = w.join("Pilot");
        run(cmd, command, p, "ammo");
        assertTrue(p.messages.size() > 2, p.messages.toString());
    }

    @Test
    void aliasesAreOffByDefaultAndNeverTakeAnotherPluginsCommand() {
        List<String> warnings = new ArrayList<>();
        assertTrue(CommandAliases.plan(null, n -> false, warnings).isEmpty());
        YamlConfiguration c = new YamlConfiguration();
        c.set("enabled", false);
        assertTrue(CommandAliases.plan(c, n -> false, warnings).isEmpty());
        c.set("enabled", true);
        Map<String, String> plan = CommandAliases.plan(c, n -> false, warnings);
        assertEquals(Map.of("st", "turret", "turret", "turret", "turrets", "turret", "bd", "drone", "drones", "drone"), plan);
        assertTrue(warnings.isEmpty());
        c.set("drone", List.of("/BD", "bad name", "ir"));
        plan = CommandAliases.plan(c, Set.of("turret")::contains, warnings);
        assertEquals(Map.of("st", "turret", "turrets", "turret", "bd", "drone"), plan);
        assertEquals(2, warnings.size(), warnings.toString());
        assertArrayEquals(new String[] {"drone", "park"}, CommandAliases.expand("drone", new String[] {"park"}));
    }
}
