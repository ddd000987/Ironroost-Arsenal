package tw.sunlittown.ironroost.gun;

import java.util.List;

/**
 * An injection's {@code injection:} section (G07): using it (one item of the stack, like a grenade:
 * {@code shoot.consume-item: true}) heals the player who uses it and gives them effects, instead of firing anything. It
 * goes through the same use path as a gun: the rate of {@code shoot.delay-between-shots}, {@code GunShootEvent} before
 * anything is used up, the item taken before anything is given.
 *
 * @param enabled false = no injection (the section is missing)
 * @param heal    health points healed at once (2 = one heart), never above the player's maximum
 * @param effects effects given to the player
 * @param onlyWhenHurt true = it can't be used at full health (nothing is used up then)
 */
public record InjectionSpec(boolean enabled, double heal, List<EffectSpec> effects, boolean onlyWhenHurt) {

    public static final InjectionSpec NONE = new InjectionSpec(false, 0, List.of(), false);

    public InjectionSpec {
        effects = List.copyOf(effects);
    }

    public static final GunPart<InjectionSpec> PART = new GunPart<>() {
        public Class<InjectionSpec> type() {
            return InjectionSpec.class;
        }

        public InjectionSpec read(GunReader in) {
            if (!in.has("injection")) {
                return NONE;
            }
            boolean enabled = in.bool("injection.enabled", true);
            if (enabled && !in.bool("shoot.consume-item", false)) {
                in.warn("injection", "shoot.consume-item: false",
                        "an injection is used up when used: set shoot.consume-item: true (otherwise it heals for free)");
                enabled = false;
            }
            return new InjectionSpec(enabled, in.number("injection.heal", 0, 0, 1000),
                    EffectSpec.read(in, "injection.effects"), in.bool("injection.only-when-hurt", false));
        }
    };

    /** The injection section of a gun, or {@link #NONE}. */
    public static InjectionSpec of(GunType type) {
        InjectionSpec s = type == null ? null : type.part(InjectionSpec.class);
        return s == null || !s.enabled() ? NONE : s;
    }
}
