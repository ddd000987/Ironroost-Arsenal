package tw.sunlittown.turrets.fight;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.turrets.combat.CombatHooks;
import tw.sunlittown.turrets.combat.FireContext;
import tw.sunlittown.turrets.combat.HitNotes;
import tw.sunlittown.turrets.combat.TargetSelector;
import tw.sunlittown.turrets.config.Merge;
import tw.sunlittown.turrets.platform.Visuals;
import tw.sunlittown.turrets.type.TurretType;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Critical hits: each hit has a chance ({@code crit-chance} of the turret's level) to deal more damage
 * ({@code crit-multiplier}). config.yml {@code critical:} holds the switch and the values levels don't set;
 * a type file's {@code critical:} can change them for that type.
 */
public final class CriticalHits {

    public record Rules(boolean enabled, double defaultChance, double defaultMultiplier, boolean healing,
                        String sound, float volume, float pitch, String particle, int particleCount) {
    }

    private final Visuals visuals;
    private Rules global;
    private Map<String, Rules> perType = Map.of();

    public CriticalHits(Visuals visuals) {
        this.visuals = visuals;
    }

    public void load(YamlConfiguration config, Collection<TurretType> types, List<String> problems) {
        ConfigurationSection g = config.getConfigurationSection("critical");
        global = read(Merge.of(g, null), problems, "config.yml critical");
        Map<String, Rules> m = new HashMap<>();
        for (TurretType t : types) {
            ConfigurationSection own = t.section() == null ? null : t.section().getConfigurationSection("critical");
            if (own != null) {
                m.put(t.id(), read(Merge.of(g, own), problems, "turrets/" + t.id() + ".critical"));
            }
            for (int level = 1; level <= t.maxLevel(); level++) {
                double c = t.stats(level).extra("crit-chance", 0);
                if (c < 0 || c > 1) {
                    problems.add("turrets/" + t.id() + ".levels." + level + ".crit-chance: " + c + " must be between 0 and 1");
                }
                if (t.stats(level).extra("crit-multiplier", 1) < 0) {
                    problems.add("turrets/" + t.id() + ".levels." + level + ".crit-multiplier: can't be below 0");
                }
            }
        }
        perType = Map.copyOf(m);
    }

    static Rules read(ConfigurationSection s, List<String> problems, String where) {
        return new Rules(s.getBoolean("enabled", true),
                Merge.clamp(s, "default-chance", 0, 0, 1, problems, where),
                Merge.clamp(s, "default-multiplier", 1.5, 0, 100, problems, where),
                s.getBoolean("applies-to-healing", true),
                s.getString("sound", "minecraft:entity.player.attack.crit"),
                (float) s.getDouble("volume", 0.8), (float) s.getDouble("pitch", 1.0),
                s.getString("particle", "CRIT"), (int) Merge.clamp(s, "particle-count", 8, 0, 100, problems, where));
    }

    public Rules rules(TurretType type) {
        return perType.getOrDefault(type.id(), global);
    }

    public void register(CombatHooks hooks) {
        hooks.damageModifiers.add(new CombatHooks.DamageModifier() {
            public String id() { return "critical"; }
            public double modify(FireContext ctx, LivingEntity target, double damage) {
                return roll(ctx, target, damage, false);
            }
        });
        hooks.healModifiers.add(new CombatHooks.DamageModifier() {
            public String id() { return "critical"; }
            public double modify(FireContext ctx, LivingEntity target, double amount) {
                return roll(ctx, target, amount, true);
            }
        });
    }

    double roll(FireContext ctx, LivingEntity target, double amount, boolean heal) {
        Rules r = rules(ctx.type());
        if (!r.enabled() || amount <= 0 || (heal && !r.healing())) {
            return amount;
        }
        double chance = Math.max(0, Math.min(1, ctx.stats().extra("crit-chance", r.defaultChance())));
        if (chance <= 0 || ctx.random().nextDouble() >= chance) {
            return amount;
        }
        HitNotes.markCritical();
        org.bukkit.Location at = TargetSelector.aimPoint(target);
        if (r.particleCount() > 0) {
            visuals.particle(at, r.particle(), r.particleCount(), 0.3);
        }
        visuals.sound(at, r.sound(), r.volume(), r.pitch());
        return amount * Math.max(0, ctx.stats().extra("crit-multiplier", r.defaultMultiplier()));
    }
}
