package tw.sunlittown.ironroost.target;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

/**
 * The ordered list of {@link TargetFilter}s every candidate must pass. Only the filters that apply to the
 * context's purpose and phase are asked.
 */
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

    private static boolean asked(TargetFilter f, TargetContext ctx) {
        return f.appliesTo(ctx.purpose()) && f.appliesAt(ctx.phase());
    }

    /** The id of the first filter matching {@code which} that refuses, or null. */
    public String rejection(TargetContext ctx, Predicate<TargetFilter> which) {
        for (TargetFilter f : filters) {
            if (asked(f, ctx) && which.test(f) && !f.allows(ctx)) {
                return f.id();
            }
        }
        return null;
    }

    /** The id of the first cheap filter that refuses, or null if all cheap filters allow. */
    public String cheapRejection(TargetContext ctx) {
        return rejection(ctx, f -> !f.expensive());
    }

    /** The id of the first expensive filter that refuses, or null. */
    public String expensiveRejection(TargetContext ctx) {
        return rejection(ctx, TargetFilter::expensive);
    }

    /** The id of the first filter of any kind that refuses, or null. */
    public String rejection(TargetContext ctx) {
        String r = cheapRejection(ctx);
        return r != null ? r : expensiveRejection(ctx);
    }

    /** The id of the first safety filter (cheap or expensive) that refuses, or null. */
    public String safetyRejection(TargetContext ctx) {
        return rejection(ctx, TargetFilter::safety);
    }
}
