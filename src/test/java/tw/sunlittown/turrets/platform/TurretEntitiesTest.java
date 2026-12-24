package tw.sunlittown.turrets.platform;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.InOrder;
import org.mockito.MockedStatic;
import tw.sunlittown.turrets.model.BlockPos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** No display entity of a turret is left behind, also when the server can't find or use it for a while. */
class TurretEntitiesTest {

    private final BlockPos pos = new BlockPos("world", 10, 64, -3);
    private final UUID turret = UUID.randomUUID();
    private final Holograms.Style style = new Holograms.Style(1.6, "CENTER", false, false, true, 0, 1f, 200, 1f);
    private final Visuals.HeadStyle head = new Visuals.HeadStyle("STONE", "", "ironroost:turret/healing", 1.3, 0.5f);

    /** Every display made or put into the world, removed ones too. */
    private final List<Display> inWorld = new ArrayList<>();
    private final Map<Display, AtomicBoolean> valid = new HashMap<>();
    private final List<Runnable> nextTick = new ArrayList<>();
    private final List<String> log = new ArrayList<>();
    private final AtomicLong millis = new AtomicLong(1_000_000);

    private JavaPlugin plugin;
    private World world;
    private MockedStatic<Bukkit> bukkit;

    @BeforeEach
    void setUp() {
        plugin = mock(JavaPlugin.class);
        when(plugin.getName()).thenReturn("Ironroost-Arsenal");
        when(plugin.namespace()).thenReturn("ironroost");
        Logger logger = Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override public void publish(LogRecord r) { log.add(r.getMessage()); }
            @Override public void flush() { }
            @Override public void close() { }
        });
        when(plugin.getLogger()).thenReturn(logger);

        world = mock(World.class);
        when(world.getName()).thenReturn("world");
        when(world.spawn(any(Location.class), eq(TextDisplay.class), ArgumentMatchers.<Consumer<? super TextDisplay>>any()))
                .thenAnswer(i -> spawn(TextDisplay.class, i.getArgument(2)));
        when(world.spawn(any(Location.class), eq(ItemDisplay.class), ArgumentMatchers.<Consumer<? super ItemDisplay>>any()))
                .thenAnswer(i -> spawn(ItemDisplay.class, i.getArgument(2)));
        when(world.getNearbyEntities(any(Location.class), anyDouble(), anyDouble(), anyDouble(), any()))
                .thenAnswer(i -> inWorld.stream().filter(d -> !d.isDead()).toList());

        BukkitScheduler scheduler = mock(BukkitScheduler.class);
        when(scheduler.runTaskLater(eq(plugin), any(Runnable.class), anyLong())).thenAnswer(i -> {
            nextTick.add(i.getArgument(1));
            return null;
        });
        bukkit = mockStatic(Bukkit.class);
        bukkit.when(() -> Bukkit.getWorld("world")).thenReturn(world);
        bukkit.when(Bukkit::getScheduler).thenReturn(scheduler);
    }

    @AfterEach
    void tearDown() {
        bukkit.close();
    }

    @Test
    void anUnusableTextIsRemovedBeforeItsSuccessorIsMade() {
        BukkitPlatform platform = new BukkitPlatform(plugin);
        platform.update(turret, pos, Component.text("level 1"), style, true);
        TextDisplay old = (TextDisplay) inWorld.getFirst();
        valid.get(old).set(false);

        assertTrue(platform.update(turret, pos, Component.text("level 2"), style, true), "a new one was made");

        InOrder order = inOrder(old, world);
        order.verify(old).remove();
        order.verify(world).spawn(any(Location.class), eq(TextDisplay.class),
                ArgumentMatchers.<Consumer<? super TextDisplay>>any());
        assertEquals(1, standing());
    }

    @Test
    void aLevelChangeKeepsExactlyOneText() {
        BukkitPlatform platform = new BukkitPlatform(plugin);
        assertTrue(platform.update(turret, pos, Component.text("level 1"), style, true));
        assertFalse(platform.update(turret, pos, Component.text("level 2"), style, true));
        assertEquals(1, inWorld.size());
        verify((TextDisplay) inWorld.getFirst()).text(Component.text("level 2"));

        valid.get(inWorld.getFirst()).set(false); // its chunk isn't accessible right now
        platform.update(turret, pos, Component.text("level 3"), style, true);
        assertEquals(1, standing());

        platform.remove(turret);
        assertEquals(0, standing());
    }

    @Test
    void anUnusableHeadAndBaseAreRemovedBeforeNewOnesAreMade() {
        BukkitVisuals visuals = new BukkitVisuals(plugin);
        show(visuals);
        Display oldHead = inWorld.get(0);
        Display oldBase = inWorld.get(1);
        valid.get(oldHead).set(false);
        valid.get(oldBase).set(false);

        show(visuals);

        InOrder order = inOrder(oldHead, oldBase, world);
        order.verify(oldHead).remove();
        order.verify(oldBase).remove();
        order.verify(world, times(2)).spawn(any(Location.class), eq(ItemDisplay.class),
                ArgumentMatchers.<Consumer<? super ItemDisplay>>any());
        assertEquals(2, standing());
    }

    @Test
    void anUnusableBaseIsNotJustForgottenWhenTheHeadCannotBeMadeAgain() {
        BukkitVisuals visuals = new BukkitVisuals(plugin);
        show(visuals);
        valid.get(inWorld.get(1)).set(false);
        bukkit.when(() -> Bukkit.getWorld("world")).thenReturn(null);

        visuals.head(turret, pos, head, 0f);

        assertEquals(0, standing());
    }

    @Test
    void stoppingRemovesUnusableOnesToo() {
        TurretEntities entities = entities();
        BukkitVisuals visuals = new BukkitVisuals(plugin, entities);
        show(visuals);
        TextDisplay text = text(entities, turret);
        inWorld.forEach(d -> valid.get(d).set(false));

        visuals.removeAllHeads();
        entities.removeAll(TurretEntities.Part.TEXT);

        assertEquals(0, standing());
        verify(text).remove();
    }

    @Test
    void takingATurretAwayRemovesUnusableAndUntrackedOnes() {
        TurretEntities entities = entities();
        BukkitVisuals visuals = new BukkitVisuals(plugin, entities);
        show(visuals);
        text(entities, turret);
        inWorld.forEach(d -> valid.get(d).set(false));
        TextDisplay orphan = stray(entities, turret, TurretEntities.Part.TEXT);
        TextDisplay neighbour = stray(entities, UUID.randomUUID(), TurretEntities.Part.TEXT);

        visuals.forgetTurret(turret, pos);

        verify(orphan).remove();
        verify(neighbour, never()).remove();
        assertEquals(1, standing(), "only the other turret's is left");
    }

    @Test
    void takingATurretAwayAlsoSweepsWhenNothingWasShown() {
        BukkitPlatform platform = new BukkitPlatform(plugin);
        TextDisplay orphan = stray(entities(), turret, TurretEntities.Part.TEXT);

        platform.forget(turret, pos);

        verify(orphan).remove();
    }

    @Test
    void theCheckRemovesDuplicatesAndKeepsWhatIsTracked() {
        TurretEntities entities = entities();
        TextDisplay tracked = text(entities, turret);
        TextDisplay duplicate = stray(entities, turret, TurretEntities.Part.TEXT);
        TextDisplay unmarked = display(TextDisplay.class);
        inWorld.add(unmarked);

        entities.reconcile(turret, pos);

        verify(duplicate).remove();
        verify(tracked, never()).remove();
        verify(unmarked, never()).remove();
        assertEquals(1, log.size());
        String line = log.getFirst();
        assertTrue(line.contains("Removed 1 leftover") && line.contains(turret.toString().substring(0, 8))
                && line.contains("(text)") && line.contains("world 10 64 -3") && line.contains("once-a-second check"), line);
    }

    @Test
    void theOlderMarksAreStillRecognised() {
        TurretEntities entities = entities();
        TextDisplay text = display(TextDisplay.class);
        text.getPersistentDataContainer().set(new NamespacedKey("ironroost", BukkitPlatform.HOLOGRAM_KEY),
                PersistentDataType.STRING, turret.toString());
        ItemDisplay oldHead = display(ItemDisplay.class);
        oldHead.getPersistentDataContainer().set(new NamespacedKey("ironroost", TurretEntities.HEAD_KEY),
                PersistentDataType.STRING, turret.toString());
        inWorld.add(text);
        inWorld.add(oldHead);

        entities.reconcile(turret, pos);

        verify(text).remove();
        verify(oldHead).remove();
        assertTrue(log.getFirst().contains("2 leftover") && log.getFirst().contains("(text, head)"), log.getFirst());
    }

    @Test
    void leftoversAreLoggedAtMostOncePerTurretPerMinute() {
        TurretEntities entities = entities();
        for (int i = 0; i < 3; i++) {
            stray(entities, turret, TurretEntities.Part.HEAD);
            entities.reconcile(turret, pos);
        }
        assertEquals(1, log.size());
        millis.addAndGet(TurretEntities.LOG_EVERY_MILLIS);
        stray(entities, turret, TurretEntities.Part.HEAD);
        entities.reconcile(turret, pos);
        assertEquals(2, log.size());
        assertEquals(0, standing());
    }

    @Test
    void anOwnerlessEntityThatComesIntoTheWorldIsRemovedButNotOneJustSpawned() {
        TurretEntities entities = entities();
        TextDisplay orphan = stray(entities, UUID.randomUUID(), TurretEntities.Part.TEXT);
        entities.added(orphan);
        // as on the server: the event comes during the spawn, before the entity is tracked
        TextDisplay fresh = display(TextDisplay.class);
        entities.mark(fresh, turret, TurretEntities.Part.TEXT);
        inWorld.add(fresh);
        entities.added(fresh);
        entities.track(turret, pos, TurretEntities.Part.TEXT, fresh);

        verify(orphan, never()).remove();
        assertEquals(1, nextTick.size(), "one task for all that arrived");
        nextTick.getFirst().run();

        verify(orphan).remove();
        verify(fresh, never()).remove();
        assertTrue(log.getFirst().contains("add-to-world check"), log.getFirst());
    }

    @Test
    void anUnmarkedEntityThatComesIntoTheWorldIsLeftAlone() {
        TurretEntities entities = entities();
        entities.added(display(TextDisplay.class));
        entities.added(mock(org.bukkit.entity.Zombie.class));
        assertTrue(nextTick.isEmpty());
    }

    // ------------------------------------------------------------------ helpers

    private TurretEntities entities() {
        return new TurretEntities(plugin, millis::get);
    }

    private void show(BukkitVisuals visuals) {
        visuals.showHead(turret, pos, new Location(world, 10.5, 65.3, -2.5), head,
                mock(ItemStack.class), mock(ItemStack.class), null, 0f);
    }

    private TextDisplay text(TurretEntities entities, UUID id) {
        TextDisplay d = stray(entities, id, TurretEntities.Part.TEXT);
        entities.track(id, pos, TurretEntities.Part.TEXT, d);
        return d;
    }

    /** A marked display in the world that nothing tracks. */
    private TextDisplay stray(TurretEntities entities, UUID id, TurretEntities.Part part) {
        TextDisplay d = display(TextDisplay.class);
        entities.mark(d, id, part);
        inWorld.add(d);
        return d;
    }

    private long standing() {
        return inWorld.stream().filter(d -> !d.isDead()).count();
    }

    private <T extends Display> T spawn(Class<T> type, Consumer<? super T> setUp) {
        T d = display(type);
        setUp.accept(d);
        inWorld.add(d);
        return d;
    }

    @SuppressWarnings("unchecked")
    private <T extends Display> T display(Class<T> type) {
        T d = mock(type);
        Map<NamespacedKey, Object> data = new HashMap<>();
        PersistentDataContainer pdc = mock(PersistentDataContainer.class);
        doAnswer(i -> {
            data.put(i.getArgument(0), i.getArgument(2));
            return null;
        }).when(pdc).set(any(NamespacedKey.class), any(PersistentDataType.class), any());
        when(pdc.get(any(NamespacedKey.class), any(PersistentDataType.class))).thenAnswer(i -> data.get(i.getArgument(0)));
        AtomicBoolean usable = new AtomicBoolean(true);
        AtomicBoolean removed = new AtomicBoolean();
        valid.put(d, usable);
        when(d.getPersistentDataContainer()).thenReturn(pdc);
        when(d.getUniqueId()).thenReturn(UUID.randomUUID());
        when(d.isValid()).thenAnswer(i -> usable.get() && !removed.get());
        when(d.isDead()).thenAnswer(i -> removed.get());
        doAnswer(i -> {
            removed.set(true);
            return null;
        }).when(d).remove();
        return d;
    }
}
