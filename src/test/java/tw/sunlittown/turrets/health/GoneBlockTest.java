package tw.sunlittown.turrets.health;

import tw.sunlittown.turrets.testkit.LegacyAmmo;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.event.block.BlockBreakEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.command.TurretCommand;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;
import java.util.Map;

import static org.mockito.Mockito.mock;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A turret whose block is already gone hands nothing out, however it is taken down. A switched-off turret is never
 * looked at by the turret loop, so this has to be checked when it is taken down.
 */
class GoneBlockTest {

    @TempDir
    Path dir;

    TestCore t;
    Mocks.TestPlayer owner;
    Turret turret;
    final BlockPos at = TestCore.pos(0, 64, 0);

    @BeforeEach
    void setUp() {
        LegacyAmmo.install(dir);
        t = new TestCore(dir);
        owner = Mocks.player(t.platform, "Owner");
        turret = t.placeNew(owner, at);
        t.core.ammo().setByCommand(turret, 0);
        t.platform.putItem(owner.player, 0, "IRON_NUGGET", "shell", 2);
        assertEquals(2, t.core.ammo().deposit(owner.player, turret, t.core.ammo().catalog().get("shell"), 2, -1));
        turret.settings().setEnabled(false);
        t.platform.blocks.remove(at); // removed without a break event (a world editor, another plugin)
    }

    private void nothingCameOut() {
        assertNull(t.core.turrets().byId(turret.id()), "the turret is gone");
        assertTrue(t.platform.drops.isEmpty(), t.platform.drops.toString());
        assertEquals(Map.of(), t.platform.receivedTotals(owner));
    }

    @Test
    void destroyedByDamage() {
        t.core.health().damage(turret, 1_000_000, TurretHealth.Cause.EXPLOSION, null);
        nothingCameOut();
    }

    @Test
    void pickedUpFromItsMenu() {
        t.core.service().pickUp(owner.player, turret);
        nothingCameOut();
    }

    @Test
    void anotherBlockBrokenWhereItStood() {
        t.platform.putBlock(at, "STONE");
        Block block = Mocks.block(at, Material.STONE);
        t.breakBlock(new BlockBreakEvent(block, owner.player));
        nothingCameOut();
    }

    @Test
    void removedByCommand() {
        Mocks.TestPlayer admin = Mocks.admin(t.platform, "Admin");
        new TurretCommand(t.core).onCommand(admin.player, mock(Command.class), "st",
                new String[]{"remove", turret.shortId()});
        nothingCameOut();
    }
}
