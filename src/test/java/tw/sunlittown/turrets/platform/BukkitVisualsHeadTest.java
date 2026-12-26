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

        assertTrue(BukkitVisuals.applyItemLook(meta, "", "ironroost:turret/healing"));

        verify(cmd).setStrings(List.of("ironroost:turret/healing"));
        verify(meta).setCustomModelDataComponent(cmd);
        verify(meta, never()).setItemModel(any());
    }

    @Test
    void applyItemLookPrefersCustomItemModelOverrideOverCustomModelData() {
        ItemMeta meta = mock(ItemMeta.class);

        assertTrue(BukkitVisuals.applyItemLook(meta, "custom:turret_head", "ironroost:turret/healing"));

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

    /** Every head of every bundled pack style, as "folder/ mark". */
    private static java.util.List<String> bundledHeads() {
        return tw.sunlittown.ironroost.gun.pack.PackStyle.bundled(BukkitVisualsHeadTest.class.getClassLoader()::getResourceAsStream)
                .values().stream().flatMap(style -> Visuals.HeadStyle.BUNDLED.stream().map(head -> style.root() + " " + head)).toList();
    }

    @Test
    void theBaseOnlyTurnsSidewaysAndItsModelUndoesTheTinyScaleAndTheDrop() throws Exception {
        Transformation base = BukkitVisuals.baseTransformation(90f, 0.5f);
        org.joml.Vector3f ahead = base.getLeftRotation().transform(new org.joml.Vector3f(0f, 0f, 1f));
        assertEquals(-1f, ahead.x(), 1e-5f, "yaw 90 faces -X");
        assertEquals(0f, ahead.y(), 1e-5f);

        for (String at : bundledHeads()) {
            String head = at.substring(at.indexOf(' ') + 1);
            var file = java.nio.file.Path.of("src/main/resources/" + at.substring(0, at.indexOf(' ')) + "assets/ironroost/models/item/"
                    + head.substring("ironroost:".length()) + "_base.json");
            var fixed = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(file)).getAsJsonObject()
                    .getAsJsonObject("display").getAsJsonObject("fixed");
            float scale = fixed.getAsJsonArray("scale").get(0).getAsFloat();
            float up = fixed.getAsJsonArray("translation").get(1).getAsFloat();
            assertEquals(0.5f, base.getScale().x() * scale, 1e-5f, at + " is as large as its head");
            assertEquals(0f, base.getTranslation().y() + up / 16f * base.getScale().y(), 1e-5f, at + " turns about the same point");
        }
    }

    @Test
    void theLargeModelsCoverTheBlockAndStandOnTheGround() throws Exception {
        float large = Visuals.HeadStyle.LARGE_SCALE;
        Transformation shell = BukkitVisuals.baseTransformation(0f, large);
        for (String at : bundledHeads()) {
            String head = at.substring(at.indexOf(' ') + 1);
            var style = new Visuals.HeadStyle("STONE", "", head, Visuals.HeadStyle.LARGE_HEIGHT, large);
            assertTrue(style.large() && BukkitVisuals.hasBase(style), head);
            var file = java.nio.file.Path.of("src/main/resources/" + at.substring(0, at.indexOf(' ')) + "assets/ironroost/models/item/"
                    + head.substring("ironroost:".length()) + "_shell.json");
            var model = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(file)).getAsJsonObject();
            var fixed = model.getAsJsonObject("display").getAsJsonObject("fixed");
            double size = shell.getScale().y() * fixed.getAsJsonArray("scale").get(1).getAsDouble();
            double middle = Visuals.HeadStyle.LARGE_HEIGHT + shell.getTranslation().y()
                    + fixed.getAsJsonArray("translation").get(1).getAsDouble() / 16 * shell.getScale().y();
            double bottom = 9, side = 9, top = -9;
            for (var e : model.getAsJsonArray("elements")) {
                var from = e.getAsJsonObject().getAsJsonArray("from");
                var to = e.getAsJsonObject().getAsJsonArray("to");
                bottom = Math.min(bottom, middle + (from.get(1).getAsDouble() - 8) / 16 * size);
                if (from.get(0).getAsDouble() < 0 && from.get(2).getAsDouble() < 0 && to.get(0).getAsDouble() > 16
                        && to.get(2).getAsDouble() > 16) {
                    top = Math.max(top, middle + (to.get(1).getAsDouble() - 8) / 16 * size);
                    side = Math.min(side, (to.get(0).getAsDouble() - from.get(0).getAsDouble()) / 16 * size);
                }
            }
            assertEquals(0, bottom, 0.02, at + " stands on the ground");
            assertTrue(top > 1.01 && side > 1.01, at + " hides the whole block: " + top + " high, " + side + " wide");
            double diagonal = 0;
            for (var e : model.getAsJsonArray("elements")) {
                var turn = e.getAsJsonObject().getAsJsonObject("rotation");
                if (turn != null && turn.get("axis").getAsString().equals("y") && turn.get("angle").getAsDouble() == 45) {
                    var from = e.getAsJsonObject().getAsJsonArray("from");
                    var to = e.getAsJsonObject().getAsJsonArray("to");
                    if (from.get(0).getAsDouble() < 0 && from.get(2).getAsDouble() < 0 && to.get(0).getAsDouble() > 16
                            && to.get(2).getAsDouble() > 16) {
                        diagonal = middle + (to.get(1).getAsDouble() - 8) / 16 * size;
                    }
                }
            }
            assertTrue(diagonal > 1.01, at + " hides the block also when it faces diagonally");
        }
        assertFalse(new Visuals.HeadStyle("STONE", "", "ironroost:turret/healing", 1.3, 0.5f).large(), "the small look");
        assertFalse(new Visuals.HeadStyle("STONE", "own:head", "ironroost:turret/healing", 1.65, 1f).large());
        assertFalse(new Visuals.HeadStyle("STONE", "", "", 1.65, 1f).large(), "a plain item has no shell");
    }

    @Test
    void aLargeTurretHasAShellAndAClickableUpperHalf() {
        UUID turret = UUID.randomUUID();
        org.bukkit.plugin.java.JavaPlugin plugin = mock(org.bukkit.plugin.java.JavaPlugin.class);
        when(plugin.getName()).thenReturn("ironroost");
        when(plugin.namespace()).thenReturn("ironroost");
        ItemDisplay head = display(), base = display(), shell = display();
        org.bukkit.entity.Interaction click = mock(org.bukkit.entity.Interaction.class);
        when(click.isValid()).thenReturn(true);
        when(click.getUniqueId()).thenReturn(UUID.randomUUID());
        var data = mock(org.bukkit.persistence.PersistentDataContainer.class);
        when(click.getPersistentDataContainer()).thenReturn(data);
        when(data.get(new org.bukkit.NamespacedKey(plugin, TurretEntities.ID_KEY),
                org.bukkit.persistence.PersistentDataType.STRING)).thenReturn(turret.toString());
        when(data.get(new org.bukkit.NamespacedKey(plugin, TurretEntities.PART_KEY),
                org.bukkit.persistence.PersistentDataType.STRING)).thenReturn("CLICK");
        World world = mock(World.class);
        when(world.spawn(any(Location.class), eq(ItemDisplay.class), any(java.util.function.Consumer.class)))
                .thenReturn(head, base, shell);
        when(world.spawn(any(Location.class), eq(org.bukkit.entity.Interaction.class), any(java.util.function.Consumer.class)))
                .thenReturn(click);
        try (var bukkit = mockStatic(org.bukkit.Bukkit.class)) {
            bukkit.when(() -> org.bukkit.Bukkit.getWorld("world")).thenReturn(world);
            BukkitVisuals visuals = new BukkitVisuals(plugin);
            var style = new Visuals.HeadStyle("STONE", "", "ironroost:turret/healing", 1.65, 1f);
            var pos = new tw.sunlittown.turrets.model.BlockPos("world", 0, 64, 0);
            visuals.showHead(turret, pos, new Location(world, 0.5, 65.65, 0.5), style,
                    mock(org.bukkit.inventory.ItemStack.class), mock(org.bukkit.inventory.ItemStack.class),
                    mock(org.bukkit.inventory.ItemStack.class), 0f);
            assertFalse(visuals.head(turret, pos, style, 0f)); // everything is there, so nothing more is made
            verify(world, times(3)).spawn(any(Location.class), eq(ItemDisplay.class), any(java.util.function.Consumer.class));
            assertEquals(turret, visuals.turretOf(click));
            assertNull(visuals.turretOf(mock(org.bukkit.entity.Interaction.class,
                    withSettings().defaultAnswer(RETURNS_DEEP_STUBS))), "somebody else's");

            visuals.aim(turret, 40f, 30f, 4, 0f);
            verify(shell, never()).setTransformation(any(Transformation.class));
            visuals.removeHead(turret);
            verify(shell).remove();
            verify(click).remove();
            assertNull(visuals.turretOf(click), "not a turret's any more");
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void theShellTheBaseAndTheHeadAreMadeTurnedToTheFacing() {
        org.bukkit.plugin.java.JavaPlugin plugin = mock(org.bukkit.plugin.java.JavaPlugin.class);
        when(plugin.getName()).thenReturn("ironroost");
        when(plugin.namespace()).thenReturn("ironroost");
        List<ItemDisplay> made = new java.util.ArrayList<>();
        World world = mock(World.class);
        when(world.spawn(any(Location.class), eq(ItemDisplay.class), any(java.util.function.Consumer.class))).thenAnswer(i -> {
            ItemDisplay d = display();
            when(d.getPersistentDataContainer()).thenReturn(mock(org.bukkit.persistence.PersistentDataContainer.class));
            i.<java.util.function.Consumer<ItemDisplay>>getArgument(2).accept(d);
            made.add(d);
            return d;
        });
        when(world.spawn(any(Location.class), eq(org.bukkit.entity.Interaction.class), any(java.util.function.Consumer.class)))
                .thenReturn(mock(org.bukkit.entity.Interaction.class));
        var style = new Visuals.HeadStyle("STONE", "", "ironroost:turret/healing", 1.65, 1f);
        var pos = new tw.sunlittown.turrets.model.BlockPos("world", 0, 64, 0);
        var stack = mock(org.bukkit.inventory.ItemStack.class);
        new BukkitVisuals(plugin).showHead(UUID.randomUUID(), pos, new Location(world, 0.5, 65.65, 0.5), style,
                stack, stack, stack, 135f);
        assertEquals(3, made.size());
        for (ItemDisplay d : made) { // head, base, shell
            var sent = org.mockito.ArgumentCaptor.forClass(Transformation.class);
            verify(d).setTransformation(sent.capture());
            var ahead = sent.getValue().getLeftRotation().transform(new org.joml.Vector3f(0f, 0f, 1f));
            assertEquals(-Math.sqrt(0.5), ahead.x(), 1e-5, "yaw 135 faces north-west");
            assertEquals(-Math.sqrt(0.5), ahead.z(), 1e-5);
        }
    }

    @Test
    void onlyBundledHeadsWhoseBaseItemIsHiddenInTheBlockGetABase() {
        assertTrue(BukkitVisuals.hasBase(new Visuals.HeadStyle("CROSSBOW", "", "ironroost:turret/healing", 1.3, 0.5f)));
        assertTrue(BukkitVisuals.hasBase(new Visuals.HeadStyle("BLUE_ICE", "", "ironroost:turret/freeze", 1.3, 0.45f)));
        assertFalse(BukkitVisuals.hasBase(new Visuals.HeadStyle("CROSSBOW", "", "", 1.3, 0.5f)), "a plain head");
        assertFalse(BukkitVisuals.hasBase(new Visuals.HeadStyle("CROSSBOW", "own:head", "ironroost:turret/healing", 1.3, 0.5f)));
        assertFalse(BukkitVisuals.hasBase(new Visuals.HeadStyle("CROSSBOW", "", "ironroost:turret/healing", 2.5, 0.5f)),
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
            BukkitVisuals visuals = new BukkitVisuals(plugin);
            var style = new Visuals.HeadStyle("STONE", "", "ironroost:turret/healing", 1.3, 0.5f);
            var pos = new tw.sunlittown.turrets.model.BlockPos("world", 0, 64, 0);
            visuals.showHead(turret, pos, new Location(world, 0.5, 65.3, 0.5), style,
                    mock(org.bukkit.inventory.ItemStack.class), mock(org.bukkit.inventory.ItemStack.class), null, 0f);
            visuals.head(turret, pos, style, 0f); // both are there, so nothing more is made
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

    @Test
    void movingBarrelsTurnWithTheHeadAndSlideOrSpinOnTheirOwn() {
        UUID turret = UUID.randomUUID();
        org.bukkit.plugin.java.JavaPlugin plugin = mock(org.bukkit.plugin.java.JavaPlugin.class);
        when(plugin.getName()).thenReturn("ironroost");
        when(plugin.namespace()).thenReturn("ironroost");
        ItemDisplay head = display(), left = display(), right = display();
        World world = mock(World.class);
        when(world.spawn(any(Location.class), eq(ItemDisplay.class), any(java.util.function.Consumer.class)))
                .thenReturn(head, left, right);
        var style = new Visuals.HeadStyle("CROSSBOW", "", "ironroost:turret/rapid", 1.65, 1f);
        assertEquals(List.of("left", "right"), style.moving());
        assertEquals(List.of(), new Visuals.HeadStyle("CROSSBOW", "own:head", "ironroost:turret/rapid", 1.65, 1f).moving());
        var pos = new tw.sunlittown.turrets.model.BlockPos("world", 0, 64, 0);
        Location at = new Location(world, 0.5, 65.65, 0.5);
        BukkitVisuals visuals = new BukkitVisuals(plugin);
        var stack = mock(org.bukkit.inventory.ItemStack.class);
        visuals.showHead(turret, pos, at, style, stack, null, null, 0f);
        visuals.showBarrel(turret, pos, at, style, stack, TurretEntities.Part.LEFT, 0f);
        visuals.showBarrel(turret, pos, at, style, stack, TurretEntities.Part.RIGHT, 0f);

        visuals.aim(turret, 90f, 0f, 2, 0f, new Visuals.Barrels(0.2f, 0f, 0f));
        assertEquals(0.2f, last(left).getTranslation().x(), 1e-5f, "facing west, back is east");
        assertEquals(0f, last(right).getTranslation().length(), 1e-5f);
        assertEquals(last(head).getLeftRotation(), last(left).getLeftRotation());
        verify(left).setInterpolationDuration(2);
        visuals.aim(turret, 80f, 0f, 4, 0f); // following the target keeps the barrels where they are
        assertEquals(0.2f, last(left).getTranslation().length(), 1e-5f);

        visuals.removeHead(turret);
        verify(left).remove();
        verify(right).remove();

        Transformation spun = BukkitVisuals.headTransformation(40f, 20f, 1f, 0f, 144f);
        assertEquals(BukkitVisuals.headTransformation(40f, 20f, 1f, 0f).getLeftRotation(), spun.getLeftRotation());
        assertEquals(144, Math.toDegrees(spun.getRightRotation().angle()), 1e-3, "around the barrels' own middle");
    }

    @Test
    void anEmptyTubeWaitsTooSmallToSeeBehindItAndAnAntennaTurnsAboutItsOwnMiddle() {
        Transformation head = BukkitVisuals.headTransformation(90f, 0f, 1f, 0f);
        assertEquals(head, BukkitVisuals.tubeTransformation(90f, 0f, 1f, 0f, true));
        Transformation empty = BukkitVisuals.tubeTransformation(90f, 0f, 1f, 0f, false);
        assertTrue(empty.getScale().x() < 0.05f);
        assertEquals(0.5f, empty.getTranslation().x(), 1e-4, "facing west, behind is east");
        Transformation radar = BukkitVisuals.radarTransformation(90f, 30f, 1f, 0f, 90);
        assertEquals(BukkitVisuals.headTransformation(90f, 30f, 1f, 0f).getLeftRotation(), radar.getLeftRotation());
        assertTrue(new org.joml.Vector3f(0f, 1f, 0f).equals(radar.getRightRotation().transform(new org.joml.Vector3f(0f, 1f, 0f)), 1e-4f));
    }

    @Test
    void onlyTheRotorIsSentWhileTheGunKeepsItsPose() {
        UUID turret = UUID.randomUUID();
        org.bukkit.plugin.java.JavaPlugin plugin = mock(org.bukkit.plugin.java.JavaPlugin.class);
        when(plugin.getName()).thenReturn("ironroost");
        when(plugin.namespace()).thenReturn("ironroost");
        ItemDisplay head = display(), rotor = display(), again = display();
        World world = mock(World.class);
        when(world.spawn(any(Location.class), eq(ItemDisplay.class), any(java.util.function.Consumer.class)))
                .thenReturn(head, rotor, again);
        var style = new Visuals.HeadStyle("CROSSBOW", "", "ironroost:turret/machine_gun", 1.65, 1f);
        var pos = new tw.sunlittown.turrets.model.BlockPos("world", 0, 64, 0);
        Location at = new Location(world, 0.5, 65.65, 0.5);
        BukkitVisuals visuals = new BukkitVisuals(plugin);
        var stack = mock(org.bukkit.inventory.ItemStack.class);
        visuals.showHead(turret, pos, at, style, stack, null, null, 0f);
        visuals.showBarrel(turret, pos, at, style, stack, TurretEntities.Part.ROTOR, 0f);

        for (int i = 1; i <= 10; i++) { // it fires at something that stands still
            visuals.aim(turret, 37.3f, 12.1f, 3, 0f, new Visuals.Barrels(0f, 0f, i * 144 % 360));
        }
        // the delay alone would make the game play the gun's last turn again
        verify(head, times(1)).setInterpolationDelay(0);
        verify(head, times(1)).setTransformation(any(Transformation.class));
        verify(rotor, times(10)).setInterpolationDelay(0);
        verify(rotor, times(10)).setTransformation(any(Transformation.class));

        visuals.aim(turret, 38f, 12.1f, 3, 0f, new Visuals.Barrels(0f, 0f, 0f));
        verify(head, times(2)).setTransformation(any(Transformation.class));
        visuals.showHead(turret, pos, at, style, stack, null, null, 0f); // a new head gets the pose again
        visuals.aim(turret, 38f, 12.1f, 3, 0f);
        verify(again).setTransformation(any(Transformation.class));
    }

    @Test
    void theAntennaIsSentHalfAsOftenAsItIsLookedAtAndNeverStops() {
        UUID turret = UUID.randomUUID();
        org.bukkit.plugin.java.JavaPlugin plugin = mock(org.bukkit.plugin.java.JavaPlugin.class);
        when(plugin.getName()).thenReturn("ironroost");
        when(plugin.namespace()).thenReturn("ironroost");
        ItemDisplay head = display(), radar = display();
        World world = mock(World.class);
        when(world.spawn(any(Location.class), eq(ItemDisplay.class), any(java.util.function.Consumer.class)))
                .thenReturn(head, radar);
        var style = new Visuals.HeadStyle("DISPENSER", "", "ironroost:turret/anti_air", 1.65, 1f);
        assertTrue(style.radar());
        var pos = new tw.sunlittown.turrets.model.BlockPos("world", 0, 64, 0);
        Location at = new Location(world, 0.5, 65.65, 0.5);
        BukkitVisuals visuals = new BukkitVisuals(plugin);
        var stack = mock(org.bukkit.inventory.ItemStack.class);
        visuals.showHead(turret, pos, at, style, stack, null, null, 0f);
        visuals.showBarrel(turret, pos, at, style, stack, TurretEntities.Part.RADAR, 0f);

        int[] over = {0}, sent = {0};
        doAnswer(i -> {
            over[0] = i.getArgument(0);
            sent[0]++;
            return null;
        }).when(radar).setInterpolationDuration(org.mockito.ArgumentMatchers.anyInt());
        int ends = 0;
        try (var bukkit = org.mockito.Mockito.mockStatic(org.bukkit.Bukkit.class)) {
            for (int tick = 0; tick < 100; tick++) {
                int now = tick, before = sent[0];
                bukkit.when(org.bukkit.Bukkit::getCurrentTick).thenReturn(now);
                if (tick % 5 == 0) {
                    visuals.radar(turret, 5);
                }
                if (tick == 61) { // a short turn of the head takes the antenna along, and ends before its own move would
                    assertEquals(7, sent[0], "one move for every two looks: at 0, 10 to 60");
                    visuals.aim(turret, 40f, 0f, 4, 0f);
                }
                if (sent[0] > before) {
                    assertTrue(tick <= ends, "it stood still before tick " + tick);
                    ends = tick + over[0];
                }
            }
        }
        assertTrue(ends >= 100);
    }

    private static Transformation last(ItemDisplay d) {
        var sent = org.mockito.ArgumentCaptor.forClass(Transformation.class);
        verify(d, org.mockito.Mockito.atLeastOnce()).setTransformation(sent.capture());
        return sent.getValue();
    }

    private static ItemDisplay display() {
        ItemDisplay d = mock(ItemDisplay.class);
        UUID id = UUID.randomUUID();
        when(d.getUniqueId()).thenReturn(id);
        when(d.isValid()).thenReturn(true);
        return d;
    }
}
