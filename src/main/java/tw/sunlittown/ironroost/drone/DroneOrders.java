package tw.sunlittown.ironroost.drone;

import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.combat.UnitRuntime;
import tw.sunlittown.ironroost.drone.weapon.ShieldRules;
import tw.sunlittown.ironroost.drone.weapon.DroneWeapon;
import tw.sunlittown.ironroost.target.HealTargets;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.turrets.config.LocalText;


/**
 * What an owner decides about their drones: whom each drone attacks, heals or protects, and its attack mode.
 */
public final class DroneOrders {

    private final DronesCore core;

    DroneOrders(DronesCore core) {
        this.core = core;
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
        if (category == TargetCategory.PLAYERS && on && !p.hasPermission(DronesCore.PERM_TARGET_PLAYERS)) {
            return DronesCore.Answer.no("no-permission-players");
        }
        d.setTargets(category, on);
        targetsChanged(s, d);
        return DronesCore.Answer.ok(on ? "target-on" : "target-off", "group", LocalText.key("drone.target-group." + category.key()));
    }

    public AttackMode mode(Drone d) {
        return d.attackMode();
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
            return DronesCore.Answer.no("attack-mode.no-attack", "type", core.typeName(d.typeId()));
        }
        d.setAttackMode(mode);
        targetsChanged(s, d);
        return DronesCore.Answer.ok("attack-mode.set-" + mode.key(), "type", core.typeName(d.typeId()));
    }
}
