package tw.sunlittown.ironroost.api.event;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/** The base of every Ironroost-Arsenal event. Every one is called on the main thread. */
public abstract class IronroostEvent extends Event {

    protected IronroostEvent() {
        super(false);
    }

    /** Each event class keeps its own handler list, as Bukkit asks. */
    @Override
    public abstract HandlerList getHandlers();
}
