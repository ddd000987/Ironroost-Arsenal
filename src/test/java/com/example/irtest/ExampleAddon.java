package com.example.irtest;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import tw.sunlittown.ironroost.api.IronroostApi;
import tw.sunlittown.ironroost.api.UnitView;
import tw.sunlittown.ironroost.api.event.DroneBuyEvent;
import tw.sunlittown.ironroost.api.event.DroneDataLoadedEvent;
import tw.sunlittown.ironroost.api.event.DroneSummonEvent;
import tw.sunlittown.ironroost.api.event.TurretDamageEvent;
import tw.sunlittown.ironroost.api.event.TurretPlaceEvent;
import tw.sunlittown.ironroost.api.event.TurretPrePlaceEvent;
import tw.sunlittown.ironroost.api.event.TurretRemoveEvent;
import tw.sunlittown.ironroost.api.event.UnitDamageEvent;
import tw.sunlittown.ironroost.api.event.UnitFireEvent;
import tw.sunlittown.ironroost.api.event.UnitHitEvent;
import tw.sunlittown.ironroost.api.event.UnitKillEvent;
import tw.sunlittown.ironroost.api.event.UnitUpgradeEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * A stand-in for another server's plugin that uses Ironroost-Arsenal: it may only use the public API (the api packages and
 * the drone weapon interfaces) and Bukkit, which ExternalApiTest checks. In a real plugin it would get the API with
 * {@code IronroostApi.get()} in onEnable and register itself with the plugin manager.
 */
public final class ExampleAddon implements Listener {

    final IronroostApi api;
    final List<String> heard = new ArrayList<>();
    /** Drone types this addon won't let anyone buy (to show a cancelled event). */
    final List<String> banned = new ArrayList<>();
    int maxLevel = Integer.MAX_VALUE;
    /** No turrets or drones come out here while set. */
    boolean closed;
    /** What turret and drone hits are multiplied by; 0 spares everyone. */
    double damageFactor = 1;
    final List<UnitDamageEvent> damage = new ArrayList<>();
    final List<TurretDamageEvent> turretHits = new ArrayList<>();
    final List<TurretRemoveEvent> removed = new ArrayList<>();
    /** What is done about a hit on a turret. */
    Consumer<TurretDamageEvent> onTurretHit = e -> { };

    public ExampleAddon(IronroostApi api) {
        this.api = api;
    }

    public boolean enable() {
        return api.version().startsWith("1.") && api.registerDroneWeapon("sparkler", new SparklerWeapon());
    }

    @EventHandler(ignoreCancelled = true)
    public void onBuy(DroneBuyEvent e) {
        if (banned.contains(e.type())) {
            e.setCancelled(true);
            heard.add("buy-refused " + e.type());
        } else {
            heard.add("buy " + e.type());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onUpgrade(UnitUpgradeEvent e) {
        if (e.toLevel() > maxLevel) {
            e.setCancelled(true);
        }
        heard.add("upgrade " + e.unit().type() + " " + e.toLevel());
    }

    @EventHandler
    public void onFire(UnitFireEvent e) {
        heard.add("fire " + e.unit().kind() + " " + e.unit().type());
    }

    @EventHandler
    public void onHit(UnitHitEvent e) {
        heard.add("hit " + e.unit().type());
    }

    @EventHandler
    public void onKill(UnitKillEvent e) {
        heard.add("kill " + e.unit().type());
    }

    @EventHandler
    public void onPrePlace(TurretPrePlaceEvent e) {
        if (closed) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onSummon(DroneSummonEvent e) {
        heard.add("summon " + e.drone().type() + " " + e.reason());
        if (closed) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onDamage(UnitDamageEvent e) {
        damage.add(e);
        e.setDamage(e.damage() * damageFactor);
    }

    @EventHandler
    public void onTurretDamage(TurretDamageEvent e) {
        turretHits.add(e);
        onTurretHit.accept(e);
    }

    @EventHandler
    public void onLoaded(DroneDataLoadedEvent e) {
        heard.add("loaded " + e.drones().size());
    }

    @EventHandler
    public void onPlace(TurretPlaceEvent e) {
        heard.add("place " + e.turret().type());
    }

    @EventHandler
    public void onRemove(TurretRemoveEvent e) {
        heard.add("remove " + e.turret().type());
        removed.add(e);
    }

    /** What a scoreboard plugin might show. */
    public String describe(java.util.UUID player) {
        StringBuilder b = new StringBuilder();
        for (UnitView v : api.drones(player)) {
            b.append(v.type()).append(" lv").append(v.level()).append(' ');
        }
        api.activeDrone(player).ifPresent(v -> b.append("out:").append(v.type()));
        return b.toString().trim();
    }
}
