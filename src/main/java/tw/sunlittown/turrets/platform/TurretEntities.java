package tw.sunlittown.turrets.platform;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import tw.sunlittown.turrets.model.BlockPos;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import java.util.stream.Collectors;

/**
 * Owns every entity of the placed turrets (floating text, head, base, shell and the box that takes clicks).
 *
 * <p>The server doesn't find an entity by its id while its chunk isn't accessible, so the entities are held by
 * reference, and one rule keeps them from being orphaned: <b>a reference is never dropped or replaced without calling
 * {@code remove()} on it first</b>, whether or not it says it is valid. Entities that got away anyway (they carry the
 * turret's id) are removed by the once-a-second check around each turret, by the sweep when a turret is taken away and
 * by the check when an entity comes into the world.</p>
 */
final class TurretEntities {

    /**
     * The entities one turret can have. CLICK is the invisible box that makes the upper half clickable; LEFT, RIGHT and
     * ROTOR are barrels that move on their own, RADAR an antenna and MISSILE_1 to 4 what is in the launch tubes.
     */
    enum Part { TEXT, HEAD, BASE, SHELL, CLICK, LEFT, RIGHT, ROTOR, RADAR, MISSILE_1, MISSILE_2, MISSILE_3, MISSILE_4 }

    static final String ID_KEY = "turret_entity";
    static final String PART_KEY = "turret_part";
    /** The key heads and bases are also marked with; older ones have only this. */
    static final String HEAD_KEY = "turret_head";

    /** The box around a turret's block that its entities can be in (heads go down to -2, texts and heads up to 5). */
    static final double BOX_SIDE = 1.5;
    static final double BOX_MIDDLE = 2.0;
    static final double BOX_HALF_HEIGHT = 4.5;
    static final long LOG_EVERY_MILLIS = 60_000;

    private static final class Tracked {
        BlockPos pos;
        final Map<Part, Entity> parts = new EnumMap<>(Part.class);
    }

    private record Mark(UUID turret, Part part) {
    }

    private record Leftover(Mark mark, BlockPos pos) {
    }

    private final JavaPlugin plugin;
    private final LongSupplier millis;
    private final NamespacedKey idKey;
    private final NamespacedKey partKey;
    private final NamespacedKey textKey;
    private final NamespacedKey headKey;
    private final Map<UUID, Tracked> turrets = new ConcurrentHashMap<>();
    /** Marked entities that just came into the world, to be looked at next tick. */
    private final List<Entity> arrived = new ArrayList<>();
    private final Map<UUID, Long> logged = new ConcurrentHashMap<>();

    TurretEntities(JavaPlugin plugin) {
        this(plugin, System::currentTimeMillis);
    }

    TurretEntities(JavaPlugin plugin, LongSupplier millis) {
        this.plugin = plugin;
        this.millis = millis;
        this.idKey = new NamespacedKey(plugin, ID_KEY);
        this.partKey = new NamespacedKey(plugin, PART_KEY);
        this.textKey = new NamespacedKey(plugin, BukkitPlatform.HOLOGRAM_KEY);
        this.headKey = new NamespacedKey(plugin, HEAD_KEY);
    }

    /** Marks an entity as this part of this turret; call it while the entity is being spawned. */
    void mark(Entity entity, UUID turret, Part part) {
        PersistentDataContainer data = entity.getPersistentDataContainer();
        data.set(idKey, PersistentDataType.STRING, turret.toString());
        data.set(partKey, PersistentDataType.STRING, part.name());
        data.set(part == Part.TEXT ? textKey : headKey, PersistentDataType.STRING, turret.toString());
    }

    /** Takes charge of a spawned entity. Whatever was held for that part is removed. */
    void track(UUID turret, BlockPos pos, Part part, Entity entity) {
        Tracked t = turrets.computeIfAbsent(turret, k -> new Tracked());
        if (pos != null) {
            t.pos = pos;
        }
        Entity before = t.parts.get(part);
        if (before != null && before != entity) {
            before.remove();
        }
        t.parts.put(part, entity);
    }

    /** The entity held for a part if it can be used now, or null. An unusable one stays held until it is removed. */
    <T extends Entity> T usable(UUID turret, Part part, Class<T> type) {
        Entity d = held(turret, part);
        return type.isInstance(d) && d.isValid() ? type.cast(d) : null;
    }

    /** The entity held for a part, usable or not, or null. */
    Entity held(UUID turret, Part part) {
        Tracked t = turrets.get(turret);
        return t == null ? null : t.parts.get(part);
    }

    /** Removes the given parts of one turret. */
    void remove(UUID turret, Part... parts) {
        Tracked t = turrets.get(turret);
        if (t == null) {
            return;
        }
        for (Part part : parts) {
            Entity d = t.parts.get(part);
            if (d != null) {
                d.remove();
                t.parts.remove(part);
            }
        }
        if (t.parts.isEmpty()) {
            turrets.remove(turret);
        }
    }

    /** Removes the given parts of every turret. */
    void removeAll(Part... parts) {
        for (UUID turret : List.copyOf(turrets.keySet())) {
            remove(turret, parts);
        }
    }

    /** The turret was taken away: removes everything held for it and every entity of it still standing around it. */
    void forget(UUID turret, BlockPos pos) {
        remove(turret, Part.values());
        sweep(turret, pos, turret, "turret removal");
    }

    /** Removes every marked entity around a turret that isn't the one held for its turret and part. */
    void reconcile(UUID turret, BlockPos pos) {
        sweep(turret, pos, null, "once-a-second check");
    }

    /** An entity came into the world (spawned, or its chunk became accessible again). */
    void added(Entity entity) {
        if (!ours(entity) || markOf(entity) == null) {
            return;
        }
        // our own spawns arrive here before they are tracked, so look one tick later
        if (arrived.isEmpty()) {
            Bukkit.getScheduler().runTaskLater(plugin, this::checkArrived, 1);
        }
        arrived.add(entity);
    }

    private void checkArrived() {
        List<Entity> now = List.copyOf(arrived);
        arrived.clear();
        List<Leftover> removed = new ArrayList<>();
        for (Entity d : now) {
            Mark mark = markOf(d);
            if (mark == null || d.isDead() || isHeld(d, mark)) {
                continue;
            }
            Location at = d.getLocation();
            Tracked t = turrets.get(mark.turret());
            BlockPos pos = t != null ? t.pos : at == null || at.getWorld() == null ? null
                    : new BlockPos(at.getWorld().getName(), at.getBlockX(), at.getBlockY(), at.getBlockZ());
            d.remove();
            removed.add(new Leftover(mark, pos));
        }
        report(removed, "add-to-world check");
    }

    private void sweep(UUID turret, BlockPos pos, UUID only, String check) {
        World w = Bukkit.getWorld(pos.world());
        if (w == null) {
            return;
        }
        Location middle = new Location(w, pos.x() + 0.5, pos.y() + BOX_MIDDLE, pos.z() + 0.5);
        List<Leftover> removed = new ArrayList<>();
        for (Entity d : w.getNearbyEntities(middle, BOX_SIDE, BOX_HALF_HEIGHT, BOX_SIDE, TurretEntities::ours)) {
            Mark mark = markOf(d);
            if (mark == null || (only != null && !only.equals(mark.turret())) || d.isDead() || isHeld(d, mark)) {
                continue;
            }
            d.remove();
            Tracked t = turrets.get(mark.turret());
            removed.add(new Leftover(mark, mark.turret().equals(turret) || t == null ? pos : t.pos));
        }
        report(removed, check);
    }

    private boolean isHeld(Entity entity, Mark mark) {
        Entity d = held(mark.turret(), mark.part());
        return d != null && (d == entity || d.getUniqueId().equals(entity.getUniqueId()));
    }

    /** The kinds of entity this class makes: cheap to tell, before the entity's data is read. */
    private static boolean ours(Entity entity) {
        return entity instanceof Display || entity instanceof Interaction;
    }

    /** The turret an entity is held for now, or null. */
    UUID turretOf(Entity entity) {
        Mark mark = ours(entity) ? markOf(entity) : null;
        return mark != null && isHeld(entity, mark) ? mark.turret() : null;
    }

    /** Which turret and part an entity was made for, or null for an entity that isn't a turret's. */
    private Mark markOf(Entity entity) {
        PersistentDataContainer data = entity.getPersistentDataContainer();
        if (data == null) {
            return null;
        }
        String id = data.get(idKey, PersistentDataType.STRING);
        Part part = null;
        if (id == null) {
            id = data.get(textKey, PersistentDataType.STRING);
            part = Part.TEXT;
        }
        if (id == null) {
            id = data.get(headKey, PersistentDataType.STRING);
            part = Part.HEAD;
        }
        if (id == null) {
            return null;
        }
        String name = data.get(partKey, PersistentDataType.STRING);
        try {
            return new Mark(UUID.fromString(id), name == null ? part : Part.valueOf(name));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** One line for each turret that had leftovers, at most one per turret per minute. */
    private void report(List<Leftover> removed, String check) {
        if (removed.isEmpty()) {
            return;
        }
        long now = millis.getAsLong();
        logged.values().removeIf(last -> now - last >= LOG_EVERY_MILLIS);
        Map<UUID, List<Leftover>> byTurret = removed.stream()
                .collect(Collectors.groupingBy(l -> l.mark().turret(), LinkedHashMap::new, Collectors.toList()));
        byTurret.forEach((turret, leftovers) -> {
            if (logged.putIfAbsent(turret, now) != null) {
                return;
            }
            Set<Part> parts = leftovers.stream().map(l -> l.mark().part()).filter(p -> p != null)
                    .collect(Collectors.toCollection(java.util.LinkedHashSet::new));
            plugin.getLogger().info("Removed " + leftovers.size() + " leftover display "
                    + (leftovers.size() == 1 ? "entity" : "entities") + " of turret " + turret.toString().substring(0, 8)
                    + " (" + parts.stream().map(p -> p.name().toLowerCase(Locale.ROOT)).collect(Collectors.joining(", "))
                    + ") at " + leftovers.getFirst().pos() + ", found by the " + check);
        });
    }
}
