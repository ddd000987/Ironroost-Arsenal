package tw.sunlittown.ironroost.drone;

import tw.sunlittown.ironroost.ammo.AmmoAccount;
import tw.sunlittown.ironroost.target.Priority;
import tw.sunlittown.ironroost.target.TargetCategory;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * One drone a player owns (one per type): what is saved about it, on this server, while its owner's data is here.
 * Changed only on the main thread; {@link DroneStore} turns it into a record to write. A drone exists from the first
 * time it is unlocked; when it is destroyed it may be locked again but keeps its row (and, by its type's rules, its
 * level and ammo).
 */
public final class Drone {

    /** Target-setting keys, the same ones turrets use (units.target_settings). */
    public static final String CATEGORY = "category.";
    public static final String PRIORITY = "priority";
    public static final String FIRST_ATTACKERS_ONLY = "first-attackers-only";
    /** The drone's {@link AttackMode}. */
    public static final String ATTACK_MODE = "attack-mode";

    private final UUID id;
    private final UUID owner;
    private String ownerName;
    private final String typeId;
    private int level;
    private boolean unlocked;
    private double damageTaken;
    private long wear;
    private final AmmoAccount ammo;
    private final Map<String, String> settings;
    private final Map<String, String> extras;
    /** When it was last hit by a player (server millis; 0 = not since its owner joined). Never saved. */
    private long lastHitMillis;

    public Drone(UUID id, UUID owner, String ownerName, String typeId, int level, boolean unlocked, double damageTaken,
                 long wear, AmmoAccount ammo, Map<String, String> settings, Map<String, String> extras) {
        this.id = id;
        this.owner = owner;
        this.ownerName = ownerName == null ? "?" : ownerName;
        this.typeId = typeId;
        this.level = Math.max(1, level);
        this.unlocked = unlocked;
        this.damageTaken = Math.max(0, damageTaken);
        this.wear = Math.max(0, wear);
        this.ammo = ammo;
        this.settings = new LinkedHashMap<>(settings);
        this.extras = new LinkedHashMap<>(extras);
    }

    /** A new drone for a player: level 1, full health, no ammo, shooting only monsters (plan 1.2). */
    public static Drone fresh(UUID owner, String ownerName, String typeId) {
        Map<String, String> s = new LinkedHashMap<>();
        for (TargetCategory c : TargetCategory.values()) {
            s.put(CATEGORY + c.key(), Boolean.toString(c == TargetCategory.MONSTERS));
        }
        s.put(PRIORITY, Priority.CLOSEST.name());
        return new Drone(UUID.randomUUID(), owner, ownerName, typeId, 1, true, 0, 0, AmmoAccount.empty(), s, Map.of());
    }

    public UUID id() { return id; }
    public UUID owner() { return owner; }
    public String ownerName() { return ownerName; }
    public void setOwnerName(String name) { if (name != null) ownerName = name; }
    public String typeId() { return typeId; }
    public int level() { return level; }
    public void setLevel(int level) { this.level = Math.max(1, level); }
    public boolean unlocked() { return unlocked; }
    public void setUnlocked(boolean unlocked) { this.unlocked = unlocked; }
    public double damageTaken() { return damageTaken; }
    public void setDamageTaken(double d) { this.damageTaken = Math.max(0, Double.isFinite(d) ? d : 0); }
    public long wear() { return wear; }
    public void setWear(long w) { this.wear = Math.max(0, w); }
    public AmmoAccount ammo() { return ammo; }
    public Map<String, String> settings() { return settings; }
    public Map<String, String> extras() { return extras; }

    /** Health left at this maximum. */
    public double health(double max) {
        return Math.max(0, max - damageTaken);
    }

    /** True if the owner switched this target group on (monsters only when never set). */
    public boolean targets(TargetCategory c) {
        String v = settings.get(CATEGORY + c.key());
        return v == null ? c == TargetCategory.MONSTERS : Boolean.parseBoolean(v);
    }

    public void setTargets(TargetCategory c, boolean on) {
        settings.put(CATEGORY + c.key(), Boolean.toString(on));
    }

    /** True if of the players it only attacks those who attacked first; null = never chosen (the server's default then). */
    public Boolean firstAttackersOnly() {
        String v = settings.get(FIRST_ATTACKERS_ONLY);
        return v == null ? null : Boolean.valueOf(v);
    }

    public void setFirstAttackersOnly(boolean only) {
        settings.put(FIRST_ATTACKERS_ONLY, Boolean.toString(only));
    }

    public Priority priority() {
        return Priority.parse(settings.get(PRIORITY), Priority.CLOSEST);
    }

    public long lastHitMillis() { return lastHitMillis; }
    public void setLastHitMillis(long t) { lastHitMillis = t; }

    /** The owner's attack mode for this drone; {@link AttackMode#ALERT} until they choose one. */
    public AttackMode attackMode() {
        AttackMode own = AttackMode.parse(settings.get(ATTACK_MODE));
        return own == null ? AttackMode.ALERT : own;
    }

    public void setAttackMode(AttackMode mode) {
        settings.put(ATTACK_MODE, mode.key());
    }

    public String shortId() {
        return id.toString().substring(0, 8);
    }
}
