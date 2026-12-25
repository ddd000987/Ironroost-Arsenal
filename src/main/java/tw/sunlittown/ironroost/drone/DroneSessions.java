package tw.sunlittown.ironroost.drone;

import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.ironroost.store.ProfileRecord;
import tw.sunlittown.ironroost.store.StorageService;
import tw.sunlittown.ironroost.store.UnitRecord;
import tw.sunlittown.turrets.rule.TrustBook;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The players who are here and their drone data: read when a player arrives, put away and saved when they leave. Their
 * trusted list is part of that data.
 */
public final class DroneSessions implements TrustBook.Keeper {

    private final DronesCore core;
    private final Map<UUID, PlayerDrones> sessions = new LinkedHashMap<>();
    private long tokens;

    DroneSessions(DronesCore core) {
        this.core = core;
    }

    PlayerDrones get(UUID player) {
        return sessions.get(player);
    }

    Collection<PlayerDrones> all() {
        return sessions.values();
    }

    @Override
    public boolean ready(UUID player) {
        PlayerDrones s = sessions.get(player);
        return s != null && s.ready() && core.leases().ready(player);
    }

    @Override
    public boolean holds(UUID player) {
        return sessions.containsKey(player) || core.store() != null && core.store().unsaved(player);
    }

    @Override
    public void changed(UUID player) {
        PlayerDrones s = sessions.get(player);
        if (s != null) {
            core.capture(s);
        }
    }

    void clear() {
        sessions.clear();
    }

    /** A player joined: their data is LOADING until this server holds their lease and has read it. */
    public void playerJoined(Player p) {
        PlayerDrones old = sessions.get(p.getUniqueId());
        if (old != null) {
            // joined again without the quit reaching us (or the plugin restarted with them online): what the old
            // session changed since the last autosave is queued first, so the new read doesn't lose it
            if (old.ready()) {
                boolean out = old.active() != null;
                core.retract(old, null);
                old.setResumeRequested(out);
                core.capture(old);
            } else if (old.active() != null) {
                core.retract(old, null);
            }
            sessions.remove(p.getUniqueId());
            if (core.store() != null) {
                core.store().forget(p.getUniqueId(), old.drones().stream().map(Drone::id).toList());
            }
        }
        sessions.put(p.getUniqueId(), new PlayerDrones(p.getUniqueId(), p.getName(), ++tokens, core.turrets().trust()));
    }

    /** The player's data lease is held (at once with SQLite): read their data. */
    public void leaseReady(UUID player) {
        PlayerDrones s = sessions.get(player);
        if (s == null) {
            Player p = core.platform().player(player);
            if (p == null) {
                return;
            }
            s = new PlayerDrones(player, p.getName(), ++tokens, core.turrets().trust());
            sessions.put(player, s);
        }
        if (!s.ready()) {
            load(s);
        }
    }

    /** The player's lease was lost: their drone goes away and nothing of theirs is written until it is back. */
    public void leaseLost(UUID player) {
        PlayerDrones s = sessions.get(player);
        if (s == null) {
            return;
        }
        if (s.active() != null) {
            core.retract(s, null);
        }
        List<UUID> ids = s.drones().stream().map(Drone::id).toList();
        s.unload();
        s.bumpLoad();
        if (core.store() != null) {
            core.store().forget(player, ids);
        }
    }

    void load(PlayerDrones s) {
        StorageService storage = core.turrets().storage();
        if (storage == null || core.store() == null) {
            return;
        }
        s.setLoading(true);
        int seq = s.bumpLoad();
        UUID player = s.player();
        DroneStore st = core.store();
        core.platform().async(() -> {
            ProfileRecord profile;
            List<UnitRecord> records;
            String error = null;
            try {
                // writes of this player still waiting (they left and came back quickly) go first, so the read is current
                storage.queue().drain(true);
                if (st.unsaved(player)) {
                    // reading now would bring back what was taken out since the last save that worked
                    throw new IllegalStateException("their last changes are not saved yet");
                }
                profile = storage.units().loadProfile(player).orElse(null);
                records = storage.units().loadOwned(player, UnitKind.DRONE);
            } catch (SQLException | RuntimeException e) {
                profile = null;
                records = null;
                error = e.getMessage();
            }
            ProfileRecord fp = profile;
            List<UnitRecord> fr = records;
            String why = error;
            core.platform().sync(() -> loaded(s, seq, fp, fr, why));
        });
    }

    private void loaded(PlayerDrones s, int seq, ProfileRecord profile, List<UnitRecord> records, String error) {
        s.setLoading(false);
        if (sessions.get(s.player()) != s || s.loadSeq() != seq || !core.leases().ready(s.player()) || core.store() == null) {
            return; // the player left, lost the lease meanwhile, or a newer read started: this one is out of date
        }
        if (error != null) {
            s.setNextLoad(core.platform().nowMillis() + 5000);
            core.platform().logger().warning("Reading the drones of " + s.name() + " failed (" + error + "); trying again in 5 seconds.");
            return;
        }
        if (profile != null) {
            core.store().loaded(profile);
        }
        for (UnitRecord r : records) {
            core.store().loaded(r);
        }
        Player p = core.platform().player(s.player());
        s.loaded(profile, records, p == null ? null : p.getName());
        if (p != null) {
            core.refreshGroup(s);
            for (Drone d : s.drones()) {
                core.setLevels(s, d, d::level); // no higher than its type's levels, which may be fewer than when it was saved
            }
            core.platform().callEvent(new tw.sunlittown.ironroost.api.event.DroneDataLoadedEvent(p,
                    s.drones().stream().map(d -> core.view(s, d)).toList()));
        }
        if (s.resumeRequested() && core.settings().enabled()) {
            // (on a server with drones switched off the request is kept as it is, for the next server)
            if (core.settings().resumeOnJoin() && p != null && s.lastType() != null) {
                DronesCore.Answer a = core.bringOut(p, s.lastType());
                if (!a.ok()) {
                    core.tell(p, a);
                }
            }
            s.setResumeRequested(s.active() != null);
            core.capture(s);
        }
    }

    /**
     * A player left (or moved to another server): their drone is put away (and remembered, so it comes back where
     * they arrive) and their changes are queued. The caller then gives up their lease once these writes are done.
     */
    public void playerLeft(UUID player) {
        PlayerDrones s = sessions.remove(player);
        if (s == null) {
            return;
        }
        if (s.ready()) {
            boolean out = s.active() != null;
            core.retract(s, null);
            s.setResumeRequested(out);
            core.capture(s);
        } else if (s.active() != null) {
            core.retract(s, null);
        }
        if (core.store() != null) {
            core.store().forget(player, s.drones().stream().map(Drone::id).toList());
        }
    }

    /** The keys of a player's writes (to check they all went through before the lease is given up). */
    public List<String> writeKeys(UUID player, Collection<UUID> drones) {
        List<String> keys = new ArrayList<>();
        keys.add(DroneStore.PROFILE_PREFIX + player);
        for (UUID d : drones) {
            keys.add(DroneStore.DRONE_PREFIX + d);
        }
        return keys;
    }

    /** The database refused a write of this player's: read their data again. */
    void reread(UUID player) {
        PlayerDrones s = sessions.get(player);
        if (s == null || !core.leases().ready(player)) {
            return;
        }
        if (s.active() != null) {
            core.retract(s, null);
        }
        List<UUID> ids = s.drones().stream().map(Drone::id).toList();
        s.unload();
        if (core.store() != null) {
            core.store().forget(player, ids);
        }
        load(s);
    }
}
