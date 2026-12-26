package tw.sunlittown.turrets.upgrade;

import net.kyori.adventure.text.Component;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import tw.sunlittown.turrets.TurretService;
import tw.sunlittown.ironroost.ammo.AmmoItem;
import tw.sunlittown.turrets.ammo.AmmoService;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.platform.PlayerItems;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Items as a price: {@code items: { IRON_INGOT: 16, DIAMOND: 2, "ammo:shell": 4 }}. "ammo:&lt;id&gt;" means one of
 * this plugin's special ammo items from config.yml.
 */
public final class ItemCost implements Cost {

    /** The kind that reads {@code items:}. */
    public static CostKind kind(Platform platform, TurretService service, AmmoService ammo) {
        return new CostKind() {
            public String key() { return "items"; }
            public Cost read(ConfigurationSection cost, List<String> problems, String where) {
                ConfigurationSection s = cost.getConfigurationSection("items");
                if (s == null) {
                    problems.add(where + ".items: must be a list of item: amount, for example IRON_INGOT: 16");
                    return null;
                }
                Map<Part, Integer> parts = new LinkedHashMap<>();
                for (String key : s.getKeys(false)) {
                    int amount = s.getInt(key, 0);
                    if (amount <= 0) {
                        problems.add(where + ".items." + key + ": the amount must be above 0, skipped");
                        continue;
                    }
                    Part part;
                    if (key.toLowerCase(Locale.ROOT).startsWith("ammo:")) {
                        String id = key.substring(5).trim().toLowerCase(Locale.ROOT);
                        AmmoItem a = ammo.catalog().get(id);
                        if (a == null) {
                            problems.add(where + ".items." + key + ": ammo.yml has no ammo kind '" + id + "', skipped");
                            continue;
                        }
                        part = new Part(PlayerItems.ItemMatch.of(a), a);
                    } else {
                        String material = key.trim().toUpperCase(Locale.ROOT);
                        if (!platform.inventories().isItem(material)) {
                            problems.add(where + ".items." + key + ": not an item, skipped");
                            continue;
                        }
                        part = new Part(PlayerItems.ItemMatch.plain(material), null);
                    }
                    parts.merge(part, amount, Integer::sum);
                }
                return parts.isEmpty() ? null : new ItemCost(platform, service, ammo, parts);
            }
        };
    }

    /** One kind of item in the price. */
    record Part(PlayerItems.ItemMatch match, AmmoItem ammo) {
    }

    private final Platform platform;
    private final TurretService service;
    private final AmmoService ammo;
    private final Map<Part, Integer> parts;

    ItemCost(Platform platform, TurretService service, AmmoService ammo, Map<Part, Integer> parts) {
        this.platform = platform;
        this.service = service;
        this.ammo = ammo;
        this.parts = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(parts));
    }

    public Map<PlayerItems.ItemMatch, Integer> items() {
        Map<PlayerItems.ItemMatch, Integer> m = new LinkedHashMap<>();
        parts.forEach((p, n) -> m.put(p.match(), n));
        return m;
    }

    /** The price's items as written in the files: a material, or {@code ammo:<id>}. */
    Map<String, Integer> named() {
        Map<String, Integer> m = new LinkedHashMap<>();
        parts.forEach((p, n) -> m.put(p.ammo() != null ? "ammo:" + p.ammo().id() : p.match().material(), n));
        return m;
    }

    @Override
    public boolean canPay(Player p) {
        for (Map.Entry<Part, Integer> e : parts.entrySet()) {
            if (platform.inventories().count(p, e.getKey().match()) < e.getValue()) {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean pay(Player p) {
        if (!canPay(p)) {
            return false;
        }
        Map<Part, Integer> taken = new LinkedHashMap<>();
        for (Map.Entry<Part, Integer> e : parts.entrySet()) {
            int got = platform.inventories().take(p, e.getKey().match(), e.getValue());
            taken.put(e.getKey(), got);
            if (got < e.getValue()) {
                giveBack(p, taken);
                return false;
            }
        }
        return true;
    }

    @Override
    public void refund(Player p) {
        giveBack(p, parts);
    }

    private void giveBack(Player p, Map<Part, Integer> what) {
        for (Map.Entry<Part, Integer> e : what.entrySet()) {
            Part part = e.getKey();
            int left = e.getValue();
            int max = Math.max(1, platform.inventories().maxStack(part.match().material()));
            while (left > 0) {
                int n = Math.min(left, max);
                service.give(p, part.ammo() != null ? ammo.make(part.ammo(), n, p)
                        : platform.inventories().plain(part.match().material(), n), true, null);
                left -= n;
            }
        }
    }

    @Override
    public List<Component> describe(Player p, Lang lang) {
        List<Component> out = new ArrayList<>();
        for (Map.Entry<Part, Integer> e : parts.entrySet()) {
            Part part = e.getKey();
            int have = platform.inventories().count(p, part.match());
            Component name = part.ammo() != null ? ammo.name(part.ammo(), lang) : platform.inventories().materialName(part.match().material());
            out.add(Lang.noItalic(lang.get(have >= e.getValue() ? "upgrade.cost-item-ok" : "upgrade.cost-item-missing",
                    "amount", e.getValue(), "item", name, "have", have)));
        }
        return out;
    }
}
