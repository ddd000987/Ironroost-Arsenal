package tw.sunlittown.turrets.combat;

import tw.sunlittown.ironroost.target.Friends;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import tw.sunlittown.turrets.config.Merge;
import tw.sunlittown.turrets.platform.EntityActions;
import tw.sunlittown.turrets.platform.WorldBridge;
import tw.sunlittown.turrets.type.TurretType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Heals friends in range instead of attacking: the owner, trusted players, town mates and allies, the owner's
 * pets (each can be switched in the type file's {@code healing:}). Each level's {@code heal} is how much it
 * heals each one per shot; {@code max-targets} how many at once. The most hurt go first.
 */
public final class HealingAttack implements AttackBehavior {

    public static final String ID = "healing";

    public record Rules(Friends.Who who, double minMissingHealth, boolean lineOfSight, boolean healCreative) {
    }

    private final WorldBridge worlds;
    private final EntityActions actions;
    private final Friends friends;
    private Map<String, Rules> rules = Map.of();

    public HealingAttack(WorldBridge worlds, EntityActions actions, Friends friends) {
        this.worlds = worlds;
        this.actions = actions;
        this.friends = friends;
    }

    @Override
    public String id() {
        return ID;
    }

    public void load(Collection<TurretType> types, List<String> problems) {
        Map<String, Rules> m = new HashMap<>();
        for (TurretType t : types) {
            if (ID.equals(t.attack())) {
                ConfigurationSection s = t.section() == null ? null : t.section().getConfigurationSection("healing");
                if (s == null) {
                    s = new MemoryConfiguration();
                }
                String where = "turrets/" + t.id() + ".healing";
                m.put(t.id(), new Rules(Friends.Who.read(s.getConfigurationSection("heal"), Friends.Who.DEFAULT),
                        Merge.clamp(s, "min-missing-health", 1, 0, 1000, problems, where),
                        s.getBoolean("line-of-sight", true), s.getBoolean("heal-creative", false)));
            }
        }
        rules = Map.copyOf(m);
    }

    public Rules rules(TurretType type) {
        return rules.getOrDefault(type.id(), new Rules(Friends.Who.DEFAULT, 1, true, false));
    }

    @Override
    public tw.sunlittown.ironroost.target.Purpose purpose() {
        return tw.sunlittown.ironroost.target.Purpose.HEAL;
    }

    @Override
    public List<LivingEntity> chooseTargets(TargetRequest req) {
        Rules r = rules(req.type());
        Location muzzle = req.muzzle();
        double range = req.stats().range();
        List<LivingEntity> hurt = new ArrayList<>();
        for (LivingEntity e : worlds.nearby(muzzle, range)) {
            if (e.isDead() || !e.isValid()) {
                continue;
            }
            Location aim = TargetSelector.aimPoint(e);
            if (aim.getWorld() != null && muzzle.getWorld() != null && !aim.getWorld().equals(muzzle.getWorld())) {
                continue;
            }
            if (aim.distanceSquared(muzzle) > range * range) {
                continue;
            }
            if (e instanceof Player p && (p.getGameMode() == GameMode.SPECTATOR
                    || (p.getGameMode() == GameMode.CREATIVE && !r.healCreative()))) {
                continue;
            }
            if (actions.maxHealth(e) - e.getHealth() < Math.max(0.01, r.minMissingHealth())) {
                continue;
            }
            if (!friends.isFriend(new TurretShooter(req.turret(), req.type(), req.stats()), e, r.who())) {
                continue;
            }
            hurt.add(e);
        }
        hurt.sort(Comparator.comparingDouble(e -> e.getHealth() / Math.max(1, actions.maxHealth(e))));
        List<LivingEntity> out = new ArrayList<>();
        for (LivingEntity e : hurt) {
            if (out.size() >= req.stats().maxTargets()) {
                break;
            }
            if (!r.lineOfSight() || worlds.clearLine(muzzle, e)) {
                out.add(e);
            }
        }
        return out;
    }

    @Override
    public int fire(FireContext ctx) {
        if (ctx.targets().isEmpty()) {
            return 0;
        }
        ctx.effects().shoot(ctx.type(), ctx.barrelEnd());
        double amount = ctx.stats().extra("heal", ctx.stats().damage());
        int healed = 0;
        for (LivingEntity target : ctx.targets()) {
            ctx.effects().beam(ctx.type(), ctx.barrelEnd(), target, true);
            if (ctx.heal(target, amount) > 0) {
                ctx.fired(); // only a friend really healed is paid for
                healed++;
            }
        }
        return healed;
    }
}
