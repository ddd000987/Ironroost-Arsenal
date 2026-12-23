package tw.sunlittown.ironroost.ammo;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * The only code that changes rounds, the same for turrets and drones (plan section 4).
 *
 * <ul>
 *   <li>Rounds are used up in this order: free rounds, then the kinds the unit's rules list, in that order, then
 *       (with {@code accept-all}) any other kind of the catalog. Rounds of a kind the unit doesn't take, or the
 *       catalog no longer has, are kept but not fired.</li>
 *   <li>Only whole items of the kind that was put in come out; free rounds never do.</li>
 *   <li>Firing sets rounds aside first ({@link #reserve}), then pays only for what was really fired ({@link #commit})
 *       and gives the rest back. While rounds are set aside the unit is busy: no second action, no putting in or
 *       taking out, until the first one ends.</li>
 * </ul>
 *
 * <p>Every count is a non-negative {@code long}; sums that wouldn't fit are refused, never wrapped.
 */
public final class AmmoLedger {

    /** Rounds set aside for one action. */
    public record Reservation(String actionId, long rounds) {
    }

    /** What an action paid and gave back. */
    public record Settled(long used, long released) {
        public static final Settled NONE = new Settled(0, 0);
    }

    /** What happened to a deposit or a withdrawal. */
    public enum Outcome { DONE, NOT_ACCEPTED, FULL, NONE, BUSY, CLOSED }

    private AmmoLedger() {
    }

    /** The sources this unit fires from, in the order they are used up. */
    public static List<String> useOrder(AmmoAccount a, AmmoRules r, AmmoCatalog c) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        out.add(AmmoCatalog.FREE);
        for (String id : r.order()) {
            if (c.has(id)) {
                out.add(id);
            }
        }
        if (r.acceptAll()) {
            for (String source : a.asMap().keySet()) {
                if (c.has(source)) {
                    out.add(source);
                }
            }
        }
        return new ArrayList<>(out);
    }

    /** Rounds this unit can fire now (not set aside, not of a kind it doesn't take). */
    public static long usable(AmmoAccount a, AmmoRules r, AmmoCatalog c) {
        if (a.closed()) {
            return 0;
        }
        long sum = 0;
        for (String s : useOrder(a, r, c)) {
            sum = Math.addExact(sum, Math.max(0, a.available(s)));
        }
        return sum;
    }

    /** Whole shots this unit can pay for now. */
    public static long affordableShots(AmmoAccount a, AmmoRules r, AmmoCatalog c) {
        return usable(a, r, c) / r.roundsPerShot();
    }

    /**
     * Sets {@code rounds} aside for one action, from the sources in their use order. Returns null (setting nothing
     * aside) when the unit is busy or taken down, {@code rounds} isn't positive, or there aren't that many usable.
     */
    public static Reservation reserve(AmmoAccount a, String actionId, long rounds, AmmoRules r, AmmoCatalog c) {
        if (a.closed() || a.busy() || rounds <= 0 || actionId == null || usable(a, r, c) < rounds) {
            return null;
        }
        Map<String, Long> take = new LinkedHashMap<>();
        long left = rounds;
        for (String s : useOrder(a, r, c)) {
            long n = Math.min(left, a.available(s));
            if (n > 0) {
                take.put(s, n);
                left -= n;
            }
            if (left == 0) {
                break;
            }
        }
        a.reserve(actionId, take);
        return new Reservation(actionId, rounds);
    }

    /**
     * Ends the action: takes {@code used} of the rounds set aside (in their use order) and gives back the rest.
     * Does nothing for an action that isn't the one under way (already ended, or the unit was taken down), so ending
     * an action twice can't charge twice.
     */
    public static Settled commit(AmmoAccount a, Reservation res, long used) {
        if (res == null || a.closed() || !res.actionId().equals(a.action())) {
            return Settled.NONE;
        }
        long pay = Math.max(0, Math.min(used, res.rounds()));
        long left = pay;
        for (Map.Entry<String, Long> e : new ArrayList<>(a.reserved().entrySet())) {
            long n = Math.min(left, e.getValue());
            a.remove(e.getKey(), n);
            left -= n;
        }
        a.endAction();
        return new Settled(pay, res.rounds() - pay);
    }

    /** Ends the action without paying anything. */
    public static void release(AmmoAccount a, Reservation res) {
        commit(a, res, 0);
    }

    /** How many items of a kind still fit under {@code capacity} (never below 0). */
    public static long room(AmmoAccount a, AmmoItem kind, long capacity) {
        long space = capacity - a.total();
        return space <= 0 ? 0 : space / kind.rounds();
    }

    /**
     * Why items of a kind can't go in now, or {@link Outcome#DONE} if at least one can: the unit must take the kind,
     * not be busy or taken down, and have room for a whole item.
     */
    public static Outcome canDeposit(AmmoAccount a, AmmoItem kind, long capacity, AmmoRules r, AmmoCatalog c) {
        if (a.closed()) {
            return Outcome.CLOSED;
        }
        if (kind == null || !r.accepts(kind.id(), c)) {
            return Outcome.NOT_ACCEPTED;
        }
        if (a.busy()) {
            return Outcome.BUSY;
        }
        return room(a, kind, capacity) > 0 ? Outcome.DONE : Outcome.FULL;
    }

    /**
     * Adds the rounds of {@code items} items already taken from a player. Call only with at most {@link #room} items,
     * right after {@link #canDeposit}; the items are never thrown away, so this always adds them.
     */
    public static long credit(AmmoAccount a, AmmoItem kind, long items) {
        if (items <= 0) {
            return 0;
        }
        if (a.closed()) {
            throw new IllegalStateException("the unit was taken down");
        }
        long rounds = Math.multiplyExact(items, kind.rounds());
        a.add(kind.id(), rounds);
        return rounds;
    }

    /** Whole items of a kind that can come out now (never free rounds, never rounds set aside). */
    public static long withdrawable(AmmoAccount a, AmmoItem kind) {
        if (kind == null || a.closed() || a.busy() || AmmoCatalog.FREE.equals(kind.id())) {
            return 0;
        }
        return Math.max(0, a.available(kind.id())) / kind.rounds();
    }

    /**
     * Takes out up to {@code maxItems} whole items of a kind (only from that kind's rounds). Returns the items; the
     * caller hands them over. 0 while busy or when there isn't a whole item.
     */
    public static long withdraw(AmmoAccount a, AmmoItem kind, long maxItems) {
        long items = Math.min(Math.max(0, maxItems), withdrawable(a, kind));
        if (items > 0) {
            a.remove(kind.id(), Math.multiplyExact(items, kind.rounds()));
        }
        return items;
    }

    /** Puts the infinite ammo box in: one per unit ({@link Outcome#FULL} for a second), never while it is busy. */
    public static Outcome putBox(AmmoAccount a) {
        if (a.closed()) {
            return Outcome.CLOSED;
        }
        if (a.hasBox()) {
            return Outcome.FULL;
        }
        if (a.busy()) {
            return Outcome.BUSY;
        }
        a.box(true);
        return Outcome.DONE;
    }

    /** Takes the box out; the caller hands the item over. {@link Outcome#NONE} if there is none. */
    public static Outcome takeBox(AmmoAccount a) {
        if (a.closed()) {
            return Outcome.CLOSED;
        }
        if (!a.hasBox()) {
            return Outcome.NONE;
        }
        if (a.busy()) {
            return Outcome.BUSY;
        }
        a.box(false);
        return Outcome.DONE;
    }

    /** Adds free rounds (starting ammo, a command). They fire like any other but never come out as items. */
    public static void grantFree(AmmoAccount a, long rounds) {
        if (rounds > 0 && !a.closed()) {
            a.add(AmmoCatalog.FREE, rounds);
        }
    }

    /**
     * Sets the total by command. More: the difference is free rounds. Less: rounds are used up as if fired (free
     * rounds first, then the use order, then anything else), so setting a number can never turn free rounds into
     * items. Refused (false) while busy.
     */
    public static boolean setTotal(AmmoAccount a, long target, AmmoRules r, AmmoCatalog c) {
        if (a.closed() || a.busy() || target < 0) {
            return false;
        }
        long now = a.total();
        if (target > now) {
            a.add(AmmoCatalog.FREE, target - now);
            return true;
        }
        long left = now - target;
        LinkedHashSet<String> order = new LinkedHashSet<>(useOrder(a, r, c));
        order.addAll(a.asMap().keySet());
        for (String s : order) {
            long n = Math.min(left, a.get(s));
            a.remove(s, n);
            left -= n;
        }
        return true;
    }

    /**
     * The unit is taken down: returns what it held that can come out as items (whole or not; the caller rounds down
     * and loses the rest), and empties the account for good. Rounds set aside for an action still under way count
     * as fired and are not handed out.
     */
    public static List<AmmoAccount.Entry> close(AmmoAccount a) {
        if (a.closed()) {
            return List.of();
        }
        List<AmmoAccount.Entry> out = new ArrayList<>();
        for (AmmoAccount.Entry e : a.entries()) {
            long n = AmmoCatalog.BOX_ID.equals(e.source()) ? e.rounds() : a.available(e.source());
            if (e.withdrawable() && n > 0) {
                out.add(new AmmoAccount.Entry(e.source(), n, true));
            }
        }
        a.close();
        return out;
    }
}
