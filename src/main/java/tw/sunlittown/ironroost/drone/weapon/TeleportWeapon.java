package tw.sunlittown.ironroost.drone.weapon;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.ironroost.target.Purpose;

/**
 * The teleport drone ({@code teleport}): it never picks anything itself. The owner picks a target with the controller;
 * the drone flies straight at it, and once it is within {@code distance} blocks (7) the owner is moved to just above
 * the drone. Nothing happens, and nothing is paid, when the drone is inside a solid block or there is no room for the
 * owner above it (both told), or when another plugin cancels the teleport. A teleport that really happened is paid for
 * once ({@code rounds-per-shot}, 2 by default). Either way the target is let go.
 *
 * <p>Its behaviour is rewritten from the teleport drone of MathiasMC's BattleDrones (GPL-3.0); no file was copied whole.
 */
public final class TeleportWeapon implements DroneWeapon {

    public static final String ID = "teleport";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public Purpose purpose() {
        return Purpose.TELEPORT;
    }

    @Override
    public Aiming aiming() {
        return Aiming.BY_HAND;
    }

    @Override
    public boolean approaches() {
        return true;
    }

    @Override
    public String refusal(DroneShot shot, LivingEntity candidate) {
        if (shot.owner() != null && candidate.getUniqueId().equals(shot.owner().getUniqueId())) {
            return "owner";
        }
        // the server owner's decision: never to a player watching in spectator mode or hidden by a vanish plugin
        if (candidate instanceof org.bukkit.entity.Player p) {
            if (p.getGameMode() == org.bukkit.GameMode.SPECTATOR) {
                return "spectator";
            }
            if (shot.hidden(p)) {
                return "hidden";
            }
        }
        return null;
    }

    @Override
    public int fire(DroneShot shot) {
        if (shot.targets().isEmpty()) {
            return 0;
        }
        LivingEntity target = shot.targets().getFirst();
        Location head = shot.muzzle();
        double reach = Math.max(0.5, shot.number(ID, "distance", 7));
        if (head.distanceSquared(target.getLocation()) >= reach * reach) {
            return 0; // still flying there
        }
        Location to = head.clone().add(0, 1, 0);
        if (shot.owner() != null) {
            to.setYaw(shot.owner().getLocation().getYaw());
            to.setPitch(shot.owner().getLocation().getPitch());
        }
        if (shot.solid(head) || shot.solid(to) || shot.solid(to.clone().add(0, 1, 0))) {
            shot.dropTarget();
            shot.tell("teleport.blocked");
            return 0;
        }
        String name = target.getName() == null ? "?" : target.getName();
        if (!shot.teleportOwner(to)) {
            shot.dropTarget();
            shot.tell("teleport.cancelled");
            return 0;
        }
        shot.fired();
        shot.shootEffect();
        shot.dropTarget();
        shot.tell("teleport.done", "target", name);
        return 1;
    }
}
