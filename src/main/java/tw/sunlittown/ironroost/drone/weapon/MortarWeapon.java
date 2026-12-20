package tw.sunlittown.ironroost.drone.weapon;

import org.bukkit.Location;

/**
 * The mortar drone ({@code mortar}): a shell flies in the original's high arc to where its target stood when it was
 * fired, taking {@code arc-ticks} ticks (the original's speed 0.5 = 50 ticks), and explodes there, or earlier on
 * whatever it meets on the way. The arc rises to the distance divided by {@code arc-height-divisor}. Everyone the blast
 * may hurt takes their own damage roll; players really hit may be shell-shocked ({@code on-hit}).
 *
 * <p>Its behaviour is rewritten from the mortar drone of MathiasMC's BattleDrones (GPL-3.0); no file was copied whole.
 */
public final class MortarWeapon extends MissileWeapon {

    public static final String ID = "mortar";

    @Override
    public String id() {
        return ID;
    }

    @Override
    Location next(Flight f) {
        int flight = Math.max(1, (int) f.shot.number(ID, "arc-ticks", 50));
        if (f.tick > flight) {
            return null; // landed
        }
        return Ballistics.arc(f.start, f.feet, f.tick, flight, f.shot.number(ID, "arc-height-divisor", 1.1));
    }
}
