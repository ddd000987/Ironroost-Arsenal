package tw.sunlittown.ironroost.api.event;

import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;

/**
 * A gun's bullet or explosion killed a creature or player (API 1.1), decided once, at the hit that killed it. Not
 * cancellable: it tells what happened.
 */
public final class GunKillEvent extends IronroostEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player shooter;
    private final String gunType;
    private final LivingEntity victim;
    private final boolean explosion;

    public GunKillEvent(Player shooter, String gunType, LivingEntity victim, boolean explosion) {
        this.shooter = shooter;
        this.gunType = gunType;
        this.victim = victim;
        this.explosion = explosion;
    }

    public Player shooter() {
        return shooter;
    }

    /** The type of the gun that fired. */
    public String gunType() {
        return gunType;
    }

    public LivingEntity victim() {
        return victim;
    }

    /** True if an explosion (a grenade, a rocket) killed it, false for a bullet. */
    public boolean explosion() {
        return explosion;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
