package tw.sunlittown.turrets.model;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * One placed turret. Everything here is saved, except {@link #nextFireTick}.
 * Later features keep their own per-turret values in {@link #data()} (saved as text) unless they
 * need a real field; add a field here and in TurretStorage when a value is read every tick.
 */
public final class Turret {

    private final UUID id;
    private String typeId;
    private final UUID owner;
    private String ownerName;
    private final BlockPos pos;
    private final long placedAt;
    private int level;
    private long ammo;
    private final TargetSettings settings;
    private final Map<String, String> data = new LinkedHashMap<>();

    /** Not saved: the server tick at or after which the turret may fire again. */
    private long nextFireTick;

    public Turret(UUID id, String typeId, UUID owner, String ownerName, BlockPos pos, long placedAt,
                  int level, long ammo, TargetSettings settings) {
        this.id = Objects.requireNonNull(id);
        this.typeId = Objects.requireNonNull(typeId);
        this.owner = Objects.requireNonNull(owner);
        this.ownerName = ownerName == null ? "?" : ownerName;
        this.pos = Objects.requireNonNull(pos);
        this.placedAt = placedAt;
        this.level = Math.max(1, level);
        this.ammo = Math.max(0, ammo);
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
    public long ammo() { return ammo; }
    public void setAmmo(long ammo) { this.ammo = Math.max(0, ammo); }
    public TargetSettings settings() { return settings; }
    /** Free-form saved values for later features (key → text). */
    public Map<String, String> data() { return data; }
    public long nextFireTick() { return nextFireTick; }
    public void setNextFireTick(long tick) { this.nextFireTick = tick; }
}
