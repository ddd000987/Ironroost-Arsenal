package tw.sunlittown.turrets.platform;

import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;
import org.bukkit.util.Transformation;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Head item custom model data application and recoil transform in {@link BukkitVisuals}. */
class BukkitVisualsHeadTest {

    @Test
    void applyItemLookSetsCustomModelDataWhenItemModelIsBlank() {
        ItemMeta meta = mock(ItemMeta.class);
        CustomModelDataComponent cmd = mock(CustomModelDataComponent.class);
        when(meta.getCustomModelDataComponent()).thenReturn(cmd);

        assertTrue(BukkitVisuals.applyItemLook(meta, "", "ironroost:turret/burst"));

        verify(cmd).setStrings(List.of("ironroost:turret/burst"));
        verify(meta).setCustomModelDataComponent(cmd);
        verify(meta, never()).setItemModel(any());
    }

    @Test
    void applyItemLookPrefersCustomItemModelOverrideOverCustomModelData() {
        ItemMeta meta = mock(ItemMeta.class);

        assertTrue(BukkitVisuals.applyItemLook(meta, "custom:turret_head", "ironroost:turret/burst"));

        verify(meta).setItemModel(new NamespacedKey("custom", "turret_head"));
        verify(meta, never()).getCustomModelDataComponent();
    }

    @Test
    void applyItemLookLeavesVanillaFallbackUntouchedWhenBothBlank() {
        ItemMeta meta = mock(ItemMeta.class);

        assertFalse(BukkitVisuals.applyItemLook(meta, "", ""));

        verifyNoInteractions(meta);
    }

    @Test
    void headTransformationAppliesAxialBackwardRecoilAndClamps() {
        Transformation rest = BukkitVisuals.headTransformation(0f, 0f, 0.5f, 0f);
        assertEquals(0f, rest.getTranslation().length(), 1e-6f);
        assertEquals(0.5f, rest.getScale().x(), 1e-6f);

        // yaw 0 faces +Z, so recoil translates along -Z
        Transformation recoilSouth = BukkitVisuals.headTransformation(0f, 0f, 0.5f, 0.08f);
        assertEquals(0f, recoilSouth.getTranslation().x(), 1e-5f);
        assertEquals(0f, recoilSouth.getTranslation().y(), 1e-5f);
        assertEquals(-0.08f, recoilSouth.getTranslation().z(), 1e-5f);

        // yaw 90 faces -X, so recoil translates along +X
        Transformation recoilWest = BukkitVisuals.headTransformation(90f, 0f, 0.5f, 0.12f);
        assertEquals(0.12f, recoilWest.getTranslation().x(), 1e-5f);
        assertEquals(0f, recoilWest.getTranslation().y(), 1e-5f);
        assertEquals(0f, recoilWest.getTranslation().z(), 1e-5f);

        // excessive recoil is clamped safely
        Transformation clamped = BukkitVisuals.headTransformation(0f, 0f, 0.5f, 2.0f);
        assertEquals(0.25f, clamped.getTranslation().length(), 1e-5f);
    }

    @Test
    void theBaseOnlyTurnsSidewaysAndItsModelUndoesTheTinyScaleAndTheDrop() throws Exception {
        Transformation base = BukkitVisuals.baseTransformation(90f, 0.5f);
        org.joml.Vector3f ahead = base.getLeftRotation().transform(new org.joml.Vector3f(0f, 0f, 1f));
        assertEquals(-1f, ahead.x(), 1e-5f, "yaw 90 faces -X");
        assertEquals(0f, ahead.y(), 1e-5f);

        for (String head : BukkitVisuals.HEADS_WITH_BASE) {
            var file = java.nio.file.Path.of("src/main/resources/resourcepack/assets/ironroost/models/item/"
                    + head.substring("ironroost:".length()) + "_base.json");
            var fixed = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(file)).getAsJsonObject()
                    .getAsJsonObject("display").getAsJsonObject("fixed");
            float scale = fixed.getAsJsonArray("scale").get(0).getAsFloat();
            float up = fixed.getAsJsonArray("translation").get(1).getAsFloat();
            assertEquals(0.5f, base.getScale().x() * scale, 1e-5f, head + " is as large as its head");
            assertEquals(0f, base.getTranslation().y() + up / 16f * base.getScale().y(), 1e-5f, head + " turns about the same point");
        }
    }

    @Test
    void onlyBundledHeadsWhoseBaseItemIsHiddenInTheBlockGetABase() {
        assertTrue(BukkitVisuals.hasBase(new Visuals.HeadStyle("CROSSBOW", "", "ironroost:turret/burst", 1.3, 0.5f)));
        assertTrue(BukkitVisuals.hasBase(new Visuals.HeadStyle("BLUE_ICE", "", "ironroost:turret/slowness", 1.3, 0.45f)));
        assertFalse(BukkitVisuals.hasBase(new Visuals.HeadStyle("CROSSBOW", "", "", 1.3, 0.5f)), "a plain head");
        assertFalse(BukkitVisuals.hasBase(new Visuals.HeadStyle("CROSSBOW", "own:head", "ironroost:turret/burst", 1.3, 0.5f)));
        assertFalse(BukkitVisuals.hasBase(new Visuals.HeadStyle("CROSSBOW", "", "ironroost:turret/burst", 2.5, 0.5f)),
                "its plain item would show above the block");
    }

    @Test
    void theBaseComesAndGoesWithItsHeadAndIgnoresPitchAndRecoil() {
        UUID turret = UUID.randomUUID();
        org.bukkit.plugin.java.JavaPlugin plugin = mock(org.bukkit.plugin.java.JavaPlugin.class);
        when(plugin.getName()).thenReturn("ironroost");
        when(plugin.namespace()).thenReturn("ironroost");
        ItemDisplay head = display();
        ItemDisplay base = display();
        World world = mock(World.class);
        when(world.spawn(any(Location.class), eq(ItemDisplay.class), any(java.util.function.Consumer.class))).thenReturn(head, base);
        try (var bukkit = mockStatic(org.bukkit.Bukkit.class)) {
            bukkit.when(() -> org.bukkit.Bukkit.getWorld("world")).thenReturn(world);
            for (ItemDisplay d : List.of(head, base)) {
                UUID id = d.getUniqueId();
                bukkit.when(() -> org.bukkit.Bukkit.getEntity(id)).thenReturn(d);
            }
            BukkitVisuals visuals = new BukkitVisuals(plugin);
            var style = new Visuals.HeadStyle("STONE", "", "ironroost:turret/burst", 1.3, 0.5f);
            var pos = new tw.sunlittown.turrets.model.BlockPos("world", 0, 64, 0);
            visuals.showHead(turret, new Location(world, 0.5, 65.3, 0.5), style,
                    mock(org.bukkit.inventory.ItemStack.class), mock(org.bukkit.inventory.ItemStack.class));
            visuals.head(turret, pos, style); // both are there, so nothing more is made
            verify(world, times(2)).spawn(any(Location.class), eq(ItemDisplay.class), any(java.util.function.Consumer.class));

            visuals.aim(turret, 0f, 30f, 4, 0.08f);
            verify(base, never()).setTransformation(any(Transformation.class));
            visuals.aim(turret, 40f, 30f, 4, 0.08f);
            visuals.aim(turret, 40f, 30f, 4, 0f);
            verify(base, times(1)).setTransformation(any(Transformation.class));
            verify(head, times(3)).setTransformation(any(Transformation.class));

            visuals.removeHead(turret);
            verify(head).remove();
            verify(base).remove();
        }
    }

    private static ItemDisplay display() {
        ItemDisplay d = mock(ItemDisplay.class);
        UUID id = UUID.randomUUID();
        when(d.getUniqueId()).thenReturn(id);
        when(d.isValid()).thenReturn(true);
        return d;
    }
}
