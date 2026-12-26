package tw.sunlittown.turrets.fight;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.ironroost.combat.DamageScale;
import tw.sunlittown.turrets.combat.CombatHooks;
import tw.sunlittown.turrets.combat.FireContext;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.type.TurretType;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** How much turret hits are scaled (config.yml {@code damage-scale.turrets}, a type file can change it). */
public final class DamageScaleRules {

    private final Platform platform;
    private DamageScale global = DamageScale.NONE;
    private Map<String, DamageScale> perType = Map.of();

    public DamageScaleRules(Platform platform) {
        this.platform = platform;
    }

    public void load(YamlConfiguration config, Collection<TurretType> types, List<String> problems) {
        global = DamageScale.read(config, "damage-scale.turrets", DamageScale.NONE, "config.yml", problems);
        Map<String, DamageScale> m = new HashMap<>();
        for (TurretType t : types) {
            if (t.section() != null) {
                m.put(t.id(), DamageScale.read(t.section(), "damage-scale", global, "turrets/" + t.id(), problems));
            }
        }
        perType = Map.copyOf(m);
    }

    public double of(TurretType type, LivingEntity target) {
        return perType.getOrDefault(type.id(), global).of(target, platform.droneSeats());
    }

    public void register(CombatHooks hooks) {
        hooks.damageScale = this::of;
        hooks.damageModifiers.add(new CombatHooks.DamageModifier() {
            public String id() { return "damage-scale"; }
            public double modify(FireContext ctx, LivingEntity target, double damage) {
                return damage * of(ctx.type(), target);
            }
        });
    }
}
