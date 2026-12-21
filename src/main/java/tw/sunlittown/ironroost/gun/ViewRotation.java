package tw.sunlittown.ironroost.gun;

import io.papermc.paper.math.Angle;
import org.bukkit.entity.Player;

/**
 * Turns a player's view by a relative amount, for recoil (plan risk R1).
 * <p>
 * WeaponMechanics (MIT, see NOTICE) does this with an NMS position packet that carries relative rotation flags
 * ({@code IWeaponCompatibility#modifyCameraRotation}). Paper 26.4 offers the same client-side relative rotation as
 * {@link Player#setRotation(Angle, Angle)} with {@link Angle#relative(float)} angles: the client adds the amount to
 * its own view, so it does not jitter while the player is moving the mouse. No NMS and no packet library is needed.
 * <p>
 * Sign: WeaponMechanics' recoil pitch is positive <em>upwards</em> (its NMS code negates it before sending), while
 * Minecraft's pitch is positive downwards. {@link #turn} takes WeaponMechanics' convention so the recoil maths can
 * be ported as they are.
 */
public final class ViewRotation {

    /** WeaponMechanics' RecoilController skips deltas closer to zero than this (in degrees). */
    public static final float EPSILON = 0.01f;

    private ViewRotation() {
    }

    /**
     * Turns the view of {@code player} by {@code yaw} degrees to the right and {@code pitchUp} degrees upwards.
     *
     * @return false when both amounts are too small to send (nothing is sent)
     */
    public static boolean turn(Player player, float yaw, float pitchUp) {
        if (Math.abs(yaw) < EPSILON && Math.abs(pitchUp) < EPSILON) {
            return false;
        }
        player.setRotation(Angle.relative(yaw), Angle.relative(-pitchUp));
        return true;
    }
}
