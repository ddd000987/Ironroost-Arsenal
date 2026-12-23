package tw.sunlittown.ironroost.drone;

import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.Tameable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import tw.sunlittown.ironroost.target.Targeting;
import tw.sunlittown.turrets.combat.TurretDamage;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Guard mode ({@link AttackMode#GUARD}): remembers whom each player attacks and who attacks them or their drones, and
 * gives a guard drone only those to shoot, most recent first. Only real hits count (not cancelled ones), and never a
 * turret's or a drone's damage, or drones would feed each other's fights. Main thread only.
 */
public final class GuardDuty implements Listener {

    /** The excluded-entity-types a guard drone still honours; the others don't stop it striking back. */
    private static final Set<String> NEVER = Set.of("ARMOR_STAND", "VILLAGER");

    private final DronesCore core;
    private final GuardMemory memory = new GuardMemory();

    GuardDuty(DronesCore core) {
        this.core = core;
    }

    // ------------------------------------------------------------------ what counts as a fight

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if (DroneDamage.current() != null || TurretDamage.current() != null || e.getCause() == DamageCause.THORNS
                || !(e.getEntity() instanceof LivingEntity victim)
                || core.platform().droneBodies().tagOf(victim) != null) { // hits on drones are counted by the drones
            return;
        }
        LivingEntity attacker = attacker(e);
        if (attacker == null || attacker.getUniqueId().equals(victim.getUniqueId())) {
            return;
        }
        // a sweep's bystanders aren't whom the player is attacking
        if (attacker instanceof Player && e.getCause() != DamageCause.ENTITY_SWEEP_ATTACK) {
            record(attacker.getUniqueId(), victim);
        }
        if (victim instanceof Player) {
            record(victim.getUniqueId(), attacker);
        }
    }

    /** Whoever is behind a hit: who swung, shot, threw or lit it; or null. */
    private static LivingEntity attacker(EntityDamageByEntityEvent e) {
        if (e.getDamageSource().getCausingEntity() instanceof LivingEntity cause) {
            return cause;
        }
        Entity damager = e.getDamager();
        if (damager instanceof LivingEntity direct) {
            return direct;
        }
        if (damager instanceof Projectile pr && pr.getShooter() instanceof LivingEntity shooter) {
            return shooter;
        }
        return damager instanceof TNTPrimed tnt && tnt.getSource() instanceof LivingEntity lit ? lit : null;
    }

    /** A fight between this player and {@code foe} (never their own pet). */
    void record(UUID owner, LivingEntity foe) {
        if (core.player(owner) == null || owner.equals(foe.getUniqueId())
                || foe instanceof Tameable pet && owner.equals(pet.getOwnerUniqueId())) {
            return;
        }
        memory.record(owner, foe.getUniqueId(), core.clock().now());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(EntityDeathEvent e) {
        memory.gone(e.getEntity().getUniqueId()); // players too
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        memory.gone(e.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent e) {
        memory.gone(e.getPlayer().getUniqueId());
    }

    // ------------------------------------------------------------------ what a guard drone may shoot

    static boolean guards(Drone d) {
        return d.attackMode() == AttackMode.GUARD;
    }

    /** The type's target rules as a guard drone uses them. */
    static Targeting targeting(Targeting t) {
        Set<String> excluded = new HashSet<>(t.excludedEntityTypes());
        excluded.retainAll(NEVER);
        return new Targeting(t.lineOfSight(), t.ignoreInvisible(), t.ignoreVanished(), t.ignoreCreative(),
                t.ignoreSpectator(), t.neverTargetOwner(), t.ignoreOwnerPets(), t.bypassPermission(), t.ignoreNamedMobs(),
                excluded, t.categoryOverrides(), t.keepTarget(), t.excludedRegions());
    }

    private long since() {
        return core.clock().now() - core.settings().guardForgetSeconds() * 20L;
    }

    /** True if this is a guard drone and its owner may not let drones shoot players, so {@code e} is off limits. */
    boolean forbidden(Drone d, UUID owner, LivingEntity e) {
        if (!guards(d) || !(e instanceof Player)) {
            return false;
        }
        Player p = core.platform().player(owner);
        return p == null || !p.hasPermission(DronesCore.PERM_TARGET_PLAYERS);
    }

    /** True if this drone guards and must not pick {@code e} on its own: no fight between it and the owner. */
    boolean holdsBack(Drone d, UUID owner, LivingEntity e) {
        return guards(d) && (!memory.remembers(owner, e.getUniqueId(), since()) || forbidden(d, owner, e));
    }

    /** Up to {@code max} of the owner's foes that {@code allowed} lets through, most recent first. */
    List<LivingEntity> targets(UUID owner, Location muzzle, int max, Predicate<LivingEntity> allowed) {
        List<LivingEntity> out = new ArrayList<>();
        for (UUID id : memory.foes(owner, since())) {
            LivingEntity e = core.platform().living(id);
            if (e == null || e.isDead() || !e.isValid() || !Flight.sameWorld(muzzle, e.getLocation())) {
                memory.forget(owner, id); // gone, or left this world
                continue;
            }
            if (allowed.test(e)) {
                out.add(e);
                if (out.size() >= max) {
                    break;
                }
            }
        }
        return out;
    }
}
