package tw.sunlittown.turrets.ammo;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.turrets.TurretService;
import tw.sunlittown.turrets.combat.CombatHooks;
import tw.sunlittown.turrets.combat.FireContext;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.config.LocalText;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.platform.PlayerItems;
import tw.sunlittown.turrets.type.TurretType;
import tw.sunlittown.turrets.type.TypeRegistry;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Ammo: which turrets need it, what counts as ammo, putting it in and taking it out, using it up when
 * firing, and giving it back when a turret is taken down. Turrets whose type doesn't need ammo (or when
 * ammo is switched off in config.yml) fire as before.
 */
public final class AmmoService {

    public static final String PERM_INFINITE = "ironroost.turret.ammo.infinite";
    public static final String PERM_TOGGLE_INFINITE = "ironroost.turret.ammo.infinite.toggle";
    /** Turret data: "true" when an admin switched this turret to infinite ammo. */
    public static final String INFINITE_KEY = "ammo-infinite";
    /** Turret data: whether the owner had the infinite-ammo permission when last seen online. */
    public static final String OWNER_INFINITE_KEY = "owner-infinite";

    private final Platform platform;
    private final TypeRegistry types;
    private final TurretService service;
    private final Supplier<Lang> lang;
    private final Map<UUID, Long> lastNotice = new HashMap<>();
    private AmmoConfig config;
    private Map<String, TypeAmmo> typeAmmo = Map.of();

    public AmmoService(Platform platform, TypeRegistry types, TurretService service, Supplier<Lang> lang) {
        this.platform = platform;
        this.types = types;
        this.service = service;
        this.lang = lang;
    }

    public AmmoConfig config() { return config; }

    public void load(YamlConfiguration configFile, Collection<TurretType> allTypes, List<String> problems) {
        config = AmmoConfig.read(configFile, m -> platform.inventories().isItem(m), problems);
        Map<String, TypeAmmo> m = new HashMap<>();
        for (TurretType t : allTypes) {
            ConfigurationSection s = t.section() == null ? null : t.section().getConfigurationSection("ammo");
            TypeAmmo ta = config.readType(s, problems, "turrets/" + t.id());
            for (int level = 1; level <= t.maxLevel(); level++) {
                double cap = t.stats(level).extra("max-ammo", config.defaultCapacity());
                if (cap < 0) {
                    problems.add("turrets/" + t.id() + ".levels." + level + ".max-ammo: " + (long) cap + " can't be below 0");
                }
            }
            m.put(t.id(), ta);
        }
        typeAmmo = Map.copyOf(m);
    }

    /** Plugs ammo into firing, placing and removing. */
    public void register(CombatHooks hooks) {
        hooks.gates.add(new CombatHooks.FireGate() {
            public String id() { return "ammo"; }
            public boolean canFire(Turret t, TurretType type) {
                return !usesAmmo(t, type) || t.ammo() >= rules(type).roundsPerShot();
            }
        });
        hooks.shotLimits.add(new CombatHooks.ShotLimit() {
            public String id() { return "ammo"; }
            public int maxShots(Turret t, TurretType type) {
                if (!usesAmmo(t, type)) {
                    return Integer.MAX_VALUE;
                }
                return (int) Math.min(Integer.MAX_VALUE, t.ammo() / rules(type).roundsPerShot());
            }
        });
        hooks.afterFire.add(new CombatHooks.AfterFire() {
            public String id() { return "ammo"; }
            public void afterFire(FireContext ctx, int shots, int hits) {
                useUp(ctx.turret(), ctx.type(), shots);
            }
        });
        service.placeListeners.add(this::fillStartingAmmo);
        service.removalHooks.add(this::giveBack);
    }

    // ------------------------------------------------------------------ rules

    public TypeAmmo rules(TurretType type) {
        return type == null ? TypeAmmo.NONE : typeAmmo.getOrDefault(type.id(), TypeAmmo.NONE);
    }

    /** True if this type of turret needs ammo on this server. */
    public boolean needsAmmo(TurretType type) {
        return config != null && config.enabled() && rules(type).required();
    }

    /** True if this turret needs ammo now and uses it up (it isn't on infinite ammo). */
    public boolean usesAmmo(Turret t, TurretType type) {
        return needsAmmo(type) && !isInfinite(t);
    }

    public long capacity(Turret t, TurretType type) {
        if (type == null) {
            return config.defaultCapacity();
        }
        return Math.max(0, (long) type.stats(t.level()).extra("max-ammo", config.defaultCapacity()));
    }

    /** The ammo kinds this type takes, in the order listed. */
    public List<AmmoItem> accepted(TurretType type) {
        List<AmmoItem> out = new ArrayList<>();
        TypeAmmo r = rules(type);
        if (r.items().isEmpty()) {
            out.addAll(config.items().values().stream()
                    .sorted(java.util.Comparator.comparing(AmmoItem::id)).toList());
        } else {
            for (String id : r.items()) {
                AmmoItem a = config.items().get(id);
                if (a != null) {
                    out.add(a);
                }
            }
        }
        return out;
    }

    public boolean isInfinite(Turret t) {
        return "true".equals(t.data().get(INFINITE_KEY)) || ownerHasInfinite(t);
    }

    /** True if an admin switched this turret to infinite ammo. */
    public boolean isSetInfinite(Turret t) {
        return "true".equals(t.data().get(INFINITE_KEY));
    }

    public void setInfinite(Turret t, boolean on) {
        if (on) {
            t.data().put(INFINITE_KEY, "true");
        } else {
            t.data().remove(INFINITE_KEY);
        }
        service.turrets().markDirty();
    }

    /** The owner's infinite-ammo permission; remembered from when they were last online. */
    private boolean ownerHasInfinite(Turret t) {
        if (config == null || !config.infinitePermission()) {
            return false;
        }
        Player owner = platform.player(t.owner());
        if (owner != null) {
            boolean has = owner.hasPermission(PERM_INFINITE);
            boolean remembered = "true".equals(t.data().get(OWNER_INFINITE_KEY));
            if (has != remembered) {
                if (has) {
                    t.data().put(OWNER_INFINITE_KEY, "true");
                } else {
                    t.data().remove(OWNER_INFINITE_KEY);
                }
                service.turrets().markDirty();
            }
            return has;
        }
        return config.rememberOfflinePermission() && "true".equals(t.data().get(OWNER_INFINITE_KEY));
    }

    // ------------------------------------------------------------------ firing

    void useUp(Turret t, TurretType type, int shots) {
        if (shots <= 0 || !usesAmmo(t, type)) {
            return;
        }
        long perShot = rules(type).roundsPerShot();
        AmmoStock stock = AmmoStock.of(t);
        stock.take(shots * perShot, rules(type).items());
        stock.save(t);
        service.turrets().markDirty();
        if (t.ammo() < perShot) {
            notifyEmpty(t);
        }
    }

    private void notifyEmpty(Turret t) {
        if (!config.notifyOwnerWhenEmpty()) {
            return;
        }
        Player owner = platform.player(t.owner());
        if (owner == null) {
            return;
        }
        long now = platform.nowMillis();
        Long last = lastNotice.get(t.id());
        if (last != null && now - last < config.notifyCooldownSeconds() * 1000L) {
            return;
        }
        lastNotice.put(t.id(), now);
        lang.get().send(owner, "ammo.empty-notice", "id", t.shortId(), "world", t.pos().world(),
                "x", t.pos().x(), "y", t.pos().y(), "z", t.pos().z());
    }

    private void fillStartingAmmo(Turret t) {
        TurretType type = types.get(t.typeId());
        if (!needsAmmo(type) || (config.startingAmmoOnlyNewItems() && service.placingUsedItem())) {
            return;
        }
        long start = Math.min(rules(type).startingAmmo(), capacity(t, type));
        if (start > 0) {
            AmmoStock s = AmmoStock.of(t);
            s.add(AmmoStock.FREE, start);
            s.save(t);
        }
    }

    // ------------------------------------------------------------------ who may do what

    public boolean mayDeposit(Player p, Turret t) {
        return t.owner().equals(p.getUniqueId()) || service.isAdmin(p) || config.trustedCanDeposit();
    }

    public boolean mayWithdraw(Player p, Turret t) {
        return t.owner().equals(p.getUniqueId()) || service.isAdmin(p) || config.trustedCanWithdraw();
    }

    // ------------------------------------------------------------------ putting in and taking out

    /** The ammo kind an inventory slot holds, if this turret takes it; else null. */
    public AmmoItem kindIn(Player p, int slot, TurretType type) {
        PlayerItems.Stack s = platform.inventories().slot(p, slot);
        if (s == null) {
            return null;
        }
        for (AmmoItem a : accepted(type)) {
            if (PlayerItems.ItemMatch.of(a).matches(s)) {
                return a;
            }
        }
        return null;
    }

    /** How many items of a kind still fit. */
    public long room(Turret t, TurretType type, AmmoItem a) {
        long space = capacity(t, type) - t.ammo();
        return space <= 0 ? 0 : space / a.rounds();
    }

    /**
     * Puts up to {@code maxItems} of one kind from the player's inventory into the turret. If {@code slot}
     * is 0 or more, only that slot is used. Tells the player what happened. Returns the items put in.
     */
    public int deposit(Player p, Turret t, AmmoItem a, int maxItems, int slot) {
        TurretType type = types.get(t.typeId());
        if (!needsAmmo(type) || !rules(type).accepts(a.id())) {
            lang.get().send(p, "ammo.not-accepted");
            return 0;
        }
        if (!mayDeposit(p, t)) {
            lang.get().send(p, "ammo.no-deposit");
            return 0;
        }
        PlayerItems inv = platform.inventories();
        PlayerItems.ItemMatch match = PlayerItems.ItemMatch.of(a);
        int have = slot >= 0 ? (match.matches(inv.slot(p, slot)) ? inv.slot(p, slot).amount() : 0) : inv.count(p, match);
        if (have <= 0) {
            lang.get().send(p, "ammo.none-carried", "ammo", name(a));
            return 0;
        }
        long fit = room(t, type, a);
        if (fit <= 0) {
            lang.get().send(p, "ammo.full", "max", capacity(t, type));
            return 0;
        }
        int want = (int) Math.min(Math.min(have, maxItems), fit);
        int taken = slot >= 0 ? inv.takeSlot(p, slot, want) : inv.take(p, match, want);
        if (taken <= 0) {
            return 0;
        }
        AmmoStock stock = AmmoStock.of(t);
        stock.add(a.id(), taken * a.rounds());
        stock.save(t);
        service.turrets().markDirty();
        lang.get().send(p, "ammo.deposited", "amount", taken, "ammo", name(a), "rounds", taken * a.rounds(),
                "total", t.ammo(), "max", capacity(t, type));
        return taken;
    }

    /** Puts every kind of ammo the player carries into the turret, as much as fits. Returns the items put in. */
    public int depositAll(Player p, Turret t) {
        TurretType type = types.get(t.typeId());
        if (!needsAmmo(type)) {
            lang.get().send(p, "ammo.not-accepted");
            return 0;
        }
        if (!mayDeposit(p, t)) {
            lang.get().send(p, "ammo.no-deposit");
            return 0;
        }
        PlayerItems inv = platform.inventories();
        int total = 0;
        boolean full = false;
        for (AmmoItem a : accepted(type)) {
            PlayerItems.ItemMatch match = PlayerItems.ItemMatch.of(a);
            int have = inv.count(p, match);
            if (have <= 0) {
                continue;
            }
            long fit = room(t, type, a);
            if (fit <= 0) {
                full = true;
                continue;
            }
            int taken = inv.take(p, match, (int) Math.min(have, fit));
            if (taken > 0) {
                AmmoStock stock = AmmoStock.of(t);
                stock.add(a.id(), taken * a.rounds());
                stock.save(t);
                total += taken;
            }
            if (taken < have) {
                full = true;
            }
        }
        if (total > 0) {
            service.turrets().markDirty();
            lang.get().send(p, "ammo.deposited-all", "amount", total, "total", t.ammo(), "max", capacity(t, type));
        } else {
            lang.get().send(p, full ? "ammo.full" : "ammo.none-carried-any", "max", capacity(t, type));
        }
        return total;
    }

    /** Takes up to {@code maxItems} of one kind out of the turret into the player's inventory. */
    public int withdraw(Player p, Turret t, AmmoItem a, int maxItems) {
        if (!mayWithdraw(p, t)) {
            lang.get().send(p, "ammo.no-withdraw");
            return 0;
        }
        AmmoStock stock = AmmoStock.of(t);
        long items = Math.min(maxItems, stock.get(a.id()) / a.rounds());
        if (items <= 0) {
            lang.get().send(p, "ammo.nothing-to-withdraw", "ammo", name(a));
            return 0;
        }
        stock.remove(a.id(), items * a.rounds());
        stock.save(t);
        service.turrets().markDirty();
        giveItems(p, a, items, null);
        lang.get().send(p, "ammo.withdrawn", "amount", items, "ammo", name(a), "total", t.ammo());
        return (int) items;
    }

    /** Takes every kind that can come out. Returns the items given. */
    public int withdrawAll(Player p, Turret t) {
        if (!mayWithdraw(p, t)) {
            lang.get().send(p, "ammo.no-withdraw");
            return 0;
        }
        int total = 0;
        AmmoStock stock = AmmoStock.of(t);
        for (AmmoItem a : config.items().values()) {
            long items = stock.get(a.id()) / a.rounds();
            if (items > 0) {
                stock.remove(a.id(), items * a.rounds());
                giveItems(p, a, items, null);
                total += (int) Math.min(Integer.MAX_VALUE, items);
            }
        }
        if (total == 0) {
            lang.get().send(p, "ammo.nothing-to-withdraw-any");
            return 0;
        }
        stock.save(t);
        service.turrets().markDirty();
        lang.get().send(p, "ammo.withdrawn-all", "amount", total, "total", t.ammo());
        return total;
    }

    /** Sets the turret's ammo by command: the new amount is free ammo (can't be taken out). */
    public void setByCommand(Turret t, long rounds) {
        AmmoStock s = AmmoStock.of(t);
        long now = s.total();
        if (rounds > now) {
            s.add(AmmoStock.FREE, rounds - now);
        } else if (rounds < now) {
            s.take(now - rounds, List.of());
        }
        s.save(t);
        service.turrets().markDirty();
    }

    /** What a removed turret gives back: the items put in (whole items only; free ammo is lost). */
    private void giveBack(Turret t, TurretService.Removal how, Player by) {
        boolean give = switch (how) {
            case PICKED_UP -> config.returnOnPickUp();
            case BROKEN -> config.returnOnBreak();
            case DESTROYED -> config.dropOnDestroy();
        };
        AmmoStock stock = AmmoStock.of(t);
        if (give) {
            for (AmmoItem a : config.items().values()) {
                long items = stock.get(a.id()) / a.rounds();
                if (items <= 0) {
                    continue;
                }
                if (how == TurretService.Removal.PICKED_UP && by != null) {
                    giveItems(by, a, items, t.pos());
                } else {
                    dropItems(t, a, items);
                }
            }
        }
        stock.clear();
        stock.save(t);
        lastNotice.remove(t.id());
    }

    private void giveItems(Player p, AmmoItem a, long items, BlockPos dropAt) {
        int max = Math.max(1, platform.inventories().maxStack(a.material()));
        long left = items;
        while (left > 0) {
            int n = (int) Math.min(left, max);
            service.give(p, make(a, n, p), true, dropAt);
            left -= n;
        }
    }

    private void dropItems(Turret t, AmmoItem a, long items) {
        int max = Math.max(1, platform.inventories().maxStack(a.material()));
        long left = items;
        Player owner = platform.player(t.owner());
        while (left > 0) {
            int n = (int) Math.min(left, max);
            platform.worlds().drop(t.pos(), make(a, n, owner));
            left -= n;
        }
    }

    /** A stack of an ammo kind; a custom item gets its name and lore from the language file. */
    public ItemStack make(AmmoItem a, int amount, Player reader) {
        if (!a.custom()) {
            return platform.inventories().plain(a.material(), amount);
        }
        Lang l = lang.get();
        String key = "ammo-items." + a.id();
        boolean ownName = !a.displayName().isBlank();
        net.kyori.adventure.text.Component name = ownName ? Lang.parse(a.displayName())
                : l.has(key + ".name") ? l.get(key + ".name") : null;
        List<net.kyori.adventure.text.Component> lore = a.lore() != null
                ? a.lore().stream().map(Lang::parse).toList()
                : l.itemList(key + ".lore");
        return platform.inventories().ammo(a, amount, name, lore);
    }

    /** The name players see for an ammo kind. */
    public LocalText name(AmmoItem a) {
        return l -> name(a, l);
    }

    /** The name of an ammo kind in one language. */
    public net.kyori.adventure.text.Component name(AmmoItem a, Lang l) {
        if (!a.displayName().isBlank()) {
            return Lang.parse(a.displayName());
        }
        String key = "ammo-items." + a.id() + ".name";
        if (l.has(key)) {
            return l.get(key);
        }
        return platform.inventories().materialName(a.material());
    }
}
