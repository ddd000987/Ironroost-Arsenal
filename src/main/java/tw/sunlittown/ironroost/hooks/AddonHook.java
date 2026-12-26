package tw.sunlittown.ironroost.hooks;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.plugin.Plugin;
import tw.sunlittown.ironroost.api.ProtectionProvider;
import tw.sunlittown.ironroost.target.Relation;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.logging.Level;

/**
 * Another plugin's {@link ProtectionProvider} as a {@link ProtectionHook}. Its no-PvP areas, claimed animals and every
 * relation count (it has no section in config.yml), and it is there while its plugin is enabled. What it throws is
 * logged now and then and passed on, which every rule takes as "can't tell".
 */
public final class AddonHook implements ProtectionHook {

    private final Plugin plugin;
    private final ProtectionProvider provider;
    private final String name;
    private final LongSupplier clock;
    private final boolean towns;
    private long lastLogged;
    private boolean logged;

    public AddonHook(Plugin plugin, ProtectionProvider provider, String name, LongSupplier clock) {
        this.plugin = plugin;
        this.provider = provider;
        this.name = name;
        this.clock = clock;
        this.towns = overridesRelation(provider);
    }

    /** True if it says how players stand with each other; then menus offer the town switches. */
    private static boolean overridesRelation(ProtectionProvider provider) {
        try {
            return provider.getClass().getMethod("relation", UUID.class, UUID.class).getDeclaringClass() != ProtectionProvider.class;
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    /** The plugin that added it. */
    public Plugin plugin() {
        return plugin;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public boolean installed() {
        return plugin.isEnabled();
    }

    @Override
    public Answer pvp(UUID owner, Location at) {
        return ask(() -> answer(provider.pvp(owner, at.clone())));
    }

    @Override
    public Answer harmAnimal(UUID owner, LivingEntity animal) {
        return ask(() -> answer(provider.harmAnimal(owner, animal)));
    }

    @Override
    public Answer build(UUID player, Location at) {
        return ask(() -> answer(provider.build(player, at.clone())));
    }

    @Override
    public Set<String> regionIds(Location at) {
        return ask(() -> {
            Set<String> ids = provider.regionIds(at.clone());
            if (ids == null) {
                return null;
            }
            Set<String> out = new HashSet<>();
            ids.forEach(id -> out.add(id.toLowerCase(Locale.ROOT)));
            return out;
        });
    }

    @Override
    public boolean hasTowns() {
        return towns;
    }

    @Override
    public Relation relation(UUID owner, UUID other) {
        return ask(() -> {
            ProtectionProvider.Relation r = provider.relation(owner, other);
            return r == null ? Relation.NONE : switch (r) {
                case NONE -> Relation.NONE;
                case SAME_TOWN -> Relation.SAME_TOWN;
                case SAME_NATION -> Relation.SAME_NATION;
                case ALLY -> Relation.ALLY;
            };
        });
    }

    private static Answer answer(ProtectionProvider.Answer a) {
        return a == null ? Answer.UNKNOWN : switch (a) {
            case ALLOW -> Answer.ALLOW;
            case DENY -> Answer.DENY;
            case UNKNOWN -> Answer.UNKNOWN;
        };
    }

    private <T> T ask(Supplier<T> call) {
        try {
            return call.get();
        } catch (Exception | LinkageError e) {
            long now = clock.getAsLong();
            if (!logged || now - lastLogged >= ProtectionHooks.WARN_EVERY_MILLIS) {
                logged = true;
                lastLogged = now;
                plugin.getLogger().log(Level.WARNING, "The protection provider " + name + " failed", e);
            }
            throw new IllegalStateException(e);
        }
    }
}
