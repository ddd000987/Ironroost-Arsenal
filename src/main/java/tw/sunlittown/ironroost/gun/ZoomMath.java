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
 *       caps {@code m} at {@link #MIN_ATTRIBUTE_MODIFIER}, which allows at most {@link #maxAttributeZoom()} (about 1.8x).
 *       The 2x limit holds because the attribute can't go below 0, so it only applies while the abilities walk speed
 *       stays at its normal 0.1.</li>
 *   <li><b>Walk speed plus attribute</b> (Paper API only, found in the G00 review, <em>not tested on a client</em>):
 *       {@code Player#setWalkSpeed} sets the abilities walk speed and the attribute's base value together, and accepts
 *       -1 to 1 (abilities -0.5 to 0.5). Setting it to {@link #walkSpeedForLevel(double)}, which is the packet walk
 *       speed in Bukkit's scale, and adding an {@code ADD_NUMBER} attribute modifier
 *       {@link #walkSpeedAttributeOffset(double)} to put the real speed back to normal gives the same view as the
 *       packet, with no slowdown. Bukkit's range only reaches levels 1 to 5/3 and 2.5 to 10
 *       ({@link #reachableWithWalkSpeed(double)}). The walk speed is saved with the player, so a crash while
 *       zoomed would leave it changed until the plugin resets it; G04 decides whether to offer this.</li>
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

    /** The largest abilities walk speed Bukkit's {@code setWalkSpeed} allows (it takes -1 to 1 and halves it). */
    public static final double MAX_ABILITIES_WALK_SPEED = 0.5;

    /**
     * Whether zoom level {@code level} can be reached with {@code Player#setWalkSpeed} (walk speed plus attribute
     * way): the packet walk speed must be finite and within -0.5 to 0.5.
     */
    public static boolean reachableWithWalkSpeed(double level) {
        double w = packetWalkSpeed(level);
        return Double.isFinite(w) && Math.abs(w) <= MAX_ABILITIES_WALK_SPEED + 1e-9;
    }

    /** The value to pass to {@code Player#setWalkSpeed} for zoom level {@code level} (Bukkit's scale, twice the packet's). */
    public static float walkSpeedForLevel(double level) {
        if (!reachableWithWalkSpeed(level)) {
            throw new IllegalArgumentException("zoom level " + level + " can't be reached with setWalkSpeed");
        }
        return (float) (2.0 * packetWalkSpeed(level));
    }

    /**
     * The {@code ADD_NUMBER} movement speed modifier that puts the real speed back to normal (0.1) after
     * {@code setWalkSpeed(walkSpeedForLevel(level))} moved the attribute's base value to the abilities walk speed.
     */
    public static double walkSpeedAttributeOffset(double level) {
        return BASE_WALK_SPEED - walkSpeedForLevel(level) / 2.0;
    }

    /**
     * The abilities walk speed that gives zoom level {@code level} while the player's real movement speed (the attribute's
     * value) is {@code speed}: the client's multiplier {@code (speed / walk + 1) / 2} must be {@code 1/level}, so
     * {@code walk = speed / (2/level - 1)}. Infinite at level 2. With {@code speed} = 0.1 it is
     * {@link #packetWalkSpeed(double)}.
     */
    public static double abilitiesWalkSpeedFor(double level, double speed) {
        check(level);
        return speed / (2.0 / level - 1.0);
    }

    /**
     * The nearest zoom level to {@code level} that the walk speed way can give while the player's real movement speed is
     * {@code speed}: Bukkit's walk speed is -1 to 1 (abilities -0.5 to 0.5), which allows levels 1 to {@code 2/(1+2s)}
     * and {@code 2/(1-2s)} to 10. A level in between goes to the nearer end; none at all for a speed of 0.5 or more
     * above level 1 (then 1, no zoom, is returned). For the normal speed 0.1 the ends are 5/3 and 2.5.
     */
    public static double walkSpeedLevel(double level, double speed) {
        check(level);
        if (!(speed > 0)) {
            return MIN_LEVEL;
        }
        double low = Math.min(MAX_LEVEL, 2.0 / (1.0 + 2.0 * speed));
        double high = 2.0 * speed < 1.0 ? 2.0 / (1.0 - 2.0 * speed) : Double.POSITIVE_INFINITY;
        if (level <= low + 1e-9 || (level >= high - 1e-9 && high <= MAX_LEVEL)) {
            return level;
        }
        if (high > MAX_LEVEL) {
            return Math.max(MIN_LEVEL, low);
        }
        return level - low <= high - level ? low : high;
    }
}
