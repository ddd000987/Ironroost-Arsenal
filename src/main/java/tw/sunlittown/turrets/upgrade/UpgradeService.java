package tw.sunlittown.turrets.upgrade;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import tw.sunlittown.turrets.TurretService;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.type.TurretType;
import tw.sunlittown.turrets.type.TypeRegistry;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Turret levels: what the next level costs, who may buy it, and buying it. A type's levels and their
 * numbers are in its file ({@code levels:}); the price of reaching a level is under that level's
 * {@code cost:}, and a level may need its own permission ({@code permission:}).
 */
public final class UpgradeService {

    public static final String PERM_UPGRADE = "ironroost.arsenal.turret.upgrade";
    public static final String PERM_FREE = "ironroost.arsenal.turret.upgrade.free";

    /** Why an upgrade can't happen now (null = it can). */
    public enum Denial {
        DISABLED("upgrade.disabled"),
        MAX_LEVEL("upgrade.max-level"),
        NO_PERMISSION("upgrade.no-permission"),
        NOT_OWNER("upgrade.not-owner"),
        LEVEL_PERMISSION("upgrade.level-permission"),
        CANT_AFFORD("upgrade.cant-afford"),
        PAYMENT_UNAVAILABLE("upgrade.payment-unavailable"),
        UNKNOWN_TYPE("upgrade.unknown-type"),
        BUSY("ammo.busy");

        public final String langKey;

        Denial(String langKey) {
            this.langKey = langKey;
        }
    }

    /** One level's price and permission. */
    public record LevelCost(List<Cost> parts, String permission) {
        static final LevelCost FREE = new LevelCost(List.of(), "");
    }

    private final Platform platform;
    private final TypeRegistry types;
    private final TurretService service;
    private final Supplier<Lang> lang;
    private final Map<String, CostKind> kinds = new LinkedHashMap<>();
    private UpgradeConfig config;
    private Map<String, List<LevelCost>> costs = Map.of();
    /** Asked just before an upgrade is paid for (the API's cancellable event); false = nothing happens. */
    public java.util.function.BiPredicate<Player, Turret> beforeUpgrade = (p, t) -> true;

    public UpgradeService(Platform platform, TypeRegistry types, TurretService service, Supplier<Lang> lang) {
        this.platform = platform;
        this.types = types;
        this.service = service;
        this.lang = lang;
    }

    public UpgradeConfig config() { return config; }

    /** The kinds of price the type files may use; add more here before the files are read. */
    public Map<String, CostKind> costKinds() { return kinds; }

    /** True if some level of some type has a part this kind reads (for example money). */
    public boolean uses(Class<? extends Cost> kind) {
        for (List<LevelCost> list : costs.values()) {
            for (LevelCost lc : list) {
                for (Cost c : lc.parts()) {
                    if (kind.isInstance(c)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public void registerCostKind(CostKind kind) {
        kinds.put(kind.key(), kind);
    }

    public void load(YamlConfiguration configFile, Collection<TurretType> allTypes, List<String> problems) {
        config = UpgradeConfig.read(configFile, problems);
        Map<String, List<LevelCost>> m = new HashMap<>();
        for (TurretType t : allTypes) {
            List<LevelCost> list = new ArrayList<>();
            list.add(LevelCost.FREE); // level 1 is never bought
            for (int level = 2; level <= t.maxLevel(); level++) {
                String where = "turrets/" + t.id() + ".levels." + level;
                ConfigurationSection ls = t.section() == null ? null : t.section().getConfigurationSection("levels." + level);
                List<Cost> parts = new ArrayList<>();
                String perm = "";
                if (ls != null) {
                    perm = ls.getString("permission", "");
                    ConfigurationSection c = ls.getConfigurationSection("cost");
                    if (c != null) {
                        boolean broken = false;
                        for (String key : c.getKeys(false)) {
                            CostKind kind = kinds.get(key);
                            if (kind == null) {
                                problems.add(where + ".cost." + key + ": this kind of cost isn't supported (supported: " + String.join(", ", kinds.keySet())
                                        + "); this level can't be bought until it is fixed");
                                broken = true;
                                continue;
                            }
                            int before = problems.size();
                            Cost cost = kind.read(c, problems, where + ".cost");
                            if (cost != null) {
                                parts.add(cost);
                            }
                            broken |= cost == null || problems.size() > before;
                        }
                        if (broken) {
                            // never free (or cheaper than written) because of a mistake in the file
                            parts.add(UnreadableCost.INSTANCE);
                        }
                    }
                }
                parts.sort(java.util.Comparator.comparingInt(Cost::order));
                list.add(new LevelCost(List.copyOf(parts), perm == null ? "" : perm.trim()));
            }
            m.put(t.id(), List.copyOf(list));
        }
        costs = Map.copyOf(m);
    }

    /** The price of reaching a level (2 or more). */
    public LevelCost costOf(TurretType type, int level) {
        List<LevelCost> list = costs.get(type.id());
        if (list == null || level < 1 || level > list.size()) {
            return LevelCost.FREE;
        }
        return list.get(level - 1);
    }

    public boolean isFree(Player p) {
        return p.hasPermission(PERM_FREE);
    }

    /** Why the player can't upgrade this turret now, or null if they can. */
    public Denial check(Player p, Turret t) {
        TurretType type = types.get(t.typeId());
        if (type == null) {
            return Denial.UNKNOWN_TYPE;
        }
        if (!config.enabled()) {
            return Denial.DISABLED;
        }
        if (t.level() >= type.maxLevel()) {
            return Denial.MAX_LEVEL;
        }
        if (service.waitingForDatabase.test(t.id())) {
            return Denial.BUSY;
        }
        boolean admin = service.isAdmin(p);
        if (!admin && !p.hasPermission(PERM_UPGRADE)) {
            return Denial.NO_PERMISSION;
        }
        if (!admin && !t.owner().equals(p.getUniqueId())
                && (config.who() == UpgradeConfig.Who.OWNER || !service.mayManage(p, t))) {
            return Denial.NOT_OWNER;
        }
        LevelCost next = costOf(type, t.level() + 1);
        if (!next.permission().isEmpty() && !p.hasPermission(next.permission())) {
            return Denial.LEVEL_PERMISSION;
        }
        if (!isFree(p)) {
            for (Cost c : next.parts()) {
                if (!c.available()) {
                    return Denial.PAYMENT_UNAVAILABLE;
                }
            }
            for (Cost c : next.parts()) {
                if (!c.canPay(p)) {
                    return Denial.CANT_AFFORD;
                }
            }
        }
        return null;
    }

    /** Buys the next level. Tells the player what happened. */
    public boolean upgrade(Player p, Turret t) {
        Denial d = check(p, t);
        TurretType type = types.get(t.typeId());
        if (d != null) {
            lang.get().send(p, d.langKey, "level", t.level(), "max_level", type == null ? 0 : type.maxLevel());
            return false;
        }
        int next = t.level() + 1;
        if (!beforeUpgrade.test(p, t)) {
            lang.get().send(p, "upgrade.cancelled", "level", next, "max_level", type.maxLevel());
            return false;
        }
        if (!isFree(p)) {
            List<Cost> paid = new ArrayList<>();
            for (Cost c : costOf(type, next).parts()) {
                if (!c.pay(p)) {
                    for (Cost done : paid) {
                        done.refund(p);
                    }
                    lang.get().send(p, Denial.CANT_AFFORD.langKey);
                    return false;
                }
                paid.add(c);
            }
            for (Cost c : paid) {
                c.settled(p);
            }
        }
        t.setLevel(next);
        service.turrets().markDirty();
        platform.effects().sound(t.pos(), config.sound(), config.volume(), config.pitch());
        lang.get().send(p, "upgrade.done", "level", next, "max_level", type.maxLevel(), "id", t.shortId());
        if (config.announceToOwner() && !t.owner().equals(p.getUniqueId())) {
            Player owner = platform.player(t.owner());
            if (owner != null) {
                lang.get().send(owner, "upgrade.owner-notice", "player", p.getName(), "level", next, "id", t.shortId());
            }
        }
        return true;
    }

    /** Sets a level by command, without a price. Returns the level set (kept within the type's levels). */
    public int setLevel(Turret t, int level) {
        TurretType type = types.get(t.typeId());
        int max = type == null ? Math.max(1, level) : type.maxLevel();
        t.setLevel(Math.max(1, Math.min(level, max)));
        service.turrets().markDirty();
        return t.level();
    }
}
