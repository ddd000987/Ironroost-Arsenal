package tw.sunlittown.ironroost.gun;

import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.ExplosionPrimeEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Mobs dazed by a blast (a flashbang; {@code explosion.daze-mobs}): blindness means nothing to a mob, so for a while it
 * stands still, forgets whom it was after, finds nobody new and hurts nobody. Nothing of this is saved with the mob: one
 * that is unloaded or outlives a crash is simply itself again. Main thread only.
 */
public final class MobDaze implements Listener {

    private static final class Dazed {
        final Mob mob;
        final Runnable release;
        long until;

        Dazed(Mob mob, Runnable release, long until) {
            this.mob = mob;
            this.release = release;
            this.until = until;
        }
    }

    private final GunsCore core;
    private final Map<UUID, Dazed> dazed = new HashMap<>();
    private Consumer<Mob> forgets = mob -> { };

    MobDaze(GunsCore core) {
        this.core = core;
    }

    /** Told of every mob that is dazed, for whoever else keeps it after a target. */
    public void onDaze(Consumer<Mob> forgets) {
        this.forgets = forgets;
    }

    /** Dazes a mob for this long; one that is dazed for longer already stays so. */
    void daze(LivingEntity target, int ticks) {
        if (ticks <= 0 || !(target instanceof Mob mob) || mob.isDead()) {
            return;
        }
        long until = core.clock().now() + ticks;
        Dazed before = dazed.get(mob.getUniqueId());
        if (before != null && before.mob == mob) {
            before.until = Math.max(before.until, until);
            return;
        }
        forgets.accept(mob);
        mob.setTarget(null);
        dazed.put(mob.getUniqueId(), new Dazed(mob, core.port().holdStill(mob), until));
    }

    public boolean dazed(Object entity) {
        return !dazed.isEmpty() && entity instanceof Mob mob && dazed.containsKey(mob.getUniqueId());
    }

    void tick() {
        if (dazed.isEmpty()) {
            return;
        }
        long now = core.clock().now();
        dazed.values().removeIf(d -> {
            boolean over = now >= d.until || d.mob.isDead();
            if (over) {
                d.release.run();
            }
            return over;
        });
    }

    void stopAll() {
        dazed.values().forEach(d -> d.release.run());
        dazed.clear();
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onTarget(EntityTargetEvent e) {
        if (e.getTarget() != null && dazed(e.getEntity())) {
            e.setCancelled(true);
        }
    }

    /** Bites and blows, also those of slimes, which hurt by touch. Thorns and arrows already in the air still count. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if ((e.getCause() == DamageCause.ENTITY_ATTACK || e.getCause() == DamageCause.ENTITY_SWEEP_ATTACK)
                && dazed(e.getDamager())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onShoot(ProjectileLaunchEvent e) {
        if (e.getEntity() instanceof Projectile p && dazed(p.getShooter())) {
            e.setCancelled(true);
        }
    }

    /** A creeper that was about to go off; cancelled, its fuse starts over. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPrime(ExplosionPrimeEvent e) {
        if (dazed(e.getEntity())) {
            e.setCancelled(true);
        }
    }
}
