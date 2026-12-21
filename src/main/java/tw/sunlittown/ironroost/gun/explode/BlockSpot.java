package tw.sunlittown.ironroost.gun.explode;

/** One block position in an explosion's world. */
public record BlockSpot(int x, int y, int z) {

    /** The square of the distance from this block's corner to a point, as WeaponMechanics measures it. */
    public double distanceSquared(double px, double py, double pz) {
        double dx = x - px, dy = y - py, dz = z - pz;
        return dx * dx + dy * dy + dz * dz;
    }
}
