package tw.sunlittown.turrets.ammo;

import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.store.WriteQueue;
import tw.sunlittown.turrets.platform.Platform;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.logging.Logger;

/**
 * Items on their way out of a unit, held until the write that takes them out has reached the database, so a crash, a
 * relog or another server can never find them both in the unit and in an inventory. The queue keeps retrying the
 * write; nothing is handed over before it goes through, however long that takes. Items for a player who is offline
 * or dead by then wait until they are back (a dead player's inventory is emptied at respawn).
 */
public final class HeldHandOvers {

    private final Platform platform;
    private final List<Held> held = new CopyOnWriteArrayList<>();
    private volatile boolean stopping;

    public HeldHandOvers(Platform platform) {
        this.platform = platform;
    }

    private final class Held implements Runnable {
        private final UUID receiver;
        private final Consumer<WriteQueue.Outcome> deliver;
        private final AtomicBoolean done = new AtomicBoolean();
        private volatile WriteQueue.Outcome outcome;

        Held(UUID receiver, Consumer<WriteQueue.Outcome> deliver) {
            this.receiver = receiver;
            this.deliver = deliver;
        }

        @Override
        public void run() {
            WriteQueue.Outcome o = outcome;
            if (o == null || (!stopping && o == WriteQueue.Outcome.SAVED && receiver != null && away(receiver))) {
                return;
            }
            if (done.compareAndSet(false, true)) {
                held.remove(this);
                deliver.accept(o);
            }
        }
    }

    private boolean away(UUID player) {
        Player p = platform.player(player);
        return p == null || p.isDead();
    }

    /**
     * Main thread. Holds a hand-over until the queued write of {@code key} is done, and tries that write now.
     *
     * @param receiver the player the items go to, or null when they are dropped in the world
     * @param deliver  called once on the main thread with what became of the write
     * @param waiting  called on the main thread when the first try didn't get the write through
     */
    public void hold(WriteQueue queue, String key, UUID receiver, Consumer<WriteQueue.Outcome> deliver, Runnable waiting) {
        Held h = new Held(receiver, deliver);
        held.add(h);
        queue.afterWritten(key, o -> {
            h.outcome = o;
            platform.sync(h);
        });
        platform.async(() -> {
            try {
                queue.drain(true);
            } finally {
                platform.sync(() -> {
                    if (h.outcome == null) {
                        waiting.run();
                    } else {
                        h.run();
                    }
                });
            }
        });
    }

    /** Main thread, about once a second: hand-overs that waited for their player. */
    public void tick() {
        for (Held h : held) {
            h.run();
        }
    }

    /**
     * After the last writes at shutdown (tasks sent to the main thread are dropped by then): hands over what is
     * saved or kept on disk, dropping items for offline players where they would have got them.
     */
    public void finish(Logger logger) {
        stopping = true;
        try {
            for (Held h : held) {
                try {
                    h.run();
                } catch (RuntimeException e) {
                    logger.warning("Handing over items while stopping failed: " + e);
                }
            }
            held.clear();
        } finally {
            stopping = false;
        }
    }
}
