package tw.sunlittown.ironroost.gun.shoot;

import tw.sunlittown.ironroost.gun.GunPart;
import tw.sunlittown.ironroost.gun.GunReader;

/**
 * The {@code shoot.recoil:} section (G04): how a shot kicks the view. Each shot turns it by {@code mean ± variance}
 * degrees (x = yaw to the right, y = pitch upwards) and it stays there: the view never sinks back by itself. A gun
 * without the section has no recoil.
 *
 * @param smoothing the share of the kick still left that the view turns by every 20 ms (1 = all at once)
 */
public record RecoilSpec(float meanX, float meanY, float varianceX, float varianceY, float smoothing) {

    /** The smallest {@code smoothing}: with 0 the view would never turn. */
    private static final double SLOWEST = 0.05;

    /** No recoil. */
    public static final RecoilSpec NONE = new RecoilSpec(0, 0, 0, 0, 0.5f);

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
                    (float) in.number(p + ".smoothing", d.smoothing, SLOWEST, 1));
        }
    };
}
