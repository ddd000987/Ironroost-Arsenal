package tw.sunlittown.ironroost.drone;

import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.combat.UnitRuntime;
import tw.sunlittown.ironroost.drone.weapon.ShieldRules;
import tw.sunlittown.ironroost.drone.weapon.DroneWeapon;
import tw.sunlittown.ironroost.target.HealTargets;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.turrets.platform.Platform;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * What an owner decides about their drones: friends, whom each drone attacks, heals or protects, and its attack mode.
 */
public final class DroneOrders {

    private final DronesCore core;

    DroneOrders(DronesCore core) {
        this.core = core;
    }

    public DronesCore.Answer trust(Player p, String name) {
        PlayerDrones s = core.player(p.getUniqueId());
        if (s == null || !s.ready()) {
            return DronesCore.Answer.no("syncing");
        }
        Platform.KnownPlayer k = core.platform().knownPlayer(name);
        if (k == null) {
            return DronesCore.Answer.no("unknown-player", "player", name);
        }
        if (k.id().equals(p.getUniqueId())) {
            return DronesCore.Answer.no("trust-self");
        }
        if (s.friends().size() >= 100 && !s.isFriend(k.id())) {
            return DronesCore.Answer.no("trust-full");
        }
        s.friends().put(k.id(), k.name());
        core.capture(s);
        return DronesCore.Answer.ok("trusted", "player", k.name());
    }

    public DronesCore.Answer untrust(Player p, String name) {
        PlayerDrones s = core.player(p.getUniqueId());
        if (s == null || !s.ready()) {
            return DronesCore.Answer.no("syncing");
        }
        UUID found = null;
        for (Map.Entry<UUID, String> e : s.friends().entrySet()) {
            if (e.getValue().equalsIgnoreCase(name)) {
                found = e.getKey();
            }
        }
        if (found == null) {
            Platform.KnownPlayer k = core.platform().knownPlayer(name);
            found = k == null || !s.isFriend(k.id()) ? null : k.id();
        }
        if (found == null) {
            return DronesCore.Answer.no("not-trusted", "player", name);
        }
        s.friends().remove(found);
        core.capture(s);
        return DronesCore.Answer.ok("untrusted", "player", name);
    }

    /** Switches one target group of the chosen drone on or off. */
    public DronesCore.Answer setTarget(Player p, String typeId, TargetCategory category, boolean on) {
        PlayerDrones s = core.player(p.getUniqueId());
        if (s == null || !s.ready()) {
            return DronesCore.Answer.no("syncing");
        }
        Drone d = core.chosen(s, typeId);
        if (d == null) {
            return DronesCore.Answer.no("locked", "type", String.valueOf(typeId));
        }
        if (category == TargetCategory.PLAYERS) {
            return setPlayers(p, typeId, !on ? PlayerTargets.OFF
                    : firstAttackersOnly(d) && !mayChooseFirst(p) ? PlayerTargets.FIRST : PlayerTargets.ON);
        }
        d.setTargets(category, on);
        UnitRuntime rt = core.runtimes().find(d.id());
        if (rt != null) {
            rt.lock().markStale();
        }
        core.capture(s);
        return DronesCore.Answer.ok(on ? "target-on" : "target-off", "group", category.key());
    }

    public AttackMode mode(Drone d) {
        return d.attackMode();
    }

    /** Which players the drone attacks. Without peacekeeping on this server there is no "only who attacked first". */
    public PlayerTargets playerTargets(Drone d) {
        return !d.targets(TargetCategory.PLAYERS) ? PlayerTargets.OFF : firstAttackersOnly(d) ? PlayerTargets.FIRST : PlayerTargets.ON;
    }

    private boolean firstAttackersOnly(Drone d) {
        Boolean own = d.firstAttackersOnly();
        return (own != null ? own : core.settings().players().peacekeepingDefault()) && core.turrets().rules().config().peacekeeping().enabled();
    }

    /** Sets which players the chosen drone attacks. */
    public DronesCore.Answer setPlayers(Player p, String typeId, PlayerTargets want) {
        PlayerDrones s = core.player(p.getUniqueId());
        if (s == null || !s.ready()) {
            return DronesCore.Answer.no("syncing");
        }
        Drone d = core.chosen(s, typeId);
        if (d == null) {
            return DronesCore.Answer.no("locked", "type", String.valueOf(typeId));
        }
        if (want != PlayerTargets.OFF) {
            if (!p.hasPermission(DronesCore.PERM_TARGET_PLAYERS)) {
                return DronesCore.Answer.no("no-permission-players");
            }
            var pk = core.turrets().rules().config().peacekeeping();
            boolean first = want == PlayerTargets.FIRST;
            if (first && !pk.enabled()) {
                return DronesCore.Answer.no("peacekeeping.disabled");
            }
            if (first != firstAttackersOnly(d) && !mayChooseFirst(p)) { // for admins only on this server
                return DronesCore.Answer.no("peacekeeping.no-toggle");
            }
            if (pk.enabled()) {
                d.setFirstAttackersOnly(first);
            }
        }
        d.setTargets(TargetCategory.PLAYERS, want != PlayerTargets.OFF);
        targetsChanged(s, d);
        return DronesCore.Answer.ok("players." + want.key(), "type", core.typeName(core.type(d.typeId())));
    }

    private boolean mayChooseFirst(Player p) {
        return core.turrets().rules().config().peacekeeping().playerCanToggle() || p.hasPermission(DroneCommand.PERM_ADMIN);
    }

    /** The position a click on the menu's "attack players" switch leads to, of those this player may choose. */
    PlayerTargets nextPlayers(Player p, Drone d, boolean backwards) {
        List<PlayerTargets> offered = new ArrayList<>(List.of(PlayerTargets.OFF));
        if (!core.turrets().rules().config().peacekeeping().enabled()) {
            offered.add(PlayerTargets.ON);
        } else if (mayChooseFirst(p)) {
            offered.addAll(List.of(PlayerTargets.FIRST, PlayerTargets.ON));
        } else {
            offered.add(firstAttackersOnly(d) ? PlayerTargets.FIRST : PlayerTargets.ON);
        }
        return offered.get(Math.floorMod(offered.indexOf(playerTargets(d)) + (backwards ? -1 : 1), offered.size()));
    }

    /** The drone looks for a target again at once, by its new settings, and they are saved. */
    private void targetsChanged(PlayerDrones s, Drone d) {
        UnitRuntime rt = core.runtimes().find(d.id());
        if (rt != null) {
            rt.lock().markStale();
        }
        core.capture(s);
    }

    /** False for drones that never pick an enemy by themselves (healing, shield): they have no mode. */
    boolean attacksOnItsOwn(PlayerDrones s, Drone d) {
        DroneWeapon w = core.weapon(core.stats(s, d));
        return w != null && w.aiming() == DroneWeapon.Aiming.ENEMIES;
    }

    /** The rules of a shield drone by the server's files, or null if it is none. */
    ShieldRules shieldRules(PlayerDrones s, Drone d) {
        DroneType type = core.type(d.typeId());
        return type == null || !(core.weapon(core.stats(s, d)) instanceof tw.sunlittown.ironroost.drone.weapon.ShieldWeapon shield) ? null
                : ShieldRules.read(type.def().settings().getConfigurationSection(shield.id()));
    }

    /** Switches whom a shield drone protects. False if it isn't its owner's any more. */
    boolean flipProtect(PlayerDrones s, Drone d, HealTargets.Option option) {
        ShieldRules now = shieldRules(s, d);
        if (!stillTheirs(s, d) || now == null || !now.whom().mayChange(option)) {
            return false;
        }
        now.whom().flip(option, d.settings());
        targetsChanged(s, d);
        return true;
    }

    /** Sets whom a shield drone protects first. False if it isn't its owner's any more or they may not. */
    boolean setShieldPriority(PlayerDrones s, Drone d, ShieldRules.Priority priority) {
        ShieldRules now = shieldRules(s, d);
        if (!stillTheirs(s, d) || now == null || now.priorityLocked()) {
            return false;
        }
        d.settings().put(ShieldRules.PRIORITY, priority.key());
        targetsChanged(s, d);
        return true;
    }

    private boolean stillTheirs(PlayerDrones s, Drone d) {
        return core.player(s.player()) == s && s.ready() && s.drone(d.typeId()) == d;
    }

    /** Whom this drone heals by the server's files, or null if it is no healing drone. */
    HealTargets healTargets(PlayerDrones s, Drone d) {
        DroneType type = core.type(d.typeId());
        return type == null || !(core.weapon(core.stats(s, d)) instanceof tw.sunlittown.ironroost.drone.weapon.HealingWeapon healing) ? null
                : HealTargets.read(type.def().settings().getConfigurationSection(healing.id()));
    }

    /** Switches whom the drone heals. False if it isn't its owner's any more. */
    boolean flipHeal(PlayerDrones s, Drone d, HealTargets.Option option) {
        HealTargets now = healTargets(s, d);
        if (!stillTheirs(s, d) || now == null || !now.mayChange(option)) {
            return false;
        }
        now.flip(option, d.settings());
        targetsChanged(s, d);
        return true;
    }

    /** Sets the attack mode of the chosen drone. */
    public DronesCore.Answer setMode(Player p, String typeId, AttackMode mode) {
        PlayerDrones s = core.player(p.getUniqueId());
        if (s == null || !s.ready()) {
            return DronesCore.Answer.no("syncing");
        }
        Drone d = core.chosen(s, typeId);
        if (d == null) {
            return DronesCore.Answer.no("locked", "type", String.valueOf(typeId));
        }
        if (!attacksOnItsOwn(s, d)) {
            return DronesCore.Answer.no("attack-mode.no-attack", "type", core.typeName(core.type(d.typeId())));
        }
        d.setAttackMode(mode);
        targetsChanged(s, d);
        return DronesCore.Answer.ok("attack-mode.set-" + mode.key(), "type", core.typeName(core.type(d.typeId())));
    }

    /** For the shared peacekeeping rule: a drone that is out and keeps the peace, and where it is. */
    public Optional<tw.sunlittown.turrets.rule.RuleBook.Keeper> keeper(UUID unitId) {
        PlayerDrones s = core.ownerOfActive(unitId);
        ActiveDrone a = s == null ? null : s.active();
        if (a == null || GuardDuty.guards(a.drone()) || !firstAttackersOnly(a.drone())) {
            return Optional.empty();
        }
        return Optional.of(new tw.sunlittown.turrets.rule.RuleBook.Keeper(DronesCore.pos(a.body().location())));
    }
}
