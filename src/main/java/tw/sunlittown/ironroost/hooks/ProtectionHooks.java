package tw.sunlittown.ironroost.hooks;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.ironroost.target.Friends;
import tw.sunlittown.ironroost.target.Relation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.logging.Logger;

/**
 * Every installed protection plugin together: with none, the general rules apply; with several,
 * any one that refuses refuses. A plugin the server owner marked as required but that is missing, or a plugin whose
 * calls fail, stops units from hurting players (mobs are still shot) and warns the console now and then.
 * Built again on each reload. Main thread only.
 */
public final class ProtectionHooks implements Friends.Relations {

    /** Which relations a town or land plugin counts as friends that must not be shot. */
    public record RelationRules(boolean sameTown, boolean sameNation, boolean allies) {
        public static final RelationRules NONE = new RelationRules(false, false, false);

        public boolean protects(Relation r) {
            return r == Relation.SAME_TOWN && sameTown || r == Relation.SAME_NATION && sameNation
                    || r == Relation.ALLY && allies;
        }
    }

    /**
     * What the server owner switched on. Plugin names are compared without case.
     *
     * @param enabled      false switches every no-PvP check off (the world's own setting included)
     * @param worldPvp     respect the world's own pvp setting
     * @param pvpFrom      plugins whose no-PvP areas count
     * @param required     plugins that must be installed and working before units hurt players
     * @param relations    per plugin, which relations count as friends
     * @param animalsFrom  plugins whose claimed-animal protection counts
     * @param disabled     plugins whose hook isn't used at all
     */
    public record Settings(boolean enabled, boolean worldPvp, Set<String> pvpFrom, Set<String> required,
                           Map<String, RelationRules> relations, Set<String> animalsFrom, Set<String> disabled) {

        public static final Settings DEFAULTS = new Settings(true, true,
                Set.of("worldguard", "towny", "lands", "griefprevention"), Set.of(),
                Map.of("towny", new RelationRules(true, true, true), "lands", new RelationRules(true, true, false)),
                Set.of("lands", "griefprevention"), Set.of());

        public Settings {
            pvpFrom = lower(pvpFrom);
            required = lower(required);
            animalsFrom = lower(animalsFrom);
            disabled = lower(disabled);
            Map<String, RelationRules> m = new HashMap<>();
            relations.forEach((k, v) -> m.put(k.toLowerCase(Locale.ROOT), v));
            relations = Map.copyOf(m);
        }

        private static Set<String> lower(Set<String> s) {
            Set<String> out = new HashSet<>();
            for (String x : s) {
                out.add(x.trim().toLowerCase(Locale.ROOT));
            }
            return Set.copyOf(out);
        }
    }

    /** How often the same warning may be logged. */
    public static final long WARN_EVERY_MILLIS = 60_000;

    /** A plugin added through the API has no section in config.yml: every relation protects. */
    private static final RelationRules ALL_RELATIONS = new RelationRules(true, true, true);

    private final List<ProtectionHook> hooks;
    private final Settings settings;
    private final Predicate<String> worldPvp;
    private final Logger logger;
    private final LongSupplier clock;
    private final Map<String, Long> lastWarned = new HashMap<>();

    /**
     * @param installed every hook the server found (installed plugins); the ones switched off in {@code settings}
     *                  are left out here
     * @param worldPvp  whether a world's own setting allows PvP, by world name
     */
    public ProtectionHooks(List<ProtectionHook> installed, Settings settings, Predicate<String> worldPvp, Logger logger,
                           LongSupplier clock) {
        List<ProtectionHook> use = new ArrayList<>();
        for (ProtectionHook h : installed) {
            if (h != null && !settings.disabled().contains(key(h))) {
                use.add(h);
            }
        }
        this.hooks = List.copyOf(use);
        this.settings = settings;
        this.worldPvp = worldPvp;
        this.logger = logger;
        this.clock = clock;
        List<String> missing = missingRequired();
        if (!missing.isEmpty()) {
            logger.warning("Required protection plugin(s) " + missing + " are not installed or not working; "
                    + "units won't hurt players until they are (no-pvp-areas.required-plugins in config.yml).");
        }
    }

    /** No plugins, default settings: only the world's own pvp setting counts. */
    public static ProtectionHooks none(Logger logger) {
        return new ProtectionHooks(List.of(), Settings.DEFAULTS, w -> true, logger, System::currentTimeMillis);
    }

    private static String key(ProtectionHook h) {
        return h.name().toLowerCase(Locale.ROOT);
    }

    /** The hooks of the plugins installed right now. */
    public List<ProtectionHook> active() {
        List<ProtectionHook> out = new ArrayList<>(hooks.size());
        for (ProtectionHook h : hooks) {
            if (installed(h)) {
                out.add(h);
            }
        }
        return out;
    }

    private static boolean installed(ProtectionHook h) {
        try {
            return h.installed();
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    public Settings settings() {
        return settings;
    }

    /** The required plugins that aren't installed (lower case, sorted), for /ars status. */
    public List<String> missingRequired() {
        List<String> missing = new ArrayList<>();
        for (String r : settings.required()) {
            if (!has(r)) {
                missing.add(r);
            }
        }
        missing.sort(null);
        return missing;
    }

    /** True if a plugin of this name is installed and its hook in use. */
    public boolean has(String name) {
        String k = name.toLowerCase(Locale.ROOT);
        for (ProtectionHook h : hooks) {
            if (key(h).equals(k) && installed(h)) {
                return true;
            }
        }
        return false;
    }

    /** True if the plugin is among those switched on, or was added through the API (those always are). */
    private static boolean counts(ProtectionHook h, Set<String> switchedOn) {
        return h instanceof AddonHook || switchedOn.contains(key(h));
    }

    private void warn(String key, String message) {
        long now = clock.getAsLong();
        Long last = lastWarned.get(key);
        if (last == null || now - last >= WARN_EVERY_MILLIS) {
            lastWarned.put(key, now);
            logger.warning(message);
        }
    }

    /**
     * Why players can't be hurt by a unit with these spots involved (where it fires from, where the shot lands,
     * where the player stands), or null if they can. Nulls in {@code spots} are skipped.
     */
    public String pvpRefusal(UUID owner, Location... spots) {
        if (!settings.required().isEmpty()) {
            List<String> missing = missingRequired();
            if (!missing.isEmpty()) {
                warn("required", "Units don't hurt players: required protection plugin(s) " + missing + " missing.");
                return "protection-required";
            }
        }
        if (!settings.enabled()) {
            return null;
        }
        Set<String> seen = new HashSet<>();
        for (Location at : spots) {
            if (at == null || at.getWorld() == null) {
                continue;
            }
            if (!seen.add(at.getWorld().getName() + ":" + at.getBlockX() + ":" + at.getBlockY() + ":" + at.getBlockZ())) {
                continue;
            }
            if (settings.worldPvp() && !worldPvp.test(at.getWorld().getName())) {
                return "world-pvp";
            }
            for (ProtectionHook h : hooks) {
                if (!counts(h, settings.pvpFrom()) || !installed(h)) {
                    continue;
                }
                ProtectionHook.Answer a = answer(h, () -> h.pvp(owner, at));
                if (a == ProtectionHook.Answer.DENY) {
                    return key(h);
                }
                if (a == ProtectionHook.Answer.UNKNOWN) {
                    warn(key(h) + "-failing", h.name() + " can't be asked right now; units leave players alone until it works again.");
                    return key(h) + "-failing";
                }
            }
        }
        return null;
    }

    /** Why a unit of {@code owner} can't hurt this animal where it stands (claimed land), or null if it can. */
    public String animalRefusal(UUID owner, LivingEntity animal) {
        for (ProtectionHook h : hooks) {
            if (!counts(h, settings.animalsFrom()) || !installed(h)) {
                continue;
            }
            ProtectionHook.Answer a = answer(h, () -> h.harmAnimal(owner, animal));
            if (a == ProtectionHook.Answer.DENY) {
                return key(h);
            }
            if (a == ProtectionHook.Answer.UNKNOWN) {
                warn(key(h) + "-failing", h.name() + " can't be asked right now; units leave claimed animals alone until it works again.");
                return key(h) + "-failing";
            }
        }
        return null;
    }

    /** Every plugin's region ids at the spot (lower case), or null while a plugin can't tell. */
    public Set<String> regionIds(Location at) {
        Set<String> out = new HashSet<>();
        for (ProtectionHook h : hooks) {
            if (!installed(h)) {
                continue;
            }
            Set<String> ids;
            try {
                ids = h.regionIds(at);
            } catch (RuntimeException | LinkageError e) {
                ids = null;
            }
            if (ids == null) {
                warn(key(h) + "-regions", h.name() + " regions can't be read right now; region rules can't be applied as usual.");
                return null;
            }
            out.addAll(ids);
        }
        return out;
    }

    /** True if something can know regions: WorldGuard, or a plugin added through the API. */
    public boolean hasRegions() {
        return has("WorldGuard") || hooks.stream().anyMatch(h -> h instanceof AddonHook && installed(h));
    }

    /**
     * True if the spot is in one of these regions ({@code __global__} = everywhere). False without {@link #hasRegions}
     * and while the regions can't be told. An empty list costs nothing.
     */
    public boolean inRegion(Set<String> regions, Location at) {
        if (regions.isEmpty() || !hasRegions()) {
            return false;
        }
        if (regions.contains("__global__")) {
            return true;
        }
        Set<String> here = regionIds(at);
        return here != null && !Collections.disjoint(here, regions);
    }

    /**
     * Why a gun explosion of {@code player} may not break the block at {@code at}, or null if every installed protection
     * plugin lets them build there. A plugin whose calls fail, or a required plugin that is missing,
     * refuses: nothing is broken until it works.
     */
    public String buildRefusal(UUID player, Location at) {
        if (!settings.required().isEmpty() && !missingRequired().isEmpty()) {
            return "protection-required";
        }
        for (ProtectionHook h : hooks) {
            if (!installed(h)) {
                continue;
            }
            if (h.failing()) {
                return key(h) + "-failing";
            }
            ProtectionHook.Answer a = answer(h, () -> h.build(player, at));
            if (a == ProtectionHook.Answer.DENY) {
                return key(h);
            }
            if (a == ProtectionHook.Answer.UNKNOWN) {
                return key(h) + "-failing";
            }
        }
        return null;
    }

    /** True if a plugin with towns or lands is installed. */
    public boolean hasTowns() {
        return hooks.stream().anyMatch(h -> h.hasTowns() && installed(h));
    }

    /** The first relation any plugin knows between the two players ({@link Relation#NONE} if none). */
    @Override
    public Relation relation(UUID owner, UUID other) {
        for (ProtectionHook h : hooks) {
            if (!installed(h)) {
                continue;
            }
            Relation r;
            try {
                r = h.relation(owner, other);
            } catch (RuntimeException | LinkageError e) {
                r = Relation.NONE;
            }
            if (r != null && r != Relation.NONE) {
                return r;
            }
        }
        return Relation.NONE;
    }

    /**
     * True if a plugin added through the API knows the two as friends, or can't tell (for hits on a turret; the other
     * plugins' towns are asked there directly).
     */
    public boolean addonFriends(UUID owner, UUID player) {
        for (ProtectionHook h : hooks) {
            if (h instanceof AddonHook && installed(h)) {
                try {
                    if (h.relation(owner, player) != Relation.NONE) {
                        return true;
                    }
                } catch (RuntimeException | LinkageError e) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Why a unit of {@code owner} must spare this player as a town or land friend, or null. A plugin whose calls fail
     * can't tell who is a friend, so the player is spared until it can.
     */
    public String relationRefusal(UUID owner, UUID player) {
        for (ProtectionHook h : hooks) {
            RelationRules rules = h instanceof AddonHook ? ALL_RELATIONS
                    : settings.relations().getOrDefault(key(h), RelationRules.NONE);
            if (!(rules.sameTown() || rules.sameNation() || rules.allies()) || !installed(h)) {
                continue;
            }
            if (h.failing()) {
                return key(h) + "-failing";
            }
            Relation r;
            try {
                r = h.relation(owner, player);
            } catch (RuntimeException | LinkageError e) {
                return key(h) + "-failing";
            }
            if (h.failing()) {
                return key(h) + "-failing";
            }
            if (rules.protects(r)) {
                return key(h);
            }
        }
        return null;
    }

    private static ProtectionHook.Answer answer(ProtectionHook h, java.util.function.Supplier<ProtectionHook.Answer> call) {
        try {
            ProtectionHook.Answer a = call.get();
            return a == null ? ProtectionHook.Answer.UNKNOWN : a;
        } catch (RuntimeException | LinkageError e) {
            return ProtectionHook.Answer.UNKNOWN;
        }
    }
}
