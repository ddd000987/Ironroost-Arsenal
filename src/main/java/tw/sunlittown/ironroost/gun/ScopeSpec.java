package tw.sunlittown.ironroost.gun;

import java.util.ArrayList;
import java.util.List;

/**
 * The {@code scope:} section of a gun file (WeaponMechanics' {@code Scope}, MIT, see NOTICE). G01 read the zoom steps
 * and when scoping is denied; G04 added the rest. The key ({@code scope.trigger}) is in {@link GunKeys}.
 * <p>
 * Each press of the scope key goes to the next zoom level; after the last one it zooms out (WeaponMechanics'
 * {@code Zoom_Amount} followed by {@code Zoom_Stacking.Stacks}). {@code deny-when} is also checked while zoomed: a
 * player who starts doing something it lists (sprinting, swimming …) zooms out.
 *
 * @param zoom zoom levels, one per press of the scope key (empty = the gun has no scope)
 * @param shootDelayAfterTicks ticks after zooming in before the gun may fire ({@code Shoot_Delay_After_Scope})
 * @param unscopeAfterShot zoom out after every shot ({@code Unscope_After_Shot}); zooming in again then waits for the
 *                         gun's delay between shots
 * @param nightVision the player sees in the dark while zoomed (config.yml guns.zoom.night-vision can switch it off)
 */
public record ScopeSpec(List<Double> zoom, Circumstances circumstances, int shootDelayAfterTicks, boolean unscopeAfterShot,
                        boolean nightVision) {

    public ScopeSpec {
        zoom = List.copyOf(zoom);
    }

    /** Zoom levels and when scoping is denied, nothing else. */
    public ScopeSpec(List<Double> zoom, Circumstances circumstances) {
        this(zoom, circumstances, 0, false, false);
    }

    public boolean hasScope() {
        return !zoom.isEmpty();
    }

    static ScopeSpec read(GunReader in) {
        List<Double> zoom = new ArrayList<>();
        Object raw = in.value("scope.zoom");
        List<?> values = raw instanceof List<?> l ? l : raw == null ? List.of() : List.of(raw);
        for (Object o : values) {
            if (o instanceof Number n && n.doubleValue() >= ZoomMath.MIN_LEVEL && n.doubleValue() <= ZoomMath.MAX_LEVEL) {
                zoom.add(n.doubleValue());
            } else {
                in.warn("scope.zoom", o, "must be zoom levels from 1 to 10; skipped");
            }
        }
        int delay = in.integer("scope.shoot-delay-after-ticks", 0, 0, 20 * 60);
        boolean unscope = in.bool("scope.unscope-after-shot", false);
        boolean night = in.bool("scope.night-vision", false);
        return new ScopeSpec(zoom, in.circumstances("scope"), delay, unscope, night);
    }
}
