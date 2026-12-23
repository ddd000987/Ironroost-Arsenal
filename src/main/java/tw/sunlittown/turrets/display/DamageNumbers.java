package tw.sunlittown.turrets.display;

import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import tw.sunlittown.turrets.combat.CombatHooks;
import tw.sunlittown.turrets.combat.FireContext;
import tw.sunlittown.turrets.combat.HitNotes;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.config.Merge;
import tw.sunlittown.turrets.health.TurretHealth;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.platform.Visuals;

import java.util.ArrayList;
import java.util.Collection;
import java.util.function.Function;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * Floating numbers: damage, critical hits, healing, misses, shield blocks and damage taken by turrets.
 * Each kind can be switched off (config.yml {@code damage-numbers:}); the text of each is in the language file.
 */
public final class DamageNumbers {

    public record Config(boolean enabled, boolean damage, boolean critical, boolean heal, boolean miss,
                         boolean blocked, boolean turretDamage, boolean droneDamage, int decimals, boolean onlyOwnerAndTarget,
                         boolean hideZero, Visuals.NumberStyle style) {
    }

    private final Platform platform;
    private final Supplier<Lang> lang;
    private Config config;

    /** How high above the bottom of a turret's block the numbers for its own damage appear. */
    private java.util.function.ToDoubleFunction<Turret> height = t -> 1.3;

    public void turretHeight(java.util.function.ToDoubleFunction<Turret> height) {
        this.height = height;
    }

    public DamageNumbers(Platform platform, Supplier<Lang> lang) {
        this.platform = platform;
        this.lang = lang;
    }

    public void load(YamlConfiguration file, List<String> problems) {
        ConfigurationSection s = file.getConfigurationSection("damage-numbers");
        if (s == null) {
            s = new MemoryConfiguration();
        }
        String w = "config.yml damage-numbers";
        config = new Config(
                s.getBoolean("enabled", true),
                s.getBoolean("show.damage", true),
                s.getBoolean("show.critical", true),
                s.getBoolean("show.heal", true),
                s.getBoolean("show.miss", true),
                s.getBoolean("show.blocked", true),
                s.getBoolean("show.turret-damage", true),
                s.getBoolean("show.drone-damage", true),
                (int) Merge.clamp(s, "decimals", 1, 0, 3, problems, w),
                s.getBoolean("only-owner-and-target", false),
                s.getBoolean("hide-zero", true),
                new Visuals.NumberStyle(
                        (int) Merge.clamp(s, "lifetime-ticks", 20, 2, 200, problems, w),
                        Merge.clamp(s, "rise", 0.8, -5, 5, problems, w),
                        Merge.clamp(s, "spread", 0.4, 0, 5, problems, w),
                        (float) Merge.clamp(s, "scale", 1.0, 0.1, 10, problems, w),
                        s.getBoolean("see-through-walls", false),
                        (float) Merge.clamp(s, "view-range", 0.5, 0.05, 10, problems, w),
                        s.getBoolean("shadow", true)));
    }

    public Config config() {
        return config;
    }

    public void register(CombatHooks hooks, TurretHealth health) {
        hooks.hitListeners.add(new CombatHooks.HitListener() {
            public String id() { return "damage-numbers"; }
            public void onHit(FireContext ctx, LivingEntity target, double damage) {
                if (HitNotes.blocked() && damage <= 0.001) {
                    if (config.blocked()) {
                        show(ctx.turret(), target, "numbers.blocked", damage);
                    }
                } else if (HitNotes.critical()) {
                    if (config.critical()) {
                        show(ctx.turret(), target, "numbers.critical", damage);
                    }
                } else if (config.damage()) {
                    show(ctx.turret(), target, "numbers.damage", damage);
                }
            }
        });
        hooks.healListeners.add(new CombatHooks.HitListener() {
            public String id() { return "damage-numbers"; }
            public void onHit(FireContext ctx, LivingEntity target, double healed) {
                if (config.heal()) {
                    show(ctx.turret(), target, HitNotes.critical() ? "numbers.heal-critical" : "numbers.heal", healed);
                }
            }
        });
        hooks.missListeners.add(new CombatHooks.MissListener() {
            public String id() { return "damage-numbers"; }
            public void onMiss(FireContext ctx, LivingEntity target) {
                if (config.miss() && config.enabled()) {
                    Location at = above(target);
                    if (at != null) {
                        number(at, l -> l.get("numbers.miss"), viewers(ctx.turret(), target));
                    }
                }
            }
        });
        health.damageListeners.add((t, amount) -> {
            if (config.enabled() && config.turretDamage() && !(config.hideZero() && amount < 0.005)) {
                Location at = platform.worlds().muzzle(t.pos(), height.applyAsDouble(t));
                if (at != null) {
                    number(at, l -> l.get("numbers.turret", "amount", fmt(amount)), viewers(t, null));
                }
            }
        });
    }

    /** A number over a drone that lost health to a hit; {@code at} is just above its head. */
    public void droneHit(Location at, double amount, Player owner, Player attacker) {
        if (!config.enabled() || !config.droneDamage() || (config.hideZero() && amount < 0.005)) {
            return;
        }
        List<Player> viewers = null;
        if (config.onlyOwnerAndTarget()) {
            viewers = new ArrayList<>(2);
            if (owner != null) {
                viewers.add(owner);
            }
            if (attacker != null) {
                viewers.add(attacker);
            }
        }
        number(at, l -> l.get("numbers.turret", "amount", fmt(amount)), viewers);
    }

    private void show(Turret t, LivingEntity target, String key, double amount) {
        if (!config.enabled() || (config.hideZero() && amount < 0.005 && !key.equals("numbers.blocked"))) {
            return;
        }
        Location at = above(target);
        if (at == null) {
            return;
        }
        number(at, l -> l.get(key, "amount", fmt(amount)), viewers(t, target));
    }

    private static Location above(LivingEntity e) {
        Location l = e.getLocation();
        if (l == null) {
            return null;
        }
        return l.clone().add(0, Math.max(0.5, e.getHeight()) + 0.25, 0);
    }

    /** Shows a number to its viewers (null = everyone near). With nobody near, nothing is spawned. */
    private void number(Location at, Function<Lang, Component> text, List<Player> viewers) {
        Collection<? extends Player> who = viewers != null ? viewers : nearby(at);
        if (who.isEmpty()) {
            return; // nobody close enough to see it: don't spawn anything
        }
        platform.visuals().number(at, text.apply(lang.get()), config.style(), viewers);
    }

    /**
     * Players who could see a number shown at {@code at}: same world and within the number's view range
     * (64 blocks times {@code view-range}) plus a margin. With nobody near, no number is spawned at all.
     */
    private List<Player> nearby(Location at) {
        double reach = Math.max(16, 64 * config.style().viewRange()) + 16;
        double reachSq = reach * reach;
        List<Player> out = new ArrayList<>();
        for (Player p : platform.onlinePlayers()) {
            Location l = p.getLocation();
            if (l != null && l.getWorld() != null && l.getWorld().equals(at.getWorld())
                    && l.distanceSquared(at) <= reachSq) {
                out.add(p);
            }
        }
        return out;
    }

    private List<Player> viewers(Turret t, LivingEntity target) {
        if (!config.onlyOwnerAndTarget()) {
            return null;
        }
        List<Player> out = new ArrayList<>(2);
        Player owner = platform.player(t.owner());
        if (owner != null) {
            out.add(owner);
        }
        if (target instanceof Player p && (owner == null || !p.getUniqueId().equals(owner.getUniqueId()))) {
            out.add(p);
        }
        return out;
    }

    String fmt(double d) {
        return String.format(Locale.ROOT, "%." + config.decimals() + "f", d);
    }
}
