package tw.sunlittown.ironroost.gun;

import java.util.ArrayList;
import java.util.List;

/**
 * The {@code shoot:} section of a gun file. G01 reads the fire modes and when shooting is denied; G02 adds the rate of
 * fire, projectiles and spread, G04 the recoil (each in this record and its {@link #read}). The keys
 * ({@code shoot.trigger}, {@code shoot.mode-trigger}) are in {@link GunKeys}.
 *
 * @param mode the mode a new gun starts in
 * @param modes the modes the mode key cycles through, in order (always contains {@code mode})
 * @param fire the rate of fire, bullets and spread (G02)
 */
public record ShootSpec(FireMode mode, List<FireMode> modes, Circumstances circumstances,
                        tw.sunlittown.ironroost.gun.shoot.FireSpec fire) {

    public ShootSpec {
        modes = List.copyOf(modes);
        if (!modes.contains(mode)) {
            throw new IllegalArgumentException(mode + " not in " + modes);
        }
        java.util.Objects.requireNonNull(fire, "fire");
    }

    /** Fire modes with the default rate of fire and bullets. */
    public ShootSpec(FireMode mode, List<FireMode> modes, Circumstances circumstances) {
        this(mode, modes, circumstances, tw.sunlittown.ironroost.gun.shoot.FireSpec.DEFAULTS);
    }

    /** The mode after {@code current} in {@link #modes} (the first again after the last; the start mode if unknown). */
    public FireMode next(FireMode current) {
        int i = modes.indexOf(current);
        return i < 0 ? mode : modes.get((i + 1) % modes.size());
    }

    static ShootSpec read(GunReader in) {
        List<FireMode> modes = new ArrayList<>();
        for (String s : in.strings("shoot.modes")) {
            FireMode m = FireMode.parse(s);
            if (m == null) {
                in.warn("shoot.modes", s, "is not a fire mode (semi, burst, auto); skipped");
            } else if (!modes.contains(m)) {
                modes.add(m);
            }
        }
        FireMode mode = null;
        if (in.has("shoot.mode")) {
            String text = in.string("shoot.mode", "semi");
            mode = FireMode.parse(text);
            if (mode == null) {
                in.warn("shoot.mode", text, "is not a fire mode (semi, burst, auto); using "
                        + (modes.isEmpty() ? "semi" : modes.getFirst().key()));
            }
        }
        if (mode == null) {
            mode = modes.isEmpty() ? FireMode.SEMI : modes.getFirst();
        }
        if (modes.isEmpty()) {
            modes.add(mode);
        } else if (!modes.contains(mode)) {
            in.warn("shoot.mode", mode.key(), "is not in shoot.modes; starting in " + modes.getFirst().key());
            mode = modes.getFirst();
        }
        return new ShootSpec(mode, modes, in.circumstances("shoot"), tw.sunlittown.ironroost.gun.shoot.FireSpec.read(in));
    }
}
