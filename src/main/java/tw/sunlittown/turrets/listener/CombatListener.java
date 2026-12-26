package tw.sunlittown.turrets.listener;

import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import tw.sunlittown.turrets.LookedAt;
import tw.sunlittown.turrets.TurretsCore;
import tw.sunlittown.turrets.combat.TurretExplosion;
import tw.sunlittown.turrets.fight.KillDrops;
import tw.sunlittown.turrets.model.Turret;

/** Turret health (hits on the block), what turret kills drop, and keeping siege blasts from hurting twice. */
public final class CombatListener implements Listener {

    private final TurretsCore core;

    public CombatListener(TurretsCore core) {
        this.core = core;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPunch(BlockDamageEvent e) {
        Turret t = core.turrets().at(TurretListener.pos(e.getBlock()));
        if (t == null) {
            return;
        }
        core.health().punched(e.getPlayer(), t);
        if (core.turrets().byId(t.id()) == null) {
            e.setCancelled(true); // it was destroyed, or a plugin told of the hit removed it
        }
    }

    /** The turret a projectile hit, on its block or its upper half, or null. */
    static Turret shot(TurretsCore core, ProjectileHitEvent e) {
        return e.getHitBlock() != null ? core.turrets().at(TurretListener.pos(e.getHitBlock()))
                : LookedAt.of(core.platform(), core.turrets(), e.getHitEntity());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onShot(ProjectileHitEvent e) {
        if (e.isCancelled()) {
            return;
        }
        Turret t = shot(core, e);
        if (t == null) {
            return;
        }
        Projectile pr = e.getEntity();
        Player shooter = pr.getShooter() instanceof Player p ? p : null;
        boolean fromMob = shooter == null && pr.getShooter() instanceof LivingEntity;
        double arrowDamage = -1;
        if (pr instanceof AbstractArrow a) {
            arrowDamage = Math.min(100, Math.ceil(a.getDamage() * a.getVelocity().length()));
        }
        core.health().shot(shooter, fromMob, t, arrowDamage);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(EntityDeathEvent e) {
        KillDrops.Drops d = core.killDrops().onDeath(e.getEntity());
        if (d == null) {
            return;
        }
        if (!d.items()) {
            e.getDrops().clear();
        }
        if (!d.exp()) {
            e.setDroppedExp(0);
        }
    }

    /** A siege shell's block-breaking blast: the shell already dealt its damage, so the blast deals none. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBlastDamage(EntityDamageEvent e) {
        if (TurretExplosion.active() && (e.getCause() == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION
                || e.getCause() == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION)) {
            e.setCancelled(true);
        }
    }
}
