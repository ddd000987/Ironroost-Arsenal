package tw.sunlittown.ironroost.gun;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import tw.sunlittown.ironroost.api.event.GunHitEvent;
import tw.sunlittown.ironroost.api.event.GunKillEvent;

import java.util.Objects;

/** Forwards uncancelled gun hit and kill events to {@link GunHitFeedback}. */
public final class GunHitFeedbackListener implements Listener {

    private final GunHitFeedback feedback;

    public GunHitFeedbackListener(GunHitFeedback feedback) {
        this.feedback = Objects.requireNonNull(feedback, "feedback");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGunHit(GunHitEvent event) {
        feedback.onGunHit(event);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onGunKill(GunKillEvent event) {
        feedback.onGunKill(event);
    }
}
