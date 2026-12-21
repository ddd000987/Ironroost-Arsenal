package com.example.irtest;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import tw.sunlittown.ironroost.api.event.GunHitEvent;
import tw.sunlittown.ironroost.api.event.GunKillEvent;
import tw.sunlittown.ironroost.api.event.GunReloadEvent;
import tw.sunlittown.ironroost.api.event.GunShootEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * G06: an outside plugin's listener for the gun events (API 1.1). It only knows the public API; {@link ApiGunTest} starts
 * the server around it.
 */
public final class GunAddon implements Listener {
    final List<String> heard = new ArrayList<>();
    boolean refuseShots;
    boolean refuseReloads;
    boolean refuseHits;
    double damageFactor = 1;

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onShoot(GunShootEvent e) {
        heard.add("shoot " + e.gun().type() + " " + e.gun().magazine());
        if (refuseShots) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onHit(GunHitEvent e) {
        heard.add("hit " + e.gunType() + " " + e.zone() + " " + e.damage() + (e.explosion() ? " explosion" : ""));
        if (refuseHits) {
            e.setCancelled(true);
        }
        e.setDamage(e.damage() * damageFactor);
    }

    @EventHandler
    public void onKill(GunKillEvent e) {
        heard.add("kill " + e.gunType() + " " + e.victim().getType());
    }

    @EventHandler(ignoreCancelled = true)
    public void onReload(GunReloadEvent e) {
        heard.add("reload " + e.gun().type() + " " + e.ammo());
        if (refuseReloads) {
            e.setCancelled(true);
        }
    }

    /** A listener that never runs: it skips cancelled events and comes after the one that cancels. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void afterShoot(GunShootEvent e) {
        heard.add("shot went ahead");
    }
}
