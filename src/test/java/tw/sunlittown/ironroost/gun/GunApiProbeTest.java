package tw.sunlittown.ironroost.gun;

import io.papermc.paper.math.Angle;
import net.kyori.adventure.text.Component;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * G00 probes: the Paper 26.4 API has what the gun plan counts on, without NMS. These tests compile against the
 * API (so a missing method fails the build) and check the maths. How it feels in game is left to the real-server
 * tests of G04 and G04R.
 */
class GunApiProbeTest {

    // ---- R1: recoil turns the view relatively ------------------------------------------------------------

    @Test
    void recoilTurnsTheViewWithRelativeAngles() {
        Player p = mock(Player.class);
        assertTrue(ViewRotation.turn(p, 0.3f, 1.6f));
        ArgumentCaptor<Angle> yaw = ArgumentCaptor.forClass(Angle.class);
        ArgumentCaptor<Angle> pitch = ArgumentCaptor.forClass(Angle.class);
        verify(p).setRotation(yaw.capture(), pitch.capture());
        assertTrue(yaw.getValue().relative(), "relative, so the client adds it to its own view");
        assertTrue(pitch.getValue().relative());
        assertEquals(0.3f, yaw.getValue().degrees(), 1e-6);
        assertEquals(-1.6f, pitch.getValue().degrees(), 1e-6, "recoil up is negative pitch in Minecraft");
        verify(p, never()).setRotation(anyFloat(), anyFloat());
        verify(p, never()).teleport(any(org.bukkit.Location.class));
    }

    @Test
    void tinyRecoilSendsNothing() {
        Player p = mock(Player.class);
        assertFalse(ViewRotation.turn(p, 0.005f, -0.009f));
        verifyNoInteractions(p);
        assertTrue(ViewRotation.turn(p, 0f, 0.02f), "one axis above the threshold is enough");
    }

    // ---- R2: zoom ----------------------------------------------------------------------------------------

    @Test
    void thePacketWayGivesExactlyTheAskedZoom() {
        for (double level : new double[]{1, 1.5, 2, 3, 4, 6, 8, 10}) {
            double multiplier = ZoomMath.clientMultiplier(ZoomMath.BASE_WALK_SPEED, ZoomMath.packetWalkSpeed(level));
            assertEquals(1.0 / level, multiplier, 1e-6, "level " + level);
        }
        assertEquals(Float.POSITIVE_INFINITY, ZoomMath.packetWalkSpeed(2), "level 2 needs infinity, as in WeaponMechanics");
    }

    @Test
    void theAttributeWayIsCappedBelowTwoTimes() {
        assertEquals(0.0, ZoomMath.attributeModifier(1), 1e-9, "level 1 changes nothing");
        assertEquals(1.5, ZoomMath.attributeZoom(1.5), 1e-9, "small zoom is exact");
        assertEquals(-2.0 / 3.0, ZoomMath.attributeModifier(1.5), 1e-9, "and costs two thirds of the speed");
        assertEquals(ZoomMath.MIN_ATTRIBUTE_MODIFIER, ZoomMath.attributeModifier(4), 1e-9, "level 4 is capped");
        assertEquals(ZoomMath.maxAttributeZoom(), ZoomMath.attributeZoom(10), 1e-9);
        assertTrue(ZoomMath.maxAttributeZoom() < 2.0);
        assertEquals(2.0 / 1.1, ZoomMath.maxAttributeZoom(), 1e-9);
        for (double level = 1; level <= 10; level += 0.25) {
            assertTrue(ZoomMath.attributeZoom(level) <= level + 1e-9, "never more than asked, level " + level);
            assertTrue(1 + ZoomMath.attributeModifier(level) >= 0.1 - 1e-9, "the player keeps at least 10% speed");
        }
    }

    @Test
    void theAttributeWayTopsOutBelowTwoTimesEvenWithNoCap() {
        // the movement speed attribute can't go below 0, so with the normal abilities walk speed even standing still
        // only reaches 2x; -0.9 is a choice, not the limit
        assertEquals(0.5, ZoomMath.clientMultiplier(0.0, ZoomMath.BASE_WALK_SPEED), 1e-9);
        assertEquals(2.0 / 1.1, ZoomMath.attributeZoom(10), 1e-9, "about 1.82x with the -0.9 cap");
    }

    @Test
    void theWalkSpeedWayGivesThePacketZoomWithoutSlowingDown() {
        for (double level : new double[]{1, 1.25, 1.5, 5.0 / 3.0, 2.5, 3, 4, 6, 8, 10}) {
            assertTrue(ZoomMath.reachableWithWalkSpeed(level), "level " + level);
            float bukkit = ZoomMath.walkSpeedForLevel(level);
            assertTrue(bukkit >= -1f && bukkit <= 1f, "Player#setWalkSpeed takes -1 to 1, level " + level);
            double abilities = bukkit / 2.0;                       // what setWalkSpeed puts in the abilities
            double speed = abilities + ZoomMath.walkSpeedAttributeOffset(level); // base value (= abilities) + ADD_NUMBER
            assertEquals(ZoomMath.BASE_WALK_SPEED, speed, 1e-6, "the player keeps the normal speed, level " + level);
            assertEquals(1.0 / level, ZoomMath.clientMultiplier(speed, abilities), 1e-6, "level " + level);
        }
        assertEquals(0.2f, ZoomMath.walkSpeedForLevel(1), 1e-6, "level 1 is Bukkit's default walk speed");
    }

    @Test
    void theWalkSpeedWayCantReachTheMiddleLevels() {
        for (double level : new double[]{1.7, 2.0, 2.2, 2.49}) {
            assertFalse(ZoomMath.reachableWithWalkSpeed(level), "level " + level);
            assertThrows(IllegalArgumentException.class, () -> ZoomMath.walkSpeedForLevel(level));
        }
    }

    @Test
    void zoomLevelsOutsideOneToTenAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> ZoomMath.packetWalkSpeed(0.5));
        assertThrows(IllegalArgumentException.class, () -> ZoomMath.attributeModifier(11));
        assertThrows(IllegalArgumentException.class, () -> ZoomMath.attributeModifier(Double.NaN));
    }

    @Test
    void theZoomAttributeApiExists() throws Exception {
        // Attribute constants need a running registry, so only check they are declared
        assertEquals(Attribute.class, Attribute.class.getField("MOVEMENT_SPEED").getType());
        assertNotNull(AttributeModifier.class.getConstructor(NamespacedKey.class, double.class, AttributeModifier.Operation.class));
        assertNotNull(AttributeModifier.Operation.valueOf("MULTIPLY_SCALAR_1"));
    }

    // ---- R9: resource pack ---------------------------------------------------------------------------------

    @Test
    void itemsCanCarryAModelForTheResourcePack() {
        ItemMeta meta = mock(ItemMeta.class);
        CustomModelDataComponent cmd = mock(CustomModelDataComponent.class);
        when(meta.getCustomModelDataComponent()).thenReturn(cmd);
        NamespacedKey model = new NamespacedKey("ironroost", "gun/rifle");
        meta.setItemModel(model);                         // item-model mode
        meta.getCustomModelDataComponent().setStrings(List.of("ironroost:rifle")); // custom-model-data mode
        meta.setCustomModelDataComponent(cmd);
        verify(meta).setItemModel(model);
        verify(cmd).setStrings(List.of("ironroost:rifle"));
        verify(meta).setCustomModelDataComponent(cmd);
    }

    @Test
    void aPackCanBeSentNextToOtherPacksAndItsAnswerRead() {
        Player p = mock(Player.class);
        UUID packId = UUID.nameUUIDFromBytes("ironroost:guns".getBytes());
        byte[] sha1 = new byte[20];
        p.setResourcePack(packId, "http://example.invalid/ironroost.zip", sha1, Component.text("prompt"), false);
        verify(p).setResourcePack(packId, "http://example.invalid/ironroost.zip", sha1, Component.text("prompt"), false);

        Set<String> statuses = Arrays.stream(PlayerResourcePackStatusEvent.Status.values()).map(Enum::name).collect(Collectors.toSet());
        assertTrue(statuses.containsAll(Set.of("ACCEPTED", "DECLINED", "FAILED_DOWNLOAD", "SUCCESSFULLY_LOADED",
                "DOWNLOADED", "INVALID_URL", "FAILED_RELOAD", "DISCARDED")), statuses.toString());
        assertDoesNotThrow(() -> PlayerResourcePackStatusEvent.class.getMethod("getID"), "the answer names which pack");
    }

    @Test
    void theJdkCanServeThePackItself() {
        // the self-host delivery would use the JDK's own small web server (module jdk.httpserver)
        assertDoesNotThrow(() -> Class.forName("com.sun.net.httpserver.HttpServer"));
    }
}
