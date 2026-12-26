package tw.sunlittown.ironroost.gun;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.api.event.RepairEvent;
import tw.sunlittown.turrets.config.Merge;
import tw.sunlittown.turrets.money.MoneyConfig;
import tw.sunlittown.turrets.money.Purse;
import tw.sunlittown.turrets.money.RepairRules;
import tw.sunlittown.turrets.money.RepairService;
import tw.sunlittown.turrets.upgrade.Receipt;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Wear and repair of guns with a {@code durability:}. Each use wears the gun by one point when
 * {@code guns.durability.enabled} is on; a gun worn down to 0 can't fire until it is repaired (it is never destroyed).
 * Repairing uses {@code guns.repair} (with a gun file's own {@code repair:} over it): a full repair costs
 * {@code price-share} of the gun's shop money price (proportional to missing wear), or the gun's own
 * {@code repair-price:} override, or {@code money-per-health} as a fallback for guns with no shop money price. With
 * {@code allow-partial} a player who can't pay for all of it repairs as many points as they can pay for. Money needs
 * Vault and an economy plugin: without them a repair that costs money is refused (never free);
 * {@code ironroost.arsenal.gun.repair.free} repairs for nothing. Money paid goes to {@code money.income-account}. Main thread
 * only.
 */
public final class GunRepair {

    public static final String PERM_REPAIR = "ironroost.arsenal.gun.repair";
    public static final String PERM_FREE = "ironroost.arsenal.gun.repair.free";
    public static final double DEFAULT_PRICE_SHARE = 0.5;
    public static final double DEFAULT_FALLBACK_PER_HEALTH = 0.05;

    /** The answer to a repair: a language key under {@code gun.repair.} and its placeholders. */
    public record Answer(boolean ok, String key, Object[] placeholders) {
        static Answer no(String key, Object... ph) {
            return new Answer(false, key, ph);
        }
    }

    /** Per-gun repair settings: shared {@link RepairRules} plus gun-specific price-share and optional full-repair override. */
    record Spec(RepairRules rules, double priceShare, Double repairPrice, boolean explicitPerHealth,
                double fallbackPerHealth) {
    }

    private final GunsCore core;
    private Map<String, Spec> specs = Map.of();
    private Spec global = readSpec(null, null, null, new java.util.ArrayList<>(), "config.yml guns.repair", "config.yml");

    GunRepair(GunsCore core) {
        this.core = core;
    }

    /** Reads the rules of every gun type (config.yml {@code guns.repair}, each gun file's {@code repair:} over it). */
    static Map<String, Spec> read(ConfigurationSection global, Map<String, GunType> types, List<String> problems) {
        Map<String, Spec> out = new LinkedHashMap<>();
        for (GunType t : types.values()) {
            out.put(t.id(), readSpec(global, t.settings().getConfigurationSection("repair"), t.settings(), problems,
                    "guns/" + t.file() + " repair", "guns/" + t.file()));
        }
        return out;
    }

    private static Spec readSpec(ConfigurationSection global, ConfigurationSection own, ConfigurationSection root,
                                 List<String> problems, String where, String rootWhere) {
        ConfigurationSection merged = Merge.of(global, own);
        RepairRules rules = RepairRules.read(merged, problems, where);
        double share = Merge.clamp(merged, "price-share", DEFAULT_PRICE_SHARE, 0, 100, problems, where);
        Double repairPrice = null;
        if (root != null && root.contains("repair-price")) {
            repairPrice = Merge.clamp(root, "repair-price", 0, 0, 1_000_000_000, problems, rootWhere);
        } else if (own != null && own.contains("repair-price")) {
            repairPrice = Merge.clamp(own, "repair-price", 0, 0, 1_000_000_000, problems, where);
        }
        boolean explicitPerHealth = own != null && own.contains("money-per-health");
        double fallback = merged.contains("money-per-health") ? rules.moneyPerHealth() : DEFAULT_FALLBACK_PER_HEALTH;
        return new Spec(rules, share, repairPrice, explicitPerHealth, fallback);
    }

    void apply(ConfigurationSection globalSection, Map<String, Spec> next, List<String> problems) {
        global = readSpec(globalSection, null, null, problems, "config.yml guns.repair", "config.yml");
        specs = Map.copyOf(next);
    }

    private Spec spec(GunType type) {
        return type == null ? global : specs.getOrDefault(type.id(), global);
    }

    /** The rules of a gun type. */
    public RepairRules rules(GunType type) {
        return spec(type).rules();
    }

    /** Effective price per missing durability point for {@code type}. */
    private double moneyPerPoint(GunType type, Spec s, int max) {
        if (max <= 0) {
            return 0;
        }
        if (s.repairPrice() != null) {
            return s.repairPrice() / (double) max;
        }
        if (s.explicitPerHealth()) {
            return s.rules().moneyPerHealth();
        }
        double shopPrice = type == null ? 0 : core.shop().moneyPricePerGun(type.id());
        if (shopPrice > 0) {
            return (shopPrice * s.priceShare()) / (double) max;
        }
        return s.fallbackPerHealth();
    }

    private RepairRules effectiveRules(GunType type, int max) {
        Spec s = spec(type);
        RepairRules r = s.rules();
        double rate = moneyPerPoint(type, s, max);
        if (rate == r.moneyPerHealth()) {
            return r;
        }
        return new RepairRules(r.enabled(), r.who(), rate, r.minimumPrice(), r.allowPartial(),
                r.waitAfterDamageSeconds(), r.sound(), r.volume(), r.pitch(), r.announceToOwner());
    }

    /** True if some gun that wears out can be repaired for money (to warn when there's no economy). */
    boolean usesMoney(Iterable<GunType> types) {
        if (!core.wearEnabled()) {
            return false;
        }
        for (GunType t : types) {
            int max = core.maxDurability(t);
            Spec s = spec(t);
            if (max > 0 && s.rules().enabled() && moneyPerPoint(t, s, max) > 0) {
                return true;
            }
        }
        return false;
    }

    private Purse purse() {
        return core.turrets().purse();
    }

    private MoneyConfig money() {
        return core.turrets().money();
    }

    /** What repairing this gun now gives back and costs this player. */
    public RepairService.Quote quote(Player p, GunType type, GunStack stack) {
        int max = core.maxDurability(type);
        int missing = max <= 0 ? 0 : Math.max(0, max - Math.min(max, stack.durability()));
        return RepairService.price(purse(), money(), effectiveRules(type, max), missing, p, p.hasPermission(PERM_FREE));
    }

    /** Why the gun can't be repaired now, or null. */
    public Answer denial(Player p, GunType type, GunStack stack) {
        if (!core.settings().enabled()) {
            return Answer.no("disabled");
        }
        if (!core.wearEnabled()) {
            return Answer.no("wear-disabled");
        }
        if (type == null || stack == null) {
            return Answer.no("no-gun");
        }
        int max = core.maxDurability(type);
        if (max <= 0) {
            return Answer.no("never-wears", "gun", core.name(type));
        }
        RepairRules r = rules(type);
        if (!r.enabled()) {
            return Answer.no("switched-off", "gun", core.name(type));
        }
        if (Math.min(max, stack.durability()) >= max) {
            return Answer.no("full", "gun", core.name(type));
        }
        if (!p.hasPermission(PERM_REPAIR)) {
            return Answer.no("no-permission", "gun", core.name(type));
        }
        RepairService.Quote q = quote(p, type, stack);
        if (!q.free() && q.price() > 0) {
            if (!purse().active()) {
                return Answer.no("payment-unavailable", "gun", core.name(type));
            }
            if (!purse().has(p, q.price())) {
                return Answer.no("cant-afford", "gun", core.name(type), "price", purse().price(p, q.price()));
            }
        }
        return null;
    }

    /** Repairs the gun in the player's main hand (as far as {@code allow-partial} and their money go). */
    public Answer repairInHand(Player p) {
        if (!core.settings().enabled()) {
            return Answer.no("disabled");
        }
        if (!core.wearEnabled()) {
            return Answer.no("wear-disabled");
        }
        GunsCore.Held held = core.hands().inHand(p);
        if (held == null) {
            return Answer.no("no-gun");
        }
        GunType type = held.type();
        GunStack stack = held.stack();
        Answer no = denial(p, type, stack);
        if (no != null) {
            return no;
        }
        int max = core.maxDurability(type);
        RepairService.Quote q = quote(p, type, stack);
        if (core.platform().callEvent(new RepairEvent(p, RepairEvent.Kind.GUN, type.id(), q.price())).isCancelled()) {
            return Answer.no("cancelled", "gun", core.name(type));
        }
        Purse.Paid paid = Purse.Paid.NOTHING;
        if (!q.free() && q.price() > 0) {
            paid = purse().take(p, q.price());
            if (!paid.ok()) {
                return Answer.no("cant-afford", "gun", core.name(type), "price", purse().price(p, q.price()));
            }
        }
        int points = (int) Math.floor(q.health() + 1e-9);
        GunStack repaired = stack.withDurability(Math.min(max, Math.min(max, stack.durability()) + points));
        // the item and memory say the same at once: a write-back can never undo the repair, nor bring back old rounds
        if (!core.port().write(p, held.slot(), repaired)) {
            purse().giveBack(p, paid, null);
            return Answer.no("no-gun");
        }
        held.holder().remember(repaired, false);
        purse().collect(paid);
        if (paid.any()) {
            core.turrets().tradeLog().bought(p, "gun-repair", type.id(), 1, 0, Receipt.of(paid), null);
        }
        RepairRules rules = rules(type);
        if (rules.sound() != null && !rules.sound().isBlank()) {
            core.platform().visuals().sound(p.getLocation(), rules.sound(), rules.volume(), rules.pitch());
        }
        Object price = paid.any() ? purse().text(paid) : core.lang().get("gun.shop.free");
        return new Answer(true, q.partial() ? "done-partial" : "done", new Object[] {"gun", core.name(type),
                "durability", repaired.durability(), "max", max, "price", price});
    }

    /** Tells the player what a repair came to. */
    public void tell(Player p, Answer a) {
        var sounds = core.turrets().menus().sounds();
        if (a.ok()) {
            sounds.own();
        } else {
            sounds.refused();
        }
        core.lang().send(p, "gun.repair." + a.key(), a.placeholders());
    }
}
