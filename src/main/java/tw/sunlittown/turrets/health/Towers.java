package tw.sunlittown.turrets.health;

import org.bukkit.Location;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import tw.sunlittown.turrets.display.TurretHeads;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Visuals;
import tw.sunlittown.turrets.platform.WorldBridge;
import tw.sunlittown.turrets.store.TurretRegistry;
import tw.sunlittown.turrets.type.TurretType;
import tw.sunlittown.turrets.type.TypeRegistry;

/**
 * The upper halves of the large turrets, which have no block of their own: a box on top of the block that shots hit as
 * they would hit the block. The barrels reach out of it and don't count.
 */
public final class Towers {

    /** Where a shot met a tower: {@code along} blocks from its start, on the side with this outward normal. */
    public record Hit(Turret turret, Vector point, double along, Vector face) {
    }

    private final TurretRegistry turrets;
    private final TypeRegistry types;
    private final TurretHeads heads;
    private final WorldBridge worlds;

    public Towers(TurretRegistry turrets, TypeRegistry types, TurretHeads heads, WorldBridge worlds) {
        this.worlds = worlds;
        this.turrets = turrets;
        this.types = types;
        this.heads = heads;
    }

    /** The turret's upper half, or null for one without. */
    public BoundingBox box(Turret t) {
        TurretType type = types.get(t.typeId());
        if (!heads.isLarge(type)) {
            return null;
        }
        Visuals.HeadStyle style = heads.style(type);
        double x = t.pos().x() + 0.5, y = t.pos().y() + 1, z = t.pos().z() + 0.5, half = style.towerSide() / 2;
        return new BoundingBox(x - half, y, z - half, x + half, y + style.towerHeight(), z + half);
    }

    /**
     * The first tower on the straight segment from {@code from} along {@code way} (a unit vector), or null. One the
     * segment starts in is left out, so somebody who stands on a turret can shoot; so is one whose chunk isn't loaded.
     */
    public Hit hit(String world, Vector from, Vector way, double distance) {
        if (!(distance > 0)) {
            return null;
        }
        Vector middle = way.clone().multiply(distance / 2).add(from);
        BlockPos at = new BlockPos(world, middle.getBlockX(), middle.getBlockY(), middle.getBlockZ());
        Hit first = null;
        for (Turret t : turrets.near(at, distance / 2 + 4)) {
            BoundingBox box = box(t);
            if (box == null || box.contains(from) || !worlds.isLoaded(t.pos())) {
                continue;
            }
            RayTraceResult r = box.rayTrace(from, way, first == null ? distance : first.along());
            if (r != null) {
                first = new Hit(t, r.getHitPosition(), r.getHitPosition().distance(from),
                        r.getHitBlockFace() == null ? null : r.getHitBlockFace().getDirection());
            }
        }
        return first;
    }

    /** How far a point is from the turret: from the middle of its block or of its upper half, whichever is nearer. */
    public double distance(Turret t, double x, double y, double z) {
        Vector at = new Vector(x, y, z);
        double block = at.distance(new Vector(t.pos().x() + 0.5, t.pos().y() + 0.5, t.pos().z() + 0.5));
        BoundingBox box = box(t);
        return box == null ? block : Math.min(block, at.distance(box.getCenter()));
    }

    public double distance(Turret t, Location at) {
        return distance(t, at.getX(), at.getY(), at.getZ());
    }
}
