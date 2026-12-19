package tw.sunlittown.turrets.fight;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.target.Categorizer;
import tw.sunlittown.turrets.combat.CombatHooks;
import tw.sunlittown.turrets.combat.FireContext;
import tw.sunlittown.turrets.combat.TurretDamage;
import tw.sunlittown.turrets.config.Merge;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.type.TurretType;
import tw.sunlittown.turrets.type.TypeRegistry;

import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Whether mobs a turret kills drop their items and experience (config.yml {@code kills:}, a type file's
 * {@code kills:} can change it). Players always drop as usual. A kill counts as the turret's if the turret
 * dealt the killing blow, or hit the mob a short while before it died (burning, falling…).
 */
public final class KillDrops {

    public record Drops(boolean items, boolean exp) {
        public static final Drops ALL = new Drops(true, true);
    }

    public record Rules(Map<TargetCategory, Drops> drops, double windowSeconds) {
        public Drops of(TargetCategory c) {
            return drops.getOrDefault(c == null ? TargetCategory.OTHERS : c, Drops.ALL);
        }
    }

    private record LastHit(String typeId, long at) {
    }

    private final Platform platform;
    private final TypeRegistry types;
    private Rules global;
    private Map<String, Rules> perType = Map.of();
    private final Map<UUID, LastHit> lastHits = new HashMap<>();

    public KillDrops(Platform platform, TypeRegistry types) {
        this.platform = platform;
        this.types = types;
    }

    public void load(YamlConfiguration config, Collection<TurretType> all, List<String> problems) {
        ConfigurationSection g = config.getConfigurationSection("kills");
        global = read(Merge.of(g, null), problems, "config.yml kills");
        Map<String, Rules> m = new HashMap<>();
        for (TurretType t : all) {
            ConfigurationSection own = t.section() == null ? null : t.section().getConfigurationSection("kills");
            if (own != null) {
                m.put(t.id(), read(Merge.of(g, own), problems, "turrets/" + t.id() + ".kills"));
            }
        }
        perType = Map.copyOf(m);
    }

    static Rules read(ConfigurationSection s, List<String> problems, String where) {
        Map<TargetCategory, Drops> d = new EnumMap<>(TargetCategory.class);
        for (TargetCategory c : TargetCategory.values()) {
            if (c == TargetCategory.PLAYERS) {
                continue;
            }
            d.put(c, new Drops(s.getBoolean(c.key() + ".drop-items", true), s.getBoolean(c.key() + ".drop-exp", true)));
        }
        return new Rules(Map.copyOf(d), Merge.clamp(s, "count-hits-within-seconds", 5, 0, 600, problems, where));
    }

    public Rules rules(TurretType type) {
        return type == null ? global : perType.getOrDefault(type.id(), global);
    }

    public void register(CombatHooks hooks) {
        hooks.hitListeners.add(new CombatHooks.HitListener() {
            public String id() { return "kill-drops"; }
            public void onHit(FireContext ctx, LivingEntity target, double damage) {
                if (!(target instanceof Player) && damage > 0) {
                    lastHits.put(target.getUniqueId(), new LastHit(ctx.type().id(), platform.nowMillis()));
                }
            }
        });
    }

    /** What a dying mob may drop, or null if a turret didn't kill it (then nothing changes). */
    public Drops onDeath(LivingEntity dead) {
        if (dead instanceof Player) {
            return null;
        }
        LastHit last = lastHits.remove(dead.getUniqueId());
        TurretType type = null;
        Turret now = TurretDamage.current();
        if (now != null) {
            type = types.get(now.typeId());
        } else if (last != null) {
            Rules r = rules(types.get(last.typeId()));
            if (platform.nowMillis() - last.at() <= r.windowSeconds() * 1000) {
                type = types.get(last.typeId());
            } else {
                return null;
            }
        } else {
            return null;
        }
        if (type == null) {
            return null;
        }
        return rules(type).of(Categorizer.of(dead, type.targeting()));
    }

    /** Forgets old hits (run now and then). */
    public void tidy() {
        long now = platform.nowMillis();
        for (Iterator<Map.Entry<UUID, LastHit>> it = lastHits.entrySet().iterator(); it.hasNext(); ) {
            if (now - it.next().getValue().at() > 600_000) {
                it.remove();
            }
        }
    }

    public int remembered() {
        return lastHits.size();
    }
}
