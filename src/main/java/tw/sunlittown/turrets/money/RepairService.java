package tw.sunlittown.turrets.money;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.api.event.RepairEvent;
import tw.sunlittown.ironroost.shop.TradeLog;
import tw.sunlittown.turrets.TurretService;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.config.LocalText;
import tw.sunlittown.turrets.config.Merge;
import tw.sunlittown.turrets.health.TurretHealth;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.type.TurretType;
import tw.sunlittown.turrets.type.TypeRegistry;
import tw.sunlittown.turrets.upgrade.Receipt;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Paying money to give a damaged turret its health back (config.yml {@code repair:}, off by default).
 * The price is {@code money-per-health} for each point of missing health; with {@code allow-partial} a player
 * who can't pay for all of it repairs as many whole points as they can pay for.
 */
public final class RepairService {

    public static final String PERM_REPAIR = "ironroost.arsenal.turret.repair";
    public static final String PERM_FREE = "ironroost.arsenal.turret.repair.free";

    /** Why a repair can't happen now (null = it can). */
    public enum Denial {
        DISABLED("repair.disabled"),
        FULL("repair.full"),
        NO_PERMISSION("repair.no-permission"),
        NOT_OWNER("repair.not-owner"),
        RECENTLY_HIT("repair.recently-hit"),
        PAYMENT_UNAVAILABLE("repair.payment-unavailable"),
        CANT_AFFORD("repair.cant-afford"),
        UNKNOWN_TYPE("repair.unknown-type"),
        BUSY("ammo.busy");

        public final String langKey;

        Denial(String langKey) {
            this.langKey = langKey;
        }
    }

    /** How much health a player would get back and for what price. */
    public record Quote(double missing, double health, double price, boolean free) {
        public boolean partial() {
            return health + 0.0001 < missing;
        }
    }

    private final Platform platform;
    private final TypeRegistry types;
    private final TurretService service;
    private final TurretHealth health;
    private final Purse purse;
    private final Supplier<MoneyConfig> money;
    private final Supplier<Lang> lang;
    private final TradeLog log;
    private RepairRules global;
    private Map<String, RepairRules> perType = Map.of();

    public RepairService(Platform platform, TypeRegistry types, TurretService service, TurretHealth health, Purse purse,
                         Supplier<MoneyConfig> money, Supplier<Lang> lang, TradeLog log) {
        this.platform = platform;
        this.types = types;
        this.service = service;
        this.health = health;
        this.purse = purse;
        this.money = money;
        this.lang = lang;
        this.log = log;
    }

    public void load(YamlConfiguration config, Collection<TurretType> all, List<String> problems) {
        ConfigurationSection g = config.getConfigurationSection("repair");
        global = RepairRules.read(Merge.of(g, null), problems, "config.yml repair");
        Map<String, RepairRules> m = new HashMap<>();
        for (TurretType t : all) {
            ConfigurationSection own = t.section() == null ? null : t.section().getConfigurationSection("repair");
            if (own != null) {
                m.put(t.id(), RepairRules.read(Merge.of(g, own), problems, "turrets/" + t.id() + ".repair"));
            }
        }
        perType = Map.copyOf(m);
    }

    public RepairRules rules(TurretType type) {
        return type == null ? global : perType.getOrDefault(type.id(), global);
    }

    public Purse purse() {
        return purse;
    }

    /** True if some type can be repaired for money (to warn when there's no economy). */
    public boolean anyUsesMoney() {
        if (global.enabled() && global.moneyPerHealth() > 0) {
            return true;
        }
        return perType.values().stream().anyMatch(r -> r.enabled() && r.moneyPerHealth() > 0);
    }

    /** True if this kind of turret shows a repair button on this server. */
    public boolean offered(TurretType type) {
        return type != null && rules(type).enabled() && health.enabled(type);
    }

    private boolean needsMoney(Player p, RepairRules r) {
        return r.moneyPerHealth() > 0 && !p.hasPermission(PERM_FREE);
    }

    /**
     * What repairing now would give and cost. {@code cap} limits the health repaired (the amount the menu
     * showed, so a click never pays for damage taken after the menu was drawn).
     */
    public Quote quote(Player p, Turret t, double cap) {
        TurretType type = types.get(t.typeId());
        RepairRules r = rules(type);
        // a turret lowered by an admin can carry more damage than its maximum now: only what it has is paid for
        double missing = Math.max(0, Math.min(Math.min(health.damageTaken(t), cap), health.max(t, type)));
        return price(purse, money.get(), r, missing, p, !needsMoney(p, r));
    }

    /**
     * What repairing {@code missing} health costs this player under these rules (shared with drones): the full price,
     * or, with {@code allow-partial}, as many whole points as they can pay for when they can't pay it all.
     */
    public static Quote price(Purse purse, MoneyConfig mc, RepairRules r, double missing, Player p, boolean free) {
        if (missing <= 0) {
            return new Quote(0, 0, 0, true);
        }
        if (free || r.moneyPerHealth() <= 0) {
            return new Quote(missing, missing, 0, true);
        }
        double full = mc.round(Math.max(r.minimumPrice(), missing * r.moneyPerHealth()));
        if (!purse.active() || purse.has(p, full) || !r.allowPartial()) {
            return new Quote(missing, missing, full, false);
        }
        if (r.minimumPrice() > 0 && !purse.has(p, mc.round(r.minimumPrice()))) {
            return new Quote(missing, missing, full, false); // no part of it is cheaper than that
        }
        // as many whole points as the player can pay for
        double balance = purse.balance(p);
        long points = (long) Math.min(Math.floor(missing), Math.floor(balance / r.moneyPerHealth()));
        while (points > 0) {
            double price = mc.round(Math.max(r.minimumPrice(), points * r.moneyPerHealth()));
            if (purse.has(p, price)) {
                return new Quote(missing, points, price, false);
            }
            points--;
        }
        return new Quote(missing, missing, full, false);
    }

    public Quote quote(Player p, Turret t) {
        return quote(p, t, Double.MAX_VALUE);
    }

    /** Why the player can't repair this turret now, or null if they can. */
    public Denial check(Player p, Turret t, double cap) {
        TurretType type = types.get(t.typeId());
        if (type == null) {
            return Denial.UNKNOWN_TYPE;
        }
        RepairRules r = rules(type);
        if (!offered(type)) {
            return Denial.DISABLED;
        }
        if (health.damageTaken(t) <= 0.0001) {
            return Denial.FULL;
        }
        if (service.waitingForDatabase.test(t.id())) {
            return Denial.BUSY;
        }
        boolean admin = service.isAdmin(p);
        if (!admin && !p.hasPermission(PERM_REPAIR)) {
            return Denial.NO_PERMISSION;
        }
        if (!admin && !t.owner().equals(p.getUniqueId()) && (r.who() == RepairRules.Who.OWNER || !service.mayManage(p, t))) {
            return Denial.NOT_OWNER;
        }
        if (r.waitAfterDamageSeconds() > 0 && health.millisSinceHit(t) < r.waitAfterDamageSeconds() * 1000) {
            return Denial.RECENTLY_HIT;
        }
        if (needsMoney(p, r)) {
            if (!purse.active()) {
                return Denial.PAYMENT_UNAVAILABLE;
            }
            Quote q = quote(p, t, cap);
            if (!purse.has(p, q.price())) {
                return Denial.CANT_AFFORD;
            }
        }
        return null;
    }

    /** Repairs (up to {@code cap} health) and tells the player what happened. */
    public boolean repair(Player p, Turret t, double cap) {
        Denial d = check(p, t, cap);
        if (d != null) {
            sendDenial(p, t, d);
            return false;
        }
        TurretType type = types.get(t.typeId());
        RepairRules r = rules(type);
        Quote q = quote(p, t, cap);
        if (platform.callEvent(new RepairEvent(p, RepairEvent.Kind.TURRET, t.typeId(), q.price())).isCancelled()) {
            lang.get().send(p, "repair.cancelled");
            return false;
        }
        LocalText cost = LocalText.key("repair.free-word");
        Purse.Paid taken = Purse.Paid.NOTHING;
        if (!q.free() && q.price() > 0) {
            Purse.Paid paid = purse.take(p, q.price());
            if (!paid.ok()) {
                lang.get().send(p, Denial.CANT_AFFORD.langKey, "amount", purse.price(p, q.price()));
                return false;
            }
            cost = purse.text(paid);
            purse.collect(paid);
            taken = paid;
        }
        double now = health.current(t, type);
        double after = health.set(t, now + q.health());
        if (taken.any()) {
            log.bought(p, "turret-repair", t.typeId(), 1, 0, Receipt.of(taken), null);
        }
        platform.effects().sound(t.pos(), r.sound(), r.volume(), r.pitch());
        double max = health.max(t, type);
        lang.get().send(p, q.partial() ? "repair.done-partial" : "repair.done",
                "health", TurretHealth.fmt(after), "max_health", TurretHealth.fmt(max),
                "amount", cost,
                "id", t.shortId());
        if (r.announceToOwner() && !t.owner().equals(p.getUniqueId())) {
            Player owner = platform.player(t.owner());
            if (owner != null) {
                lang.get().send(owner, "repair.owner-notice", "player", p.getName(), "id", t.shortId(),
                        "health", TurretHealth.fmt(after), "max_health", TurretHealth.fmt(max));
            }
        }
        return true;
    }

    /** Seconds until a turret that was just hit may be repaired (at least 1). */
    public long secondsLeft(Turret t) {
        RepairRules r = rules(types.get(t.typeId()));
        double left = r.waitAfterDamageSeconds() - health.millisSinceHit(t) / 1000.0;
        return Math.max(1, (long) Math.ceil(Math.min(left, 86_400)));
    }

    public void sendDenial(Player p, Turret t, Denial d) {
        lang.get().send(p, d.langKey, "seconds", secondsLeft(t), "amount", purse.price(p, quote(p, t).price()));
    }
}
