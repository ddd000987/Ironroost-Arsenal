package com.example.irtest;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import tw.sunlittown.ironroost.api.TargetRule;
import tw.sunlittown.ironroost.api.event.TurretDamageEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** The target rule example of docs/API.md, word for word. */
public final class Peacekeeping implements TargetRule, Listener {

    private final Map<UUID, Long> until = new HashMap<>();

    @Override
    public boolean mayAttack(Attempt attempt) {
        return !(attempt.target() instanceof Player player)
                || until.getOrDefault(player.getUniqueId(), 0L) > System.currentTimeMillis();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        if (event.getEntity() instanceof Player && event.getDamageSource().getCausingEntity() instanceof Player attacker) {
            remember(attacker);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTurretHit(TurretDamageEvent event) {
        if (event.damager() != null) {
            remember(event.damager());
        }
    }

    private void remember(Player attacker) {
        until.put(attacker.getUniqueId(), System.currentTimeMillis() + 30_000);
    }
}
