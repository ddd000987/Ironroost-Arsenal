package tw.sunlittown.ironroost;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/** Players arriving and leaving: their data lease in a shared database (see {@code PlayerLeases}). */
public final class PlayerListener implements Listener {

    private final IronroostCore core;

    public PlayerListener(IronroostCore core) {
        this.core = core;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent e) {
        core.playerJoined(e.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        core.playerLeft(e.getPlayer().getUniqueId());
    }
}
