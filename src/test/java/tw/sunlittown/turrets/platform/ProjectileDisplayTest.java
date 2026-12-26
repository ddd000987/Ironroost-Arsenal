package tw.sunlittown.turrets.platform;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** How the entity of a projectile is marked and turned. */
class ProjectileDisplayTest {

    private final World world = mock(World.class);
    private final ItemDisplay entity = mock(ItemDisplay.class);
    private final ItemStack item = mock(ItemStack.class);
    private final CustomModelDataComponent marks = mock(CustomModelDataComponent.class);
    private Location at;

    private ProjectileDisplay show(ProjectileLook look, Vector motion) {
        ItemMeta meta = mock(ItemMeta.class);
        when(item.getItemMeta()).thenReturn(meta);
        when(meta.getCustomModelDataComponent()).thenReturn(marks);
        when(entity.isValid()).thenReturn(true);
        when(entity.getLocation()).thenAnswer(i -> at.clone());
        when(entity.teleport(any(Location.class))).thenAnswer(i -> {
            at = i.getArgument(0, Location.class).clone();
            return true;
        });
        when(world.spawn(any(Location.class), eq(ItemDisplay.class), any(Consumer.class))).thenAnswer(i -> {
            at = i.getArgument(0, Location.class).clone();
            i.getArgument(2, Consumer.class).accept(entity);
            return entity;
        });
        return ProjectileDisplay.show(new Location(world, 0, 64, 0, 33, 12), motion, item, look, 0.6f);
    }

    /** Where the model's top points, as the game turns it: the entity's yaw and pitch, then the display's own turn. */
    private Vector top() {
        ArgumentCaptor<Transformation> t = ArgumentCaptor.forClass(Transformation.class);
        verify(entity).setTransformation(t.capture());
        Vector3f up = t.getValue().getLeftRotation().transform(new Vector3f(0, 1, 0));
        new Quaternionf().rotationYXZ((float) Math.toRadians(-at.getYaw()), (float) Math.toRadians(at.getPitch()), 0).transform(up);
        return new Vector(up.x, up.y, up.z);
    }

    @Test
    void theTopOfAMissilePointsWhereItFlies() {
        Vector way = new Vector(3, 2, -1);
        ProjectileDisplay missile = show(ProjectileLook.MISSILE, way);
        verify(entity).setBillboard(Display.Billboard.FIXED);
        verify(entity).setViewRange(4); // seen to the end of its flight
        verify(marks).setStrings(List.of("ironroost:projectile/missile"));
        assertEquals(0, top().distance(way.clone().normalize()), 1e-3);
        missile.move(new Location(world, -4, 63, 2)); // it turned after its target
        Vector turned = new Vector(-4, -1, 2).normalize();
        clearInvocations(entity);
        Vector ahead = at.getDirection();
        assertEquals(0, ahead.distance(turned), 1e-3);
        missile.move(new Location(world, -4, 63, 2)); // standing still it keeps its direction
        assertEquals(0, at.getDirection().distance(turned), 1e-3);
        missile.move(new Location(world, -4, 53, 2)); // straight down
        assertEquals(0, at.getDirection().distance(new Vector(0, -1, 0)), 1e-3);
    }

    @Test
    void aShellFliesNoseFirstAndABombStaysUpright() {
        for (ProjectileLook shell : List.of(ProjectileLook.RAPID, ProjectileLook.SIEGE, ProjectileLook.MORTAR)) {
            show(shell, new Vector(3, 4, 0));
            verify(entity).setBillboard(Display.Billboard.FIXED);
            assertEquals(0, top().distance(new Vector(0.6, 0.8, 0)), 1e-3, shell.name());
            clearInvocations(entity);
        }
        ProjectileDisplay bomb = show(ProjectileLook.AIRSTRIKE, new Vector(0, -1, 0));
        verify(entity).setBillboard(Display.Billboard.FIXED);
        bomb.move(new Location(world, 0, 60, 0));
        assertEquals(0, top().distance(new Vector(0, 1, 0)), 1e-3);
    }

    @Test
    void aBombletLiesOnTheGroundAndNotHalfInIt() {
        show(ProjectileLook.BOMBLET, new Vector(1, 0, 0));
        verify(marks).setStrings(List.of("ironroost:projectile/bomblet"));
        assertEquals(0, top().distance(new Vector(1, 0, 0)), 1e-3);
        ArgumentCaptor<Transformation> t = ArgumentCaptor.forClass(Transformation.class);
        verify(entity).setTransformation(t.capture());
        assertEquals(ProjectileLook.BOMBLET.lift(), t.getValue().getTranslation().y(), 1e-6);
    }

    @Test
    void anItemTheOwnerChoseIsShownAsItIs() {
        show(null, new Vector(1, 0, 0));
        verify(entity).setBillboard(Display.Billboard.CENTER);
        verify(entity, never()).setItemDisplayTransform(any());
        verifyNoInteractions(marks);
    }

    @Test
    void aThrownWeaponTurnsAroundItsMiddle() {
        show(null, new Vector(1, 0, 0));
        clearInvocations(entity);
        ProjectileDisplay thrown = ProjectileDisplay.thrown(new Location(world, 0, 64, 0), item, new Quaternionf(), 0.1f);
        thrown.turn(new Quaternionf().rotateX((float) Math.PI / 2));
        ArgumentCaptor<Transformation> t = ArgumentCaptor.forClass(Transformation.class);
        verify(entity, times(2)).setTransformation(t.capture());
        for (Transformation shown : t.getAllValues()) {
            // the dropped item's model has its middle 2 pixels up
            Vector3f middle = shown.getLeftRotation().transform(new Vector3f(0, 2 / 16f, 0)).add(shown.getTranslation());
            assertEquals(0, middle.distance(0, 0.08f, 0), 1e-5);
        }
    }

    @Test
    void theFlameStartsAtTheTailAndPointsBack() {
        Transformation t = ProjectileDisplay.flame(1);
        // the entity looks along +z; the fire stands on the middle of its block's floor
        Vector3f foot = placed(t, 0.5f, 0, 0.5f), tip = placed(t, 0.5f, 1, 0.5f);
        assertEquals(0, foot.distance(0, 0, -0.38f), 1e-5);
        assertEquals(0, tip.distance(0, 0, -1.18f), 1e-5);
    }

    private static Vector3f placed(Transformation t, float x, float y, float z) {
        return t.getLeftRotation().transform(new Vector3f(x, y, z).mul(t.getScale())).add(t.getTranslation());
    }
}
