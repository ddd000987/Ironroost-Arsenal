package tw.sunlittown.ironroost.drone;

import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.ammo.AmmoLedger;
import tw.sunlittown.ironroost.ammo.AmmoRules;
import tw.sunlittown.ironroost.weapon.ResolvedStats;

/**
 * The one way a drone pays for what it does (plan 4.3), whatever its weapon: rounds for up to {@code wanted} actions
 * are set aside first, the weapon reports each action that really happened, and {@link #finish()} pays for exactly
 * those, gives the rest back, and wears the drone by the rounds really used (with infinite ammo, by the rounds it
 * would have used). Wear can destroy the drone; that goes through {@link DronesCore#destroy} once. Every drone weapon,
 * the shield and the teleport go through here; none has its own ammo, wear or death.
 */
final class DroneSpend {

    private final DronesCore core;
    private final PlayerDrones owner;
    private final ActiveDrone drone;
    private final ResolvedStats stats;
    private final long perAction;
    private final AmmoLedger.Reservation reservation;
    private final int allowed;
    private int fired;
    private boolean finished;

    private DroneSpend(DronesCore core, PlayerDrones owner, ActiveDrone drone, ResolvedStats stats, long perAction,
                       AmmoLedger.Reservation reservation, int allowed) {
        this.core = core;
        this.owner = owner;
        this.drone = drone;
        this.stats = stats;
        this.perAction = perAction;
        this.reservation = reservation;
        this.allowed = allowed;
    }

    /**
     * Sets rounds aside for up to {@code wanted} actions (fewer when the drone holds less). Null when it can't pay for
     * even one: nothing is set aside then.
     */
    static DroneSpend begin(DronesCore core, PlayerDrones s, ActiveDrone a, ResolvedStats stats, Player player, int wanted) {
        if (wanted <= 0) {
            return null;
        }
        Drone d = a.drone();
        AmmoRules rules = core.ammoRules(d);
        Double level = stats.values().extra().get("rounds-per-shot");
        if (level != null && level >= 1 && level != rules.roundsPerShot()) {
            // a level may use more rounds per action (the original teleport drone's level 2)
            rules = new AmmoRules(rules.required(), rules.order(), rules.acceptAll(), Math.round(level), rules.startingAmmo());
        }
        long perAction = Math.max(1, rules.roundsPerShot());
        if (!core.usesAmmo(player, d)) {
            return new DroneSpend(core, s, a, stats, perAction, null, wanted);
        }
        var catalog = core.turrets().ammo().catalog();
        int allowed = (int) Math.min(wanted, AmmoLedger.affordableShots(d.ammo(), rules, catalog));
        if (allowed <= 0) {
            return null;
        }
        AmmoLedger.Reservation res = AmmoLedger.reserve(d.ammo(), d.id() + ":" + core.nextAction(), allowed * perAction, rules, catalog);
        return res == null ? null : new DroneSpend(core, s, a, stats, perAction, res, allowed);
    }

    /** How many actions are paid for at most. */
    int allowed() {
        return allowed;
    }

    /** One action really happened. Ignored past {@link #allowed()} or once finished. */
    void act() {
        if (!finished && fired < allowed) {
            fired++;
        }
    }

    /** The actions that really happened. */
    int fired() {
        return fired;
    }

    /** Pays for the actions that happened, gives the rest back, wears the drone. Only once. */
    void finish() {
        if (finished) {
            return;
        }
        finished = true;
        long used = fired * perAction;
        if (reservation != null) {
            used = AmmoLedger.commit(drone.drone().ammo(), reservation, used).used();
        }
        core.wear(owner, drone, stats, used);
        core.ammoAfterDeath(owner, drone);

    }
}
