package tw.sunlittown.ironroost.target;

/** When a turret's or drone's gun counts as pointing at its target, so that it may fire. */
public final class Gunsight {

    /** A gun this close to a new target points at it (degrees); otherwise it has to turn there first. */
    static final double AIMED_DEGREES = 10;
    /** A gun that follows its target may be this far behind it, so a fast one can't keep it from firing. */
    static final double LOST_DEGREES = 45;

    private Gunsight() {
    }

    /** Whether a gun this far off its target points at it; {@code following}: it already did. */
    public static boolean on(double degreesOff, boolean following) {
        return degreesOff <= (following ? LOST_DEGREES : AIMED_DEGREES);
    }

    /** The angle between two directions, in degrees. */
    public static double apart(double yaw, double pitch, double otherYaw, double otherPitch) {
        double p = Math.toRadians(pitch), q = Math.toRadians(otherPitch);
        double cos = Math.sin(p) * Math.sin(q) + Math.cos(p) * Math.cos(q) * Math.cos(Math.toRadians(yaw - otherYaw));
        return Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, cos))));
    }
}
