package tw.sunlittown.ironroost.gun.shoot;

import tw.sunlittown.ironroost.gun.GunPart;
import tw.sunlittown.ironroost.gun.GunReader;

/**
 * The {@code shoot.recoil:} section (G04): how a shot kicks the view, WeaponMechanics' {@code RecoilProfile} (MIT, see
 * NOTICE) with its keys and defaults. Each shot adds {@code mean ± variance} degrees (x = yaw to the right, y = pitch
 * upwards) to a target; every step the target fades by {@code damping}, the view follows it by {@code smoothing}, and
 * {@code damping-recovery} pulls the view back towards {@code 1 - recovery-percentage} of the last kick. The view
 * turns by the change times {@code speed}. A gun without the section has no recoil.
 *
 * @param maxAccumulation the most the target may build up to (degrees, before {@code speed})
 */
public record RecoilSpec(float meanX, float meanY, float varianceX, float varianceY, float speed, float damping,
                         float dampingRecovery, float smoothing, float maxAccumulation, float recoveryPercentage) {

    /** No recoil. */
    public static final RecoilSpec NONE = new RecoilSpec(0, 0, 0, 0, 1, 0, 0, 0.5f, 360, 0.5f);

    /** True if a shot never turns the view. */
    public boolean none() {
        return meanX == 0 && meanY == 0 && varianceX == 0 && varianceY == 0;
    }

    public static final GunPart<RecoilSpec> PART = new GunPart<>() {
        public Class<RecoilSpec> type() {
            return RecoilSpec.class;
        }

        public RecoilSpec read(GunReader in) {
            String p = "shoot.recoil";
            if (!in.has(p)) {
                return NONE;
            }
            RecoilSpec d = NONE;
            return new RecoilSpec(
                    (float) in.number(p + ".mean-x", d.meanX, -90, 90),
                    (float) in.number(p + ".mean-y", d.meanY, -90, 90),
                    (float) in.number(p + ".variance-x", d.varianceX, 0, 90),
                    (float) in.number(p + ".variance-y", d.varianceY, 0, 90),
                    (float) in.number(p + ".speed", d.speed, 0, 100),
                    (float) in.number(p + ".damping", d.damping, 0, 1),
                    (float) in.number(p + ".damping-recovery", d.dampingRecovery, 0, 1),
                    (float) in.number(p + ".smoothing", d.smoothing, 0, 1),
                    (float) in.number(p + ".max-accumulation", d.maxAccumulation, 0, 360),
                    (float) in.number(p + ".recovery-percentage", d.recoveryPercentage, 0, 1));
        }
    };
}
