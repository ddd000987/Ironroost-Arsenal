package tw.sunlittown.ironroost;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import tw.sunlittown.ironroost.ammo.AmmoItem;
import tw.sunlittown.ironroost.api.IronroostApi;
import tw.sunlittown.ironroost.api.ProtectionProvider;
import tw.sunlittown.ironroost.api.TargetRule;
import tw.sunlittown.ironroost.api.UnitView;
import tw.sunlittown.ironroost.drone.Drone;
import tw.sunlittown.ironroost.drone.PlayerDrones;
import tw.sunlittown.ironroost.gun.GunType;
import tw.sunlittown.ironroost.api.weapon.CustomDroneWeapon;
import tw.sunlittown.turrets.TurretsCore;
import tw.sunlittown.turrets.ammo.AmmoService;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.type.TurretType;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** The public API on top of the plugin's own parts (main thread, memory only). */
public final class IronroostApiImpl implements IronroostApi {

    private int addedWeapons;

    private final IronroostCore core;

    public IronroostApiImpl(IronroostCore core) {
        this.core = core;
    }

    @Override
    public String version() {
        return VERSION;
    }

    @Override
    public String serverId() {
        var storage = core.storage();
        return storage == null ? "standalone" : storage.serverId();
    }

    /** A read-only picture of a turret (shared with the events). */
    public static UnitView view(TurretsCore turrets, Turret t) {
        TurretType type = turrets.types().get(t.typeId());
        double max = turrets.health().max(t, type);
        double hp = Math.min(max, turrets.health().current(t, type));
        long capacity = type == null ? 0 : turrets.ammo().capacity(t, type);
        String server = turrets.storage() == null ? "standalone" : turrets.storage().serverId();
        return new UnitView(t.id(), t.owner(), UnitView.Kind.TURRET, t.typeId(), t.level(), Math.max(0, hp), Math.max(1, max),
                t.ammoAccount().total(), capacity, turrets.turrets().byId(t.id()) == t, server);
    }

    @Override
    public List<UnitView> turrets(UUID owner) {
        List<UnitView> out = new ArrayList<>();
        for (Turret t : core.turrets().turrets().ownedBy(owner)) {
            out.add(view(core.turrets(), t));
        }
        return List.copyOf(out);
    }

    @Override
    public List<UnitView> drones(UUID owner) {
        PlayerDrones s = core.drones().player(owner);
        if (s == null || !s.ready()) {
            return List.of();
        }
        return s.drones().stream().map(d -> core.drones().view(s, d)).toList();
    }

    @Override
    public Optional<UnitView> activeDrone(UUID owner) {
        PlayerDrones s = core.drones().player(owner);
        if (s == null || !s.ready() || s.active() == null) {
            return Optional.empty();
        }
        return Optional.of(core.drones().view(s, s.active().drone()));
    }

    @Override
    public Optional<UnitView> unit(UUID unitId) {
        Turret t = core.turrets().turrets().byId(unitId);
        if (t != null) {
            return Optional.of(view(core.turrets(), t));
        }
        for (PlayerDrones s : core.drones().players()) {
            if (!s.ready()) {
                continue;
            }
            for (Drone d : s.drones()) {
                if (d.id().equals(unitId)) {
                    return Optional.of(core.drones().view(s, d));
                }
            }
        }
        return Optional.empty();
    }

    @Override
    public List<String> droneTypes() {
        return List.copyOf(core.drones().types().keySet());
    }

    @Override
    public List<String> turretTypes() {
        return core.turrets().types().all().stream().map(TurretType::id).toList();
    }

    @Override
    public boolean registerDroneWeapon(String id, CustomDroneWeapon weapon) {
        if (weapon == null || id == null || !id.equalsIgnoreCase(weapon.id())) {
            return false;
        }
        boolean added = core.turrets().weapons().registerDroneOnly(id, new AddonWeapon(id.toLowerCase(java.util.Locale.ROOT), weapon));
        if (added) {
            addedWeapons++;
        }
        return added;
    }

    /** How many drone weapons other plugins added since the start. */
    public int addedWeapons() {
        return addedWeapons;
    }

    @Override
    public Optional<tw.sunlittown.ironroost.api.GunView> gun(org.bukkit.inventory.ItemStack item) {
        var guns = core.guns();
        if (item == null) {
            return Optional.empty();
        }
        return guns.port().read(item).flatMap(read -> {
            var type = guns.registry().get(read.stack().typeId());
            return type == null ? Optional.empty() : Optional.of(guns.view(type, read.stack(), false));
        });
    }

    @Override
    public Optional<tw.sunlittown.ironroost.api.GunView> heldGun(Player player) {
        var guns = core.guns();
        if (player == null || !guns.settings().enabled()) {
            return Optional.empty();
        }
        // only looked at: taking it in hand could write the item, end a zoom or let the off hand's gun go
        return guns.port().held(player, tw.sunlittown.ironroost.gun.Hand.MAIN).flatMap(item -> {
            var type = guns.registry().get(item.typeId());
            if (type == null) {
                return Optional.empty();
            }
            var holder = guns.holderIfAny(player.getUniqueId());
            boolean known = holder != null && holder.current() != null && holder.current().gunId().equals(item.gunId());
            return Optional.of(guns.view(type, known ? holder.current() : item, known && holder.reloading()));
        });
    }

    @Override
    public List<String> gunTypes() {
        return List.copyOf(core.guns().registry().all().keySet());
    }

    private void mainThread() {
        if (!core.platform().isMainThread()) {
            throw new IllegalStateException("Ironroost-Arsenal's API is for the server's main thread");
        }
    }

    @Override
    public boolean registerProtection(Plugin plugin, ProtectionProvider provider) {
        mainThread();
        return plugin != null && provider != null && core.turrets().addProtection(plugin, provider);
    }

    @Override
    public boolean registerTargetRule(Plugin plugin, TargetRule rule) {
        mainThread();
        return plugin != null && rule != null && core.turrets().targetRules().add(plugin, rule);
    }

    @Override
    public Optional<ItemStack> createGun(String type) {
        mainThread();
        var guns = core.guns();
        GunType t = type == null || !guns.settings().enabled() ? null : guns.registry().get(type);
        return t == null ? Optional.empty() : Optional.ofNullable(guns.newItem(t));
    }

    @Override
    public Optional<ItemStack> createTurret(String type, int level) {
        mainThread();
        TurretType t = type == null ? null : core.turrets().types().get(type);
        return t == null || level < 1 || level > t.maxLevel() ? Optional.empty()
                : Optional.ofNullable(core.turrets().service().newTurretItem(t, 1, level, null));
    }

    @Override
    public Optional<ItemStack> createAmmo(String kind, int amount) {
        mainThread();
        AmmoService ammo = core.turrets().ammo();
        AmmoItem a = kind == null ? null : ammo.catalog().sellable(kind.toLowerCase(Locale.ROOT));
        return a == null || amount < 1 || amount > ammo.stackSize(a) ? Optional.empty()
                : Optional.ofNullable(ammo.make(a, amount, null));
    }

    @Override
    public boolean setTurretLevel(UUID unitId, int level) {
        mainThread();
        Turret t = core.turrets().turrets().byId(unitId);
        TurretType type = t == null ? null : core.turrets().types().get(t.typeId());
        if (type == null || level < 1 || level > type.maxLevel()) {
            return false;
        }
        core.turrets().upgrades().setLevel(t, level);
        return true;
    }

    @Override
    public boolean addAmmo(UUID unitId, String kind, long rounds) {
        mainThread();
        AmmoService ammo = core.turrets().ammo();
        String code = kind == null ? "" : kind.toLowerCase(Locale.ROOT);
        if (rounds <= 0 || ammo.catalog().get(code) == null) {
            return false;
        }
        Turret t = core.turrets().turrets().byId(unitId);
        if (t != null) {
            TurretType type = core.turrets().types().get(t.typeId());
            if (type == null || !ammo.needsAmmo(type) || !ammo.rules(type).accepts(code, ammo.catalog())) {
                return false;
            }
            long total = t.ammoAccount().total();
            long add = Math.min(rounds, ammo.capacity(t, type) - total);
            return add > 0 && ammo.setByCommand(t, total + add);
        }
        return core.drones().addAmmo(unitId, code, rounds);
    }

    @Override
    public boolean removeTurret(UUID unitId) {
        mainThread();
        Turret t = core.turrets().turrets().byId(unitId);
        return t != null && core.turrets().service().discard(t);
    }

    @Override
    public boolean putAwayDrone(UUID owner) {
        mainThread();
        return core.drones().putAway(owner);
    }

    @Override
    public boolean repair(UUID unitId) {
        mainThread();
        Turret t = core.turrets().turrets().byId(unitId);
        if (t == null) {
            return core.drones().mend(unitId);
        }
        TurretType type = core.turrets().types().get(t.typeId());
        var health = core.turrets().health();
        if (!health.enabled(type) || health.damageTaken(t) <= 0 || tw.sunlittown.turrets.TurretService.blockWasGone(t)) {
            return false;
        }
        health.set(t, health.max(t, type));
        return true;
    }

    @Override
    public CompletableFuture<Boolean> unlockDrone(UUID player, String type) {
        mainThread();
        return core.drones().adminUnlock(player, type);
    }

    @Override
    public CompletableFuture<Boolean> lockDrone(UUID player, String type) {
        mainThread();
        return core.drones().adminLock(player, type);
    }

    @Override
    public CompletableFuture<Boolean> setDroneLevel(UUID player, String type, int level) {
        mainThread();
        return core.drones().adminSetLevel(player, type, level);
    }

    @Override
    public boolean ready(Player player) {
        PlayerDrones s = core.drones().player(player.getUniqueId());
        return s != null && s.ready();
    }
}
