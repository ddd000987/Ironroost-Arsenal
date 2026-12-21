package tw.sunlittown.ironroost.gun.shoot;

import java.util.random.RandomGenerator;

/**
 * One player's recoil (G04), rewritten from WeaponMechanics' {@code RecoilController} (MIT, see NOTICE): the same
 * model, numbers and step, without its scheduler, events or NMS.
 * <p>
 * WeaponMechanics runs one step every {@link #STEP_MILLIS} ms on its own thread and turns the view after each step.
 * Ironroost turns the view on the main thread, once a server tick (50 ms): {@link #advance} runs the 2 or 3 steps that
 * fall in that tick ({@link #stepsInTick}) and adds their turns up, so the kick builds up and fades as fast as in
 * WeaponMechanics, only sent 20 times a second instead of 50.
 */
public final class RecoilController {

    /** WeaponMechanics' {@code Recoil_Millis_Between_Rotations} default. */
    public static final int STEP_MILLIS = 20;

    /** Turns smaller than this (degrees) aren't sent; WeaponMechanics skips the same. */
    public static final float EPSILON = 0.01f;

    private float damping;
    private float smoothing;
    private float dampingRecovery;
    private float speed = 1;
    private float recoveryPercentage = 1;

    private float currentX;
    private float currentY;
    private float targetX;
    private float targetY;
    private float residualX;
    private float residualY;
    private float lastChange;

    /** The steps of the {@code tick}-th server tick: 2 or 3, so that every 50 ms hold 2.5 steps of 20 ms. */
    public static int stepsInTick(long tick) {
        return (int) (Math.floorDiv(tick * 50, STEP_MILLIS) - Math.floorDiv((tick - 1) * 50, STEP_MILLIS));
    }

    /** A shot: the kick of {@code spec} is added to the target ({@code onShotFired}). */
    public void shot(RecoilSpec spec, RandomGenerator random) {
        if (spec.none()) {
            return;
        }
        damping = spec.damping();
        smoothing = spec.smoothing();
        dampingRecovery = spec.dampingRecovery();
        speed = spec.speed();
        recoveryPercentage = spec.recoveryPercentage();
        targetX += variance(spec.meanX(), spec.varianceX(), random);
        targetY += variance(spec.meanY(), spec.varianceY(), random);
        float length = (float) Math.sqrt(targetX * targetX + targetY * targetY);
        if (length > spec.maxAccumulation()) {
            float scale = length == 0 ? 0 : spec.maxAccumulation() / length;
            targetX *= scale;
            targetY *= scale;
        }
        residualX = targetX;
        residualY = targetY;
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
        for (int i = 0; i < steps; i++) {
            float oldX = currentX;
            float oldY = currentY;
            targetX *= 1.0f - damping;
            targetY *= 1.0f - damping;
            currentX = lerp(currentX, targetX, smoothing);
            currentY = lerp(currentY, targetY, smoothing);
            if (Math.abs(dampingRecovery) >= 1e-6f) {
                currentX = moveTowards(currentX, residualX * (1f - recoveryPercentage), dampingRecovery);
                currentY = moveTowards(currentY, residualY * (1f - recoveryPercentage), dampingRecovery);
            }
            yaw += (currentX - oldX) * speed;
            pitch += (currentY - oldY) * speed;
            lastChange = Math.abs(currentX - oldX) + Math.abs(currentY - oldY);
        }
        return new float[] {yaw, pitch};
    }

    /**
     * True when steps no longer move the view: the target has faded and the last step changed nothing worth sending
     * (the view may rest a little off its start, as {@code recovery-percentage} leaves it in WeaponMechanics).
     */
    public boolean settled() {
        return Math.abs(targetX) < 1e-3f && Math.abs(targetY) < 1e-3f && lastChange < 1e-4f;
    }

    /** Forgets everything built up ({@code hardReset}: another gun in hand starts from zero). */
    public void reset() {
        currentX = currentY = targetX = targetY = residualX = residualY = lastChange = 0;
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * Math.max(0f, Math.min(1f, t));
    }

    private static float moveTowards(float current, float target, float maxDelta) {
        if (maxDelta <= 0) {
            return current;
        }
        return Math.abs(target - current) <= maxDelta ? target : current + Math.signum(target - current) * maxDelta;
    }
}
