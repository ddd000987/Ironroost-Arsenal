package tw.sunlittown.turrets.display;

import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.Vector;
import tw.sunlittown.turrets.TurretService;
import tw.sunlittown.turrets.combat.CombatHooks;
import tw.sunlittown.turrets.combat.FireContext;
import tw.sunlittown.turrets.combat.SiegeAttack;
import tw.sunlittown.turrets.config.Merge;
import tw.sunlittown.turrets.health.TurretHealth;
import tw.sunlittown.turrets.model.Facing;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Casing;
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
import java.util.function.BiFunction;

/**
 * The turning part on top of a turret (an item shown with a Display entity): it follows the target the turret is
 * locked on, and with none it turns back to the turret's {@link Facing} and sweeps around it. Switched off with
 * config.yml {@code animations.enabled}, or per type with {@code head.enabled}.
 */
public final class TurretHeads {

    public record Config(boolean enabled, int turnTicks, double idleAfterSeconds, double siegePitch,
                         double sweepDegrees, double sweepSeconds) {
    }

    /** The head item of each attack when a type file doesn't name one. */
    static final Map<String, String> DEFAULT_ITEMS = Map.of("hitscan", "CROSSBOW", "siege", "DISPENSER",
            "slowness", "BLUE_ICE", "healing", "GOLDEN_APPLE");

    /** Bundled turret types and the base head item each bundled custom model targets. */
    static final Map<String, String> BUNDLED_HEAD_ITEMS = Map.of(
            "rapid", "CROSSBOW",
            "machine_gun", "CROSSBOW",
            "siege", "DISPENSER",
            "healing", "GOLDEN_APPLE",
            "slowness", "BLUE_ICE");

    /** Ticks between two looks at a locked target; also the least time between two turns towards it. */
    static final int TRACK_TICKS = 3;
    /** Ticks between two steps of the idle sweep (a multiple of {@link #TRACK_TICKS}). */
    static final int SWEEP_TICKS = 6;
    /** Ticks the head takes to turn back to its facing. */
    static final int RETURN_TICKS = 10;
    /** Smaller turns than this aren't sent. */
    static final float MIN_TURN_DEGREES = 1f;
    static final float DEFAULT_RECOIL = 0.08f;
    static final float SIEGE_RECOIL = 0.12f;
    /** The longest a head moves back after a shot before it returns, also with a slower {@code turn-ticks}. */
    static final int RECOIL_TICKS = 4;
    /** How far one of two barrels slides back when it fires (blocks), the ticks that takes, and those back out again. */
    static final float BARREL_KICK = 0.2f;
    static final int BARREL_KICK_TICKS = 2;
    static final int BARREL_RETURN_TICKS = 5;
    /** How far each of two barrels is from the middle (blocks); RAPID_SIDE / 16 in build-support/gun-assets/turrets.py. */
    static final double BARREL_SIDE = 0.2;
    /** The push the whole gun gets when one of two barrels fires. */
    static final float LIGHT_RECOIL = 0.025f;
    /** A rotor's full speed (degrees a tick; less than half a turn a step, or it would seem to turn back). */
    static final double SPIN_SPEED = 48;
    /** What it gains every step while firing, and the share it keeps every step after that. */
    static final double SPIN_UP = 16;
    static final double SPIN_KEEP = 0.72;
    static final double SPIN_STOP = 2;
    /** Ticks after a shot in which a rotor still counts as firing. */
    static final int SPIN_FIRING_TICKS = 6;
    /** How far a large turret's barrel reaches from the point its head turns about, in blocks. */
    static final double BARREL_LENGTH = 1.2;
    static final double LOW_HEALTH_SMOKE_RATIO = 0.25;
    static final String LOW_HEALTH_SMOKE_PARTICLE = "SMOKE";
    static final int LOW_HEALTH_SMOKE_COUNT = 2;
    static final double LOW_HEALTH_SMOKE_SPREAD = 0.15;

    /**
     * Where the guns of large turrets throw out their cases, in blocks from the point the head turns about
     * (build-support/gun-assets/editions.py). To the side they come out through the light on the panel at the back
     * (0.37 to the side, 0.1 up, 0.25 back) and start inside of it, a little lower as they rise on the way: a case rests for
     * a moment where it appears, and a fast gun would always have one hanging beside it.
     */
    static final double CASE_SIDE = 0.15;
    static final double CASE_UP = -0.02;
    static final double CASE_BACK = 0.25;
    /** The siege turret's come out behind it. */
    static final double CASE_BEHIND = 0.55;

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
    /** Where every shown head points. */
    private final Map<UUID, HeadPose> poses = new HashMap<>();
    /** Ticks counted by {@link #tick()}. */
    private long ticks;
    /** A turret's locked target: the preferred one while it is still locked, else the first; null for none. */
    private BiFunction<Turret, LivingEntity, LivingEntity> locks = (turret, preferred) -> null;
    /** Heads pushed back by a shot, and the ticks until each one returns. */
    private final Map<UUID, Integer> recoiling = new HashMap<>();

    public TurretHeads(Platform platform, TurretRegistry turrets, TypeRegistry types, TurretService service) {
        this.platform = platform;
        this.turrets = turrets;
        this.types = types;
        service.forgetListeners.add(t -> {
            platform.visuals().forgetTurret(t.id(), t.pos());
            poses.remove(t.id());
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
                Merge.clamp(s, "idle-after-seconds", 3, 0, 3600, problems, w),
                Merge.clamp(s, "siege-pitch", -35, -90, 90, problems, w),
                Merge.clamp(s, "sweep-degrees", 90, 0, 360, problems, w),
                Merge.clamp(s, "sweep-seconds", 8, 1, 600, problems, w));
        platform.visuals().shotStyle(!config.enabled() ? Visuals.ShotStyle.NONE
                : new Visuals.ShotStyle(s.getBoolean("shots.casings", true),
                (int) Merge.clamp(s, "shots.max-casings-per-unit", 10, 1, 100, problems, w),
                (int) Merge.clamp(s, "shots.bullet-every", 3, 0, 1000, problems, w),
                (int) Merge.clamp(s, "shots.max-in-air", 120, 0, 2000, problems, w),
                Merge.clamp(s, "shots.view-distance", 32, 1, 128, problems, w)));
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
        poses.clear();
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
        Aim aim = aim(ctx.muzzle(), ctx.targets().getFirst(), lobs(ctx.type()));
        if (aim == null) {
            return null;
        }
        double length = Math.min(BARREL_LENGTH, aim.distance() / 2);
        double y = Math.toRadians(aim.yaw()), p = Math.toRadians(aim.pitch());
        // the left barrel is on the side of the model's x axis, which faces east when the turret faces south
        double side = !style(ctx.type()).twin() ? 0 : pose(ctx.turret()).rightNext ? -BARREL_SIDE : BARREL_SIDE;
        return ctx.muzzle().clone().add(-Math.sin(y) * Math.cos(p) * length + Math.cos(y) * side, -Math.sin(p) * length,
                Math.cos(y) * Math.cos(p) * length + Math.sin(y) * side);
    }

    /**
     * Where a large turret's gun throws out the case of the shot just fired, looking the way it goes: to the right of the
     * machine gun, on the side of the rapid turret's barrel that fired, and behind the siege turret. Null for no case.
     */
    private Location breech(FireContext ctx, Casing casing) {
        Aim aim = aim(ctx.muzzle(), ctx.targets().getFirst(), lobs(ctx.type()));
        if (aim == null) {
            return null;
        }
        double y = Math.toRadians(aim.yaw()), p = Math.toRadians(aim.pitch());
        Vector out;
        Location at = ctx.muzzle().clone();
        if (casing == Casing.HEAVY) {
            out = new Vector(Math.sin(y) * Math.cos(p), Math.sin(p), -Math.cos(y) * Math.cos(p));
            at.add(out.clone().multiply(CASE_BEHIND));
        } else {
            boolean left = style(ctx.type()).twin() && !pose(ctx.turret()).rightNext;
            out = new Vector(-Math.cos(y), 0, -Math.sin(y)).multiply(left ? -1 : 1);
            Vector ahead = new Vector(-Math.sin(y) * Math.cos(p), -Math.sin(p), Math.cos(y) * Math.cos(p));
            Vector up = new Vector(-Math.sin(y) * Math.sin(p), Math.cos(p), Math.cos(y) * Math.sin(p));
            at.add(out.clone().multiply(CASE_SIDE)).add(up.multiply(CASE_UP)).add(ahead.multiply(-CASE_BACK));
        }
        return at.setDirection(out);
    }

    /** What is seen of a shot besides its shell: the empty case, and now and then the machine gun's bullet. */
    private void showShot(FireContext ctx, boolean hit) {
        Casing casing = style(ctx.type()).casing();
        Location breech = casing == null ? null : breech(ctx, casing);
        if (breech == null) {
            return;
        }
        platform.visuals().casing(ctx.turret().id(), casing, breech);
        if (style(ctx.type()).rotor()) {
            platform.visuals().bullet(ctx.turret().id(), ctx.barrelEnd(), ctx.targets().getFirst(), hit);
        }
    }

    public void register(CombatHooks hooks) {
        hooks.barrelEnd = this::barrelEnd;
        hooks.afterFire.add(new CombatHooks.AfterFire() {
            public String id() { return "turret-heads"; }
            public void afterFire(FireContext ctx, int shots, int hits) {
                if (!config.enabled() || ctx.targets().isEmpty() || style(ctx.type()) == null) {
                    return;
                }
                if (shots > 0) {
                    showShot(ctx, hits > 0); // before the turn, which makes it the other barrel's go
                }
                aimAt(ctx.turret(), ctx.muzzle(), ctx.targets().get(0), lobs(ctx.type()));
            }
        });
    }

    /** True for a weapon that raises its barrel to lob a bomb, instead of pointing at its target. */
    private static boolean lobs(TurretType type) {
        return SiegeAttack.ID.equals(type.attack()) && !SiegeAttack.direct(type);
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

    /** Where the heads look up what their turrets are locked on. */
    public void follow(BiFunction<Turret, LivingEntity, LivingEntity> locks) {
        this.locks = locks;
    }

    /** A shot: turns to the target at once, with the kick. */
    void aimAt(Turret t, Location from, LivingEntity target, boolean lob) {
        Aim aim = aim(from, target, lob);
        if (aim == null) {
            return;
        }
        HeadPose h = pose(t);
        engage(h, target);
        h.yaw = aim.yaw();
        h.pitch = aim.pitch();
        Visuals.HeadStyle style = style(types.get(t.typeId()));
        if (style != null && style.rotor()) {
            h.firedAt = ticks; // spin() shows it, at its own pace: such a gun fires faster than a kick lasts
            return;
        }
        if (style != null && style.twin()) {
            h.barrels = h.rightNext ? new Visuals.Barrels(0f, BARREL_KICK, 0f) : new Visuals.Barrels(BARREL_KICK, 0f, 0f);
            h.rightNext = !h.rightNext;
            recoiling.put(t.id(), BARREL_KICK_TICKS);
            platform.visuals().aim(t.id(), h.yaw, h.pitch, BARREL_KICK_TICKS, LIGHT_RECOIL, h.barrels);
            return;
        }
        recoiling.put(t.id(), recoilTicks());
        platform.visuals().aim(t.id(), h.yaw, h.pitch, config.turnTicks(), lob ? SIEGE_RECOIL : DEFAULT_RECOIL);
    }

    private HeadPose pose(Turret t) {
        HeadPose h = poses.get(t.id());
        if (h == null) {
            h = new HeadPose(t);
            h.yaw = wrapYaw(Facing.of(t));
            h.sweepStart = ticks - h.offset % Math.max(1, Math.round(config.sweepSeconds() * 20));
            poses.put(t.id(), h);
        }
        h.turret = t;
        return h;
    }

    private void engage(HeadPose h, LivingEntity target) {
        h.focus = target;
        h.engaged = true;
        h.targetSeenAt = platform.nowMillis();
    }

    /** Follows the locked target; without one, turns back to the facing after a while and then sweeps around it. */
    private void move(HeadPose h, boolean sweepStep) {
        Turret t = h.turret;
        LivingEntity target = locks.apply(t, h.focus);
        if (target != null && !target.isDead()) {
            TurretType type = types.get(t.typeId());
            Aim aim = type == null ? null : aim(platform.worlds().muzzle(t.pos(), type.muzzleHeight()), target,
                    lobs(type));
            if (aim != null) {
                engage(h, target);
                turn(h, aim.yaw(), aim.pitch(), config.turnTicks());
            }
            return;
        }
        h.focus = null;
        if (h.engaged) {
            if (platform.nowMillis() - h.targetSeenAt < config.idleAfterSeconds() * 1000) {
                return;
            }
            int back = config.turnTicks() == 0 ? 0 : Math.max(RETURN_TICKS, config.turnTicks());
            if (turn(h, wrapYaw(Facing.of(t)), 0f, back)) {
                h.engaged = false;
                h.sweepStart = ticks + back;
            }
            return;
        }
        if (!sweepStep || config.sweepDegrees() <= 0 || ticks < h.sweepStart) {
            return;
        }
        // where it should be when this step's turn ends
        double phase = (ticks + SWEEP_TICKS - h.sweepStart) / (config.sweepSeconds() * 20);
        float swept = (float) (config.sweepDegrees() / 2 * Math.sin(2 * Math.PI * phase));
        turn(h, wrapYaw(Facing.of(t) + swept), 0f, SWEEP_TICKS);
    }

    private boolean spinning(HeadPose h) {
        return h.spin > 0 || ticks - h.firedAt <= SPIN_FIRING_TICKS;
    }

    /** One step of a rotor: it speeds up while the turret fires and runs down after that. Keeps following the target. */
    private void spin(HeadPose h) {
        boolean firing = ticks - h.firedAt <= SPIN_FIRING_TICKS;
        h.spin = firing ? Math.min(SPIN_SPEED, h.spin + SPIN_UP) : h.spin * SPIN_KEEP;
        if (h.spin < SPIN_STOP) {
            h.spin = 0;
        }
        h.turned = (h.turned + h.spin * TRACK_TICKS) % 360;
        LivingEntity target = locks.apply(h.turret, h.focus);
        TurretType type = types.get(h.turret.typeId());
        if (target != null && !target.isDead() && type != null) {
            Aim aim = aim(platform.worlds().muzzle(h.turret.pos(), type.muzzleHeight()), target, lobs(type));
            if (aim != null) {
                engage(h, target);
                h.yaw = aim.yaw();
                h.pitch = aim.pitch();
            }
        }
        if (platform.visuals().watched(h.turret.id())) {
            platform.visuals().aim(h.turret.id(), h.yaw, h.pitch, TRACK_TICKS, 0f, // only the rotor moves, not the gun
                    new Visuals.Barrels(0f, 0f, (float) h.turned));
        }
    }

    /** Sends a turn worth seeing to whoever can see it. False if it still has to be sent. */
    private boolean turn(HeadPose h, float yaw, float pitch, int overTicks) {
        if (Math.abs(wrapYaw(yaw - h.yaw)) < MIN_TURN_DEGREES && Math.abs(pitch - h.pitch) < MIN_TURN_DEGREES) {
            return true;
        }
        if (!platform.visuals().watched(h.turret.id())) {
            return false;
        }
        h.yaw = yaw;
        h.pitch = pitch;
        platform.visuals().aim(h.turret.id(), yaw, pitch, overTicks, 0f);
        return true;
    }

    /** True while the turret's head is pushed back by a shot. */
    boolean recoiling(UUID turret) {
        return recoiling.containsKey(turret);
    }

    private int recoilTicks() {
        return Math.max(1, Math.min(config.turnTicks(), RECOIL_TICKS));
    }

    /**
     * Lets heads pushed back by a shot return, still facing the target, and moves the others (each only every few
     * ticks, spread over different ticks). Run every tick, before the turrets fire.
     */
    public void tick() {
        ticks++;
        endKicks();
        if (config == null || !config.enabled()) {
            return;
        }
        for (HeadPose h : poses.values()) {
            long slot = ticks + h.offset;
            if (slot % TRACK_TICKS == 0 && !recoiling.containsKey(h.turret.id())) {
                if (spinning(h)) {
                    spin(h);
                } else {
                    move(h, slot % SWEEP_TICKS == 0);
                }
            }
        }
    }

    private void endKicks() {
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
            HeadPose h = poses.get(id);
            if (h == null) {
                continue;
            }
            if (h.barrels != Visuals.Barrels.REST) {
                h.barrels = Visuals.Barrels.REST;
                platform.visuals().aim(id, h.yaw, h.pitch, BARREL_RETURN_TICKS, 0f, h.barrels);
            } else {
                platform.visuals().aim(id, h.yaw, h.pitch, ticks, 0f);
            }
        }
    }

    /** Puts heads on loaded turrets that lack one. Run once a second. */
    public void upkeep() {
        if (config == null || !config.enabled()) {
            return;
        }
        poses.values().removeIf(h -> turrets.byId(h.turret.id()) == null);
        for (Turret t : turrets.all()) {
            TurretType type = types.get(t.typeId());
            Visuals.HeadStyle style = style(type);
            if (style == null || !platform.worlds().isLoaded(t.pos())) {
                poses.remove(t.id());
                continue;
            }
            float facing = Facing.of(t);
            boolean made = platform.visuals().head(t.id(), t.pos(), style, facing);
            HeadPose h = pose(t);
            if (made) { // new entities point where the turret faces
                h.yaw = wrapYaw(facing);
                h.pitch = 0f;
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
        poses.clear();
        platform.visuals().removeAllHeads();
    }
}
