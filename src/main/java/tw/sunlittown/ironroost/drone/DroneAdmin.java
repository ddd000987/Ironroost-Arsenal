package tw.sunlittown.ironroost.drone;

import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.ironroost.store.LeaseRepository;
import tw.sunlittown.ironroost.store.ProfileRecord;
import tw.sunlittown.ironroost.store.StorageService;
import tw.sunlittown.ironroost.store.UnitRecord;
import tw.sunlittown.ironroost.store.WriteResult;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.ironroost.weapon.UpgradeTrack;

import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Admin changes to a player's drone data (unlock, lock, level, group), for players online here and offline alike.
 * A player online here is changed in memory like any change of theirs. Anyone else is changed
 * in the database in one write per row, checked against the revision just read, so a write that raced with another
 * one is refused and tried once more instead of overwriting it. In a shared database a player who is online on
 * another server is not changed from here: their server holds their data, so the admin is told to run the command
 * there.
 */
final class DroneAdmin {

    /** One change. {@code type} is a drone type (null for a group change); {@code value} a level or a group;
     * {@code track} the one upgrade a level is for (null = all of them). */
    record Edit(Kind kind, String type, String value, UpgradeTrack track) {
        Edit(Kind kind, String type, String value) {
            this(kind, type, value, null);
        }

        enum Kind { UNLOCK, LOCK, SET_LEVEL, GROUP }
    }

    private final DronesCore core;

    DroneAdmin(DronesCore core) {
        this.core = core;
    }

    /**
     * Applies the change for the named player and reports the answer to {@code done} on the main thread (at once for a
     * player online here, after the database work otherwise).
     */
    void apply(String playerName, Edit edit, Consumer<DronesCore.Answer> done) {
        Platform platform = core.platform();
        Player online = platform.player(playerName);
        if (online != null) {
            done.accept(online(online, edit));
            return;
        }
        away(platform.knownPlayer(playerName), playerName, edit, done);
    }

    /** The same by id. */
    void apply(UUID player, Edit edit, Consumer<DronesCore.Answer> done) {
        Platform platform = core.platform();
        Player online = platform.player(player);
        if (online != null) {
            done.accept(online(online, edit));
            return;
        }
        away(platform.knownPlayer(player), player.toString(), edit, done);
    }

    /** For a player who isn't online here; {@code k} is null if this server has never seen them. */
    private void away(Platform.KnownPlayer k, String asked, Edit edit, Consumer<DronesCore.Answer> done) {
        Platform platform = core.platform();
        if (k == null) {
            done.accept(DronesCore.Answer.no("unknown-player", "player", asked));
            return;
        }
        if (edit.type() != null && core.type(edit.type()) == null) {
            done.accept(DronesCore.Answer.no("unknown-type", "type", edit.type()));
            return;
        }
        StorageService storage = core.turrets().storage();
        if (storage == null || storage.closed()) {
            done.accept(DronesCore.Answer.no("storage-busy"));
            return;
        }
        String here = storage.serverId();
        platform.async(() -> {
            DronesCore.Answer a;
            try {
                a = offline(storage, here, k.id(), k.name(), edit);
            } catch (SQLException | RuntimeException e) {
                a = DronesCore.Answer.no("admin.failed", "error", String.valueOf(e.getMessage()));
            }
            DronesCore.Answer answer = a;
            platform.sync(() -> done.accept(answer));
        });
    }

    private DronesCore.Answer online(Player p, Edit edit) {
        PlayerDrones s = core.player(p.getUniqueId());
        return switch (edit.kind()) {
            case UNLOCK -> core.unlock(p, edit.type());
            case LOCK -> core.lock(p, edit.type());
            case SET_LEVEL -> {
                if (s == null || !s.ready()) {
                    yield DronesCore.Answer.no("target-syncing", "player", p.getName());
                }
                Drone d = s.drone(edit.type());
                if (d == null || core.type(edit.type()) == null) {
                    yield DronesCore.Answer.no("not-unlocked", "player", p.getName(), "type", edit.type());
                }
                int level = Integer.parseInt(edit.value());
                if (edit.track() != null && !core.type(edit.type()).def().upgrades(s.group()).tracks().contains(edit.track())) {
                    yield DronesCore.Answer.no("admin.no-upgrade", "type", d.typeId(), "what", edit.track().id());
                }
                int set = edit.track() == null ? core.setLevel(s, d, level) : core.setLevel(s, d, edit.track(), level);
                yield levelSet(edit, p.getName(), set);
            }
            case GROUP -> {
                if (s == null || !s.ready()) {
                    yield DronesCore.Answer.no("target-syncing", "player", p.getName());
                }
                core.setSavedGroup(s, edit.value());
                yield DronesCore.Answer.ok("admin.group-set", "player", p.getName(), "group", edit.value(),
                        "effective", s.group());
            }
        };
    }

    /** Off the main thread: the database change for a player who isn't online here. */
    private DronesCore.Answer offline(StorageService storage, String here, UUID owner, String name, Edit edit) throws SQLException {
        // this server's own writes of the player (they may have just left) go first
        storage.queue().drain(true);
        LeaseRepository leases = storage.leaseRepository();
        if (leases != null) {
            Optional<LeaseRepository.Lease> holder = leases.holder(owner);
            if (holder.isPresent() && holder.get().live()) {
                String server = holder.get().serverId();
                return server.equals(here) ? DronesCore.Answer.no("target-syncing", "player", name)
                        : DronesCore.Answer.no("admin.online-elsewhere", "player", name, "server", server);
            }
        }
        int[] level = {0};
        for (int attempt = 0; attempt < 2; attempt++) {
            WriteResult r = switch (edit.kind()) {
                case GROUP -> writeGroup(storage, owner, edit.value());
                default -> writeDrone(storage, here, owner, name, edit, level);
            };
            if (level[0] < 0) {
                return DronesCore.Answer.no("admin.no-upgrade", "type", edit.type(), "what", edit.track().id());
            }
            if (r == null) {
                return DronesCore.Answer.no(edit.kind() == Edit.Kind.UNLOCK ? "already-unlocked" : "not-unlocked",
                        "player", name, "type", String.valueOf(edit.type()));
            }
            if (r == WriteResult.DONE) {
                return switch (edit.kind()) {
                    case UNLOCK -> DronesCore.Answer.ok("admin.unlocked-offline", "player", name, "type", edit.type());
                    case LOCK -> DronesCore.Answer.ok("admin.locked-offline", "player", name, "type", edit.type());
                    case SET_LEVEL -> levelSet(edit, name, level[0]);
                    case GROUP -> DronesCore.Answer.ok("admin.group-set", "player", name, "group", edit.value(), "effective",
                            edit.value());
                };
            }
            // STALE: someone wrote first; read again and try once more
        }
        return DronesCore.Answer.no("admin.busy", "player", name);
    }

    private DronesCore.Answer levelSet(Edit edit, String player, int level) {
        return edit.track() == null ? DronesCore.Answer.ok("admin.level-set", "player", player, "type", edit.type(), "level", level)
                : DronesCore.Answer.ok("admin.upgrade-set", "player", player, "type", edit.type(), "what",
                        core.trade().upgradeName(edit.track()), "level", level);
    }

    private int clampLevel(String type, int level, String group) {
        DroneType t = core.type(type);
        int max = t == null ? Math.max(1, level) : t.def().maxLevel(group);
        return Math.max(1, Math.min(level, max));
    }

    /**
     * The drone row changed as asked; null when there is nothing to change (already unlocked, nothing to lock). For a
     * level, {@code level[0]} is the level written (kept within the levels of the player's own group).
     */
    private WriteResult writeDrone(StorageService storage, String here, UUID owner, String name, Edit edit, int[] level)
            throws SQLException {
        String type = edit.type().toLowerCase(java.util.Locale.ROOT);
        UnitRecord found = null;
        for (UnitRecord r : storage.units().loadOwned(owner, UnitKind.DRONE)) {
            if (r.typeId().equalsIgnoreCase(type)) {
                found = r;
            }
        }
        String group = storage.units().loadProfile(owner).map(ProfileRecord::groupId).orElse("default");
        final Drone d;
        long expected;
        if (found == null) {
            if (edit.kind() != Edit.Kind.UNLOCK) {
                return null;
            }
            d = Drone.fresh(owner, name, type);
            if (core.settings().players().peacekeepingDefault()) {
                d.setFirstAttackersOnly(true);
            }
            expected = 0;
        } else {
            d = DroneRecords.fromRecord(found);
            expected = found.revision();
            switch (edit.kind()) {
                case UNLOCK -> {
                    if (d.unlocked()) {
                        return null;
                    }
                    d.setUnlocked(true);
                }
                case LOCK -> {
                    if (!d.unlocked()) {
                        return null;
                    }
                    d.setUnlocked(false);
                }
                case SET_LEVEL -> {
                    int to = clampLevel(type, Integer.parseInt(edit.value()), group);
                    DroneType t = core.type(type);
                    if (edit.track() == null || t == null) {
                        d.setLevel(to);
                        level[0] = d.level();
                    } else {
                        var up = t.def().upgrades(group);
                        if (!up.tracks().contains(edit.track())) {
                            level[0] = -1;
                            return null;
                        }
                        DronesCore.apply(d, up, u -> u == edit.track() ? to : d.level(u));
                        level[0] = up.clamp(edit.track(), to);
                    }
                }
                default -> { }
            }
        }
        return storage.units().save(DroneRecords.toRecord(d, expected + 1), expected, here);
    }

    private WriteResult writeGroup(StorageService storage, UUID owner, String group) throws SQLException {
        Optional<ProfileRecord> p = storage.units().loadProfile(owner);
        long expected = p.map(ProfileRecord::revision).orElse(0L);
        ProfileRecord next = p.map(old -> new ProfileRecord(owner, group, old.lastDroneType(), old.resumeRequested(), old.trusted(),
                old.packChoice(), expected + 1)).orElse(new ProfileRecord(owner, group, null, false, List.of(), 1));
        return storage.units().saveProfile(next, expected);
    }
}
