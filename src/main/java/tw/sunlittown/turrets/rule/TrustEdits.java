package tw.sunlittown.turrets.rule;

import org.bukkit.entity.Player;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.platform.Platform;

import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/** Players changing their own trusted list, by menu or by command. Each change tells the player what came of it. */
public final class TrustEdits {

    private final TrustBook book;
    private final Platform platform;
    private final Supplier<Lang> lang;
    private final Supplier<RulesConfig.Trusted> config;

    public TrustEdits(TrustBook book, Platform platform, Supplier<Lang> lang, Supplier<RulesConfig.Trusted> config) {
        this.book = book;
        this.platform = platform;
        this.lang = lang;
        this.config = config;
    }

    public TrustBook book() {
        return book;
    }

    public boolean enabled() {
        return config.get().enabled();
    }

    /** The most players on this player's list, or -1 for no limit. */
    public int max(Player p) {
        RulesConfig.Trusted c = config.get();
        return RulesConfig.tiered(p, c.tiers(), RuleBook.PERM_TRUST_PREFIX, c.maxEntries());
    }

    /** {@link #max} as players read it. */
    public Object shownMax(Player p) {
        int max = max(p);
        return max < 0 ? "∞" : max;
    }

    /** Adds someone by name; they may be offline. */
    public boolean add(Player by, String name) {
        UUID me = by.getUniqueId();
        if (!mayChange(by)) {
            return false;
        }
        Platform.KnownPlayer who = platform.knownPlayer(name);
        if (who == null) {
            return no(by, "command.player-unknown", "player", name);
        }
        if (who.id().equals(me)) {
            return no(by, "trusted.is-self");
        }
        Map<UUID, String> list = book.of(me);
        if (list.containsKey(who.id())) {
            return no(by, "trusted.already", "player", who.name());
        }
        int max = max(by);
        if (max >= 0 && list.size() >= max) {
            return no(by, "trusted.full", "max", max);
        }
        book.add(me, who.id(), who.name());
        lang.get().send(by, "trusted.added", "player", who.name());
        return true;
    }

    /** Takes someone off by the name on the list, the name they have now, or their id. */
    public boolean remove(Player by, String name) {
        if (!mayChange(by)) {
            return false;
        }
        Map<UUID, String> list = book.of(by.getUniqueId());
        UUID found = null;
        for (Map.Entry<UUID, String> e : list.entrySet()) {
            if (e.getValue().equalsIgnoreCase(name) || e.getKey().toString().equalsIgnoreCase(name)) {
                found = e.getKey();
            }
        }
        if (found == null) {
            Platform.KnownPlayer k = platform.knownPlayer(name);
            found = k != null && list.containsKey(k.id()) ? k.id() : null;
        }
        if (found == null) {
            return no(by, "trusted.not-on-list", "player", name);
        }
        String shown = list.get(found);
        book.remove(by.getUniqueId(), found);
        lang.get().send(by, "trusted.removed", "player", shown);
        return true;
    }

    /** Tells the player who is on their list. */
    public void show(Player p) {
        if (!mayChange(p)) {
            return;
        }
        Map<UUID, String> list = book.of(p.getUniqueId());
        if (list.isEmpty()) {
            lang.get().send(p, "trusted.list-empty");
        } else {
            lang.get().send(p, "trusted.list", "count", list.size(), "max", shownMax(p), "players", String.join(", ", list.values()));
        }
    }

    private boolean mayChange(Player p) {
        if (!enabled()) {
            return no(p, "trusted.disabled");
        }
        return book.keeper().ready(p.getUniqueId()) || no(p, "trusted.syncing");
    }

    private boolean no(Player p, String key, Object... placeholders) {
        lang.get().send(p, key, placeholders);
        return false;
    }
}
