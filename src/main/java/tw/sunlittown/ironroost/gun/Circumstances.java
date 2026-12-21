package tw.sunlittown.ironroost.gun;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * When an action may not run (WeaponMechanics' {@code Circumstance}, MIT, see NOTICE): {@code deny-when:} lists
 * situations that stop it, {@code only-when:} situations that must all be true.
 */
public record Circumstances(Set<GunSituation> deny, Set<GunSituation> required) {

    public static final Circumstances NONE = new Circumstances(Set.of(), Set.of());

    public Circumstances {
        deny = deny.isEmpty() ? Set.of() : Collections.unmodifiableSet(EnumSet.copyOf(deny));
        required = required.isEmpty() ? Set.of() : Collections.unmodifiableSet(EnumSet.copyOf(required));
    }

    /** The first situation that stops the action now (one denied that is true, or one required that is false), or null. */
    public GunSituation blockedBy(Set<GunSituation> now) {
        for (GunSituation s : GunSituation.values()) {
            if (deny.contains(s) && now.contains(s) || required.contains(s) && !now.contains(s)) {
                return s;
            }
        }
        return null;
    }
}
