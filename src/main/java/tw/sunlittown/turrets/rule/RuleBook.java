package tw.sunlittown.turrets.rule;

import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.AbstractVillager;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;
import tw.sunlittown.turrets.TurretService;
import tw.sunlittown.ironroost.hooks.ProtectionHooks;
import tw.sunlittown.turrets.combat.CombatHooks;
import tw.sunlittown.ironroost.target.FilterChain;
import tw.sunlittown.ironroost.target.TargetContext;
import tw.sunlittown.ironroost.target.TargetFilter;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.platform.TownBridge;
import tw.sunlittown.turrets.store.TurretRegistry;
import tw.sunlittown.turrets.type.TurretType;
import tw.sunlittown.turrets.type.TypeRegistry;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Who turrets may shoot and where they may stand: peacekeeping mode, trusted players, owner offline,
 * Towny towns, blocked worlds and regions, per-player limits, spacing and the protected area around a turret.
 * Each rule plugs into the hooks the core already has (target filters, fire gates, placement and access
 * rules), so the attack code doesn't know about any of them.
 */
public final class RuleBook {

    public static final String PEACE_KEY = "peacekeeping";

    public static final String PERM_BYPASS_WORLD = "ironroost.arsenal.turret.bypass.world";
    public static final String PERM_BYPASS_LIMIT = "ironroost.arsenal.turret.bypass.limit";
    public static final String PERM_BYPASS_SPACING = "ironroost.arsenal.turret.bypass.spacing";
    public static final String PERM_BYPASS_TOWNY = "ironroost.arsenal.turret.bypass.towny";
    public static final String PERM_BYPASS_AREA = "ironroost.arsenal.turret.bypass.area";
    public static final String PERM_BYPASS_REGION = "ironroost.arsenal.turret.bypass.region";
    public static final String PERM_LIMIT_PREFIX = "ironroost.arsenal.turret.limit.";
    /** Trusted list sizes (config.yml {@code trusted.tiers}). */
    public static final String PERM_TRUST_PREFIX = "ironroost.arsenal.trust.limit.";

    /** Filter order numbers (see TargetFilter; the protection rules sit between them, 72 to 75). */
    public static final int ORDER_TRUSTED = 70, ORDER_PEACE = 80;

    private final Platform platform;
    private final TurretRegistry turrets;
    private final TypeRegistry types;
    private final TurretService service;
    private final TrustBook trust = new TrustBook(() -> config().trusted().enabled());
    private final AggressionTracker tracker = new AggressionTracker();
    private final Map<UUID, Long> ownerLeftAt = new HashMap<>();
    private RulesConfig config;
    private Map<String, TypeRules> typeRules = Map.of();
    private TypeRules fallback;

    public RuleBook(Platform platform, TurretRegistry turrets, TypeRegistry types, TurretService service) {
        this.platform = platform;
        this.turrets = turrets;
        this.types = types;
        this.service = service;
    }

    public RulesConfig config() { return config; }
    /** Whom each player trusts. */
    public TrustBook trust() { return trust; }
    public AggressionTracker tracker() { return tracker; }
    public TownBridge towns() { return platform.towns(); }

    /** Reads the rules from config.yml and every type's overrides. */
    public void load(YamlConfiguration configFile, Collection<TurretType> allTypes, List<String> problems) {
        config = RulesConfig.read(configFile, problems);
        fallback = new TypeRules(config.peacekeeping(), config.ownerOffline(), config.spacing().minDistance(), -1, Map.of());
        config.trusted().tiers().keySet().forEach(n -> declareTier(PERM_TRUST_PREFIX, n, "Trusted list size"));
        config.limits().tiers().keySet().forEach(n -> declareTier(PERM_LIMIT_PREFIX, n, "Turret limit"));
        Map<String, TypeRules> m = new HashMap<>();
        long keep = config.retaliationWindowSeconds() * 1000L;
        for (TurretType t : allTypes) {
            String where = "turrets/" + t.id();
            ConfigurationSection s = t.section();
            Peacekeeping pk = Peacekeeping.read(s == null ? null : s.getConfigurationSection("peacekeeping"),
                    config.peacekeeping(), problems, where);
            RulesConfig.OwnerOffline oo = RulesConfig.OwnerOffline.read(
                    s == null ? null : s.getConfigurationSection("owner-offline"), config.ownerOffline(), problems, where);
            double minDist = s == null ? config.spacing().minDistance()
                    : s.getDouble("placement.min-distance", config.spacing().minDistance());
            if (minDist < 0 || minDist > 256) {
                problems.add(where + " placement.min-distance: " + minDist + " must be between 0 and 256, using the value from config.yml");
                minDist = config.spacing().minDistance();
            }
            int maxPer = s == null ? -1 : s.getInt("placement.max-per-player", -1);
            Map<String, Integer> tiers = RulesConfig.readTiers(s == null ? null : s.getConfigurationSection("placement.tiers"),
                    where + " placement.tiers", problems);
            tiers.keySet().forEach(n -> declareTier(PERM_LIMIT_PREFIX, n, "Turret limit"));
            m.put(t.id(), new TypeRules(pk, oo, minDist, maxPer, tiers));
            keep = Math.max(keep, pk.aggressionSeconds() * 1000L);
        }
        typeRules = Map.copyOf(m);
        tracker.configure(Math.max(keep, config.peacekeeping().aggressionSeconds() * 1000L),
                config.retaliationWindowSeconds() * 1000L);
    }

    /** Tier names are made up in the files: nobody's unless given, not every operator's. */
    private void declareTier(String prefix, String name, String what) {
        platform.declarePermission(prefix + name, what + " of the tier " + name);
    }

    public TypeRules rules(String typeId) {
        return typeRules.getOrDefault(typeId, fallback);
    }

    // ------------------------------------------------------------------ wiring

    /** Plugs every rule into the core's hooks. Called once. */
    public void register(FilterChain filters, CombatHooks hooks, Supplier<ProtectionHooks> protection) {
        filters.register(simple("trusted", ORDER_TRUSTED, false, this::allowsTrusted));
        filters.register(simple("peacekeeping", ORDER_PEACE, true, this::allowsPeacekeeping));
        hooks.gates.add(new CombatHooks.FireGate() {
            public String id() { return "owner-offline"; }
            public boolean canFire(Turret t, TurretType type) { return ownerOnlineEnough(t, type); }
        });
        hooks.gates.add(new CombatHooks.FireGate() {
            public String id() { return "world"; }
            public boolean canFire(Turret t, TurretType type) {
                return !config.worlds().stopExistingTurrets() || config.worlds().allows(t.pos().world());
            }
        });
        service.placementRules.add(rule("world", (p, type, pos) -> !config.worlds().allows(pos.world())
                && !p.hasPermission(PERM_BYPASS_WORLD) ? new PlacementRule.Denial("place.blocked-world", "world", pos.world()) : null));
        service.placementRules.add(rule("region", (p, type, pos) -> !p.hasPermission(PERM_BYPASS_REGION)
                && protection.get().inRegion(config.noUse().turrets(), platform.worlds().muzzle(pos, 0.5))
                ? new PlacementRule.Denial("place.blocked-region") : null));
        service.placementRules.add(rule("towny", this::checkTowny));
        service.placementRules.add(rule("limit", this::checkLimit));
        service.placementRules.add(rule("spacing", this::checkSpacing));
        service.accessRules.add(new AccessRule() {
            public String id() { return "trusted"; }
            public boolean mayManage(Player p, Turret t) {
                return config.trusted().canOpenMenu() && trust.trusts(t.owner(), p.getUniqueId());
            }
        });
    }

    private interface Check {
        PlacementRule.Denial check(Player p, TurretType type, BlockPos pos);
    }

    private static PlacementRule rule(String id, Check c) {
        return new PlacementRule() {
            public String id() { return id; }
            public Denial check(Player p, TurretType type, BlockPos pos) { return c.check(p, type, pos); }
        };
    }

    private static TargetFilter simple(String id, int order, boolean safety, java.util.function.Predicate<TargetContext> test) {
        return new TargetFilter() {
            public String id() { return id; }
            public int order() { return order; }
            public boolean safety() { return safety; }
            public boolean allows(TargetContext c) { return test.test(c); }
        };
    }

    // ------------------------------------------------------------------ targeting

    boolean allowsTrusted(TargetContext c) {
        if (c.candidate() instanceof Player p) {
            return !trust.trusts(c.shooter().owner(), p.getUniqueId());
        }
        if (config.trusted().spareTrustedPets() && c.candidate() instanceof Tameable pet && pet.getOwnerUniqueId() != null) {
            return !trust.trusts(c.shooter().owner(), pet.getOwnerUniqueId());
        }
        return true;
    }

    /** A drone keeping the peace, and where it is now (aggression counts within its range of this spot). */
    public record Keeper(BlockPos at) {
    }

    /** Drones that keep the peace, by unit id (set by the drone part; empty = none). */
    public java.util.function.Function<UUID, java.util.Optional<Keeper>> droneKeepers = id -> java.util.Optional.empty();

    boolean allowsPeacekeeping(TargetContext c) {
        Turret turret = turrets.byId(c.shooter().ref().unitId());
        Peacekeeping pk;
        BlockPos at;
        if (turret != null) {
            pk = rules(turret.typeId()).peacekeeping();
            if (!pk.enabled() || !isPeacekeeping(turret)) {
                return true;
            }
            at = turret.pos();
        } else {
            // a drone: the server's peacekeeping rules, its owner's switch, and where it flies now
            var keeper = droneKeepers.apply(c.shooter().ref().unitId());
            pk = fallback.peacekeeping();
            if (keeper.isEmpty() || !pk.enabled() || pk.playerCanToggle() && c.shooter().ordered(c.candidate())) {
                return true;
            }
            at = keeper.get().at();
        }
        if (c.candidate() instanceof Player p) {
            return isHostile(p, at, pk, c.shooter().range());
        }
        if (c.category() == TargetCategory.ANIMALS && pk.spareAnimals()) {
            return false;
        }
        return !(c.category() == TargetCategory.OTHERS && pk.spareOthers());
    }

    /** Would a peacekeeping turret with these rules shoot this player right now? */
    public boolean isHostile(Player p, Turret t, Peacekeeping pk, double range) {
        return isHostile(p, t.pos(), pk, range);
    }

    /** Would a peacekeeper at {@code at} with these rules shoot this player right now? */
    public boolean isHostile(Player p, BlockPos at, Peacekeeping pk, double range) {
        if (pk.dangerousItems()) {
            if (pk.checkMainHand() && dangerous(platform.heldItem(p, false), pk)) {
                return true;
            }
            if (pk.checkOffHand() && dangerous(platform.heldItem(p, true), pk)) {
                return true;
            }
        }
        return tracker.isAggressor(p.getUniqueId(), pk, at, range, platform.nowMillis());
    }

    private static boolean dangerous(String item, Peacekeeping pk) {
        return item != null && pk.items().contains(item);
    }

    public boolean isPeacekeeping(Turret t) {
        String v = t.data().get(PEACE_KEY);
        if (v == null) {
            return rules(t.typeId()).peacekeeping().defaultOn();
        }
        return v.equals("on");
    }

    public void setPeacekeeping(Turret t, boolean on) {
        t.data().put(PEACE_KEY, on ? "on" : "off");
        turrets.markDirty();
    }

    // ------------------------------------------------------------------ recording fights

    /** Records that a player hurt an entity. Called for every real hit (not the turrets' own). */
    public void recordAttack(Player attacker, Entity victim) {
        AggressionTracker.Victim kind;
        UUID victimOwner;
        if (victim instanceof Player vp) {
            kind = AggressionTracker.Victim.PLAYER;
            victimOwner = vp.getUniqueId();
        } else if (victim instanceof Tameable pet && pet.getOwnerUniqueId() != null) {
            kind = AggressionTracker.Victim.PET;
            victimOwner = pet.getOwnerUniqueId();
        } else if (victim instanceof AbstractVillager) {
            kind = AggressionTracker.Victim.VILLAGER;
            victimOwner = null;
        } else {
            return;
        }
        var l = victim.getLocation();
        String world = l.getWorld() == null ? "" : l.getWorld().getName();
        tracker.record(attacker.getUniqueId(), victimOwner, kind, world, l.getX(), l.getY(), l.getZ(), platform.nowMillis());
    }

    /**
     * Records that a player hit a turret (punched its block or shot it). Its owner, trusted players and the town
     * friends turrets spare don't count. Turret health (a later version) calls this too.
     */
    public void recordTurretAttack(Player attacker, Turret t) {
        UUID id = attacker.getUniqueId();
        if (id.equals(t.owner()) || trust.trusts(t.owner(), id) || townFriend(t.owner(), id)) {
            return;
        }
        BlockPos p = t.pos();
        tracker.record(id, t.owner(), AggressionTracker.Victim.TURRET, p.world(), p.x() + 0.5, p.y() + 0.5, p.z() + 0.5,
                platform.nowMillis());
    }

    /** The {@code towny.enabled} switch: with it off, nobody is a friend by their town. */
    public boolean usesTowny() {
        return config.towny().enabled();
    }

    /** True if the owner's town counts this player as a friend that turrets spare (the {@code towny.protect-*} switches). */
    private boolean townFriend(UUID owner, UUID player) {
        RulesConfig.Towny towny = config.towny();
        if (!towny.enabled()) {
            return false;
        }
        return switch (platform.towns().relation(owner, player)) {
            case SAME_TOWN -> towny.protectSameTown();
            case SAME_NATION -> towny.protectSameNation();
            case ALLY -> towny.protectAllies();
            case NONE -> false;
        };
    }

    // ------------------------------------------------------------------ owner offline

    public void ownerLeft(UUID player) {
        // only owners matter; remembering everyone who ever left would grow without end
        if (!turrets.ownedBy(player).isEmpty()) {
            ownerLeftAt.put(player, platform.nowMillis());
        }
    }

    /** The longest owner-offline grace time of any turret type, in milliseconds. */
    private long longestGraceMillis() {
        long longest = fallback == null ? 0 : fallback.ownerOffline().graceSeconds();
        for (TypeRules r : typeRules.values()) {
            longest = Math.max(longest, r.ownerOffline().graceSeconds());
        }
        return longest * 1000L;
    }

    /** For tests: how many owners who left are remembered. */
    public int ownersRemembered() {
        return ownerLeftAt.size();
    }

    public void ownerJoined(UUID player) {
        ownerLeftAt.remove(player);
    }

    boolean ownerOnlineEnough(Turret t, TurretType type) {
        RulesConfig.OwnerOffline oo = rules(type.id()).ownerOffline();
        if (!oo.stopFiring() || platform.player(t.owner()) != null) {
            return true;
        }
        Long left = ownerLeftAt.get(t.owner());
        return left != null && platform.nowMillis() - left < oo.graceSeconds() * 1000L;
    }

    // ------------------------------------------------------------------ placing

    PlacementRule.Denial checkTowny(Player p, TurretType type, BlockPos pos) {
        RulesConfig.Towny t = config.towny();
        TownBridge towns = platform.towns();
        if (!t.enabled() || !towns.active() || p.hasPermission(PERM_BYPASS_TOWNY)
                || (t.placement() == RulesConfig.TownPlacement.ANYWHERE && !t.requireOwnPlot())) {
            return null;
        }
        PlacementRule.Denial unavailable = new PlacementRule.Denial("place.towny-unavailable");
        if (towns.failing()) {
            return unavailable; // don't guess: the town rules can't be checked right now
        }
        String here = towns.townAt(pos);
        String mine = towns.townOf(p.getUniqueId());
        UUID plot = t.requireOwnPlot() && here != null ? towns.plotOwner(pos) : null;
        if (towns.failing()) {
            return unavailable; // a call failed while checking
        }
        boolean ownTown = here != null && here.equals(mine);
        switch (t.placement()) {
            case OWN_TOWN -> {
                if (!ownTown) {
                    return new PlacementRule.Denial("place.towny-own-town");
                }
            }
            case OWN_TOWN_OR_WILDERNESS -> {
                if (here != null && !ownTown) {
                    return new PlacementRule.Denial("place.towny-other-town");
                }
            }
            case ANY_TOWN -> {
                if (here == null) {
                    return new PlacementRule.Denial("place.towny-any-town");
                }
            }
            case ANYWHERE -> { }
        }
        if (t.requireOwnPlot() && here != null) {
            if (plot != null && !plot.equals(p.getUniqueId())) {
                return new PlacementRule.Denial("place.towny-plot");
            }
        }
        return null;
    }

    /** The most turrets this player may own, or -1 for no limit. */
    public int limitOf(Player p) {
        RulesConfig.Limits l = config.limits();
        if (!l.enabled() || p.hasPermission(PERM_BYPASS_LIMIT)) {
            return -1;
        }
        return RulesConfig.tiered(p, l.tiers(), PERM_LIMIT_PREFIX, l.defaultMax());
    }

    PlacementRule.Denial checkLimit(Player p, TurretType type, BlockPos pos) {
        if (!config.limits().enabled() || p.hasPermission(PERM_BYPASS_LIMIT)) {
            return null;
        }
        List<Turret> mine = turrets.ownedBy(p.getUniqueId());
        int limit = limitOf(p);
        if (limit >= 0 && mine.size() >= limit) {
            return new PlacementRule.Denial("place.limit", "limit", limit);
        }
        TypeRules own = rules(type.id());
        int perType = RulesConfig.tiered(p, own.tiers(), PERM_LIMIT_PREFIX, own.maxPerPlayer());
        if (perType >= 0 && mine.stream().filter(t -> t.typeId().equals(type.id())).count() >= perType) {
            return new PlacementRule.Denial("place.limit-type", "limit", perType, "type", tw.sunlittown.turrets.config.Lang.typeLabel(type));
        }
        int chunk = config.limits().maxPerChunk();
        if (chunk >= 0 && turrets.inChunk(pos).size() >= chunk) {
            return new PlacementRule.Denial("place.limit-chunk", "limit", chunk);
        }
        return null;
    }

    PlacementRule.Denial checkSpacing(Player p, TurretType type, BlockPos pos) {
        if (p.hasPermission(PERM_BYPASS_SPACING)) {
            return null;
        }
        double mine = rules(type.id()).minDistance();
        double widest = mine;
        for (TypeRules r : typeRules.values()) {
            widest = Math.max(widest, r.minDistance());
        }
        if (widest <= 0) {
            return null;
        }
        for (Turret other : turrets.near(pos, widest)) {
            if (config.spacing().onlySameOwner() && !other.owner().equals(p.getUniqueId())) {
                continue;
            }
            double need = Math.max(mine, rules(other.typeId()).minDistance());
            if (need > 0 && pos.distanceSquared(other.pos()) < need * need) {
                return new PlacementRule.Denial("place.too-close", "distance", tw.sunlittown.turrets.menu.DefaultButtons.number(need));
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ the area around a turret

    /**
     * The turret whose protected area keeps this player from changing this block, or null if they may.
     * {@code placing} is true for placing a block, false for breaking or emptying a bucket.
     */
    public Turret protectingFrom(Player p, BlockPos pos, boolean placing) {
        RulesConfig.NearTurret n = config.nearTurret();
        int r = placing ? Math.max(n.noPlaceRadius(), n.terrainRadius()) : n.terrainRadius();
        if (r <= 0 || p.hasPermission(PERM_BYPASS_AREA)) {
            return null;
        }
        for (Turret t : turrets.near(pos, r)) {
            if (t.pos().equals(pos)) {
                continue;
            }
            if (n.ownerExempt() && t.owner().equals(p.getUniqueId())) {
                continue;
            }
            if (n.trustedExempt() && trust.trusts(t.owner(), p.getUniqueId())) {
                continue;
            }
            return t;
        }
        return null;
    }

    /** True if the block is inside a turret's protected terrain (for explosions, pistons, fire and mobs). */
    public boolean terrainProtected(BlockPos pos) {
        int r = config.nearTurret().terrainRadius();
        if (r <= 0) {
            return false;
        }
        for (Turret t : turrets.near(pos, r)) {
            if (!t.pos().equals(pos)) {
                return true;
            }
        }
        return false;
    }

    /** Housekeeping now and then. */
    public void tidy() {
        long now = platform.nowMillis();
        tracker.pruneAll(now);
        long keep = longestGraceMillis();
        ownerLeftAt.values().removeIf(left -> now - left >= keep);
    }
}
