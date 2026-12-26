package tw.sunlittown.turrets.health;

import org.bukkit.configuration.ConfigurationSection;
import tw.sunlittown.turrets.config.Merge;

import java.util.List;

/** The health settings of one turret type (config.yml {@code health:} with the type file's {@code health:} on top). */
public record HealthRules(
        boolean enabled,
        double defaultMax,
        Source players,
        int punchCooldownTicks,
        boolean creativeCanDamage,
        Source projectiles,
        boolean arrowsUseOwnDamage,
        double otherProjectileDamage,
        boolean mobProjectiles,
        Source guns,
        Source explosions,
        double explosionDamage,
        double explosionRadius,
        boolean ownerCanDamage,
        boolean trustedCanDamage,
        boolean friendsCanDamage,
        boolean regen,
        double regenPerSecond,
        double regenDelaySeconds,
        boolean dropItem,
        double dropChance,
        boolean keepLevel,
        boolean destroyEffect,
        String destroySound,
        boolean notifyDestroyed,
        boolean notifyAttacked,
        double notifyCooldownSeconds,
        String hitSound,
        float hitVolume,
        float hitPitch) {

    /** One way of being hurt: switched on, and how much its damage counts. */
    public record Source(boolean enabled, double multiplier) {
    }

    static HealthRules read(ConfigurationSection s, List<String> problems, String where) {
        return new HealthRules(
                s.getBoolean("enabled", true),
                Merge.clamp(s, "default-max-health", 40, 1, 1_000_000, problems, where),
                source(s, "from-players", 1, problems, where),
                (int) Merge.clamp(s, "from-players.cooldown-ticks", 10, 0, 1200, problems, where),
                s.getBoolean("from-players.creative-can-damage", false),
                source(s, "from-projectiles", 0.15, problems, where),
                s.getBoolean("from-projectiles.arrows-use-own-damage", true),
                Merge.clamp(s, "from-projectiles.other-damage", 2, 0, 10_000, problems, where),
                s.getBoolean("from-projectiles.from-mobs", true),
                source(s, "from-guns", 0.1, problems, where),
                source(s, "from-explosions", 1, problems, where),
                Merge.clamp(s, "from-explosions.damage", 30, 0, 100_000, problems, where),
                Merge.clamp(s, "from-explosions.radius", 6, 0.5, 64, problems, where),
                s.getBoolean("who-can-damage.owner", false),
                s.getBoolean("who-can-damage.trusted", false),
                s.getBoolean("who-can-damage.town-friends", false),
                s.getBoolean("regen.enabled", true),
                Merge.clamp(s, "regen.per-second", 0.5, 0, 1_000_000, problems, where),
                Merge.clamp(s, "regen.delay-seconds", 10, 0, 86_400, problems, where),
                s.getBoolean("on-destroy.drop-turret-item", true),
                Merge.clamp(s, "on-destroy.drop-chance", 1, 0, 1, problems, where),
                s.getBoolean("on-destroy.keep-level", true),
                s.getBoolean("on-destroy.effect", true),
                s.getString("on-destroy.sound", "minecraft:entity.generic.explode"),
                s.getBoolean("on-destroy.notify-owner", true),
                s.getBoolean("notify-owner-when-attacked", true),
                Merge.clamp(s, "notify-cooldown-seconds", 60, 0, 86_400, problems, where),
                s.getString("hit-sound", "minecraft:block.anvil.land"),
                (float) s.getDouble("hit-volume", 0.4), (float) s.getDouble("hit-pitch", 1.6));
    }

    private static Source source(ConfigurationSection s, String key, double multiplier, List<String> problems, String where) {
        return new Source(s.getBoolean(key + ".enabled", true),
                Merge.clamp(s, key + ".multiplier", multiplier, 0, 1000, problems, where));
    }
}
