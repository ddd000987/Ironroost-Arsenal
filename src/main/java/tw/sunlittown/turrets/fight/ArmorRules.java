package tw.sunlittown.turrets.fight;

import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.turrets.combat.CombatHooks;
import tw.sunlittown.turrets.combat.FireContext;
import tw.sunlittown.turrets.combat.HitNotes;
import tw.sunlittown.turrets.config.Merge;
import tw.sunlittown.turrets.platform.EntityActions;
import tw.sunlittown.turrets.type.TurretType;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * How armour and shields stand up to turret hits (config.yml {@code armor:}, a type file can change it):
 * <ul>
 *   <li>GAME: the game itself decides by the hit's damage type (armour, shields and durability as usual)</li>
 *   <li>PLUGIN: the plugin works it out with Minecraft's armour formula and its own settings, then deals the
 *   rest as a damage type the game no longer reduces</li>
 *   <li>NONE: armour and shields do nothing</li>
 * </ul>
 */
public final class ArmorRules {

    public enum Mode { GAME, PLUGIN, NONE }

    public record Rules(Mode mode, boolean armor, double effectiveness, boolean toughness, boolean damageArmor,
                        double durabilityMultiplier, boolean shield, double shieldReduction, boolean damageShield,
                        String bypassDamageType) {
    }

    private final EntityActions actions;
    private Rules global;
    private Map<String, Rules> perType = Map.of();

    public ArmorRules(EntityActions actions) {
        this.actions = actions;
    }

    public void load(YamlConfiguration config, Collection<TurretType> types, List<String> problems) {
        ConfigurationSection g = config.getConfigurationSection("armor");
        global = read(Merge.of(g, null), problems, "config.yml armor");
        Map<String, Rules> m = new HashMap<>();
        for (TurretType t : types) {
            ConfigurationSection own = t.section() == null ? null : t.section().getConfigurationSection("armor");
            if (own != null) {
                m.put(t.id(), read(Merge.of(g, own), problems, "turrets/" + t.id() + ".armor"));
            }
        }
        perType = Map.copyOf(m);
    }

    static Rules read(ConfigurationSection s, List<String> problems, String where) {
        return new Rules(Merge.choice(s, "mode", Mode.GAME, problems, where),
                s.getBoolean("plugin.armor", true),
                Merge.clamp(s, "plugin.armor-effectiveness", 1, 0, 10, problems, where),
                s.getBoolean("plugin.toughness", true),
                s.getBoolean("plugin.damage-armor", true),
                Merge.clamp(s, "plugin.armor-durability-multiplier", 1, 0, 100, problems, where),
                s.getBoolean("plugin.shield", true),
                Merge.clamp(s, "plugin.shield-reduction", 1, 0, 1, problems, where),
                s.getBoolean("plugin.damage-shield", true),
                s.getString("bypass-damage-type", "minecraft:generic"));
    }

    public Rules rules(TurretType type) {
        return perType.getOrDefault(type.id(), global);
    }

    public void register(CombatHooks hooks) {
        hooks.damageModifiers.add(new CombatHooks.DamageModifier() {
            public String id() { return "armor"; }
            public double modify(FireContext ctx, LivingEntity target, double damage) {
                return reduce(rules(ctx.type()), target, damage, HitNotes.from() == null ? ctx.muzzle() : HitNotes.from());
            }
        });
        hooks.damageType = type -> rules(type).mode() == Mode.GAME ? type.damageType() : rules(type).bypassDamageType();
    }

    /** The damage left after shield and armour (PLUGIN mode only; the other modes leave it as it is). */
    double reduce(Rules r, LivingEntity target, double damage, Location from) {
        if (r.mode() != Mode.PLUGIN || !(damage > 0)) { // NaN: a refused hit wears nothing
            return damage;
        }
        if (r.shield() && r.shieldReduction() > 0 && actions.blockingFrom(target, from)) {
            double stopped = damage * r.shieldReduction();
            damage -= stopped;
            HitNotes.markBlocked();
            if (r.damageShield() && stopped >= 3) {
                int wear = 1 + (int) Math.floor(stopped);
                HitNotes.whenDealt(() -> actions.damageShield(target, wear));
            }
            if (damage <= 0) {
                return 0;
            }
        }
        if (r.armor()) {
            EntityActions.Armor a = actions.armor(target);
            double armor = a.armor() * r.effectiveness();
            double toughness = r.toughness() ? a.toughness() : 0;
            if (armor > 0) {
                double before = damage;
                damage = afterArmor(damage, armor, toughness);
                if (r.damageArmor() && r.durabilityMultiplier() > 0) {
                    int wear = (int) Math.max(1, Math.floor(before / 4 * r.durabilityMultiplier()));
                    HitNotes.whenDealt(() -> actions.damageArmor(target, wear));
                }
            }
        }
        return damage;
    }

    /** Minecraft's armour formula. */
    public static double afterArmor(double damage, double armor, double toughness) {
        double f = 2 + toughness / 4;
        double effective = Math.max(0, Math.min(20, Math.max(armor - damage / f, armor * 0.2)));
        return damage * (1 - effective / 25);
    }
}
