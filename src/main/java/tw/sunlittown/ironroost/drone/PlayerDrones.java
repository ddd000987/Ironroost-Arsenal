package tw.sunlittown.ironroost.drone;

import tw.sunlittown.ironroost.store.PackChoice;
import tw.sunlittown.ironroost.store.ProfileRecord;
import tw.sunlittown.ironroost.store.UnitRecord;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * One online player's drone data on this server (plan 6.2: LOADING → READY). Their data is LOADING until this server
 * holds their data lease and has read it; nothing of theirs can be summoned, bought or changed before. A load started
 * for an earlier visit (or before the lease was lost) carries an older {@link #token()} and is thrown away when it
 * finishes. Main thread only.
 */
public final class PlayerDrones {

    public enum State { LOADING, READY }

    private final UUID player;
    private final long token;
    private State state = State.LOADING;
    private String name;
    /** The group an admin set (saved with the profile). */
    private String group = "default";
    /** The group from a permission (config.yml drones.permission-groups), or null; checked again every second. */
    private String permissionGroup;
    private String lastType;
    private boolean resumeRequested;
    private PackChoice packChoice = PackChoice.UNASKED;
    /** The player's friends: id → last known name. */
    private final Map<UUID, String> friends = new LinkedHashMap<>();
    private final Map<String, Drone> drones = new LinkedHashMap<>();
    private ActiveDrone active;
    private boolean loading;
    private long nextLoad;
    private int loadSeq;

    PlayerDrones(UUID player, String name, long token) {
        this.player = player;
        this.name = name == null ? "?" : name;
        this.token = token;
    }

    public UUID player() { return player; }
    public long token() { return token; }
    public State state() { return state; }
    public boolean ready() { return state == State.READY; }
    public String name() { return name; }
    /** The group whose numbers and prices this player's drones use: a permission group first, else the one set. */
    public String group() { return permissionGroup != null ? permissionGroup : group; }
    /** The group an admin set (saved), whatever permission groups say. */
    public String savedGroup() { return group; }
    void setSavedGroup(String g) { group = g == null || g.isBlank() ? "default" : g; }
    void setPermissionGroup(String g) { permissionGroup = g; }
    public String lastType() { return lastType; }
    public ActiveDrone active() { return active; }

    void setActive(ActiveDrone a) {
        this.active = a;
        if (a != null) {
            lastType = a.drone().typeId();
        }
    }

    boolean loading() { return loading; }
    void setLoading(boolean b) { loading = b; }
    long nextLoad() { return nextLoad; }
    /** Which read of the data is the current one: a read that finishes after a newer one started is thrown away. */
    int loadSeq() { return loadSeq; }
    int bumpLoad() { return ++loadSeq; }
    void setNextLoad(long t) { nextLoad = t; }

    /** The player's drone of a type, or null if they never unlocked one. */
    public Drone drone(String typeId) {
        return typeId == null ? null : drones.get(typeId.toLowerCase(Locale.ROOT));
    }

    public Collection<Drone> drones() {
        return drones.values();
    }

    void put(Drone d) {
        drones.put(d.typeId().toLowerCase(Locale.ROOT), d);
    }

    void remove(Drone d) {
        drones.remove(d.typeId().toLowerCase(Locale.ROOT), d);
    }

    public Map<UUID, String> friends() {
        return friends;
    }

    public boolean isFriend(UUID other) {
        return friends.containsKey(other);
    }

    /** Puts what was read from the database in (the profile may be null for a player seen for the first time). */
    void loaded(ProfileRecord profile, List<UnitRecord> records, String currentName) {
        drones.clear();
        friends.clear();
        if (profile != null) {
            group = profile.groupId() == null || profile.groupId().isBlank() ? "default" : profile.groupId();
            lastType = profile.lastDroneType();
            resumeRequested = profile.resumeRequested();
            packChoice = profile.packChoice();
            for (UnitRecord.TrustEntry t : profile.friends()) {
                friends.put(t.member(), t.name());
            }
        }
        for (UnitRecord r : records) {
            put(DroneRecords.fromRecord(r));
        }
        if (currentName != null) {
            name = currentName;
            for (Drone d : drones.values()) {
                d.setOwnerName(currentName);
            }
        }
        state = State.READY;
    }

    /** The lease was lost or the data is read again: back to LOADING, with nothing kept. */
    void unload() {
        state = State.LOADING;
        drones.clear();
        friends.clear();
        active = null;
    }

    boolean resumeRequested() { return resumeRequested; }
    void setResumeRequested(boolean b) { resumeRequested = b; }
    PackChoice packChoice() { return packChoice; }
    void setPackChoice(PackChoice c) { packChoice = c; }

    /** The profile as it is now, to save. */
    ProfileRecord profile() {
        List<UnitRecord.TrustEntry> list = new ArrayList<>();
        for (Map.Entry<UUID, String> e : friends.entrySet()) {
            list.add(new UnitRecord.TrustEntry(e.getKey(), e.getValue(), ""));
        }
        return new ProfileRecord(player, group, lastType, resumeRequested, list, packChoice, 0);
    }
}
