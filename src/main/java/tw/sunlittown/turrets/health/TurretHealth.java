package tw.sunlittown.turrets.health;

import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import tw.sunlittown.turrets.TurretService;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.config.LocalText;
import tw.sunlittown.turrets.config.Merge;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.platform.TownBridge;
import tw.sunlittown.turrets.platform.Visuals;
import tw.sunlittown.turrets.rule.RuleBook;
import tw.sunlittown.turrets.store.TurretRegistry;
import tw.sunlittown.turrets.type.TurretType;
import tw.sunlittown.turrets.type.TypeRegistry;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.random.RandomGenerator;

/**
 * Turret health: each level's {@code health} is the most it can have. Players hitting the block, projectiles
 * and explosions take it down (each can be switched off and scaled); after a while without being hit it
 * heals itself. At zero the turret is destroyed (removed as {@link TurretService.Removal#DESTROYED}).
 * The damage taken is saved in the turret's data under {@value #KEY}, so an upgrade adds its extra health on top.
 */
public final class TurretHealth {

    public static final String KEY = "damage";
    static final String DESTROY_SPARK_PARTICLE = "ELECTRIC_SPARK";
    static final int DESTROY_SPARK_COUNT = 6;
    static final double DESTROY_SPARK_SPREAD = 0.35;

    public enum Cause { PLAYER, PROJECTILE, EXPLOSION, OTHER }

    /** Told whenever a turret loses health (damage numbers…). */
    @FunctionalInterface
    public interface DamageListener {
        void damaged(Turret t, double amount);
    }

    /** Asked before a turret loses health: the damage to deal, or NaN when the hit is refused. */
    @FunctionalInterface
    public interface HitCheck {
        double ask(Turret t, double amount, Cause cause, Player by);
    }

    /** Other plugins' say on a hit; set by the core. */
    public HitCheck beforeDamage = (t, amount, cause, by) -> amount;

    private final Platform platform;
    private final TurretRegistry turrets;
    private final TypeRegistry types;
    private final TurretService service;
    private final RuleBook rules;
    private final Supplier<Lang> lang;
    private final RandomGenerator random;
    private HealthRules global;
    private Map<String, HealthRules> perType = Map.of();
    private final Map<UUID, Long> lastHit = new HashMap<>();
    private final Map<UUID, Long> lastNotice = new HashMap<>();
    private final Map<UUID, Long> lastPunch = new HashMap<>();
    public final List<DamageListener> damageListeners = new CopyOnWriteArrayList<>();

    public TurretHealth(Platform platform, TurretRegistry turrets, TypeRegistry types, TurretService service,
                        RuleBook rules, Supplier<Lang> lang, RandomGenerator random) {
        this.platform = platform;
        this.turrets = turrets;
        this.types = types;
        this.service = service;
        this.rules = rules;
        this.lang = lang;
        this.random = random;
        service.forgetListeners.add(t -> {
            lastHit.remove(t.id());
            lastNotice.remove(t.id());
        });
    }

    public void load(YamlConfiguration config, Collection<TurretType> all, List<String> problems) {
        ConfigurationSection g = config.getConfigurationSection("health");
        global = HealthRules.read(Merge.of(g, null), problems, "config.yml health");
        Map<String, HealthRules> m = new HashMap<>();
        for (TurretType t : all) {
            ConfigurationSection own = t.section() == null ? null : t.section().getConfigurationSection("health");
            if (own != null) {
                m.put(t.id(), HealthRules.read(Merge.of(g, own), problems, "turrets/" + t.id() + ".health"));
            }
            for (int level = 1; level <= t.maxLevel(); level++) {
                if (t.stats(level).extra("health", 1) <= 0) {
                    problems.add("turrets/" + t.id() + ".levels." + level + ".health: must be above 0");
                }
            }
        }
        perType = Map.copyOf(m);
    }

    public HealthRules rules(TurretType type) {
        return type == null ? global : perType.getOrDefault(type.id(), global);
    }

    public HealthRules global() {
        return global;
    }

    /** True if this kind of turret has health on this server. */
    public boolean enabled(TurretType type) {
        return rules(type).enabled();
    }

    public double max(Turret t, TurretType type) {
        return maxAt(type, t.level());
    }

    /** The most health a turret of this type has at this level. */
    public double maxAt(TurretType type, int level) {
        if (type == null) {
            return global.defaultMax();
        }
        return Math.max(1, type.stats(level).extra("health", rules(type).defaultMax()));
    }

    public double damageTaken(Turret t) {
        String s = t.data().get(KEY);
        if (s == null) {
            return 0;
        }
        try {
            return Math.max(0, Double.parseDouble(s));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public double current(Turret t, TurretType type) {
        return Math.max(0, max(t, type) - damageTaken(t));
    }

    private void setDamageTaken(Turret t, double d) {
        if (d <= 0.0001) {
            if (t.data().remove(KEY) != null) {
                turrets.markDirty();
            }
        } else {
            t.data().put(KEY, String.format(Locale.ROOT, "%.2f", d));
            turrets.markDirty();
        }
    }

    /** Friends by the plugins added through the API (owner, player); set by the core. */
    public java.util.function.BiPredicate<UUID, UUID> addonFriends = (owner, player) -> false;

    /** True if this player's hits hurt this turret (owner, trusted and town friends are spared unless allowed). */
    public boolean mayHurt(Player p, Turret t, TurretType type) {
        HealthRules r = rules(type);
        UUID id = p.getUniqueId();
        if (id.equals(t.owner())) {
            return r.ownerCanDamage();
        }
        if (!r.trustedCanDamage() && rules.trust().trusts(t.owner(), id)) {
            return false;
        }
        if (!r.friendsCanDamage() && (rules.usesTowny() && platform.towns().relation(t.owner(), id) != TownBridge.Relation.NONE
                || addonFriends.test(t.owner(), id))) {
            return false;
        }
        return r.creativeCanDamage() || p.getGameMode() != org.bukkit.GameMode.CREATIVE
                && p.getGameMode() != org.bukkit.GameMode.SPECTATOR;
    }

    /** A player hit the block with a hand or weapon. Returns the damage dealt (0 if it didn't count). */
    public double punched(Player p, Turret t) {
        TurretType type = types.get(t.typeId());
        HealthRules r = rules(type);
        if (!r.enabled() || !r.players().enabled() || !mayHurt(p, t, type)) {
            return 0;
        }
        long now = platform.nowMillis();
        Long last = lastPunch.get(p.getUniqueId());
        if (last != null && now - last < r.punchCooldownTicks() * 50L) {
            return 0;
        }
        lastPunch.put(p.getUniqueId(), now);
        return damage(t, platform.actions().meleeDamage(p) * r.players().multiplier(), Cause.PLAYER, p);
    }

    /**
     * A projectile hit the block. {@code shooter} is the player who shot it, or null for mobs and dispensers;
     * {@code arrowDamage} is the arrow's own damage, or a negative number for other projectiles.
     */
    public double shot(Player shooter, boolean fromMob, Turret t, double arrowDamage) {
        TurretType type = types.get(t.typeId());
        HealthRules r = rules(type);
        if (!r.enabled() || !r.projectiles().enabled()) {
            return 0;
        }
        if (shooter != null ? !mayHurt(shooter, t, type) : (fromMob && !r.mobProjectiles())) {
            return 0;
        }
        double base = arrowDamage >= 0 && r.arrowsUseOwnDamage() ? arrowDamage : r.otherProjectileDamage();
        return damage(t, base * r.projectiles().multiplier(), Cause.PROJECTILE, shooter);
    }

    /** A bullet hit the turret (a gun's, or a drone's flown by hand) that does {@code damage}. Returns the damage dealt. */
    public double bullet(Player shooter, Turret t, double damage) {
        return hit(shooter, t, damage, HealthRules::guns, Cause.PROJECTILE);
    }

    /** An explosive hit the turret itself and does {@code damage} there: a rocket, or a drone's blast. Returns the damage dealt. */
    public double blown(Player shooter, Turret t, double damage) {
        return hit(shooter, t, damage, HealthRules::explosions, Cause.EXPLOSION);
    }

    private double hit(Player shooter, Turret t, double damage, Function<HealthRules, HealthRules.Source> by, Cause cause) {
        TurretType type = types.get(t.typeId());
        HealthRules r = rules(type);
        HealthRules.Source source = by.apply(r);
        if (!r.enabled() || !source.enabled() || !mayHurt(shooter, t, type)) {
            return 0;
        }
        return damage(t, damage * source.multiplier(), cause, shooter);
    }

    /** An explosion went off {@code distance} blocks from the turret. Returns the damage dealt. */
    public double exploded(Turret t, double distance, Player cause) {
        return exploded(t, distance, cause, -1);
    }

    /** {@link #exploded(Turret, double, Player)} with its own {@code damage} at the centre (negative = the settings'). */
    public double exploded(Turret t, double distance, Player cause, double damage) {
        TurretType type = types.get(t.typeId());
        HealthRules r = rules(type);
        if (!r.enabled() || !r.explosions().enabled()) {
            return 0;
        }
        if (cause != null && !mayHurt(cause, t, type)) {
            return 0;
        }
        double amount = (damage >= 0 ? damage : r.explosionDamage()) * Math.max(0, 1 - distance / r.explosionRadius()) * r.explosions().multiplier();
        if (amount > 0 && cause != null) {
            rules.recordTurretAttack(cause, t);
        }
        return damage(t, amount, Cause.EXPLOSION, cause);
    }

    /** Takes health off; destroys the turret at zero. Returns the damage dealt. */
    public double damage(Turret t, double amount, Cause cause, Player by) {
        TurretType type = types.get(t.typeId());
        if (!(amount > 0) || !rules(type).enabled() || turrets.byId(t.id()) == null) { // NaN too
            return 0;
        }
        amount = beforeDamage.ask(t, amount, cause, by);
        if (!(amount > 0) || turrets.byId(t.id()) == null) { // refused, or a plugin took the turret away meanwhile
            return 0;
        }
        HealthRules r = rules(type);
        double max = max(t, type);
        double taken = Math.min(max, damageTaken(t) + amount);
        setDamageTaken(t, taken);
        long now = platform.nowMillis();
        lastHit.put(t.id(), now);
        platform.effects().sound(t.pos(), r.hitSound(), r.hitVolume(), r.hitPitch());
        for (DamageListener l : damageListeners) {
            l.damaged(t, amount);
        }
        if (taken >= max) {
            if (by != null) {
                rules.recordTurretAttack(by, t);
            }
            destroy(t, type, by);
            return amount;
        }
        if (r.notifyAttacked()) {
            Long last = lastNotice.get(t.id());
            if (last == null || now - last >= r.notifyCooldownSeconds() * 1000) {
                Player owner = platform.player(t.owner());
                if (owner != null && (by == null || !owner.getUniqueId().equals(by.getUniqueId()))) {
                    lastNotice.put(t.id(), now);
                    lang.get().send(owner, "health.attacked", "id", t.shortId(), "x", t.pos().x(), "y", t.pos().y(),
                            "z", t.pos().z(), "health", fmt(max - taken), "max_health", fmt(max),
                            "attacker", by == null ? LocalText.key("health.unknown-attacker") : by.getName());
                }
            }
        }
        return amount;
    }

    /** Removes the turret because its health ran out. */
    void destroy(Turret t, TurretType type, Player by) {
        HealthRules r = rules(type);
        BlockPos pos = t.pos();
        boolean gone = service.checkBlockGone(t);
        service.forget(t);
        platform.worlds().setAir(pos);
        if (r.destroyEffect()) {
            Location at = platform.worlds().muzzle(pos, 0.5);
            platform.visuals().blast(at, 1.5,
                    new Visuals.BlastStyle("EXPLOSION", 1, r.destroySound(), 1f, 1f));
            if (at != null) {
                platform.visuals().farParticle(at, DESTROY_SPARK_PARTICLE, DESTROY_SPARK_COUNT, DESTROY_SPARK_SPREAD);
            }
        }
        if (type != null && !gone && r.dropItem() && (r.dropChance() >= 1 || random.nextDouble() < r.dropChance())) {
            int level = r.keepLevel() ? t.level() : 1;
            platform.worlds().drop(pos, service.destroyedItem(type, level, platform.player(t.owner())));
        }
        service.removed(t, TurretService.Removal.DESTROYED, by);
        if (r.notifyDestroyed()) {
            Player owner = platform.player(t.owner());
            if (owner != null) {
                lang.get().send(owner, "health.destroyed", "id", t.shortId(), "x", pos.x(), "y", pos.y(), "z", pos.z(),
                        "attacker", by == null ? LocalText.key("health.unknown-attacker") : by.getName());
            }
        }
        if (by != null && !by.getUniqueId().equals(t.owner())) {
            lang.get().send(by, "health.you-destroyed", "owner", t.ownerName());
        }
    }

    /** Forgets a player's punch cooldown (they left the server). */
    public void playerLeft(UUID player) {
        lastPunch.remove(player);
    }

    /** For tests: how many players' punch cooldowns are remembered. */
    public int punchesRemembered() {
        return lastPunch.size();
    }

    /** Milliseconds since this turret was last hurt (a very large number if not since the server started). */
    public long millisSinceHit(Turret t) {
        Long last = lastHit.get(t.id());
        return last == null ? Long.MAX_VALUE / 2 : platform.nowMillis() - last;
    }

    /** Sets a turret's health (command). Returns the new health. */
    public double set(Turret t, double health) {
        TurretType type = types.get(t.typeId());
        double max = max(t, type);
        setDamageTaken(t, max - Math.max(0, Math.min(max, health)));
        return current(t, type);
    }

    /** Heals turrets that haven't been hit for a while. Run once a second. */
    public void regenerate() {
        long now = platform.nowMillis();
        for (Turret t : turrets.all()) {
            double taken = damageTaken(t);
            if (taken <= 0) {
                continue;
            }
            TurretType type = types.get(t.typeId());
            HealthRules r = rules(type);
            if (!r.enabled() || !r.regen() || r.regenPerSecond() <= 0 || !platform.worlds().isLoaded(t.pos())) {
                continue;
            }
            Long last = lastHit.get(t.id());
            if (last != null && now - last < r.regenDelaySeconds() * 1000) {
                continue;
            }
            setDamageTaken(t, taken - r.regenPerSecond());
        }
    }

    public static String fmt(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.format(Locale.ROOT, "%.1f", d);
    }
}
