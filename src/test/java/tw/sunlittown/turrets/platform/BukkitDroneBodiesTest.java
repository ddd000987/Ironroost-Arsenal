package tw.sunlittown.turrets.platform;

import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.EulerAngle;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import tw.sunlittown.ironroost.drone.DroneBodies;
import tw.sunlittown.turrets.testkit.Mocks;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Drone helmet custom model data, ItemDisplay visual lifecycle, and head pose in {@link BukkitDroneBodies}. */
class BukkitDroneBodiesTest {

    @Test
    void droneLookThreeArgConstructorRemainsCompatible() {
        DroneBodies.Look look = new DroneBodies.Look("https://textures.minecraft.net/texture/abc", "PLAYER_HEAD",
                Component.text("Drone"));
        assertEquals("", look.customModelData());
        assertEquals("PLAYER_HEAD", look.material());
    }

    @Test
    void applyCustomModelDataAppliesOnlyToPlayerHeadWithNonBlankKey() {
        SkullMeta skull = mock(SkullMeta.class);
        CustomModelDataComponent cmd = mock(CustomModelDataComponent.class);
        when(skull.getCustomModelDataComponent()).thenReturn(cmd);

        assertTrue(BukkitDroneBodies.applyCustomModelData(Material.PLAYER_HEAD, skull, "ironroost:drone/machine_gun"));
        verify(cmd).setStrings(List.of("ironroost:drone/machine_gun"));
        verify(skull).setCustomModelDataComponent(cmd);

        ItemMeta iron = mock(ItemMeta.class);
        assertFalse(BukkitDroneBodies.applyCustomModelData(Material.IRON_BLOCK, iron, "ironroost:drone/machine_gun"));
        assertFalse(BukkitDroneBodies.applyCustomModelData(Material.PLAYER_HEAD, iron, ""));
        verifyNoInteractions(iron);
    }

    @Test
    void standBodyIdleSwayAndTurnBankRemainSubtleAndPreserveTargetPitch() {
        ArmorStand stand = mock(ArmorStand.class);
        Location start = new Location(Mocks.WORLD, 0, 64, 0, 0f, 0f);
        when(stand.getLocation()).thenReturn(start);
        when(stand.getEyeLocation()).thenReturn(start);
        when(stand.isValid()).thenReturn(true);

        BukkitDroneBodies.StandBody body = new BukkitDroneBodies.StandBody(stand);

        // subtle idle sway over several ticks
        for (int i = 0; i < 15; i++) {
            body.lookAt(null);
        }
        ArgumentCaptor<EulerAngle> idleCaptor = ArgumentCaptor.forClass(EulerAngle.class);
        verify(stand, atLeastOnce()).setHeadPose(idleCaptor.capture());
        EulerAngle idlePose = idleCaptor.getValue();
        assertTrue(Math.abs(idlePose.getZ()) > 0.01);
        assertTrue(Math.abs(idlePose.getZ()) <= BukkitDroneBodies.StandBody.MAX_IDLE_BANK_RAD + 1e-6);
        assertTrue(Math.abs(idlePose.getX()) <= BukkitDroneBodies.StandBody.MAX_IDLE_PITCH_RAD + 1e-6);

        // sharp turn banks into the turn, bounded by max total bank
        clearInvocations(stand);
        body.move(new Location(Mocks.WORLD, 1, 64, 0, 40f, 0f));
        body.move(new Location(Mocks.WORLD, 2, 64, 0, 80f, 0f));
        ArgumentCaptor<EulerAngle> turnCaptor = ArgumentCaptor.forClass(EulerAngle.class);
        verify(stand, atLeastOnce()).setHeadPose(turnCaptor.capture());
        EulerAngle turnPose = turnCaptor.getValue();
        assertTrue(turnPose.getZ() > 0.05);
        assertTrue(Math.abs(turnPose.getZ()) <= BukkitDroneBodies.StandBody.MAX_TOTAL_BANK_RAD + 1e-6);

        // it looks up at a target gently, then keeps the exact pitch without idle wobble
        Location target = new Location(Mocks.WORLD, 0, 74, 10);
        for (int i = 0; i < 30; i++) {
            body.lookAt(target);
        }
        clearInvocations(stand);
        body.lookAt(target);
        ArgumentCaptor<EulerAngle> aimCaptor = ArgumentCaptor.forClass(EulerAngle.class);
        verify(stand).setHeadPose(aimCaptor.capture());
        double expectedPitch = -Math.atan2(10.0, 10.0);
        assertEquals(expectedPitch, aimCaptor.getValue().getX(), 1e-6);
        assertEquals(0.0, aimCaptor.getValue().getY(), 1e-6);
    }

    @Test
    void usesItemDisplayOnlyForBundledPlayerHeadModels() {
        ItemStack playerHead = mock(ItemStack.class);
        when(playerHead.getType()).thenReturn(Material.PLAYER_HEAD);
        ItemStack ironBlock = mock(ItemStack.class);
        when(ironBlock.getType()).thenReturn(Material.IRON_BLOCK);

        for (String cmd : BukkitDroneBodies.BUNDLED_CUSTOM_MODEL_DATA) {
            DroneBodies.Look bundled = new DroneBodies.Look("https://textures.minecraft.net/texture/abc",
                    "PLAYER_HEAD", Component.text("Drone"), cmd);
            assertTrue(BukkitDroneBodies.usesItemDisplay(bundled, playerHead), cmd);
            assertFalse(BukkitDroneBodies.usesItemDisplay(bundled, ironBlock), cmd);
        }

        DroneBodies.Look customCmd = new DroneBodies.Look("https://textures.minecraft.net/texture/abc",
                "PLAYER_HEAD", Component.text("Custom"), "custom:drone/my_drone");
        DroneBodies.Look plainHead = new DroneBodies.Look("https://textures.minecraft.net/texture/abc",
                "PLAYER_HEAD", Component.text("Plain"), "");
        assertFalse(BukkitDroneBodies.usesItemDisplay(customCmd, playerHead));
        assertFalse(BukkitDroneBodies.usesItemDisplay(plainHead, playerHead));
    }

    @Test
    void bundledPlayerHeadDroneUsesSingleNonPersistentItemDisplayInsteadOfHelmet() {
        BukkitDroneBodies bodies = newBodies();
        World world = mock(World.class);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);

        Location spawnAt = new Location(world, 10.5, 64.0, -4.5, 90f, 0f);
        Location eyeAt = new Location(world, 10.5, 64.9875, -4.5, 90f, 0f);
        ArmorStand stand = mockStand(spawnAt, eyeAt);
        ItemDisplay display = mockDisplay(true);
        EntityEquipment equipment = stand.getEquipment();

        when(world.spawn(eq(spawnAt), eq(ArmorStand.class), ArgumentMatchers.<Consumer<? super ArmorStand>>any()))
                .thenAnswer(inv -> {
                    Consumer<ArmorStand> fn = inv.getArgument(2);
                    fn.accept(stand);
                    return stand;
                });
        ArgumentCaptor<Location> displaySpawnLoc = ArgumentCaptor.forClass(Location.class);
        when(world.spawn(displaySpawnLoc.capture(), eq(ItemDisplay.class), ArgumentMatchers.<Consumer<? super ItemDisplay>>any()))
                .thenAnswer(inv -> {
                    Consumer<ItemDisplay> fn = inv.getArgument(2);
                    fn.accept(display);
                    return display;
                });

        ItemStack headItem = mock(ItemStack.class);
        when(headItem.getType()).thenReturn(Material.PLAYER_HEAD);
        DroneBodies.Tag tag = new DroneBodies.Tag(UUID.randomUUID(), 7L, UUID.randomUUID());
        DroneBodies.Look look = new DroneBodies.Look("https://textures.minecraft.net/texture/abc",
                "PLAYER_HEAD", Component.text("MG Drone"), "ironroost:drone/machine_gun");

        DroneBodies.Body body = bodies.spawnWithHead(tag, spawnAt, look, headItem);
        assertNotNull(body);
        assertTrue(body.valid());
        assertEquals(stand.getUniqueId(), body.entityId());

        // the stand has the tag and isn't saved, without a helmet or passengers; the display, which players see, has the name
        verify(stand).setPersistent(false);
        verify(stand, never()).customName(look.name());
        verify(stand, never()).setCustomNameVisible(true);
        verify(display).customName(look.name());
        verify(display).setCustomNameVisible(true);
        verify(equipment, never()).setHelmet(any());
        verify(stand, never()).addPassenger(any());

        // exactly one non-persistent ItemDisplay at the actual head position with shared item
        verify(world, times(1)).spawn(any(Location.class), eq(ItemDisplay.class),
                ArgumentMatchers.<Consumer<? super ItemDisplay>>any());
        Location actualDisplayLoc = displaySpawnLoc.getValue();
        assertEquals(eyeAt.getX(), actualDisplayLoc.getX(), 1e-6);
        assertEquals(eyeAt.getY(), actualDisplayLoc.getY(), 1e-6);
        assertEquals(eyeAt.getZ(), actualDisplayLoc.getZ(), 1e-6);
        assertEquals(0f, actualDisplayLoc.getYaw(), 1e-6f);
        assertEquals(0f, actualDisplayLoc.getPitch(), 1e-6f);

        verify(display).setPersistent(false);
        verify(display).setItemStack(same(headItem));
        verify(display).setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
        verify(display).setBillboard(Display.Billboard.FIXED);
        verify(display).setTeleportDuration(BukkitDroneBodies.DISPLAY_TELEPORT_DURATION);
        verify(display).setInterpolationDelay(0);
        verify(display).setInterpolationDuration(BukkitDroneBodies.DISPLAY_INTERPOLATION_DURATION);
        ArgumentCaptor<Transformation> initTransform = ArgumentCaptor.forClass(Transformation.class);
        verify(display).setTransformation(initTransform.capture());
        // a vanilla head (half a block, centred by the FIXED transform) covers what the small stand's helmet did
        float size = initTransform.getValue().getScale().y() * 0.5f;
        float middle = (float) (eyeAt.getY() - spawnAt.getY()) + initTransform.getValue().getTranslation().y();
        assertEquals(0.438f, middle - size / 2, 0.002f);
        assertEquals(0.884f, middle + size / 2, 0.002f);

        // targeting tagOf stays on ArmorStand only
        assertEquals(tag, bodies.tagOf(stand));
        assertNull(bodies.tagOf(display));
    }

    @Test
    void bundledModelsUndoTheHeadScaleInTheirOwnFixedTransform() throws Exception {
        for (String cmd : BukkitDroneBodies.BUNDLED_CUSTOM_MODEL_DATA) {
            String file = "/resourcepack/assets/ironroost/models/item/" + cmd.substring("ironroost:".length()) + ".json";
            try (var in = BukkitDroneBodies.class.getResourceAsStream(file)) {
                assertNotNull(in, file);
                var fixed = com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(in,
                        java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonObject("display").getAsJsonObject("fixed");
                assertEquals(java.util.Set.of("scale"), fixed.keySet(), cmd + ": not turned, the muzzle is at -z");
                for (var axis : fixed.getAsJsonArray("scale")) {
                    assertEquals(0.5f, axis.getAsFloat() * BukkitDroneBodies.DISPLAY_SCALE, 0.001f, cmd);
                }
            }
        }
    }

    @Test
    void withoutItsDisplayTheStandWearsTheHeadAndTheName() {
        World world = mock(World.class);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
        Location spawnAt = new Location(world, 0, 64, 0, 0f, 0f);
        ArmorStand stand = mockStand(spawnAt, spawnAt.clone().add(0, 0.9875, 0));
        when(world.spawn(eq(spawnAt), eq(ArmorStand.class), ArgumentMatchers.<Consumer<? super ArmorStand>>any()))
                .thenAnswer(inv -> {
                    Consumer<ArmorStand> fn = inv.getArgument(2);
                    fn.accept(stand);
                    return stand;
                });
        when(world.spawn(any(Location.class), eq(ItemDisplay.class), ArgumentMatchers.<Consumer<? super ItemDisplay>>any()))
                .thenThrow(new IllegalStateException("no display"));
        ItemStack headItem = mock(ItemStack.class);
        when(headItem.getType()).thenReturn(Material.PLAYER_HEAD);
        DroneBodies.Look look = new DroneBodies.Look("https://textures.minecraft.net/texture/abc",
                "PLAYER_HEAD", Component.text("MG Drone"), "ironroost:drone/machine_gun");
        assertNotNull(newBodies().spawnWithHead(new DroneBodies.Tag(UUID.randomUUID(), 1L, UUID.randomUUID()), spawnAt, look, headItem));
        verify(stand.getEquipment()).setHelmet(same(headItem));
        verify(stand).customName(look.name());
        verify(stand).setCustomNameVisible(true);
    }

    @Test
    void customAndNonBundledHeadsAreWornByTheStandWithoutItemDisplay() {
        BukkitDroneBodies bodies = newBodies();
        World world = mock(World.class);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);

        Location spawnAt = new Location(world, 0, 64, 0, 0f, 0f);
        ArmorStand stand = mockStand(spawnAt, spawnAt.clone().add(0, 0.9875, 0));
        when(world.spawn(eq(spawnAt), eq(ArmorStand.class), ArgumentMatchers.<Consumer<? super ArmorStand>>any()))
                .thenAnswer(inv -> {
                    Consumer<ArmorStand> fn = inv.getArgument(2);
                    fn.accept(stand);
                    return stand;
                });

        ItemStack headItem = mock(ItemStack.class);
        when(headItem.getType()).thenReturn(Material.PLAYER_HEAD);
        DroneBodies.Tag tag = new DroneBodies.Tag(UUID.randomUUID(), 1L, UUID.randomUUID());
        DroneBodies.Look customLook = new DroneBodies.Look("https://textures.minecraft.net/texture/custom",
                "PLAYER_HEAD", Component.text("Custom"), "custom:drone/special");

        DroneBodies.Body body = bodies.spawnWithHead(tag, spawnAt, customLook, headItem);
        assertNotNull(body);
        verify(stand.getEquipment()).setHelmet(same(headItem));
        verify(world, never()).spawn(any(Location.class), eq(ItemDisplay.class),
                ArgumentMatchers.<Consumer<? super ItemDisplay>>any());
    }

    @Test
    void aDisplayThatCantSpawnLeavesTheHeadOnTheStand() {
        BukkitDroneBodies bodies = newBodies();
        World world = mock(World.class);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);

        Location spawnAt = new Location(world, 3, 70, 4, 0f, 0f);
        ArmorStand stand = mockStand(spawnAt, spawnAt.clone().add(0, 0.9875, 0));
        when(world.spawn(eq(spawnAt), eq(ArmorStand.class), ArgumentMatchers.<Consumer<? super ArmorStand>>any()))
                .thenAnswer(inv -> {
                    Consumer<ArmorStand> fn = inv.getArgument(2);
                    fn.accept(stand);
                    return stand;
                });
        when(world.spawn(any(Location.class), eq(ItemDisplay.class), ArgumentMatchers.<Consumer<? super ItemDisplay>>any()))
                .thenThrow(new IllegalStateException("spawn blocked"));

        ItemStack headItem = mock(ItemStack.class);
        when(headItem.getType()).thenReturn(Material.PLAYER_HEAD);
        DroneBodies.Tag tag = new DroneBodies.Tag(UUID.randomUUID(), 2L, UUID.randomUUID());
        DroneBodies.Look bundled = new DroneBodies.Look("https://textures.minecraft.net/texture/abc",
                "PLAYER_HEAD", Component.text("Drone"), "ironroost:drone/laser");

        DroneBodies.Body body = bodies.spawnWithHead(tag, spawnAt, bundled, headItem);
        assertNotNull(body);
        assertTrue(body.valid());
        verify(stand.getEquipment()).setHelmet(same(headItem));
    }

    @Test
    void displayFollowsHeadPositionYawPitchRollWithInterpolation() {
        AtomicReference<Location> current = new AtomicReference<>(new Location(Mocks.WORLD, 0, 64, 0, 0f, 0f));
        ArmorStand stand = mock(ArmorStand.class);
        when(stand.isValid()).thenReturn(true);
        when(stand.getLocation()).thenAnswer(i -> current.get().clone());
        when(stand.getEyeLocation()).thenAnswer(i -> current.get().clone().add(0, 0.9875, 0));
        when(stand.teleport(any(Location.class))).thenAnswer(i -> {
            current.set(((Location) i.getArgument(0)).clone());
            return true;
        });

        ItemDisplay display = mockDisplay(true);
        when(display.teleport(any(Location.class))).thenReturn(true);

        BukkitDroneBodies.StandBody body = new BukkitDroneBodies.StandBody(stand, display);
        Location next = new Location(Mocks.WORLD, 2.5, 65.0, -3.5, 90f, 0f);
        body.move(next);

        ArgumentCaptor<Location> tpCaptor = ArgumentCaptor.forClass(Location.class);
        verify(display).teleport(tpCaptor.capture());
        assertEquals(2.5, tpCaptor.getValue().getX(), 1e-6);
        assertEquals(65.9875, tpCaptor.getValue().getY(), 1e-6);
        assertEquals(-3.5, tpCaptor.getValue().getZ(), 1e-6);
        assertEquals(0f, tpCaptor.getValue().getYaw(), 1e-6f);
        assertEquals(0f, tpCaptor.getValue().getPitch(), 1e-6f);

        // Aim downward-west from current eye position
        Location target = new Location(Mocks.WORLD, -7.5, 55.9875, -3.5);
        for (int i = 0; i < 30; i++) {
            body.lookAt(target);
        }
        clearInvocations(display);
        body.lookAt(target);
        verify(display).setInterpolationDelay(0);
        verify(display).setInterpolationDuration(BukkitDroneBodies.DISPLAY_INTERPOLATION_DURATION);
        ArgumentCaptor<Transformation> tfCaptor = ArgumentCaptor.forClass(Transformation.class);
        verify(display).setTransformation(tfCaptor.capture());

        Vector3f forward = tfCaptor.getValue().getLeftRotation().transform(new Vector3f(0f, 0f, 1f));
        assertTrue(forward.x < -0.5f, "expected west (-X), got " + forward);
        assertTrue(forward.y < -0.5f, "expected downward (-Y), got " + forward);
        assertEquals(0f, forward.z, 1e-4f);
        assertEquals(BukkitDroneBodies.DISPLAY_SCALE, tfCaptor.getValue().getScale().x(), 1e-6f);
    }

    @Test
    void aDisplayThatOnlySwaysMovesEveryFewTicksAndTheUnseenStandNever() {
        AtomicReference<Location> current = new AtomicReference<>(new Location(Mocks.WORLD, 0, 64, 0, 0f, 0f));
        ArmorStand stand = mock(ArmorStand.class);
        when(stand.isValid()).thenReturn(true);
        when(stand.getLocation()).thenAnswer(i -> current.get().clone());
        when(stand.getEyeLocation()).thenAnswer(i -> current.get().clone().add(0, 0.9875, 0));
        when(stand.teleport(any(Location.class))).thenAnswer(i -> {
            current.set(((Location) i.getArgument(0)).clone());
            return true;
        });
        ItemDisplay display = mockDisplay(true), rotor = mockDisplay(true);
        when(display.teleport(any(Location.class))).thenReturn(true);
        var body = new BukkitDroneBodies.StandBody(stand, display, BukkitDroneBodies.Front.GUN, rotor);
        int every = BukkitDroneBodies.StandBody.IDLE_TICKS;

        for (int i = 0; i < 30; i++) {
            body.lookAt(null);
        }
        ArgumentCaptor<Transformation> sway = ArgumentCaptor.forClass(Transformation.class);
        verify(display, times(30 / every)).setTransformation(sway.capture());
        verify(display, times(30 / every)).setInterpolationDuration(every);
        verify(rotor, times(30 / every)).setTransformation(any(Transformation.class));
        assertEquals(30 / every, new java.util.HashSet<>(sway.getAllValues()).size(), "it does sway");

        clearInvocations(display);
        body.move(new Location(Mocks.WORLD, 0, 64, 0, 40f, 0f)); // a turn is shown on every tick until it is level again
        body.lookAt(null);
        body.lookAt(null);
        verify(display, times(3)).setTransformation(any(Transformation.class));
        verify(display, times(3)).setInterpolationDuration(BukkitDroneBodies.DISPLAY_INTERPOLATION_DURATION);

        clearInvocations(display);
        for (int i = 0; i < 5; i++) {
            body.lookAt(new Location(Mocks.WORLD, 0, 74, 10));
        }
        verify(display, times(5)).setTransformation(any(Transformation.class));
        verify(stand, never()).setHeadPose(any(EulerAngle.class));
    }

    @Test
    void shotsAreSeenToStartAtTheFrontOfTheDisplayButAreAimedFromTheEyes() {
        World world = mock(World.class);
        Location eye = new Location(world, 0, 64.9875, 0);
        ArmorStand stand = mockStand(new Location(world, 0, 64, 0, 90f, 0f), eye);
        when(stand.getEyeLocation()).thenAnswer(i -> eye.clone());

        BukkitDroneBodies.StandBody shown = new BukkitDroneBodies.StandBody(stand, mockDisplay(true));
        assertEquals(64.9875, shown.eye().getY(), 1e-6);
        assertEquals(64.9875 + BukkitDroneBodies.DISPLAY_OFFSET_Y, shown.middle().getY(), 1e-6);
        assertEquals(0, shown.middle().getX(), 1e-6);
        assertEquals(-BukkitDroneBodies.Front.PLAIN.ahead, shown.front().getX(), 1e-5, "yaw 90 faces -X");
        assertEquals(shown.middle().getY(), shown.front().getY(), 1e-5);

        assertNull(shown.breech(), "only the machine gun throws out cases");
        for (BukkitDroneBodies.Front front : BukkitDroneBodies.Front.values()) {
            Location muzzle = new BukkitDroneBodies.StandBody(stand, mockDisplay(true), front, null).front();
            assertEquals(-front.ahead, muzzle.getX(), 1e-5, "its fire is at the end of its gun");
            assertEquals(shown.middle().getY() - front.down, muzzle.getY(), 1e-5);
            assertEquals(-1, muzzle.getDirection().getX(), 1e-5, "and points straight ahead");
        }
        assertEquals(BukkitDroneBodies.Front.GUN, BukkitDroneBodies.Front.of("ironroost:drone/machine_gun"));
        assertEquals(BukkitDroneBodies.Front.PLAIN, BukkitDroneBodies.Front.of("ironroost:drone/laser"));
        Location breech = new BukkitDroneBodies.StandBody(stand, mockDisplay(true), BukkitDroneBodies.Front.GUN, null).breech();
        assertEquals(-BukkitDroneBodies.BREECH_SIDE, breech.getZ(), 1e-5, "facing -X its right is -Z");
        assertEquals(-BukkitDroneBodies.BREECH_AHEAD, breech.getX(), 1e-5);
        assertEquals(shown.middle().getY() - BukkitDroneBodies.Front.GUN.down, breech.getY(), 1e-5, "beside the gun");
        assertEquals(-1, breech.getDirection().getZ(), 1e-5, "and that way they go");

        BukkitDroneBodies.StandBody helmet = new BukkitDroneBodies.StandBody(stand);
        assertNull(new BukkitDroneBodies.StandBody(stand, null, BukkitDroneBodies.Front.GUN, null).breech());
        assertEquals(helmet.eye(), helmet.front(), "a drone wearing its look as a helmet keeps its old start");
    }

    @Test
    void itPointsAtATargetOnceItsHeadHasTurnedUpToIt() {
        ArmorStand stand = mock(ArmorStand.class);
        when(stand.isValid()).thenReturn(true);
        when(stand.getLocation()).thenAnswer(i -> new Location(Mocks.WORLD, 0, 64, 0, 0f, 0f));
        when(stand.getEyeLocation()).thenAnswer(i -> new Location(Mocks.WORLD, 0, 65, 0, 0f, 0f));
        var body = new BukkitDroneBodies.StandBody(stand);
        Location above = new Location(Mocks.WORLD, 0, 75, 10);
        assertEquals(45, body.off(above), 0.01);
        body.lookAt(above);
        assertEquals(22.5, body.off(above), 0.01, "halfway after a tick");
        body.lookAt(above);
        body.lookAt(above);
        assertTrue(body.off(above) < 6);
        assertEquals(90, body.off(new Location(Mocks.WORLD, 10, 65, 0)), 6, "and still has to turn to its side");
    }

    @Test
    void theBarrelsStayInPlaceAndTurnWhileItFires() {
        AtomicReference<Location> current = new AtomicReference<>(new Location(Mocks.WORLD, 0, 64, 0, 0f, 0f));
        ArmorStand stand = mock(ArmorStand.class);
        when(stand.isValid()).thenReturn(true);
        when(stand.getLocation()).thenAnswer(i -> current.get().clone());
        when(stand.getEyeLocation()).thenAnswer(i -> current.get().clone().add(0, 0.9875, 0));
        when(stand.teleport(any(Location.class))).thenAnswer(i -> {
            current.set(((Location) i.getArgument(0)).clone());
            return true;
        });
        ItemDisplay display = mockDisplay(true), rotor = mockDisplay(true);
        when(display.teleport(any(Location.class))).thenReturn(true);
        AtomicReference<Transformation> pose = new AtomicReference<>();
        doAnswer(i -> {
            pose.set(i.getArgument(0));
            return null;
        }).when(rotor).setTransformation(any(Transformation.class));
        var body = new BukkitDroneBodies.StandBody(stand, display, BukkitDroneBodies.Front.GUN, rotor);
        Location target = new Location(Mocks.WORLD, 10, 60, 0);
        body.move(new Location(Mocks.WORLD, 1, 65, 0, -90f, 0f));
        verify(rotor).teleport(new Location(Mocks.WORLD, 1, 65.9875, 0));

        double[] turns = new double[90];
        Vector3f before = null;
        for (int tick = 0; tick < turns.length; tick++) {
            if (tick >= 20 && tick < 50 && tick % 3 == 0) {
                body.fired();
            }
            body.lookAt(target);
            // the end of the barrels is where the fire is seen
            Vector3f end = pose.get().getLeftRotation().transform(new Vector3f(0, 0, BukkitDroneBodies.Front.GUN.ahead))
                    .add(pose.get().getTranslation());
            Vector muzzle = body.front().toVector().subtract(body.eye().toVector());
            assertEquals(0, muzzle.distance(new Vector(end.x, end.y, end.z)), 1e-4);
            Vector3f side = pose.get().getLeftRotation().transform(new Vector3f(1, 0, 0));
            turns[tick] = before == null ? 0 : Math.toDegrees(side.angle(before));
            before = side;
        }
        assertEquals(0, turns[19], 0.1, "still before the first shot");
        assertTrue(turns[25] > turns[22], "it speeds up");
        assertEquals(BukkitDroneBodies.SPIN_SPEED, turns[45], 0.5);
        assertTrue(turns[62] > 1 && turns[62] < turns[56], "and runs down slowly");
        assertEquals(0, turns[89], 0.1);
        body.remove();
        verify(rotor).remove();
    }

    @Test
    void theGunIsAPartOfItsOwnThatDiesWithTheDrone() {
        World world = mock(World.class);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
        Location spawnAt = new Location(world, 0, 64, 0, 0f, 0f);
        ArmorStand stand = mockStand(spawnAt, spawnAt.clone().add(0, 0.9875, 0));
        when(world.spawn(any(Location.class), eq(ArmorStand.class), ArgumentMatchers.<Consumer<? super ArmorStand>>any()))
                .thenReturn(stand);
        AtomicBoolean whole = new AtomicBoolean(true);
        ItemDisplay display = mockDisplay(true), rotor = mockDisplay(true);
        when(rotor.isValid()).thenAnswer(i -> whole.get());
        var made = new java.util.ArrayDeque<>(java.util.List.of(display, rotor));
        when(world.spawn(any(Location.class), eq(ItemDisplay.class), ArgumentMatchers.<Consumer<? super ItemDisplay>>any()))
                .thenAnswer(inv -> {
                    ItemDisplay d = made.removeFirst();
                    inv.<Consumer<ItemDisplay>>getArgument(2).accept(d);
                    return d;
                });
        ItemStack head = mock(ItemStack.class), bodyItem = mock(ItemStack.class), rotorItem = mock(ItemStack.class);
        when(head.getType()).thenReturn(Material.PLAYER_HEAD);
        DroneBodies.Look look = new DroneBodies.Look("", "PLAYER_HEAD", Component.text("MG Drone"), "ironroost:drone/machine_gun");
        DroneBodies.Body body = newBodies().spawnWithHead(new DroneBodies.Tag(UUID.randomUUID(), 1L, UUID.randomUUID()),
                spawnAt, look, head, bodyItem, rotorItem);
        verify(display).setItemStack(same(bodyItem));
        verify(rotor).setItemStack(same(rotorItem));
        verify(rotor).setPersistent(false);
        verify(rotor).setCustomNameVisible(false);
        assertTrue(body.valid());
        whole.set(false);
        assertFalse(body.valid(), "a drone that lost its gun is put up again");
        verify(display).remove();
    }

    @Test
    void displayCleanupHandlesRemovalInvalidationAndTeleportFailure() {
        // 1. Explicit removal cleans up both entities and is idempotent
        AtomicBoolean standValid = new AtomicBoolean(true);
        AtomicBoolean displayValid = new AtomicBoolean(true);
        ArmorStand stand = mock(ArmorStand.class);
        when(stand.getLocation()).thenReturn(new Location(Mocks.WORLD, 0, 64, 0));
        when(stand.getEyeLocation()).thenReturn(new Location(Mocks.WORLD, 0, 64.9875, 0));
        when(stand.isValid()).thenAnswer(i -> standValid.get());
        doAnswer(i -> { standValid.set(false); return null; }).when(stand).remove();

        ItemDisplay display = mock(ItemDisplay.class);
        when(display.isValid()).thenAnswer(i -> displayValid.get());
        doAnswer(i -> { displayValid.set(false); return null; }).when(display).remove();

        BukkitDroneBodies.StandBody body = new BukkitDroneBodies.StandBody(stand, display);
        body.remove();
        body.remove();
        verify(display, times(1)).remove();
        verify(stand, times(1)).remove();
        assertFalse(body.valid());

        // 2. Stand invalidation (e.g. chunk unload / external kill) removes lingering display
        standValid.set(false);
        displayValid.set(true);
        clearInvocations(stand, display);
        assertFalse(body.valid());
        verify(display, times(1)).remove();

        // 3. Display teleport failure removes both entities so nothing detaches
        standValid.set(true);
        displayValid.set(true);
        clearInvocations(stand, display);
        when(stand.teleport(any(Location.class))).thenReturn(true);
        when(display.teleport(any(Location.class))).thenReturn(false);

        body.move(new Location(Mocks.WORLD, 5, 64, 5, 30f, 0f));
        verify(display, times(1)).remove();
        verify(stand, times(1)).remove();
        assertFalse(body.valid());
    }

    @Test
    void removeStrayInWorldCleansMarkedStrayDisplaysWithoutTouchingLiveOrUnmarkedDisplays() {
        BukkitDroneBodies bodies = newBodies();
        World world = mock(World.class);

        UUID liveUnit = UUID.randomUUID();
        UUID strayUnit = UUID.randomUUID();
        UUID owner = UUID.randomUUID();

        ItemDisplay liveDisplay = mockDisplay(true);
        mark(liveDisplay, liveUnit, 3L, owner);
        ItemDisplay strayDisplay = mockDisplay(true);
        mark(strayDisplay, strayUnit, 1L, owner);
        ItemDisplay unmarkedDisplay = mockDisplay(true);

        ArmorStand strayStand = mockStand(new Location(world, 0, 64, 0), new Location(world, 0, 64.9875, 0));
        mark(strayStand, strayUnit, 1L, owner);

        when(world.getEntitiesByClass(ArmorStand.class)).thenReturn(List.of(strayStand));
        when(world.getEntitiesByClass(ItemDisplay.class)).thenReturn(List.of(liveDisplay, strayDisplay, unmarkedDisplay));

        int removed = bodies.removeStrayInWorld(world, (unit, gen) -> liveUnit.equals(unit) && gen == 3L);
        assertEquals(2, removed);
        verify(strayStand).remove();
        verify(strayDisplay).remove();
        verify(liveDisplay, never()).remove();
        verify(unmarkedDisplay, never()).remove();
    }

    /** Spawns a drone and checks what holds for its stand while the spawn call still runs. */
    private static ArmorStand spawned(DroneBodies.Look look, ItemStack headItem, boolean withEquipment) {
        BukkitDroneBodies bodies = newBodies();
        World world = mock(World.class);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
        Location at = new Location(world, 0, 64, 0, 0f, 0f);
        ArmorStand stand = mockStand(at, at.clone().add(0, 0.9875, 0));
        ArmorStand prey = mockStand(at, at.clone().add(0, 0.9875, 0));
        if (!withEquipment) {
            when(stand.getEquipment()).thenReturn(null);
        }
        DroneBodies.Tag tag = new DroneBodies.Tag(UUID.randomUUID(), 5L, UUID.randomUUID());
        when(world.spawn(eq(at), eq(ArmorStand.class), ArgumentMatchers.<Consumer<? super ArmorStand>>any())).thenAnswer(inv -> {
            Consumer<ArmorStand> fn = inv.getArgument(2);
            fn.accept(stand);
            // everything is set before anyone else can see it
            assertEquals(tag, bodies.tagOf(stand), "marked");
            verify(stand).setPersistent(false);
            verify(stand).setInvisible(true);
            verify(stand).setSmall(true);
            verify(stand).setGravity(false);
            verify(stand).setInvulnerable(false);
            verify(stand).setSilent(true);
            verify(stand).setCanPickupItems(false);
            verify(stand, never()).setCollidable(false); // projectiles would fly through it
            verify(stand).setDisabledSlots(org.bukkit.inventory.EquipmentSlot.HEAD, org.bukkit.inventory.EquipmentSlot.CHEST,
                    org.bukkit.inventory.EquipmentSlot.LEGS, org.bukkit.inventory.EquipmentSlot.FEET,
                    org.bukkit.inventory.EquipmentSlot.HAND, org.bukkit.inventory.EquipmentSlot.OFF_HAND);
            verify(stand, never()).setMarker(true); // it could no longer be hit
            return stand;
        });
        Location low = at.clone().subtract(0, BukkitDroneBodies.PREY_DOWN, 0);
        when(world.spawn(eq(low), eq(ArmorStand.class), ArgumentMatchers.<Consumer<? super ArmorStand>>any())).thenAnswer(inv -> {
            Consumer<ArmorStand> fn = inv.getArgument(2);
            fn.accept(prey);
            assertEquals(tag, bodies.tagOf(prey), "marked");
            verify(prey).setVisibleByDefault(false);
            verify(prey).setPersistent(false);
            verify(prey, never()).setInvisible(true); // the server lets no mob keep an invisible target
            verify(prey, never()).setInvulnerable(true);
            verify(prey, never()).setCollidable(false);
            return prey;
        });
        DroneBodies.Body body = bodies.spawnWithHead(tag, at, look, headItem);
        assertNotNull(body);
        assertEquals(prey, body.entity());
        body.move(at);
        verify(prey).teleport(low);
        body.remove();
        verify(prey).remove();
        verify(stand).remove();
        return stand;
    }

    /** The server's own ray: one that starts on a block hits it a thousandth of its length further on. */
    @Test
    void theGroundIsFoundWhereItIsHoweverDeepTheWorldGoesOn() {
        World world = mock(World.class);
        when(world.getMinHeight()).thenReturn(-64);
        org.bukkit.block.Block air = mock(org.bukkit.block.Block.class);
        when(air.getType()).thenReturn(Material.AIR);
        when(world.getBlockAt(any(Location.class))).thenReturn(air);
        when(world.rayTraceBlocks(any(Location.class), any(), org.mockito.ArgumentMatchers.anyDouble(), any(), org.mockito.ArgumentMatchers.anyBoolean())).thenAnswer(inv -> {
            Location at = inv.getArgument(0);
            double length = inv.getArgument(2);
            if (at.getY() - length > 311) {
                return null;
            }
            double y = Math.min(311, at.getY() - length * 0.001);
            return new org.bukkit.util.RayTraceResult(new org.bukkit.util.Vector(at.getX(), y, at.getZ()));
        });
        BukkitDroneBodies bodies = newBodies();
        for (double from : new double[] {311, 311.1, 313, 319, 340}) {
            assertEquals(311, bodies.floor(new Location(world, 0.5, from, 0.5)).getY(), 0.005, "from " + from);
        }
    }

    @Test
    void theStandIsUnseenUntouchableAndUnsavedFromTheStart() {
        ItemStack iron = mock(ItemStack.class);
        when(iron.getType()).thenReturn(Material.IRON_BLOCK);
        ArmorStand named = spawned(new DroneBodies.Look("", "IRON_BLOCK", Component.text("Drone")), iron, true);
        verify(named).customName(Component.text("Drone"));
        verify(named).setCustomNameVisible(true);
        verify(named.getEquipment()).setHelmet(same(iron));
    }

    @Test
    void aDroneWithoutANameOrAHeadHasNone() {
        ArmorStand plain = spawned(new DroneBodies.Look("", "IRON_BLOCK", null), null, true);
        verify(plain, never()).setCustomNameVisible(true);
        verify(plain, never()).customName(ArgumentMatchers.<Component>notNull());
        verify(plain.getEquipment(), never()).setHelmet(any());
    }

    @Test
    void aStandWithoutEquipmentIsNoProblem() {
        ItemStack iron = mock(ItemStack.class);
        when(iron.getType()).thenReturn(Material.IRON_BLOCK);
        spawned(new DroneBodies.Look("", "IRON_BLOCK", null), iron, false);
    }

    private static BukkitDroneBodies newBodies() {
        JavaPlugin plugin = mock(JavaPlugin.class);
        when(plugin.getName()).thenReturn("Ironroost-Arsenal");
        when(plugin.namespace()).thenReturn("ironroost");
        when(plugin.getLogger()).thenReturn(Logger.getLogger("BukkitDroneBodiesTest"));
        return new BukkitDroneBodies(plugin);
    }

    private static ArmorStand mockStand(Location loc, Location eye) {
        ArmorStand stand = mock(ArmorStand.class);
        EntityEquipment eq = mock(EntityEquipment.class);
        PersistentDataContainer pdc = mockPdc();
        when(stand.getUniqueId()).thenReturn(UUID.randomUUID());
        when(stand.isValid()).thenReturn(true);
        when(stand.getLocation()).thenReturn(loc.clone());
        when(stand.getEyeLocation()).thenReturn(eye.clone());
        when(stand.getEquipment()).thenReturn(eq);
        when(stand.getPersistentDataContainer()).thenReturn(pdc);
        return stand;
    }

    private static ItemDisplay mockDisplay(boolean valid) {
        ItemDisplay display = mock(ItemDisplay.class);
        PersistentDataContainer pdc = mockPdc();
        when(display.isValid()).thenReturn(valid);
        when(display.getPersistentDataContainer()).thenReturn(pdc);
        return display;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static PersistentDataContainer mockPdc() {
        Map<NamespacedKey, Object> data = new HashMap<>();
        PersistentDataContainer pdc = mock(PersistentDataContainer.class);
        doAnswer(inv -> {
            data.put(inv.getArgument(0), inv.getArgument(2));
            return null;
        }).when(pdc).set(any(NamespacedKey.class), any(PersistentDataType.class), any());
        when(pdc.get(any(NamespacedKey.class), any(PersistentDataType.class))).thenAnswer(inv -> data.get(inv.getArgument(0)));
        return pdc;
    }

    private static void mark(org.bukkit.entity.Entity entity, UUID unit, long gen, UUID owner) {
        PersistentDataContainer pdc = entity.getPersistentDataContainer();
        pdc.set(new NamespacedKey("ironroost", BukkitDroneBodies.UNIT_KEY), PersistentDataType.STRING, unit.toString());
        pdc.set(new NamespacedKey("ironroost", BukkitDroneBodies.GENERATION_KEY), PersistentDataType.LONG, gen);
        pdc.set(new NamespacedKey("ironroost", BukkitDroneBodies.OWNER_KEY), PersistentDataType.STRING, owner.toString());
    }
}
