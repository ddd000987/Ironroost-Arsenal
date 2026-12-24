package tw.sunlittown.ironroost.api.event;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import tw.sunlittown.ironroost.api.UnitView;

/**
 * A player is about to upgrade a turret or drone. Cancel it and nothing is paid or changed.
 */
public final class UnitUpgradeEvent extends IronroostEvent implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final UnitView unit;
    private final int toLevel;
    private final String upgrade;
    private boolean cancelled;

    public UnitUpgradeEvent(Player player, UnitView unit, int toLevel) {
        this(player, unit, toLevel, "level");
    }

    public UnitUpgradeEvent(Player player, UnitView unit, int toLevel, String upgrade) {
        this.player = player;
        this.unit = unit;
        this.toLevel = toLevel;
        this.upgrade = upgrade;
    }

    public Player player() {
        return player;
    }

    public UnitView unit() {
        return unit;
    }

    /** The level {@link #upgrade} goes up to. */
    public int toLevel() {
        return toLevel;
    }

    /**
     * What is upgraded: {@code level} for a unit that goes up as a whole (turrets), else one part of a drone:
     * {@code power}, {@code fire-rate}, {@code range}, {@code speed}, {@code durability} or {@code ammo}.
     */
    public String upgrade() {
        return upgrade;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
        this.cancelled = cancel;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
