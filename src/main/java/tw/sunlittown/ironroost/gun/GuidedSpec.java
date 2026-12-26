package tw.sunlittown.ironroost.gun;

import tw.sunlittown.ironroost.gun.explode.Guidance;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The {@code guided:} section of a gun file: a launcher that has to lock onto something before it fires ({@link GunLocks}),
 * and how its missile then flies there. A gun without the section has none.
 *
 * @param lockTicks  how long the shoot key must be held on the target
 * @param range      how far away the target may be (blocks), {@code minRange}: and how near
 * @param angle      how far beside the target the player may look (radians)
 * @param graceTicks how long they may look elsewhere, or something may be in between, before the lock is lost
 * @param warn       a player who is locked onto hears it
 * @param sounds     the vanilla sounds of {@link #EFFECTS}
 */
public record GuidedSpec(int lockTicks, double range, double minRange, double angle, int graceTicks, boolean warn,
                         Guidance.Rules flight, Map<String, List<ShotEffects.Sound>> sounds) {

    private static final GuidedSpec NONE = new GuidedSpec(0, 0, 0, 0, 0, false, null, Map.of());

    /** What only such a gun has sounds for. */
    public static final List<String> EFFECTS = List.of("ignite", "lock-tick", "locked", "lock-lost", "switch-mode", "lock-warning");

    public static final GunPart<GuidedSpec> PART = new GunPart<>() {
        public Class<GuidedSpec> type() {
            return GuidedSpec.class;
        }

        public GuidedSpec read(GunReader in) {
            if (!in.has("guided")) {
                return NONE;
            }
            Map<String, List<ShotEffects.Sound>> sounds = new HashMap<>();
            for (String effect : EFFECTS) {
                sounds.put(effect, ShotEffects.sounds(in, "effects." + effect + ".sounds"));
            }
            return new GuidedSpec(in.integer("guided.lock-ticks", 40, 1, 1200), in.number("guided.range", 96, 1, 256),
                    in.number("guided.min-range", 10, 0, 256), Math.toRadians(in.number("guided.angle", 5, 0.5, 45)),
                    in.integer("guided.grace-ticks", 10, 0, 200), in.bool("guided.warn-target", true),
                    new Guidance.Rules(in.number("guided.eject-speed", 12, 1, 60) / 20, in.integer("guided.eject-ticks", 8, 1, 100),
                            in.number("guided.acceleration", 5, 0.1, 100) / 20,
                            Math.toRadians(in.number("guided.turn-degrees", 20, 1, 180)), in.number("guided.top-height", 30, 1, 200),
                            in.number("guided.direct-arc", 0.07, 0, 0.5)),
                    Map.copyOf(sounds));
        }
    };

    /** The gun's guided part, or null if it isn't such a launcher. */
    public static GuidedSpec of(GunType type) {
        GuidedSpec s = type.part(GuidedSpec.class);
        return s == null || s == NONE ? null : s;
    }
}
