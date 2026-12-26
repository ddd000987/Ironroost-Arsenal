package tw.sunlittown.ironroost.gun.shoot;

import java.util.random.RandomGenerator;

/**
 * One player's recoil: every shot adds a kick, and the view eases into it and stays there. Nothing turns the view
 * back afterwards; the player pulls the aim down again.
 * <p>
 * The easing runs in steps of {@link #STEP_MILLIS} ms (WeaponMechanics' recoil clock; MIT, see NOTICE). The view is
 * turned on the main thread, once a server tick (50 ms): {@link #advance} runs the 2 or 3 steps that fall in that tick
 * ({@link #stepsInTick}) and adds their turns up.
 */
public final class RecoilController {

    /** WeaponMechanics' {@code Recoil_Millis_Between_Rotations} default. */
    public static final int STEP_MILLIS = 20;

    /** Turns smaller than this (degrees) aren't sent; WeaponMechanics skips the same. */
    public static final float EPSILON = 0.01f;

    /** A kick with less than this left (degrees) is finished in one step. */
    private static final float REST = 0.05f;

    private float smoothing = 1;
    /** The part of the kicks the view hasn't turned yet, in degrees. */
    private float leftX;
    private float leftY;

    /** The steps of the {@code tick}-th server tick: 2 or 3, so that every 50 ms hold 2.5 steps of 20 ms. */
    public static int stepsInTick(long tick) {
        return (int) (Math.floorDiv(tick * 50, STEP_MILLIS) - Math.floorDiv((tick - 1) * 50, STEP_MILLIS));
    }

    /** A shot: the kick of {@code spec} is added to what is still to be turned. */
    public void shot(RecoilSpec spec, RandomGenerator random) {
        if (spec.none()) {
            return;
        }
        float[] rolled = roll(spec, random);
        add(rolled[0], rolled[1], spec.smoothing());
    }

    /** Adds an already-rolled kick {yaw right, pitch up} in degrees to server-side easing state. */
    public void add(float yaw, float pitchUp, float smoothing) {
        this.smoothing = smoothing;
        this.leftX += yaw;
        this.leftY += pitchUp;
    }

    /** Rolls one shot's kick {yaw right, pitch up} in degrees without mutating server-side easing state. */
    public static float[] roll(RecoilSpec spec, RandomGenerator random) {
        if (spec == null || spec.none()) {
            return new float[] {0f, 0f};
        }
        return new float[] {
                variance(spec.meanX(), spec.varianceX(), random),
                variance(spec.meanY(), spec.varianceY(), random)
        };
    }

    /** {@code RandomUtil.variance}: the mean plus or minus up to the variance. */
    static float variance(float mean, float variance, RandomGenerator random) {
        return variance <= 0 ? mean : mean + (float) random.nextDouble(-variance, variance);
    }

    /**
     * Runs {@code steps} steps and returns the view turn they add up to: {yaw to the right, pitch upwards}, in degrees.
     */
    public float[] advance(int steps) {
        float yaw = 0;
        float pitch = 0;
        for (int i = 0; i < steps && !settled(); i++) {
            boolean last = Math.abs(leftX) < REST && Math.abs(leftY) < REST;
            float x = last ? leftX : leftX * smoothing;
            float y = last ? leftY : leftY * smoothing;
            leftX -= x;
            leftY -= y;
            yaw += x;
            pitch += y;
        }
        return new float[] {yaw, pitch};
    }

    /** True when the view has turned by every kick in full. */
    public boolean settled() {
        return leftX == 0 && leftY == 0;
    }

    /** Forgets the kicks still to be turned (another gun in hand starts from zero). */
    public void reset() {
        leftX = leftY = 0;
    }
}
