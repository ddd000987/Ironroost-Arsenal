package tw.sunlittown.turrets.display;

import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Visuals;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;

/** Where one turret's head was last told to point, and why. Kept in memory only. */
final class HeadPose {

    Turret turret;
    /** Spreads turrets over different ticks and different points of their sweep. */
    final int offset;
    float yaw;
    float pitch;
    /** The target the head is following, or null. */
    LivingEntity focus;
    /** The target the gun turned to, or is turning to; null once it lost it. */
    Object aimed;
    /** Something in the air that isn't a creature, which the gun follows before its target; and when it was last told so. */
    Object threat;
    Location threatAt;
    long threatSeen = Long.MIN_VALUE / 2;
    /** When the last empty case was thrown out. */
    long casedAt = Long.MIN_VALUE / 2;
    /** Which launch tubes are shown loaded; -1 for all. */
    int tubes = -1;
    /** The head's tick at which the turn to {@link #aimed} ends. */
    long arrives = Long.MIN_VALUE;
    /** True from the first sight of a target until the head has turned back. */
    boolean engaged;
    /** True while the turret is off and the head hangs down. */
    boolean resting;
    long targetSeenAt;
    /** The head's tick at which the current sweep started at the turret's facing (in the future while turning back). */
    long sweepStart;
    /** Two barrels: true when the right one fires next, and the one pushed back now. */
    boolean rightNext;
    Visuals.Barrels barrels = Visuals.Barrels.REST;
    /** A rotor: how fast it turns (degrees a tick), how far it has turned, and the tick of its last shot. */
    double spin;
    double turned;
    long firedAt = Long.MIN_VALUE / 2;

    HeadPose(Turret turret) {
        this.turret = turret;
        this.offset = Math.floorMod(Long.hashCode(turret.id().getLeastSignificantBits()), 1 << 16);
    }
}
