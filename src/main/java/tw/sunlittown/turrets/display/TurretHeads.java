package tw.sunlittown.turrets.display;

import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.turrets.TurretService;
import tw.sunlittown.turrets.combat.CombatHooks;
import tw.sunlittown.turrets.combat.FireContext;
import tw.sunlittown.turrets.config.Merge;
import tw.sunlittown.turrets.health.TurretHealth;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.platform.Visuals;
import tw.sunlittown.turrets.store.TurretRegistry;
import tw.sunlittown.turrets.type.TurretType;
import tw.sunlittown.turrets.type.TypeRegistry;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The turning part on top of a turret (an item shown with a Display entity): it turns to face what the turret
 * shoots at, and can slowly spin while idle. Switched off with config.yml {@code animations.enabled}, or per
 * type with {@code head.enabled}.
 */
public final class TurretHeads {

    public record Config(boolean enabled, int turnTicks, double idleSpinPerSecond, double idleAfterSeconds,
                         double siegePitch) {
    }

    /** The head item of each attack when a type file doesn't name one. */
    static final Map<String, String> DEFAULT_ITEMS = Map.of("hitscan", "CROSSBOW", "siege", "DISPENSER",
            "slowness", "BLUE_ICE", "healing", "GOLDEN_APPLE");

    /** Bundled turret types and the base head item each bundled custom model targets. */
    static final Map<String, String> BUNDLED_HEAD_ITEMS = Map.of(
            "burst", "CROSSBOW",
            "siege", "DISPENSER",
            "healing", "GOLDEN_APPLE",
            "slowness", "BLUE_ICE");

    static final float IDLE_SCAN_AMPLITUDE_DEGREES = 15f;
    static final double IDLE_SCAN_STEP_RADIANS = Math.PI / 3.0;
    static final float DEFAULT_RECOIL = 0.08f;
    static final float SIEGE_RECOIL = 0.12f;
    /** The longest a head moves back after a shot before it returns, also with a slower {@code turn-ticks}. */
    static final int RECOIL_TICKS = 4;
    /** How far a large turret's barrel reaches from the point its head turns about, in blocks. */
    static final double BARREL_LENGTH = 1.2;
    static final double LOW_HEALTH_SMOKE_RATIO = 0.25;
    static final String LOW_HEALTH_SMOKE_PARTICLE = "SMOKE";
    static final int LOW_HEALTH_SMOKE_COUNT = 2;
    static final double LOW_HEALTH_SMOKE_SPREAD = 0.15;

    private record HealthView(boolean enabled, double defaultMax) {
        static final HealthView DEFAULT = new HealthView(true, 40.0);
    }

    private final Platform platform;
    private final TurretRegistry turrets;
    private final TypeRegistry types;
    private Config config;
    private Map<String, Visuals.HeadStyle> styles = Map.of();
    private HealthView defaultHealth = HealthView.DEFAULT;
    private Map<String, HealthView> healthByType = Map.of();
    private final Map<UUID, Long> lastAim = new HashMap<>();
    private final Map<UUID, Float> yaw = new HashMap<>();
    private final Map<UUID, Float> pitch = new HashMap<>();
    private final Map<UUID, Float> anchorYaw = new HashMap<>();
    private final Map<UUID, Integer> scanStep = new HashMap<>();
    /** Heads pushed back by a shot, and the ticks until each one returns. */
    private final Map<UUID, Integer> recoiling = new HashMap<>();

    public TurretHeads(Platform platform, TurretRegistry turrets, TypeRegistry types, TurretService service) {
        this.platform = platform;
        this.turrets = turrets;
        this.types = types;
        service.forgetListeners.add(t -> {
            platform.visuals().forgetTurret(t.id(), t.pos());
            lastAim.remove(t.id());
            yaw.remove(t.id());
            pitch.remove(t.id());
            anchorYaw.remove(t.id());
            scanStep.remove(t.id());
            recoiling.remove(t.id());
        });
    }

    static String defaultCustomModelData(String turretId, String item, String itemModel) {
        if (turretId == null || item == null || (itemModel != null && !itemModel.isBlank())) {
            return "";
        }
        String id = turretId.toLowerCase(Locale.ROOT);
        String expectedItem = BUNDLED_HEAD_ITEMS.get(id);
        if (expectedItem != null && expectedItem.equalsIgnoreCase(item.trim())) {
            return "ironroost:turret/" + id;
        }
        return "";
    }

    private static float wrapYaw(float degrees) {
        return ((degrees % 360f) + 540f) % 360f - 180f;
    }

    public void load(YamlConfiguration file, Collection<TurretType> all, List<String> problems) {
        ConfigurationSection s = file.getConfigurationSection("animations");
        if (s == null) {
            s = new MemoryConfiguration();
        }
        String w = "config.yml animations";
        config = new Config(s.getBoolean("enabled", true),
                (int) Merge.clamp(s, "turn-ticks", 4, 0, 59, problems, w),
                Merge.clamp(s, "idle-spin-degrees-per-second", 0, -720, 720, problems, w),
                Merge.clamp(s, "idle-after-seconds", 3, 0, 3600, problems, w),
                Merge.clamp(s, "siege-pitch", -35, -90, 90, problems, w));
        ConfigurationSection health = file.getConfigurationSection("health");
        boolean globalHealthEnabled = health == null || health.getBoolean("enabled", true);
        double globalDefaultMax = health == null ? 40.0 : Math.max(1.0, health.getDouble("default-max-health", 40.0));
        defaultHealth = new HealthView(globalHealthEnabled, globalDefaultMax);
        Map<String, Visuals.HeadStyle> m = new HashMap<>();
        Map<String, HealthView> hm = new HashMap<>();
        for (TurretType t : all) {
            ConfigurationSection ownHealth = t.section() == null ? null : t.section().getConfigurationSection("health");
            if (ownHealth != null) {
                boolean enabled = ownHealth.contains("enabled")
                        ? ownHealth.getBoolean("enabled", globalHealthEnabled)
                        : globalHealthEnabled;
                double max = ownHealth.contains("default-max-health")
                        ? Math.max(1.0, ownHealth.getDouble("default-max-health", globalDefaultMax))
                        : globalDefaultMax;
                hm.put(t.id(), new HealthView(enabled, max));
            }
            ConfigurationSection h = t.section() == null ? null : t.section().getConfigurationSection("head");
            if (h == null) {
                h = new MemoryConfiguration(); // types written before heads existed get the usual look
            }
            if (!h.getBoolean("enabled", true)) {
                continue;
            }
            String where = "turrets/" + t.id() + ".head";
            String item = h.getString("item", DEFAULT_ITEMS.getOrDefault(t.attack(), "CROSSBOW"));
            String itemModel = h.getString("item-model", "");
            String customModelData = h.contains("custom-model-data")
                    ? h.getString("custom-model-data", "")
                    : defaultCustomModelData(t.id(), item, itemModel);
            m.put(t.id(), new Visuals.HeadStyle(item, itemModel, customModelData,
                    Merge.clamp(h, "height", 1.3, -2, 5, problems, where),
                    (float) Merge.clamp(h, "scale", 0.5, 0.05, 5, problems, where)));
        }
        styles = Map.copyOf(m);
        healthByType = Map.copyOf(hm);
        platform.visuals().removeAllHeads();
        yaw.clear();
        pitch.clear();
        anchorYaw.clear();
        scanStep.clear();
        recoiling.clear();
    }

    public Config config() {
        return config;
    }

    public Visuals.HeadStyle style(TurretType type) {
        return type == null ? null : styles.get(type.id());
    }

    /** True if turrets of this type are shown with the large models: about two blocks tall, covering their block. */
    public boolean isLarge(TurretType type) {
        Visuals.HeadStyle style = config == null || !config.enabled() ? null : style(type);
        return style != null && style.large();
    }

    /** The end of a large turret's barrel when it faces its first target, never past the middle of the way there. */
    private Location barrelEnd(FireContext ctx) {
        if (ctx.muzzle() == null || ctx.targets().isEmpty() || !isLarge(ctx.type())) {
            return null;
        }
        Aim aim = aim(ctx.muzzle(), ctx.targets().getFirst(), "siege".equals(ctx.type().attack()));
        if (aim == null) {
            return null;
        }
        double length = Math.min(BARREL_LENGTH, aim.distance() / 2);
        double y = Math.toRadians(aim.yaw()), p = Math.toRadians(aim.pitch());
        return ctx.muzzle().clone().add(-Math.sin(y) * Math.cos(p) * length, -Math.sin(p) * length,
                Math.cos(y) * Math.cos(p) * length);
    }

    public void register(CombatHooks hooks) {
        hooks.barrelEnd = this::barrelEnd;
        hooks.afterFire.add(new CombatHooks.AfterFire() {
            public String id() { return "turret-heads"; }
            public void afterFire(FireContext ctx, int shots, int hits) {
                if (!config.enabled() || ctx.targets().isEmpty() || style(ctx.type()) == null) {
                    return;
                }
                aimAt(ctx.turret(), ctx.muzzle(), ctx.targets().get(0), "siege".equals(ctx.type().attack()));
            }
        });
    }

    private record Aim(float yaw, float pitch, double distance) {
    }

    private Aim aim(Location from, LivingEntity target, boolean lob) {
        Location to = target.getLocation();
        if (from == null || to == null) {
            return null;
        }
        double dx = to.getX() - from.getX();
        double dy = to.getY() + Math.max(0.5, target.getHeight()) / 2 - from.getY();
        double dz = to.getZ() - from.getZ();
        float y = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float p = lob ? (float) config.siegePitch()
                : (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        return new Aim(y, p, Math.sqrt(dx * dx + dy * dy + dz * dz));
    }

    void aimAt(Turret t, Location from, LivingEntity target, boolean lob) {
        Aim aim = aim(from, target, lob);
        if (aim == null) {
            return;
        }
        float y = aim.yaw(), p = aim.pitch();
        yaw.put(t.id(), y);
        pitch.put(t.id(), p);
        anchorYaw.put(t.id(), y);
        scanStep.remove(t.id());
        recoiling.put(t.id(), recoilTicks());
        lastAim.put(t.id(), platform.nowMillis());
        platform.visuals().aim(t.id(), y, p, config.turnTicks(), lob ? SIEGE_RECOIL : DEFAULT_RECOIL);
    }

    /** True while the turret's head is pushed back by a shot. */
    boolean recoiling(UUID turret) {
        return recoiling.containsKey(turret);
    }

    private int recoilTicks() {
        return Math.max(1, Math.min(config.turnTicks(), RECOIL_TICKS));
    }

    /** Lets heads pushed back by a shot return, still facing the target. Run every tick, before the turrets fire. */
    public void tick() {
        if (recoiling.isEmpty()) {
            return;
        }
        List<UUID> returning = new ArrayList<>();
        recoiling.replaceAll((id, left) -> {
            if (left <= 1) {
                returning.add(id);
            }
            return left - 1;
        });
        int ticks = Math.max(recoilTicks(), config.turnTicks() - recoilTicks()); // a slow turn still ends on time
        for (UUID id : returning) {
            recoiling.remove(id);
            platform.visuals().aim(id, yaw.getOrDefault(id, 0f), pitch.getOrDefault(id, 0f), ticks, 0f);
        }
    }

    /** Puts heads on loaded turrets that lack one and spins or gently scans idle ones. Run once a second. */
    public void upkeep() {
        if (config == null || !config.enabled()) {
            return;
        }
        long now = platform.nowMillis();
        for (Turret t : turrets.all()) {
            TurretType type = types.get(t.typeId());
            Visuals.HeadStyle style = style(type);
            if (style == null || !platform.worlds().isLoaded(t.pos())) {
                continue;
            }
            platform.visuals().head(t.id(), t.pos(), style);
            Long last = lastAim.get(t.id());
            boolean idle = last == null || now - last >= config.idleAfterSeconds() * 1000;
            if (idle) {
                recoiling.remove(t.id());
                if (config.idleSpinPerSecond() != 0) {
                    float y = wrapYaw(yaw.getOrDefault(t.id(), 0f) + (float) config.idleSpinPerSecond());
                    yaw.put(t.id(), y);
                    pitch.put(t.id(), 0f);
                    platform.visuals().aim(t.id(), y, 0f, 20, 0f);
                } else {
                    int step = scanStep.getOrDefault(t.id(), 0) + 1;
                    scanStep.put(t.id(), step);
                    float center = anchorYaw.getOrDefault(t.id(), yaw.getOrDefault(t.id(), 0f));
                    float y = wrapYaw(center + (float) (Math.sin(step * IDLE_SCAN_STEP_RADIANS) * IDLE_SCAN_AMPLITUDE_DEGREES));
                    yaw.put(t.id(), y);
                    pitch.put(t.id(), 0f);
                    platform.visuals().aim(t.id(), y, 0f, 20, 0f);
                }
            }
            lowHealthSmoke(t, type, style);
        }
    }

    private void lowHealthSmoke(Turret t, TurretType type, Visuals.HeadStyle style) {
        if (type == null) {
            return;
        }
        HealthView hv = healthByType.getOrDefault(type.id(), defaultHealth);
        if (!hv.enabled()) {
            return;
        }
        String raw = t.data().get(TurretHealth.KEY);
        if (raw == null) {
            return;
        }
        double taken;
        try {
            taken = Math.max(0, Double.parseDouble(raw));
        } catch (NumberFormatException e) {
            return;
        }
        if (taken <= 0) {
            return;
        }
        var stats = type.stats(t.level());
        double max = stats == null ? hv.defaultMax() : Math.max(1, stats.extra("health", hv.defaultMax()));
        double current = Math.max(0, max - taken);
        if (current > 0 && current < max * LOW_HEALTH_SMOKE_RATIO) {
            Location at = platform.worlds().muzzle(t.pos(), style.height());
            if (at != null) {
                platform.visuals().particle(at, LOW_HEALTH_SMOKE_PARTICLE, LOW_HEALTH_SMOKE_COUNT, LOW_HEALTH_SMOKE_SPREAD);
            }
        }
    }

    public void clear() {
        recoiling.clear();
        platform.visuals().removeAllHeads();
    }
}
