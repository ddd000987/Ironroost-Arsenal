package tw.sunlittown.ironroost;

import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.api.IronroostApi;
import tw.sunlittown.ironroost.api.UnitView;
import tw.sunlittown.ironroost.drone.Drone;
import tw.sunlittown.ironroost.drone.PlayerDrones;
import tw.sunlittown.ironroost.api.weapon.CustomDroneWeapon;
import tw.sunlittown.turrets.TurretsCore;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.type.TurretType;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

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
        var held = guns.hands().inHand(player);
        return held == null ? Optional.empty()
                : Optional.of(guns.view(held.type(), held.stack(), held.holder().reloading()));
    }

    @Override
    public List<String> gunTypes() {
        return List.copyOf(core.guns().registry().all().keySet());
    }

    @Override
    public boolean ready(Player player) {
        PlayerDrones s = core.drones().player(player.getUniqueId());
        return s != null && s.ready();
    }
}
