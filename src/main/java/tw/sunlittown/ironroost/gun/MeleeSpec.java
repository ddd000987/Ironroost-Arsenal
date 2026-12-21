package tw.sunlittown.ironroost.gun;

/**
 * A melee weapon's {@code melee:} section (G07; WeaponMechanics' {@code Melee}, MIT, see NOTICE): its use key hits what
 * is right in front of the player instead of firing, through the same use path as a gun (the rate of
 * {@code shoot.delay-between-shots}, {@code GunShootEvent}, wear) and the same hit path as a bullet (protection,
 * hit zones, damage in the player's name). It needs no rounds: the magazine is never used.
 *
 * @param enabled  false = no melee (the section is missing)
 * @param range    blocks it reaches from the eyes
 * @param backstab damage multiplier when the target faces away from the attacker (1 = none)
 */
public record MeleeSpec(boolean enabled, double range, double backstab) {

    public static final MeleeSpec NONE = new MeleeSpec(false, 0, 1);

    public static final GunPart<MeleeSpec> PART = new GunPart<>() {
        public Class<MeleeSpec> type() {
            return MeleeSpec.class;
        }

        public MeleeSpec read(GunReader in) {
            if (!in.has("melee")) {
                return NONE;
            }
            return new MeleeSpec(in.bool("melee.enabled", true), in.number("melee.range", 3, 0.5, 6),
                    in.number("melee.backstab-multiplier", 1, 1, 10));
        }
    };

    /** The melee section of a gun, or {@link #NONE}. */
    public static MeleeSpec of(GunType type) {
        MeleeSpec m = type == null ? null : type.part(MeleeSpec.class);
        return m == null || !m.enabled() ? NONE : m;
    }
}
