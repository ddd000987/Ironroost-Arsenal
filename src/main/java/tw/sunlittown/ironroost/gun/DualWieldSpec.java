package tw.sunlittown.ironroost.gun;

/**
 * A gun file's {@code dual-wield:} (G07b; WeaponMechanics' {@code Info.Dual_Wield}, MIT, see NOTICE, reduced to a yes
 * or no): whether the gun may be held in both hands at once. A player dual wields when both hands hold such guns
 * (config.yml {@code guns.dual-wield.enabled}); the right click then works the main hand's gun as usual and the left
 * click fires the off hand's. Weapons used up when thrown or used, knives and injections never dual wield: the file
 * gets a warning and the setting counts as false.
 *
 * @param enabled true if the gun may be held in both hands
 */
public record DualWieldSpec(boolean enabled) {

    public static final DualWieldSpec NO = new DualWieldSpec(false);

    public static final GunPart<DualWieldSpec> PART = new GunPart<>() {
        public Class<DualWieldSpec> type() {
            return DualWieldSpec.class;
        }

        public DualWieldSpec read(GunReader in) {
            if (!in.bool("dual-wield", false)) {
                return NO;
            }
            String why = null;
            if (in.bool("shoot.consume-item", false)) {
                why = "a weapon used up when thrown or used can't be held in both hands";
            } else if (in.has("melee") && in.bool("melee.enabled", true)) {
                why = "a melee weapon can't be held in both hands";
            } else if (in.has("injection") && in.bool("injection.enabled", true)) {
                why = "an injection can't be held in both hands";
            }
            if (why != null) {
                in.warn("dual-wield", true, why + "; set dual-wield: false");
                return NO;
            }
            return new DualWieldSpec(true);
        }
    };

    /** True if guns of this type may be held in both hands. */
    public static boolean allows(GunType type) {
        DualWieldSpec d = type == null ? null : type.part(DualWieldSpec.class);
        return d != null && d.enabled();
    }
}
