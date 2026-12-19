package tw.sunlittown.turrets.ammo;

import java.util.List;

/** One turret type's ammo rules (its {@code ammo:} section). An empty item list means every ammo kind. */
public record TypeAmmo(boolean required, List<String> items, long roundsPerShot, long startingAmmo) {

    public static final TypeAmmo NONE = new TypeAmmo(false, List.of(), 1, 0);

    public boolean accepts(String ammoId) {
        return items.isEmpty() || items.contains(ammoId);
    }
}
