package tw.sunlittown.turrets.model;

/** A block position in a world, by world name. Used as the turret's key. */
public record BlockPos(String world, int x, int y, int z) {

    public int chunkX() {
        return x >> 4;
    }

    public int chunkZ() {
        return z >> 4;
    }

    public double distanceSquared(BlockPos other) {
        if (!world.equals(other.world)) {
            return Double.POSITIVE_INFINITY;
        }
        double dx = x - other.x, dy = y - other.y, dz = z - other.z;
        return dx * dx + dy * dy + dz * dz;
    }

    @Override
    public String toString() {
        return world + " " + x + " " + y + " " + z;
    }
}
