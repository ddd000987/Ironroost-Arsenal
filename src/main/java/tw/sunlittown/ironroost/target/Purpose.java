package tw.sunlittown.ironroost.target;

/**
 * Why a unit looks at a candidate (plan section 3.2). Rules about whom a unit may hurt only apply to the purposes
 * that hurt; healing, shields and teleports have rules of their own and never count the owner as an enemy.
 */
public enum Purpose {
    /** Hurt an enemy. */
    DAMAGE,
    /** Follow an enemy to attack it (drones). The same rules as {@link #DAMAGE}. */
    PURSUIT,
    /** Heal a friend. */
    HEAL,
    /** Protect someone with a shield (drones). */
    SHIELD,
    /** Move someone (drones). */
    TELEPORT;

    /** True for the purposes that hurt the candidate. */
    public boolean hurts() {
        return this == DAMAGE || this == PURSUIT;
    }
}
