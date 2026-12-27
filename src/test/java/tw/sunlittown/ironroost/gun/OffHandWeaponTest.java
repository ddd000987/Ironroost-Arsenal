package tw.sunlittown.ironroost.gun;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Sheep;
import org.bukkit.entity.Zombie;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Two edge cases (the drone cases are in {@link GunDroneHitTest}): a weapon in the off hand
 * whose base item the game would use up, and a sticky grenade on someone who goes through a portal.
 */
class OffHandWeaponTest {

    @TempDir
    Path dir;

    /** The airstrike marker (a red dye) and the grenade (a fire charge) in the off hand, nothing in the main hand. */
    private BlastWorld offHand(String gun) {
        BlastWorld b = new BlastWorld(dir, List.of());
        ItemStack item = b.guns().newItem(b.w.type(gun));
        b.w.port().put(b.ann.player, GunPort.OFF_HAND_SLOT, item);
        b.w.port().select(b.ann.player, 3); // an empty hotbar slot
        b.guns().keys().slotChanged(b.ann.player, 3);
        return b;
    }

    @Test
    void aWeaponInTheOffHandIsNotUsedOnASheepOrASign() {
        BlastWorld b = offHand("airstrike");
        GunListener l = new GunListener(b.guns());
        LivingEntity sheep = Mocks.mob(Sheep.class, EntityType.SHEEP, 0, 64, 1, 8);
        PlayerInteractEntityEvent onSheep = new PlayerInteractEntityEvent(b.ann.player, sheep, EquipmentSlot.OFF_HAND);
        l.onInteractEntity(onSheep);
        assertTrue(onSheep.isCancelled(), "the red dye under the airstrike marker would dye the sheep and be used up");
        PlayerInteractEvent onSign = new PlayerInteractEvent(b.ann.player, Action.RIGHT_CLICK_BLOCK, null,
                mock(org.bukkit.block.Block.class), org.bukkit.block.BlockFace.UP, EquipmentSlot.OFF_HAND);
        l.onInteract(onSign);
        assertTrue(onSign.isCancelled(), "nor dye a sign");
    }

    @Test
    void aGrenadeInTheOffHandLightsNoFire() {
        BlastWorld b = offHand("grenade");
        GunListener l = new GunListener(b.guns());
        PlayerInteractEvent click = new PlayerInteractEvent(b.ann.player, Action.RIGHT_CLICK_BLOCK, null,
                mock(org.bukkit.block.Block.class), org.bukkit.block.BlockFace.UP, EquipmentSlot.OFF_HAND);
        l.onInteract(click);
        assertTrue(click.isCancelled(), "the fire charge under the grenade would light a fire and be used up");
        assertTrue(b.w.platform.events(tw.sunlittown.ironroost.api.event.GunShootEvent.class).isEmpty(),
                "and the off hand fires nothing");
    }

    @Test
    void aPistolInEachHandOnlyWorksInTheMainHand() {
        ReloadWorld r = new ReloadWorld(dir);
        r.hold("pistol");
        r.w.port().put(r.ann.player, GunPort.OFF_HAND_SLOT, r.w.guns().newItem(r.w.type("pistol")));
        r.w.guns().hands().inHand(r.ann.player);
        assertTrue(r.w.guns().keys().input(r.ann.player, GunTrigger.Key.LEFT_CLICK).handled());
        assertTrue(r.holder().zooming(), "the left click aims the main hand's pistol");
        r.ticks(20);
        assertTrue(r.pull().handled());
        assertEquals(6, r.memory().magazine(), "the right click fires it");
        r.ammo("pistol-round", 64);
        r.reloadKey();
        r.ticks(100);
        assertEquals(7, r.item().magazine());
        assertEquals(7, r.w.inSlot(r.ann, GunPort.OFF_HAND_SLOT).magazine(), "the other one is only carried");
    }

    @Test
    void anOffHandWithoutAGunIsLeftAlone() {
        BlastWorld b = new BlastWorld(dir, List.of());
        b.w.port().put(b.ann.player, GunPort.OFF_HAND_SLOT, b.w.port().plainItem("red_dye"));
        GunListener l = new GunListener(b.guns());
        LivingEntity sheep = Mocks.mob(Sheep.class, EntityType.SHEEP, 0, 64, 1, 8);
        PlayerInteractEntityEvent onSheep = new PlayerInteractEntityEvent(b.ann.player, sheep, EquipmentSlot.OFF_HAND);
        l.onInteractEntity(onSheep);
        assertFalse(onSheep.isCancelled(), "a real dye still dyes");
    }

    @Test
    void aStickyGrenadeLetsGoOfSomeoneWhoGoesToAnotherWorld() {
        tw.sunlittown.turrets.testkit.RetiredUnits.guns(dir);
        BlastWorld b = new BlastWorld(dir, List.of());
        LivingEntity zombie = Mocks.mob(Zombie.class, EntityType.ZOMBIE, 0, 64, 4, 20);
        Location[] at = {new Location(Mocks.WORLD, 0, 64, 4, 180, 0)};
        when(zombie.getLocation()).thenAnswer(i -> at[0].clone());
        b.w.port().entities.add(zombie);
        b.hold("semtex", 1);
        b.pull();
        b.ticks(5);
        var e = b.guns().explosions().flying().getFirst();
        assertSame(zombie, e.stuckTo());
        double z = e.position().getZ();
        World nether = mock(World.class);
        at[0] = new Location(nether, 300, 40, -900, 180, 0);
        b.ticks(2);
        assertNull(e.stuckTo(), "they went through a portal: it lets go");
        assertEquals(z, e.position().getZ(), 1e-9, "and stays where it was in this world");
        b.untilBlast(60);
        assertEquals(0, b.blasts().getLast().at().getX(), 0.5, "it goes off here, not at their new place");
    }
}
