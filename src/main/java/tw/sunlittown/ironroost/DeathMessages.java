package tw.sunlittown.ironroost;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import tw.sunlittown.ironroost.drone.DroneDamage;
import tw.sunlittown.ironroost.drone.DroneType;
import tw.sunlittown.ironroost.gun.GunType;
import tw.sunlittown.ironroost.gun.damage.ShotDamage;
import tw.sunlittown.turrets.combat.TurretDamage;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.type.TurretType;

import java.util.UUID;

/**
 * Names the drone, turret or gun that killed a player. The game would name whatever the attacker holds, and nobody at
 * all for a turret. The sentence stays the game's own, so each player reads it in their language; only the players and
 * the weapon are filled in. The earliest listener, so other plugins can still change the message.
 */
public final class DeathMessages implements Listener {

    private final IronroostCore core;

    public DeathMessages(IronroostCore core) {
        this.core = core;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeath(PlayerDeathEvent e) {
        Entity cause = e.getDamageSource().getCausingEntity();
        Turret turret = TurretDamage.current();
        DroneDamage.Source drone = DroneDamage.current();
        ShotDamage.Source shot = ShotDamage.current();
        Component killer;
        Component weapon;
        // The attacker is checked too: a hit can set off another one (thorns), which is not the weapon's.
        if (turret != null && cause == null) {
            Player owner = core.platform().player(turret.owner());
            killer = owner == null ? Component.text(turret.ownerName()) : owner.teamDisplayName();
            TurretType type = core.turrets().types().get(turret.typeId());
            weapon = type == null ? Component.text(turret.typeId()) : core.turrets().lang().typeName(type);
        } else if (drone != null && by(cause, drone.owner())) {
            killer = cause.teamDisplayName();
            DroneType type = core.drones().type(drone.typeId());
            weapon = type == null ? Component.text(drone.typeId()) : core.drones().typeName(type);
        } else if (shot != null && by(cause, shot.shooter())) {
            killer = cause.teamDisplayName();
            GunType type = core.guns().registry().get(shot.gunType());
            weapon = type == null ? Component.text(shot.gunType()) : core.guns().name(type);
        } else {
            return;
        }
        e.deathMessage(Component.translatable(sentence(e.getDamageSource().getDamageType().getTranslationKey()),
                e.getPlayer().teamDisplayName(), killer, Component.translatable("chat.square_brackets", weapon)));
    }

    private static boolean by(Entity cause, UUID player) {
        return cause != null && cause.getUniqueId().equals(player);
    }

    /** The game's sentence with a killer and a weapon for a damage type's message id; most types have none of their own. */
    static String sentence(String messageId) {
        return switch (messageId) {
            case "arrow" -> "death.attack.arrow.item";
            case "explosion", "explosion.player" -> "death.attack.explosion.player.item";
            default -> "death.attack.player.item";
        };
    }
}
