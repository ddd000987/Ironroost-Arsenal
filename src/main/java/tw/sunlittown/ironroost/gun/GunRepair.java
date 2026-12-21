package tw.sunlittown.ironroost.gun;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import tw.sunlittown.turrets.config.Merge;
import tw.sunlittown.turrets.money.MoneyConfig;
import tw.sunlittown.turrets.money.RepairRules;
import tw.sunlittown.turrets.money.RepairService;
import tw.sunlittown.turrets.platform.Wallet;
import tw.sunlittown.turrets.upgrade.MoneyCost;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Wear and repair of guns with a {@code durability:} (plan 7.2). Each shot wears the gun by one point; a gun worn down
 * to 0 can't fire until it is repaired (it is never destroyed). Repairing uses the turrets' and drones' repair rules
 * ({@link RepairRules}, read the same way): config.yml {@code guns.repair}, with a gun file's own {@code repair:} over
 * it, {@code money-per-health} being the price of one durability point. With {@code allow-partial} a player who can't
 * pay for all of it repairs as many points as they can pay for. Money needs Vault and an economy plugin: without them a
 * repair that costs money is refused (never free); {@code ironroost.gun.repair.free} repairs for nothing. Money paid
 * goes to {@code money.income-account}. Main thread only.
 */
public final class GunRepair {

    public static final String PERM_REPAIR = "ironroost.gun.repair";
    public static final String PERM_FREE = "ironroost.gun.repair.free";

    /** The answer to a repair: a language key under {@code gun.repair.} and its placeholders. */
    public record Answer(boolean ok, String key, Object[] placeholders) {
        static Answer no(String key, Object... ph) {
            return new Answer(false, key, ph);
        }
    }

    private final GunsCore core;
    private Map<String, RepairRules> rules = Map.of();
    private RepairRules global = read(null, null, new java.util.ArrayList<>(), "config.yml guns.repair");

    GunRepair(GunsCore core) {
        this.core = core;
    }

    /** Reads the rules of every gun type (config.yml {@code guns.repair}, each gun file's {@code repair:} over it). */
    static Map<String, RepairRules> read(ConfigurationSection global, Map<String, GunType> types, List<String> problems) {
        Map<String, RepairRules> out = new LinkedHashMap<>();
        for (GunType t : types.values()) {
            out.put(t.id(), read(global, t.settings().getConfigurationSection("repair"), problems,
                    "guns/" + t.file() + " repair"));
        }
        return out;
    }

    private static RepairRules read(ConfigurationSection global, ConfigurationSection own, List<String> problems, String where) {
        return RepairRules.read(Merge.of(global, own), problems, where);
    }

    void apply(ConfigurationSection globalSection, Map<String, RepairRules> next, List<String> problems) {
        global = read(globalSection, null, problems, "config.yml guns.repair");
        rules = Map.copyOf(next);
    }

    /** The rules of a gun type. */
    public RepairRules rules(GunType type) {
        return type == null ? global : rules.getOrDefault(type.id(), global);
    }

    /** True if some gun that wears out can be repaired for money (to warn when there's no economy). */
    boolean usesMoney(Iterable<GunType> types) {
        for (GunType t : types) {
            RepairRules r = rules(t);
            if (t.durability() > 0 && r.enabled() && r.moneyPerHealth() > 0) {
                return true;
            }
        }
        return false;
    }

    private Wallet wallet() {
        return core.platform().wallet();
    }

    private MoneyConfig money() {
        return core.turrets().money();
    }

    /** What repairing this gun now gives back and costs this player. */
    public RepairService.Quote quote(Player p, GunType type, GunStack stack) {
        int missing = Math.max(0, type.durability() - stack.durability());
        return RepairService.price(wallet(), money(), rules(type), missing, p, p.hasPermission(PERM_FREE));
    }

    /** Why the gun can't be repaired now, or null. */
    public Answer denial(Player p, GunType type, GunStack stack) {
        if (!core.settings().enabled()) {
            return Answer.no("disabled");
        }
        if (type == null || stack == null) {
            return Answer.no("no-gun");
        }
        if (type.durability() <= 0) {
            return Answer.no("never-wears", "gun", core.name(type));
        }
        RepairRules r = rules(type);
        if (!r.enabled()) {
            return Answer.no("switched-off", "gun", core.name(type));
        }
        if (stack.durability() >= type.durability()) {
            return Answer.no("full", "gun", core.name(type));
        }
        if (!p.hasPermission(PERM_REPAIR)) {
            return Answer.no("no-permission", "gun", core.name(type));
        }
        RepairService.Quote q = quote(p, type, stack);
        if (!q.free() && q.price() > 0) {
            if (!money().enabled() || !wallet().active()) {
                return Answer.no("payment-unavailable", "gun", core.name(type));
            }
            if (!wallet().has(p, q.price())) {
                return Answer.no("cant-afford", "gun", core.name(type), "price", wallet().format(q.price()));
            }
        }
        return null;
    }

    /** Repairs the gun in the player's main hand (as far as {@code allow-partial} and their money go). */
    public Answer repairInHand(Player p) {
        GunsCore.Held held = core.inHand(p);
        if (held == null) {
            return Answer.no("no-gun");
        }
        GunType type = held.type();
        GunStack stack = held.stack();
        Answer no = denial(p, type, stack);
        if (no != null) {
            return no;
        }
        RepairService.Quote q = quote(p, type, stack);
        double paid = 0;
        if (!q.free() && q.price() > 0) {
            Wallet.Result r = wallet().take(p, q.price());
            if (!r.ok()) {
                return Answer.no("cant-afford", "gun", core.name(type), "price", wallet().format(q.price()));
            }
            paid = r.amount();
        }
        int points = (int) Math.floor(q.health() + 1e-9);
        GunStack repaired = stack.withDurability(Math.min(type.durability(), stack.durability() + points));
        // the item and memory say the same at once: a write-back can never undo the repair, nor bring back old rounds
        if (!core.port().write(p, held.slot(), repaired)) {
            if (paid > 0) {
                MoneyCost.giveBack(core.platform(), core.lang(), p, paid);
            }
            return Answer.no("no-gun");
        }
        held.holder().remember(repaired, false);
        if (paid > 0) {
            MoneyCost.collect(core.platform(), money(), paid);
        }
        RepairRules rules = rules(type);
        if (rules.sound() != null && !rules.sound().isBlank()) {
            core.platform().visuals().sound(p.getLocation(), rules.sound(), rules.volume(), rules.pitch());
        }
        Object price = paid > 0 ? wallet().format(paid) : core.lang().get("gun.shop.free");
        return new Answer(true, q.partial() ? "done-partial" : "done", new Object[] {"gun", core.name(type),
                "durability", repaired.durability(), "max", type.durability(), "price", price});
    }

    /** Tells the player what a repair came to. */
    public void tell(Player p, Answer a) {
        core.lang().send(p, "gun.repair." + a.key(), a.placeholders());
    }
}
