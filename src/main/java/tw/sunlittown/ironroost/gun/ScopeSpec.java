package tw.sunlittown.ironroost.gun;

import java.util.ArrayList;
import java.util.List;

/**
 * The {@code scope:} section of a gun file. G01 reads the zoom steps (each 1 to 10 times, plan 6.4) and when scoping is
 * denied; G04 adds the rest. The key ({@code scope.trigger}) is in {@link GunKeys}.
 *
 * @param zoom zoom levels, one per press of the scope key (empty = the gun has no scope)
 */
public record ScopeSpec(List<Double> zoom, Circumstances circumstances) {

    public ScopeSpec {
        zoom = List.copyOf(zoom);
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
        return new ScopeSpec(zoom, in.circumstances("scope"));
    }
}
