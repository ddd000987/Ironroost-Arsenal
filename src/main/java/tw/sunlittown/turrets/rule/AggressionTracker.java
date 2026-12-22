package tw.sunlittown.turrets.rule;

import tw.sunlittown.turrets.model.BlockPos;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Remembers who recently started a fight, and where, for peacekeeping mode. Kept in memory only: after a
 * restart everyone starts clean. Main thread only.
 */
public final class AggressionTracker {

    /** What was attacked. */
    public enum Victim { PLAYER, PET, VILLAGER, TURRET }

    /**
     * One attack. {@code victimOwner} is the player who was hurt (for a pet or a turret, its owner).
     * {@code retaliation} is true if that player had attacked the attacker (or their pet or turret) first,
     * shortly before. Whether a retaliation counts is the rules' choice for players and pets; hitting a turret
     * always counts.
     */
    public record Incident(UUID attacker, UUID victimOwner, Victim victim, String world, double x, double y,
                           double z, long at, boolean retaliation) {
    }

    private static final int MAX_PER_PLAYER = 64;

    private final Map<UUID, ArrayDeque<Incident>> byAttacker = new HashMap<>();
    private long keepMillis = 60_000;
    private long retaliationWindowMillis = 30_000;

    public void configure(long keepMillis, long retaliationWindowMillis) {
        this.keepMillis = Math.max(1000, keepMillis);
        this.retaliationWindowMillis = Math.max(0, retaliationWindowMillis);
    }

    public void record(UUID attacker, UUID victimOwner, Victim victim, String world, double x, double y, double z,
                       long now) {
        if (attacker == null || attacker.equals(victimOwner)) {
            return;
        }
        boolean retaliation = victimOwner != null && attacked(victimOwner, attacker, now - retaliationWindowMillis);
        ArrayDeque<Incident> q = byAttacker.computeIfAbsent(attacker, k -> new ArrayDeque<>());
        prune(q, now);
        q.addLast(new Incident(attacker, victimOwner, victim, world, x, y, z, now, retaliation));
        while (q.size() > MAX_PER_PLAYER) {
            q.removeFirst();
        }
    }

    /**
     * True if {@code attacker} hurt {@code victim} (or their pet or turret) at or after {@code since}, other than
     * as a retaliation: hitting back must not turn the first attacker's next hit into one.
     */
    private boolean attacked(UUID attacker, UUID victim, long since) {
        ArrayDeque<Incident> q = byAttacker.get(attacker);
        if (q == null) {
            return false;
        }
        for (Iterator<Incident> it = q.descendingIterator(); it.hasNext(); ) {
            Incident i = it.next();
            if (i.at < since) {
                break;
            }
            if (!i.retaliation && victim.equals(i.victimOwner)) {
                return true;
            }
        }
        return false;
    }

    /**
     * True if the player started a fight that this turret (at {@code turret}, with this {@code range})
     * should care about under these rules.
     */
    public boolean isAggressor(UUID player, Peacekeeping rules, BlockPos turret, double range, long now) {
        ArrayDeque<Incident> q = byAttacker.get(player);
        if (q == null) {
            return false;
        }
        long since = now - rules.aggressionSeconds() * 1000L;
        double reach = range + rules.rangeMargin();
        double reachSq = reach * reach;
        for (Iterator<Incident> it = q.descendingIterator(); it.hasNext(); ) {
            Incident i = it.next();
            if (i.at < since) {
                break;
            }
            if (i.retaliation && i.victim != Victim.TURRET && !rules.retaliationCounts()) {
                continue;
            }
            if (!rules.counts(i.victim)) {
                continue;
            }
            if (rules.onlyInRange()) {
                if (!i.world.equals(turret.world())) {
                    continue;
                }
                double dx = i.x - (turret.x() + 0.5), dy = i.y - (turret.y() + 0.5), dz = i.z - (turret.z() + 0.5);
                if (dx * dx + dy * dy + dz * dz > reachSq) {
                    continue;
                }
            }
            return true;
        }
        return false;
    }

    private void prune(ArrayDeque<Incident> q, long now) {
        while (!q.isEmpty() && q.peekFirst().at < now - keepMillis) {
            q.removeFirst();
        }
    }

    /** Drops everything older than the longest window. Called now and then. */
    public void pruneAll(long now) {
        for (Iterator<ArrayDeque<Incident>> it = byAttacker.values().iterator(); it.hasNext(); ) {
            ArrayDeque<Incident> q = it.next();
            prune(q, now);
            if (q.isEmpty()) {
                it.remove();
            }
        }
    }

    /** Forgets one player's fights (an admin command). */
    public void clear(UUID player) {
        byAttacker.remove(player);
    }

    public int trackedPlayers() {
        return byAttacker.size();
    }
}
