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
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.platform.Visuals;
import tw.sunlittown.turrets.store.TurretRegistry;
import tw.sunlittown.turrets.type.TurretType;
import tw.sunlittown.turrets.type.TypeRegistry;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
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

    private final Platform platform;
    private final TurretRegistry turrets;
    private final TypeRegistry types;
    private Config config;
    private Map<String, Visuals.HeadStyle> styles = Map.of();
    private final Map<UUID, Long> lastAim = new HashMap<>();
    private final Map<UUID, Float> yaw = new HashMap<>();

    public TurretHeads(Platform platform, TurretRegistry turrets, TypeRegistry types, TurretService service) {
        this.platform = platform;
        this.turrets = turrets;
        this.types = types;
        service.forgetListeners.add(t -> {
            platform.visuals().removeHead(t.id());
            lastAim.remove(t.id());
            yaw.remove(t.id());
        });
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
        Map<String, Visuals.HeadStyle> m = new HashMap<>();
        for (TurretType t : all) {
            ConfigurationSection h = t.section() == null ? null : t.section().getConfigurationSection("head");
            if (h == null) {
                h = new MemoryConfiguration(); // types written before heads existed get the usual look
            }
            if (!h.getBoolean("enabled", true)) {
                continue;
            }
            String where = "turrets/" + t.id() + ".head";
            m.put(t.id(), new Visuals.HeadStyle(h.getString("item", DEFAULT_ITEMS.getOrDefault(t.attack(), "CROSSBOW")),
                    h.getString("item-model", ""),
                    Merge.clamp(h, "height", 1.3, -2, 5, problems, where),
                    (float) Merge.clamp(h, "scale", 0.5, 0.05, 5, problems, where)));
        }
        styles = Map.copyOf(m);
        platform.visuals().removeAllHeads();
        yaw.clear();
    }

    public Config config() {
        return config;
    }

    public Visuals.HeadStyle style(TurretType type) {
        return type == null ? null : styles.get(type.id());
    }

    public void register(CombatHooks hooks) {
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

    void aimAt(Turret t, Location from, LivingEntity target, boolean lob) {
        Location to = target.getLocation();
        if (from == null || to == null) {
            return;
        }
        double dx = to.getX() - from.getX();
        double dy = to.getY() + Math.max(0.5, target.getHeight()) / 2 - from.getY();
        double dz = to.getZ() - from.getZ();
        float y = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float p = lob ? (float) config.siegePitch()
                : (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        yaw.put(t.id(), y);
        lastAim.put(t.id(), platform.nowMillis());
        platform.visuals().aim(t.id(), y, p, config.turnTicks());
    }

    /** Puts heads on loaded turrets that lack one and spins idle ones. Run once a second. */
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
            if (config.idleSpinPerSecond() != 0) {
                Long last = lastAim.get(t.id());
                if (last == null || now - last >= config.idleAfterSeconds() * 1000) {
                    float y = yaw.getOrDefault(t.id(), 0f) + (float) config.idleSpinPerSecond();
                    y = ((y % 360) + 540) % 360 - 180;
                    yaw.put(t.id(), y);
                    platform.visuals().aim(t.id(), y, 0, 20);
                }
            }
        }
    }

    public void clear() {
        platform.visuals().removeAllHeads();
    }
}
