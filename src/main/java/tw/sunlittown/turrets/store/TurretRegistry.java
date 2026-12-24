package tw.sunlittown.turrets.store;

import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Every placed turret, findable by block or by id. Main thread only. */
public final class TurretRegistry {

    private final Map<BlockPos, Turret> byPos = new LinkedHashMap<>();
    private final Map<UUID, Turret> byId = new LinkedHashMap<>();
    private final Map<ChunkKey, List<Turret>> byChunk = new java.util.HashMap<>();

    private record ChunkKey(String world, int x, int z) {
        static ChunkKey of(BlockPos p) {
            return new ChunkKey(p.world(), p.chunkX(), p.chunkZ());
        }
    }
    private boolean dirty;

    public void add(Turret t) {
        Turret old = byPos.put(t.pos(), t);
        if (old != null) {
            byId.remove(old.id());
            unindex(old);
        }
        byId.put(t.id(), t);
        byChunk.computeIfAbsent(ChunkKey.of(t.pos()), k -> new ArrayList<>()).add(t);
        dirty = true;
    }

    public Turret remove(Turret t) {
        Turret removed = byId.remove(t.id());
        if (removed != null) {
            byPos.remove(removed.pos());
            unindex(removed);
            dirty = true;
        }
        return removed;
    }

    private void unindex(Turret t) {
        ChunkKey k = ChunkKey.of(t.pos());
        List<Turret> list = byChunk.get(k);
        if (list != null) {
            list.removeIf(x -> x.id().equals(t.id()));
            if (list.isEmpty()) {
                byChunk.remove(k);
            }
        }
    }

    /** Turrets in the same chunk as the block. */
    public List<Turret> inChunk(BlockPos pos) {
        return List.copyOf(byChunk.getOrDefault(ChunkKey.of(pos), List.of()));
    }

    /**
     * Turrets within a box of {@code radius} blocks around the block, in every direction (a quick search by
     * chunk; callers check the exact distance they need).
     */
    public List<Turret> near(BlockPos pos, double radius) {
        int r = (int) Math.ceil(Math.max(0, radius));
        List<Turret> out = new ArrayList<>();
        for (int cx = (pos.x() - r) >> 4; cx <= (pos.x() + r) >> 4; cx++) {
            for (int cz = (pos.z() - r) >> 4; cz <= (pos.z() + r) >> 4; cz++) {
                for (Turret t : byChunk.getOrDefault(new ChunkKey(pos.world(), cx, cz), List.of())) {
                    BlockPos q = t.pos();
                    if (Math.abs(q.x() - pos.x()) <= r && Math.abs(q.y() - pos.y()) <= r && Math.abs(q.z() - pos.z()) <= r) {
                        out.add(t);
                    }
                }
            }
        }
        return out;
    }

    public Turret at(BlockPos pos) {
        return byPos.get(pos);
    }

    public Turret byId(UUID id) {
        return byId.get(id);
    }

    /** Finds by full id or by the first characters of the id (as shown in /ars turret list). */
    public List<Turret> byIdPrefix(String prefix) {
        String p = prefix.toLowerCase(java.util.Locale.ROOT);
        List<Turret> out = new ArrayList<>();
        for (Turret t : byId.values()) {
            if (t.id().toString().startsWith(p)) {
                out.add(t);
            }
        }
        return out;
    }

    public List<Turret> ownedBy(UUID owner) {
        List<Turret> out = new ArrayList<>();
        for (Turret t : byId.values()) {
            if (t.owner().equals(owner)) {
                out.add(t);
            }
        }
        return out;
    }

    public Collection<Turret> all() {
        return Collections.unmodifiableCollection(byId.values());
    }

    public int size() {
        return byId.size();
    }

    public void clear() {
        byPos.clear();
        byId.clear();
        byChunk.clear();
    }

    /** Marks that a turret's saved values changed (settings, owner name, level…). */
    public void markDirty() {
        dirty = true;
    }

    public boolean isDirty() {
        return dirty;
    }

    public void clearDirty() {
        dirty = false;
    }
}
