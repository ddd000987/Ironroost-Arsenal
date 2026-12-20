package tw.sunlittown.turrets.fight;

import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import tw.sunlittown.turrets.combat.CombatHooks;
import tw.sunlittown.turrets.combat.FireContext;
import tw.sunlittown.turrets.combat.HitNotes;
import tw.sunlittown.turrets.config.Merge;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.EntityActions;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.type.TurretType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Extra things that happen to whatever a turret hits (or, for healing turrets, whoever it heals): potion
 * effects, fire, freezing, knockback, pulling in, and console commands. Listed in a type file's
 * {@code on-hit:} (for every level) or a level's own {@code on-hit:} (that level and the ones above it).
 * Console commands only run when config.yml {@code on-hit-effects.commands.enabled} is on.
 */
public final class HitEffects {

    public enum Kind { POTION, FIRE, FREEZE, KNOCKBACK, PULL, COMMAND }

    public enum Who { ALL, PLAYERS, MOBS }

    public record Effect(Kind kind, double chance, Who who, String effect, int ticks, int amplifier,
                         boolean particles, double strength, double vertical, String command) {
    }

    public record Global(boolean enabled, boolean whenBlocked, boolean commands, int commandsPerSecond) {
    }

    private static final Pattern EFFECT_NAME = Pattern.compile("[A-Za-z0-9_:.\\-]+");

    private final Platform platform;
    private Global global = new Global(true, false, false, 20);
    /** Type id → effects of each level (index 0 = level 1). */
    private Map<String, List<List<Effect>>> effects = Map.of();
    private long windowStart;
    private int commandsThisWindow;
    /** Commands that ran (newest last); tests look at it. */
    private final List<String> ranCommands = new ArrayList<>();

    public HitEffects(Platform platform) {
        this.platform = platform;
    }

    public void load(YamlConfiguration config, Collection<TurretType> types, List<String> problems) {
        ConfigurationSection g = config.getConfigurationSection("on-hit-effects");
        if (g == null) {
            g = new MemoryConfiguration();
        }
        global = new Global(g.getBoolean("enabled", true), g.getBoolean("apply-when-shield-blocks", false),
                g.getBoolean("commands.enabled", false),
                (int) Merge.clamp(g, "commands.max-per-second", 20, 1, 1000, problems, "config.yml on-hit-effects.commands"));
        Map<String, List<List<Effect>>> m = new HashMap<>();
        for (TurretType t : types) {
            ConfigurationSection y = t.section();
            String where = "turrets/" + t.id();
            List<Effect> base = y == null ? List.of() : read(y.getMapList("on-hit"), problems, where + ".on-hit");
            List<List<Effect>> perLevel = new ArrayList<>();
            for (int level = 1; level <= t.maxLevel(); level++) {
                String key = "levels." + level + ".on-hit";
                if (y != null && y.isList(key)) {
                    base = read(y.getMapList(key), problems, where + "." + key);
                }
                perLevel.add(base);
            }
            m.put(t.id(), List.copyOf(perLevel));
        }
        effects = Map.copyOf(m);
    }

    static List<Effect> read(List<Map<?, ?>> list, List<String> problems, String where) {
        List<Effect> out = new ArrayList<>();
        int i = 0;
        for (Map<?, ?> raw : list) {
            i++;
            MemoryConfiguration s = new MemoryConfiguration();
            for (Map.Entry<?, ?> e : raw.entrySet()) {
                s.set(String.valueOf(e.getKey()), e.getValue());
            }
            String at = where + " entry " + i;
            Kind kind;
            try {
                kind = Kind.valueOf(s.getString("type", "").trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                problems.add(at + ": type '" + s.getString("type") + "' must be potion/fire/freeze/knockback/pull/command, skipped");
                continue;
            }
            String effect = s.getString("effect", "").trim().toUpperCase(Locale.ROOT);
            if (kind == Kind.POTION && (effect.isEmpty() || !EFFECT_NAME.matcher(effect).matches())) {
                problems.add(at + ": potion needs an effect (for example POISON), skipped");
                continue;
            }
            String command = s.getString("command", "").trim();
            if (command.startsWith("/")) {
                command = command.substring(1);
            }
            if (kind == Kind.COMMAND && command.isEmpty()) {
                problems.add(at + ": command is empty, skipped");
                continue;
            }
            double seconds = Merge.clamp(s, "seconds", 3, 0, 3600, problems, at);
            out.add(new Effect(kind, Merge.clamp(s, "chance", 1, 0, 1, problems, at),
                    Merge.choice(s, "targets", Who.ALL, problems, at), effect,
                    (int) Math.round(seconds * 20), (int) Merge.clamp(s, "amplifier", 0, 0, 255, problems, at),
                    s.getBoolean("particles", true),
                    Merge.clamp(s, "strength", kind == Kind.PULL ? 0.6 : 0.5, 0, 10, problems, at),
                    Merge.clamp(s, "vertical", kind == Kind.PULL ? 0.1 : 0.25, -5, 5, problems, at), command));
        }
        return List.copyOf(out);
    }

    /** The effects a turret at this level applies. */
    public List<Effect> effects(TurretType type, int level) {
        List<List<Effect>> l = effects.get(type.id());
        if (l == null || l.isEmpty()) {
            return List.of();
        }
        return l.get(Math.max(1, Math.min(level, l.size())) - 1);
    }

    public Global global() {
        return global;
    }

    public void register(CombatHooks hooks) {
        hooks.hitListeners.add(new CombatHooks.HitListener() {
            public String id() { return "on-hit-effects"; }
            public void onHit(FireContext ctx, LivingEntity target, double damage) {
                if (HitNotes.blocked() && damage <= 0 && !global.whenBlocked()) {
                    return;
                }
                apply(ctx, target, damage);
            }
        });
        hooks.healListeners.add(new CombatHooks.HitListener() {
            public String id() { return "on-hit-effects"; }
            public void onHit(FireContext ctx, LivingEntity target, double healed) {
                apply(ctx, target, healed);
            }
        });
    }

    void apply(FireContext ctx, LivingEntity target, double amount) {
        if (!global.enabled()) {
            return;
        }
        EntityActions a = platform.actions();
        for (Effect e : effects(ctx.type(), ctx.turret().level())) {
            if (e.who() == Who.PLAYERS && !(target instanceof Player) || e.who() == Who.MOBS && target instanceof Player) {
                continue;
            }
            if (e.chance() < 1 && ctx.random().nextDouble() >= e.chance()) {
                continue;
            }
            Location from = HitNotes.from() == null ? ctx.muzzle() : HitNotes.from();
            switch (e.kind()) {
                case POTION -> {
                    if (!a.potion(target, e.effect(), Math.max(1, e.ticks()), e.amplifier(), e.particles(), true)) {
                        platform.logger().warning("turrets/" + ctx.type().id() + " on-hit: there is no potion effect " + e.effect());
                    }
                }
                case FIRE -> a.setFire(target, e.ticks());
                case FREEZE -> a.freeze(target, e.ticks());
                case KNOCKBACK -> a.push(target, from, e.strength(), e.vertical());
                case PULL -> a.push(target, from, -e.strength(), e.vertical());
                case COMMAND -> runCommand(ctx.turret(), ctx.type(), target, amount, e.command());
            }
        }
    }

    /** True if one more console command may run now (the switch is on and the server-wide rate allows it). */
    private boolean mayRunCommand() {
        if (!global.commands()) {
            return false;
        }
        long now = platform.nowMillis();
        if (now - windowStart >= 1000) {
            windowStart = now;
            commandsThisWindow = 0;
        }
        if (commandsThisWindow >= global.commandsPerSecond()) {
            return false;
        }
        commandsThisWindow++;
        return true;
    }

    /**
     * A drone type's {@code commands.on-kill} line (BattleDrones' killed-commands): run as the console under the same
     * switch and rate as turret commands, with only safe values put in ({target}, {target_uuid}, {target_type},
     * {owner}, {owner_uuid}, {type}, {level}, {world}, {x}, {y}, {z}, {amount}).
     */
    public void runDroneCommand(String template, tw.sunlittown.ironroost.drone.Drone drone, String ownerName,
                                LivingEntity target, double amount) {
        String t = template == null ? "" : template.trim();
        if (t.startsWith("/")) {
            t = t.substring(1);
        }
        if (t.isEmpty() || !mayRunCommand()) {
            return;
        }
        Location l = target.getLocation();
        String name = target instanceof Player p ? p.getName() : target.getType().name().toLowerCase(Locale.ROOT);
        String world = l.getWorld() == null ? "" : l.getWorld().getName();
        String cmd = t
                .replace("{target}", name)
                .replace("{target_uuid}", target.getUniqueId().toString())
                .replace("{target_type}", target.getType().name().toLowerCase(Locale.ROOT))
                .replace("{owner}", String.valueOf(ownerName).replaceAll("[^A-Za-z0-9_]", ""))
                .replace("{owner_uuid}", drone.owner().toString())
                .replace("{type}", drone.typeId())
                .replace("{level}", String.valueOf(drone.level()))
                .replace("{world}", world.replaceAll("[^A-Za-z0-9_\\-]", ""))
                .replace("{x}", String.valueOf(l.getBlockX()))
                .replace("{y}", String.valueOf(l.getBlockY()))
                .replace("{z}", String.valueOf(l.getBlockZ()))
                .replace("{amount}", String.format(Locale.ROOT, "%.1f", amount));
        ranCommands.add(cmd);
        if (ranCommands.size() > 50) {
            ranCommands.removeFirst();
        }
        platform.actions().consoleCommand(cmd);
    }

    void runCommand(Turret t, TurretType type, LivingEntity target, double amount, String template) {
        if (!mayRunCommand()) {
            return;
        }
        Location l = target.getLocation();
        // only safe values go in: player names (letters, digits, _), entity type names, numbers and ids
        String name = target instanceof Player p ? p.getName() : target.getType().name().toLowerCase(Locale.ROOT);
        String cmd = template
                .replace("{target}", name)
                .replace("{target_uuid}", target.getUniqueId().toString())
                .replace("{target_type}", target.getType().name().toLowerCase(Locale.ROOT))
                .replace("{owner}", t.ownerName().replaceAll("[^A-Za-z0-9_]", ""))
                .replace("{owner_uuid}", t.owner().toString())
                .replace("{turret}", t.shortId())
                .replace("{type}", type.id())
                .replace("{world}", t.pos().world().replaceAll("[^A-Za-z0-9_\\-]", ""))
                .replace("{x}", String.valueOf(l.getBlockX()))
                .replace("{y}", String.valueOf(l.getBlockY()))
                .replace("{z}", String.valueOf(l.getBlockZ()))
                .replace("{amount}", String.format(Locale.ROOT, "%.1f", amount));
        ranCommands.add(cmd);
        if (ranCommands.size() > 50) {
            ranCommands.removeFirst();
        }
        platform.actions().consoleCommand(cmd);
    }

    public List<String> ranCommands() {
        return ranCommands;
    }
}
