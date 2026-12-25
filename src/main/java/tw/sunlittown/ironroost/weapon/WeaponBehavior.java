package tw.sunlittown.ironroost.weapon;

import tw.sunlittown.ironroost.core.UnitKind;

import java.util.Set;

/**
 * What a weapon does when it fires: hit at once, lob a shell, heal friends… A weapon file picks one with
 * {@code behavior: <id>}. The turret attacks ({@code tw.sunlittown.turrets.combat.AttackBehavior})
 * and the drone weapons ({@code tw.sunlittown.ironroost.drone.weapon}) are built on it.
 */
public interface WeaponBehavior {

    /** The id a weapon file names, lowercase. */
    String id();

    /**
     * The kinds of unit that can carry a weapon with this behavior. A unit type whose weapon's behavior doesn't
     * support its kind is refused when the files are read, not when it first fires.
     */
    Set<UnitKind> kinds();
}
