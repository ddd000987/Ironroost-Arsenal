package tw.sunlittown.turrets.model;

import tw.sunlittown.ironroost.ammo.AmmoAccount;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * One placed turret. Everything here is saved (when it next fires lives in the turret loop's runtime table).
 * Later features keep their own per-turret values in {@link #data()} (saved as text) unless they
 * need a real field; add a field here and in TurretRecords when a value is read every tick.
 */
public final class Turret {

    private final UUID id;
    private String typeId;
    private final UUID owner;
    private String ownerName;
    private final BlockPos pos;
    private final long placedAt;
    private int level;
    private final AmmoAccount ammo;
    private final TargetSettings settings;
    private final Map<String, String> data = new LinkedHashMap<>();

    /** Not saved: a pulse has cut its power ({@code Outages}). */
    private boolean jammed;

    /** A turret holding {@code ammo} free rounds (see {@link AmmoAccount#ofFree}). */
    public Turret(UUID id, String typeId, UUID owner, String ownerName, BlockPos pos, long placedAt,
                  int level, long ammo, TargetSettings settings) {
        this(id, typeId, owner, ownerName, pos, placedAt, level, AmmoAccount.ofFree(Math.max(0, ammo)), settings);
    }

    public Turret(UUID id, String typeId, UUID owner, String ownerName, BlockPos pos, long placedAt,
                  int level, AmmoAccount ammo, TargetSettings settings) {
        this.id = Objects.requireNonNull(id);
        this.typeId = Objects.requireNonNull(typeId);
        this.owner = Objects.requireNonNull(owner);
        this.ownerName = ownerName == null ? "?" : ownerName;
        this.pos = Objects.requireNonNull(pos);
        this.placedAt = placedAt;
        this.level = Math.max(1, level);
        this.ammo = Objects.requireNonNull(ammo);
        this.settings = Objects.requireNonNull(settings);
    }

    public UUID id() { return id; }
    public String shortId() { return id.toString().substring(0, 8); }
    public String typeId() { return typeId; }
    public void setTypeId(String typeId) { this.typeId = Objects.requireNonNull(typeId); }
    public UUID owner() { return owner; }
    public String ownerName() { return ownerName; }
    public void setOwnerName(String ownerName) { this.ownerName = ownerName; }
    public BlockPos pos() { return pos; }
    public long placedAt() { return placedAt; }
    public int level() { return level; }
    public void setLevel(int level) { this.level = Math.max(1, level); }
    /** All rounds the turret holds (the sum of {@link #ammoAccount()}). */
    public long ammo() { return ammo.total(); }
    /** The turret's rounds by source. Only the ammo ledger changes them. */
    public AmmoAccount ammoAccount() { return ammo; }
    public TargetSettings settings() { return settings; }
    /** True while a pulse keeps it shut down, however its owner has set it. */
    public boolean jammed() { return jammed; }
    public void setJammed(boolean jammed) { this.jammed = jammed; }
    /** True if it is turned on and has power. */
    public boolean running() { return settings.enabled() && !jammed; }
    /** Free-form saved values for later features (key → text). */
    public Map<String, String> data() { return data; }
}
