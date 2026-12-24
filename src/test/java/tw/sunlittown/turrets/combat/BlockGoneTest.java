package tw.sunlittown.turrets.combat;

import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Zombie;
import org.bukkit.event.block.BlockBreakEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.command.TurretCommand;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * A turret kept after its block disappeared (remove-when-block-missing: false) never fires again or hands out its
 * item or ammo, even when a block of the same kind is put back (review of M05, done in M10). Its block can vanish
 * after a hard crash that lost the database write of its removal, when its item and ammo were already handed out;
 * putting the block back must not bring that turret back with ammo already given back. An admin removes it.
 */
class BlockGoneTest {

    @TempDir
    Path dir;
    TestCore t;
    Mocks.TestPlayer bob;
    final BlockPos at = TestCore.pos(0, 64, 0);
    Turret turret;

    @BeforeEach
    void setUp() throws Exception {
        t = new TestCore(dir);
        Files.writeString(dir.resolve("config.yml"),
                Files.readString(dir.resolve("config.yml")).replace("remove-when-block-missing: true", "remove-when-block-missing: false"));
        t.core.reload();
        bob = Mocks.player(t.platform, "Bob");
        turret = t.placeNew(bob, at);
        t.platform.putItem(bob.player, 0, "ARROW", null, 70);
        t.core.ammo().depositAll(bob.player, turret);
        t.platform.entities.add(Mocks.mob(Zombie.class, EntityType.ZOMBIE, 4, 64, 0, 1000));
        t.platform.blocks.clear(); // gone some other way
        t.core.ticker().runTicks(5);
        String block = t.core.types().get(turret.typeId()).block();
        t.platform.blocks.put(at, block); // and a block of the same kind put back
    }

    long shots() {
        return t.platform.effects.stream().filter(e -> e.startsWith("shoot")).count();
    }

    @Test
    void itStaysQuietWhenTheBlockComesBack() {
        assertNotNull(t.core.turrets().byId(turret.id()), "kept, as the setting asks");
        t.core.ticker().runTicks(200);
        assertEquals(0, shots());
        assertEquals(0, t.platform.hits.size());
    }

    @Test
    void itIsRememberedAcrossARestart() {
        t.core.stop();
        TestCore again = new TestCore(dir);
        again.platform.blocks.put(at, again.core.types().get(turret.typeId()).block());
        again.platform.entities.add(Mocks.mob(Zombie.class, EntityType.ZOMBIE, 4, 64, 0, 1000));
        again.core.ticker().runTicks(200);
        assertEquals(0, again.platform.hits.size(), "still quiet after a restart");
    }

    @Test
    void breakingItGivesNothing() {
        t.breakBlock(new BlockBreakEvent(Mocks.block(at, Material.LODESTONE), bob.player));
        assertNull(t.core.turrets().byId(turret.id()));
        assertTrue(t.platform.drops.isEmpty(), "no turret item and no ammo: " + t.platform.droppedTotals());
    }

    @Test
    void pickingItUpGivesNothing() {
        assertTrue(t.core.service().pickUp(bob.player, turret));
        assertTrue(bob.received.isEmpty(), "no turret item");
        assertTrue(t.platform.drops.isEmpty(), "no ammo");
    }

    @Test
    void anAdminRemovesItWithoutHandingOutItsContents() {
        Mocks.TestPlayer admin = Mocks.admin(t.platform, "Admin");
        new TurretCommand(t.core).onCommand(admin.player, mock(Command.class), "ars", new String[]{"remove", turret.shortId()});
        assertNull(t.core.turrets().byId(turret.id()));
        assertTrue(t.platform.drops.isEmpty(), "no ammo dropped at the block");
    }

    @Test
    void infoSaysItsBlockWasGone() {
        Mocks.TestPlayer admin = Mocks.admin(t.platform, "Admin");
        new TurretCommand(t.core).onCommand(admin.player, mock(Command.class), "ars", new String[]{"info", turret.shortId()});
        assertTrue(admin.messages.contains(t.msg("info.block-gone", "id", turret.shortId())), admin.messages.toString());
    }
}
