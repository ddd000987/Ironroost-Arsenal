package tw.sunlittown.ironroost.gun.damage;

import java.util.Locale;

/** Where a bullet hit a body (WeaponMechanics' {@code DamagePoint}, MIT, see NOTICE). */
public enum HitZone {
    HEAD,
    BODY,
    /** A body hit from the side, on entities whose hit zones have arms. */
    ARMS,
    LEGS,
    FEET;

    /** The name in the files ({@code head}). */
    public String configName() {
        return name().toLowerCase(Locale.ROOT);
    }
}
