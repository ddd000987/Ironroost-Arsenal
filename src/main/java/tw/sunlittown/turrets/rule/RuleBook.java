package tw.sunlittown.turrets.rule;

import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.AbstractVillager;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;
import tw.sunlittown.turrets.TurretService;
import tw.sunlittown.turrets.combat.CombatHooks;
import tw.sunlittown.turrets.combat.FilterChain;
import tw.sunlittown.turrets.combat.TargetContext;
import tw.sunlittown.turrets.combat.TargetFilter;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.TargetCategory;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.platform.RegionBridge;
import tw.sunlittown.turrets.platform.TownBridge;
import tw.sunlittown.turrets.store.TurretRegistry;
import tw.sunlittown.turrets.type.TurretType;
import tw.sunlittown.turrets.type.TypeRegistry;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Who turrets may shoot and where they may stand: peacekeeping mode, trusted players, owner offline,
 * Towny towns, blocked worlds, per-player limits, spacing and the protected area around a turret.
 * Each rule plugs into the hooks the core already has (target filters, fire gates, placement and access
 * rules), so the attack code doesn't know about any of them.
 */
public final class RuleBook {

    public static final String PEACE_KEY = "peacekeeping";

    public static final String PERM_BYPASS_WORLD = "ironroost.turret.bypass.world";
    public static final String PERM_BYPASS_LIMIT = "ironroost.turret.bypass.limit";
    public static final String PERM_BYPASS_SPACING = "ironroost.turret.bypass.spacing";
    public static final String PERM_BYPASS_TOWNY = "ironroost.turret.bypass.towny";
    public static final String PERM_BYPASS_AREA = "ironroost.turret.bypass.area";
    public static final String PERM_LIMIT_PREFIX = "ironroost.turret.limit.";

    /** Filter order numbers (see TargetFilter). */
    public static final int ORDER_TRUSTED = 70, ORDER_NO_PVP = 72, ORDER_TOWNY = 75, ORDER_PEACE = 80;

    private final Platform platform;
    private final TurretRegistry turrets;
    private final TypeRegistry types;
    private final TurretService service;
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
    public AggressionTracker tracker() { return tracker; }
    public TownBridge towns() { return platform.towns(); }

    /** Reads the rules from config.yml and every type's overrides. */
    public void load(YamlConfiguration configFile, Collection<TurretType> allTypes, List<String> problems) {
        config = RulesConfig.read(configFile, problems);
        fallback = new TypeRules(config.peacekeeping(), config.ownerOffline(), config.spacing().minDistance(), -1);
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
            m.put(t.id(), new TypeRules(pk, oo, minDist, maxPer));
            keep = Math.max(keep, pk.aggressionSeconds() * 1000L);
        }
        typeRules = Map.copyOf(m);
        tracker.configure(Math.max(keep, config.peacekeeping().aggressionSeconds() * 1000L),
                config.retaliationWindowSeconds() * 1000L);
    }

    public TypeRules rules(String typeId) {
        return typeRules.getOrDefault(typeId, fallback);
    }

    // ------------------------------------------------------------------ wiring

    /** Plugs every rule into the core's hooks. Called once. */
    public void register(FilterChain filters, CombatHooks hooks) {
        filters.register(simple("trusted", ORDER_TRUSTED, this::allowsTrusted));
        filters.register(simple("no-pvp", ORDER_NO_PVP, this::allowsNoPvp));
        filters.register(simple("towny", ORDER_TOWNY, this::allowsTowny));
        filters.register(simple("peacekeeping", ORDER_PEACE, this::allowsPeacekeeping));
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
        service.placementRules.add(rule("towny", this::checkTowny));
        service.placementRules.add(rule("limit", this::checkLimit));
        service.placementRules.add(rule("spacing", this::checkSpacing));
        service.accessRules.add(new AccessRule() {
            public String id() { return "trusted"; }
            public boolean mayManage(Player p, Turret t) {
                return config.trusted().enabled() && config.trusted().canOpenMenu() && TrustedList.contains(t, p.getUniqueId());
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

    private static TargetFilter simple(String id, int order, java.util.function.Predicate<TargetContext> test) {
        return new TargetFilter() {
            public String id() { return id; }
            public int order() { return order; }
            public boolean allows(TargetContext c) { return test.test(c); }
        };
    }

    // ------------------------------------------------------------------ targeting

    boolean allowsTrusted(TargetContext c) {
        if (!config.trusted().enabled()) {
            return true;
        }
        if (c.candidate() instanceof Player p) {
            return !TrustedList.contains(c.turret(), p.getUniqueId());
        }
        if (config.trusted().spareTrustedPets() && c.candidate() instanceof Tameable pet && pet.getOwnerUniqueId() != null) {
            return !TrustedList.contains(c.turret(), pet.getOwnerUniqueId());
        }
        return true;
    }

    /** Players are never targeted where players can't fight each other (at the turret or where they stand). */
    boolean allowsNoPvp(TargetContext c) {
        RulesConfig.NoPvp np = config.noPvp();
        if (!np.enabled() || !(c.candidate() instanceof Player p)) {
            return true;
        }
        return !pvpOff(np, c.muzzle()) && !pvpOff(np, p.getLocation());
    }

    /** True if players can't fight each other at this spot, by the sources switched on. */
    boolean pvpOff(RulesConfig.NoPvp np, Location at) {
        if (at == null || at.getWorld() == null) {
            return false;
        }
        String world = at.getWorld().getName();
        if (np.world() && !platform.worldPvp(world)) {
            return true;
        }
        if (np.towny()) {
            TownBridge towns = platform.towns();
            if (towns.active() && (towns.failing()
                    || towns.pvpOff(new BlockPos(world, at.getBlockX(), at.getBlockY(), at.getBlockZ())))) {
                return true;
            }
        }
        if (np.worldGuard()) {
            RegionBridge regions = platform.regions();
            return regions.active() && regions.pvpOff(at);
        }
        return false;
    }

    boolean allowsTowny(TargetContext c) {
        RulesConfig.Towny t = config.towny();
        if (!t.enabled() || !(c.candidate() instanceof Player p) || !(t.protectSameTown() || t.protectSameNation() || t.protectAllies())) {
            return true;
        }
        TownBridge towns = platform.towns();
        if (!towns.active()) {
            return true;
        }
        if (towns.failing()) {
            return false; // Towny can't tell who is a friend right now: leave players alone until it can
        }
        TownBridge.Relation relation = towns.relation(c.turret().owner(), p.getUniqueId());
        if (towns.failing()) {
            return false;
        }
        return switch (relation) {
            case SAME_TOWN -> !t.protectSameTown();
            case SAME_NATION -> !t.protectSameNation();
            case ALLY -> !t.protectAllies();
            case NONE -> true;
        };
    }

    boolean allowsPeacekeeping(TargetContext c) {
        Peacekeeping pk = rules(c.turret().typeId()).peacekeeping();
        if (!pk.enabled() || !isPeacekeeping(c.turret())) {
            return true;
        }
        if (c.candidate() instanceof Player p) {
            return isHostile(p, c.turret(), pk, c.stats().range());
        }
        if (c.category() == TargetCategory.ANIMALS && pk.spareAnimals()) {
            return false;
        }
        return !(c.category() == TargetCategory.OTHERS && pk.spareOthers());
    }

    /** Would a peacekeeping turret with these rules shoot this player right now? */
    public boolean isHostile(Player p, Turret t, Peacekeeping pk, double range) {
        if (pk.dangerousItems()) {
            if (pk.checkMainHand() && dangerous(platform.heldItem(p, false), pk)) {
                return true;
            }
            if (pk.checkOffHand() && dangerous(platform.heldItem(p, true), pk)) {
                return true;
            }
        }
        return tracker.isAggressor(p.getUniqueId(), pk, t.pos(), range, platform.nowMillis());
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
     * Records that a player hit a turret (punched its block or shot it). Its owner and trusted players don't
     * count. Turret health (a later version) calls this too.
     */
    public void recordTurretAttack(Player attacker, Turret t) {
        UUID id = attacker.getUniqueId();
        if (id.equals(t.owner()) || TrustedList.contains(t, id)) {
            return;
        }
        BlockPos p = t.pos();
        tracker.record(id, t.owner(), AggressionTracker.Victim.TURRET, p.world(), p.x() + 0.5, p.y() + 0.5, p.z() + 0.5,
                platform.nowMillis());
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
        int best = l.defaultMax();
        for (Map.Entry<String, Integer> e : l.tiers().entrySet()) {
            if (p.hasPermission(PERM_LIMIT_PREFIX + e.getKey())) {
                if (e.getValue() < 0) {
                    return -1;
                }
                best = best < 0 ? best : Math.max(best, e.getValue());
            }
        }
        return best;
    }

    PlacementRule.Denial checkLimit(Player p, TurretType type, BlockPos pos) {
        if (p.hasPermission(PERM_BYPASS_LIMIT)) {
            return null;
        }
        List<Turret> mine = turrets.ownedBy(p.getUniqueId());
        int limit = limitOf(p);
        if (limit >= 0 && mine.size() >= limit) {
            return new PlacementRule.Denial("place.limit", "limit", limit);
        }
        int perType = rules(type.id()).maxPerPlayer();
        if (perType >= 0 && mine.stream().filter(t -> t.typeId().equals(type.id())).count() >= perType) {
            return new PlacementRule.Denial("place.limit-type", "limit", perType, "type", tw.sunlittown.turrets.config.Lang.typeLabel(type));
        }
        int chunk = config.limits().maxPerChunk();
        if (config.limits().enabled() && chunk >= 0 && turrets.inChunk(pos).size() >= chunk) {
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
            if (n.trustedExempt() && config.trusted().enabled() && TrustedList.contains(t, p.getUniqueId())) {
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
