package tw.sunlittown.ironroost.target;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;

/** Everything in the air an anti-air gun can shoot down, from every part of the plugin that has some. Main thread only. */
public final class AirThreats {

    /** One part of the plugin that knows of threats. Asked at most once a tick, and only by a gun that wants to know. */
    @FunctionalInterface
    public interface Source {
        void each(Consumer<AirThreat> to);
    }

    private final List<Source> sources = new ArrayList<>();
    private final Map<Object, Integer> hits = new WeakHashMap<>();
    private List<AirThreat> known = List.of();
    private long knownAt = Long.MIN_VALUE;

    public void add(Source source) {
        sources.add(source);
    }

    /** All of them, as they are in this tick. */
    public List<AirThreat> all(long now) {
        if (now != knownAt) {
            List<AirThreat> found = new ArrayList<>();
            for (Source s : sources) {
                s.each(found::add);
            }
            known = found;
            knownAt = now;
        }
        return known;
    }

    /** A bullet hit it. True once it has taken {@code needed} of them: then it is out of the air. */
    public boolean hit(AirThreat threat, int needed) {
        if (hits.merge(threat.key(), 1, Integer::sum) < needed) {
            return false;
        }
        hits.remove(threat.key());
        known = known.stream().filter(t -> t.key() != threat.key()).toList();
        threat.shotDown();
        return true;
    }
}
