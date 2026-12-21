package tw.sunlittown.ironroost.gun;

/**
 * Zoom levels and the field of view they give (plan risk R2).
 * <p>
 * A zoom level {@code L} (1 to 10, as in WeaponMechanics) means the view becomes {@code L} times narrower: the client's
 * field-of-view multiplier should be {@code 1/L}. The client works that multiplier out from the movement speed
 * attribute and the "walk speed" in the player-abilities packet: {@code (speedAttribute / abilitiesWalkSpeed + 1) / 2}
 * (before the player's own "FOV effects" setting scales it). There are two ways to steer it:
 * <ul>
 *   <li><b>Abilities packet</b> (needs PacketEvents): send a made-up walk speed, {@link #packetWalkSpeed(double)}.
 *       This only changes the view; the player keeps their speed. The formula is WeaponMechanics'
 *       ({@code OutAbilitiesListener#getScope}, MIT, see NOTICE).</li>
 *   <li><b>Movement speed attribute</b> (Paper API only): add a {@code MULTIPLY_SCALAR_1} modifier {@code m}. The
 *       multiplier becomes {@code 1 + m/2}, and the player moves {@code 1 + m} times as fast. So the view can never get
 *       more than 2x narrower, and getting close to that nearly stops the player. {@link #attributeModifier(double)}
 *       caps {@code m} at {@link #MIN_ATTRIBUTE_MODIFIER}, which allows at most {@link #maxAttributeZoom()} (about 1.8x).</li>
 * </ul>
 */
public final class ZoomMath {

    /** WeaponMechanics allows zoom levels from 1 to 10. */
    public static final double MIN_LEVEL = 1.0;
    public static final double MAX_LEVEL = 10.0;

    /** The base walk speed in the abilities packet (Bukkit's walk speed 0.2 is sent halved). */
    public static final double BASE_WALK_SPEED = 0.1;

    /** The strongest slowdown the attribute zoom uses: the player keeps 10% of their speed. */
    public static final double MIN_ATTRIBUTE_MODIFIER = -0.9;

    private ZoomMath() {
    }

    static void check(double level) {
        if (!(level >= MIN_LEVEL && level <= MAX_LEVEL)) {
            throw new IllegalArgumentException("zoom level must be between 1 and 10, was " + level);
        }
    }

    /**
     * The walk speed to put in the abilities packet for zoom level {@code level}: {@code 1 / (20/level - 10)}.
     * Level 2 gives positive infinity, which the client understands (its multiplier becomes 0.5).
     */
    public static float packetWalkSpeed(double level) {
        check(level);
        return (float) (1.0 / (20.0 / level - 10.0));
    }

    /** The field-of-view multiplier the client computes from a movement speed and an abilities walk speed. */
    public static double clientMultiplier(double speedAttribute, double abilitiesWalkSpeed) {
        if (abilitiesWalkSpeed == 0) {
            return 1.0; // the client skips the speed term when the walk speed is 0
        }
        return (speedAttribute / abilitiesWalkSpeed + 1.0) / 2.0;
    }

    /** The {@code MULTIPLY_SCALAR_1} movement speed modifier for zoom level {@code level}, capped at {@link #MIN_ATTRIBUTE_MODIFIER}. */
    public static double attributeModifier(double level) {
        check(level);
        return Math.max(MIN_ATTRIBUTE_MODIFIER, 2.0 / level - 2.0);
    }

    /** How much narrower the view really gets with the attribute zoom for {@code level} (after the cap). */
    public static double attributeZoom(double level) {
        return 1.0 / clientMultiplier(BASE_WALK_SPEED * (1.0 + attributeModifier(level)), BASE_WALK_SPEED);
    }

    /** The strongest zoom the attribute way can give: {@code 2 / (2 + MIN_ATTRIBUTE_MODIFIER)}. */
    public static double maxAttributeZoom() {
        return 2.0 / (2.0 + MIN_ATTRIBUTE_MODIFIER);
    }
}
