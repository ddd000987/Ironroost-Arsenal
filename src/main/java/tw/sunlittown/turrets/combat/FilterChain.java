package tw.sunlittown.turrets.combat;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/** The ordered list of {@link TargetFilter}s every candidate must pass. */
public final class FilterChain {

    /** Replaced as a whole on every change, so the many reads during scans need no lock or copy. */
    private volatile List<TargetFilter> filters = List.of();

    /** Adds a filter, replacing one with the same id. */
    public synchronized void register(TargetFilter filter) {
        List<TargetFilter> next = new ArrayList<>(filters);
        next.removeIf(f -> f.id().equals(filter.id()));
        next.add(filter);
        next.sort(Comparator.comparingInt(TargetFilter::order));
        filters = List.copyOf(next);
    }

    public synchronized void unregister(String id) {
        List<TargetFilter> next = new ArrayList<>(filters);
        next.removeIf(f -> f.id().equals(id));
        filters = List.copyOf(next);
    }

    public List<TargetFilter> filters() {
        return filters;
    }

    /** The id of the first cheap filter that refuses, or null if all cheap filters allow. */
    public String cheapRejection(TargetContext ctx) {
        for (TargetFilter f : filters) {
            if (!f.expensive() && !f.allows(ctx)) {
                return f.id();
            }
        }
        return null;
    }

    /** Like {@link #cheapRejection} but only asks the cheap filters with these ids. */
    public String cheapRejectionAmong(TargetContext ctx, Collection<String> ids) {
        for (TargetFilter f : filters) {
            if (!f.expensive() && ids.contains(f.id()) && !f.allows(ctx)) {
                return f.id();
            }
        }
        return null;
    }

    /** The id of the first expensive filter that refuses, or null. */
    public String expensiveRejection(TargetContext ctx) {
        for (TargetFilter f : filters) {
            if (f.expensive() && !f.allows(ctx)) {
                return f.id();
            }
        }
        return null;
    }

    /** The id of the first filter of any kind that refuses, or null. */
    public String rejection(TargetContext ctx) {
        String r = cheapRejection(ctx);
        return r != null ? r : expensiveRejection(ctx);
    }
}
