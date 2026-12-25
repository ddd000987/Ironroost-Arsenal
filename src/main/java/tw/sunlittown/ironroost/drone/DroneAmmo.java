package tw.sunlittown.ironroost.drone;

import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.ammo.AmmoItem;
import tw.sunlittown.ironroost.ammo.AmmoLedger;
import tw.sunlittown.ironroost.ammo.AmmoRules;
import tw.sunlittown.ironroost.store.StorageService;
import tw.sunlittown.ironroost.store.WriteQueue;
import tw.sunlittown.turrets.ammo.AmmoService;
import tw.sunlittown.turrets.model.BlockPos;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Ammo going into and out of drones by their owner's hand.
 */
public final class DroneAmmo {

    private final DronesCore core;

    DroneAmmo(DronesCore core) {
        this.core = core;
    }

    /** What every way of moving ammo into or out of a drone checks first; {@code refused} is null when it may go on. */
    private record AmmoAccess(PlayerDrones session, Drone drone, DronesCore.Answer refused) {
        static AmmoAccess no(String key, Object... placeholders) {
            return new AmmoAccess(null, null, DronesCore.Answer.no(key, placeholders));
        }
    }

    /** {@code putting}: items go into the drone, which must be unlocked and of a type that takes ammo. */
    private AmmoAccess ammoAccess(Player p, String typeId, boolean putting) {
        PlayerDrones s = core.player(p.getUniqueId());
        if (s == null || !s.ready()) {
            return AmmoAccess.no("syncing");
        }
        Drone d = core.chosen(s, typeId);
        if (d == null || putting && !d.unlocked()) {
            return AmmoAccess.no("locked", "type", String.valueOf(typeId == null ? s.lastType() : typeId));
        }
        if (putting && !takesAmmo(d)) {
            return AmmoAccess.no("no-ammo-needed");
        }
        StorageService storage = core.turrets().storage();
        if (storage == null || storage.closed() || storage.queue().failing()
                || storage.queue().heldBack(DroneStore.DRONE_PREFIX + d.id())) {
            // a write the database may refuse would bring the drone back without the items put in, or with the
            // items taken out
            return AmmoAccess.no("storage-busy");
        }
        return new AmmoAccess(s, d, null);
    }

    /** True if the drone's type needs or takes ammo. */
    public boolean takesAmmo(Drone d) {
        AmmoRules r = core.ammoRules(d);
        return r.required() || !r.order().isEmpty() || r.acceptAll();
    }

    /** Puts every kind of ammo the drone takes from the player's inventory in, as much as fits whole. */
    public DronesCore.Answer load(Player p, String typeId) {
        AmmoAccess access = ammoAccess(p, typeId, true);
        if (access.refused() != null) {
            return access.refused();
        }
        PlayerDrones s = access.session();
        Drone d = access.drone();
        AmmoService ammo = core.turrets().ammo();
        AmmoRules r = core.ammoRules(d);
        long cap = core.capacity(s, d);
        long items = 0;
        long rounds = 0;
        boolean full = false;
        for (AmmoItem kind : r.accepted(ammo.catalog())) {
            AmmoService.Exchange e = ammo.depositInto(p, d.ammo(), cap, r, kind, Integer.MAX_VALUE, -1);
            if (e.outcome() == AmmoLedger.Outcome.FULL) {
                full = true;
            } else if (e.outcome() == AmmoLedger.Outcome.BUSY) {
                return DronesCore.Answer.no("busy");
            }
            items += e.items();
            rounds += e.rounds();
        }
        if (items == 0) {
            return DronesCore.Answer.no(full ? "ammo-full" : "no-ammo-carried");
        }
        core.capture(s);
        return DronesCore.Answer.ok("loaded", "items", items, "rounds", rounds, "total", d.ammo().total(), "max", cap);
    }

    /**
     * Puts up to {@code maxItems} of the ammo in one place (an inventory slot, or
     * {@link tw.sunlittown.turrets.platform.PlayerItems#CURSOR}) into the drone, as many as fit whole.
     */
    public DronesCore.Answer loadFrom(Player p, String typeId, int source, int maxItems) {
        AmmoAccess access = ammoAccess(p, typeId, true);
        if (access.refused() != null) {
            return access.refused();
        }
        PlayerDrones s = access.session();
        Drone d = access.drone();
        AmmoService ammo = core.turrets().ammo();
        AmmoRules r = core.ammoRules(d);
        if (ammo.holdsBox(p, source)) {
            return loadBox(p, s, d, source);
        }
        var held = core.platform().inventories().slot(p, source);
        AmmoItem kind = r.accepted(ammo.catalog()).stream()
                .filter(a -> tw.sunlittown.turrets.platform.PlayerItems.ItemMatch.of(a).matches(held))
                .findFirst().orElse(null);
        if (kind == null) {
            return DronesCore.Answer.no("not-accepted");
        }
        long cap = core.capacity(s, d);
        AmmoService.Exchange e = ammo.depositInto(p, d.ammo(), cap, r, kind, maxItems, source);
        return switch (e.outcome()) {
            case DONE -> {
                core.capture(s);
                // "loaded-full": only part of what was asked for fitted
                boolean partly = e.items() < maxItems && AmmoLedger.room(d.ammo(), kind, cap) == 0;
                yield DronesCore.Answer.ok(partly ? "loaded-full" : "loaded", "items", e.items(), "rounds", e.rounds(),
                        "total", d.ammo().total(), "max", cap);
            }
            case FULL -> DronesCore.Answer.no("ammo-full");
            case BUSY, CLOSED -> DronesCore.Answer.no("busy");
            case NONE -> DronesCore.Answer.no("no-ammo-carried");
            case NOT_ACCEPTED -> DronesCore.Answer.no("not-accepted");
        };
    }

    /** The infinite ammo box placed by hand into a drone: one per drone, never by "put all in". */
    private DronesCore.Answer loadBox(Player p, PlayerDrones s, Drone d, int source) {
        AmmoService.Exchange e = core.turrets().ammo().depositBox(p, d.ammo(), source);
        return switch (e.outcome()) {
            case DONE -> {
                core.capture(s);
                yield DronesCore.Answer.ok("box-loaded");
            }
            case FULL -> DronesCore.Answer.no("box-already");
            case NONE -> DronesCore.Answer.no("no-ammo-carried");
            default -> DronesCore.Answer.no("busy");
        };
    }

    /** What menus and lists show as the drone's rounds: the count, or "infinite" while the box is in. */
    public Object ammoShown(Drone d) {
        return d.ammo().hasBox() ? tw.sunlittown.turrets.config.LocalText.key("ammo.infinite") : d.ammo().total();
    }

    /**
     * Takes everything that may come out of the drone into the player's inventory, as much as fits: the infinite ammo
     * box, and with {@code ammo.take-out} on every kind of ammo (free rounds never come out). The drone is saved without them before they are handed over (the write barrier); if the database
     * refuses that write, nothing is handed over.
     */
    public DronesCore.Answer unload(Player p, String typeId) {
        boolean ammoToo = core.turrets().ammo().config().takeOut();
        var catalog = core.turrets().ammo().catalog();
        List<AmmoItem> kinds = new java.util.ArrayList<>(ammoToo ? catalog.items().values() : List.of());
        kinds.add(catalog.box());
        AmmoAccess access = ammoAccess(p, typeId, false);
        if (access.refused() != null) {
            return access.refused();
        }
        PlayerDrones s = access.session();
        Drone d = access.drone();
        if (d.ammo().busy()) {
            return DronesCore.Answer.no("busy");
        }
        StorageService storage = core.turrets().storage();
        AmmoService ammo = core.turrets().ammo();
        AmmoService.Room room = ammo.room(p);
        Map<AmmoItem, Long> out = new LinkedHashMap<>();
        boolean full = false;
        for (AmmoItem a : kinds) {
            AmmoService.Exchange e = tw.sunlittown.ironroost.ammo.AmmoCatalog.BOX_ID.equals(a.id())
                    ? ammo.withdrawBox(d.ammo(), room) : ammo.withdrawFrom(p, d.ammo(), a, Long.MAX_VALUE, room);
            if (e.outcome() == AmmoLedger.Outcome.FULL) {
                full = true;
            } else if (e.items() > 0) {
                out.put(a, e.items());
            }
        }
        if (out.isEmpty()) {
            return DronesCore.Answer.no(full ? "inventory-full" : ammoToo ? "nothing-to-unload" : "ammo-stays-in");
        }
        long total = out.values().stream().mapToLong(Long::longValue).sum();
        long refusedBefore = core.store().refusals(d.id());
        UUID who = p.getUniqueId();
        core.capture(s);
        DroneStore st = core.store();
        BlockPos where = DronesCore.pos(p.getLocation());
        core.handOvers().hold(storage.queue(), DroneStore.DRONE_PREFIX + d.id(), who, outcome -> {
            Player now = core.platform().player(who);
            if (outcome != WriteQueue.Outcome.SAVED || st.refusals(d.id()) != refusedBefore) {
                // the database had another version: it is read again (rounds included), nothing is handed over
                if (now != null) {
                    core.lang().send(now, "drone.unload-refused");
                }
                return;
            }
            out.forEach((a, n) -> ammo.handOver(who, a, n, now == null ? where : DronesCore.pos(now.getLocation())));
            if (now != null) {
                core.lang().send(now, "drone.unloaded", "items", total, "total", d.ammo().total());
            }
        }, () -> {
            Player now = core.platform().player(who);
            if (now != null) {
                core.lang().send(now, "drone.unload-waiting");
            }
        });
        return DronesCore.Answer.ok("unloading", "items", total);
    }
}
