package tw.sunlittown.ironroost.api.event;

import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import tw.sunlittown.ironroost.api.UnitView;

/**
 * A turret was removed; {@link #cause} says how (API 1.3). {@code player} is null when nobody did it, and for an admin's
 * command.
 */
public final class TurretRemoveEvent extends IronroostEvent {

    /** How a turret was removed (API 1.3). A later version may add more. */
    public enum Cause {
        /** Taken down with its menu. */
        PICKED_UP,
        /** A player broke its block. */
        BROKEN,
        /** Its health ran out, or an explosion took it. */
        DESTROYED,
        /** {@code /ars turret remove}. */
        ADMIN,
        /** A plugin removed it with {@link tw.sunlittown.ironroost.api.IronroostApi#removeTurret}. */
        API,
        /** Its block was gone (WorldEdit, for example), so it was removed too. */
        BLOCK_GONE
    }

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final UnitView turret;
    private final Cause cause;

    public TurretRemoveEvent(Player player, UnitView turret, Cause cause) {
        this.player = player;
        this.turret = turret;
        this.cause = cause;
    }

    public Player player() {
        return player;
    }

    /** The turret as it was when it was removed, with the ammo it held; it isn't active any more. */
    public UnitView turret() {
        return turret;
    }

    /** @since API 1.3 */
    public Cause cause() {
        return cause;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
