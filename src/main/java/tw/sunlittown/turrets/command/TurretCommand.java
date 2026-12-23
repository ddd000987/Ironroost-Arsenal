package tw.sunlittown.turrets.command;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import tw.sunlittown.turrets.LookedAt;
import tw.sunlittown.turrets.TurretsCore;
import tw.sunlittown.ironroost.ammo.AmmoItem;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.config.LocalText;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.type.TurretType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * /ir turret (under /ironroost, alias /ir): help, give, giveammo, types, list, info, tp, remove, setlevel, setammo,
 * sethealth, trust… reload. Without arguments a player gets the list of their turrets, the console the help. Help and
 * tab completion offer only {@link #SHOWN}; the others still work.
 */
public final class TurretCommand implements TabExecutor {

    public static final List<String> SUBCOMMANDS = List.of("help", "give", "giveammo", "types", "list", "info", "tp", "remove",
            "setlevel", "setammo", "sethealth", "trust", "untrust", "trusted", "pardon", "reload");
    /** The subcommands help and tab completion offer (to those who may use them); menus do the rest for players. */
    public static final List<String> SHOWN = List.of("types", "list", "info", "tp", "remove", "setlevel", "setammo",
            "sethealth", "pardon");
    /** The subcommands of {@link #SHOWN} players don't get by default: who has one is shown the turret help line. */
    private static final List<String> ADMIN = List.of("tp", "remove", "setlevel", "setammo", "sethealth", "pardon");
    private static final String P = "ironroost.turret.command.";
    public static final String PERM_GIVE = P + "give";
    public static final String PERM_GIVE_AMMO = P + "giveammo";

    private final TurretsCore core;

    public TurretCommand(TurretsCore core) {
        this.core = core;
    }

    /** True if the sender has a turret command of an admin's. */
    public static boolean anyAdmin(CommandSender s) {
        return ADMIN.stream().anyMatch(sub -> s.hasPermission(P + sub));
    }

    /** The server's language (the same for whoever runs the command). */
    private Lang lang(CommandSender reader) {
        return core.lang();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length > 0 ? args[0].toLowerCase(Locale.ROOT)
                : sender instanceof Player && sender.hasPermission(P + "list") ? "list" : "help";
        if (!SUBCOMMANDS.contains(sub)) {
            lang(sender).send(sender, "command.unknown", "label", label);
            return true;
        }
        if (!sender.hasPermission(P + sub)) {
            lang(sender).send(sender, "command.no-permission");
            return true;
        }
        switch (sub) {
            case "help" -> help(sender, label);
            case "give" -> give(sender, label, args);
            case "giveammo" -> giveAmmo(sender, label, args);
            case "setlevel" -> setLevel(sender, label, args);
            case "setammo" -> setAmmo(sender, label, args);
            case "sethealth" -> setHealth(sender, label, args);
            case "types" -> types(sender);
            case "list" -> list(sender, label, args);
            case "info" -> info(sender, label, args);
            case "tp" -> tp(sender, label, args);
            case "remove" -> remove(sender, label, args);
            case "trust" -> trust(sender, label, args, true);
            case "untrust" -> trust(sender, label, args, false);
            case "trusted" -> trusted(sender, label, args);
            case "pardon" -> pardon(sender, label, args);
            case "reload" -> reload(sender);
            default -> { }
        }
        return true;
    }

    private void help(CommandSender s, String label) {
        lang(s).send(s, "help.header");
        if (s instanceof Player && s.hasPermission(P + "list")) {
            s.sendMessage(lang(s).get("help.mine", "label", label));
        }
        for (String sub : SHOWN) {
            if (s.hasPermission(P + sub)) {
                s.sendMessage(lang(s).get(helpKey(sub), "label", label));
            }
        }
    }

    /** The language key of a shown subcommand's help line. */
    public static String helpKey(String sub) {
        return "help." + (takesLookedAt(sub) ? sub + "-looked" : sub);
    }

    /** True for the subcommands whose turret id may be left out when a value follows: {@code setlevel [id] <level>}. */
    private static boolean takesLookedAt(String sub) {
        return sub.equals("setlevel") || sub.equals("setammo") || sub.equals("sethealth");
    }

    /**
     * {@code <sub> [id] <value>}: the turret named by the id, or with one argument the one looked at; the value is the
     * last of the two. Null (the sender has been told why) if there is no such turret or no value.
     */
    private Change change(CommandSender s, String label, String[] args, String sub) {
        if (args.length < 2) {
            lang(s).send(s, "usage." + sub + "-looked", "label", label);
            return null;
        }
        boolean named = args.length >= 3;
        Turret t = find(s, label, named ? new String[]{sub, args[1]} : new String[]{sub}, sub + "-looked");
        return t == null ? null : new Change(t, args[named ? 2 : 1]);
    }

    private record Change(Turret turret, String value) {
    }

    private void give(CommandSender s, String label, String[] args) {
        if (args.length < 3) {
            lang(s).send(s, "usage.give", "label", label);
            return;
        }
        Player target = core.platform().player(args[1]);
        if (target == null) {
            lang(s).send(s, "command.player-not-found", "player", args[1]);
            return;
        }
        TurretType type = core.types().get(args[2]);
        if (type == null) {
            lang(s).send(s, "command.unknown-type", "type", args[2], "types", String.join(", ", core.types().ids()));
            return;
        }
        int amount = 1;
        if (args.length >= 4) {
            try {
                amount = Integer.parseInt(args[3]);
            } catch (NumberFormatException e) {
                amount = -1;
            }
            if (amount < 1 || amount > core.settings().giveMaxAmount()) {
                lang(s).send(s, "command.bad-amount", "max", core.settings().giveMaxAmount());
                return;
            }
        }
        int level = 1;
        if (args.length >= 5) {
            level = parseInt(args[4]);
            if (level < 1 || level > type.maxLevel()) {
                lang(s).send(s, "command.bad-level", "max", type.maxLevel());
                return;
            }
        }
        int left = amount;
        while (left > 0) {
            int stack = Math.min(left, 64);
            core.service().give(target, core.service().newTurretItem(type, stack, level, target), true, null);
            left -= stack;
        }
        lang(s).send(s, "give.given", "player", target.getName(), "amount", amount, "type", Lang.typeLabel(type));
        if (s != target) {
            lang(s).send(target, "give.received", "amount", amount, "type", Lang.typeLabel(type));
        }
    }

    private static int parseInt(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** /ir turret giveammo <player> <ammo> [amount] */
    private void giveAmmo(CommandSender s, String label, String[] args) {
        if (args.length < 3) {
            lang(s).send(s, "usage.giveammo", "label", label);
            return;
        }
        Player target = core.platform().player(args[1]);
        if (target == null) {
            lang(s).send(s, "command.player-not-found", "player", args[1]);
            return;
        }
        var items = core.ammo().catalog().items();
        AmmoItem a = core.ammo().catalog().sellable(args[2].toLowerCase(Locale.ROOT));
        if (a == null) {
            lang(s).send(s, "command.unknown-ammo", "ammo", args[2],
                    "list", String.join(", ", items.keySet()) + ", " + tw.sunlittown.ironroost.ammo.AmmoCatalog.BOX_ID);
            return;
        }
        int amount = 1;
        if (args.length >= 4) {
            amount = parseInt(args[3]);
            if (amount < 1 || amount > core.settings().giveMaxAmount() * 64) {
                lang(s).send(s, "command.bad-amount", "max", core.settings().giveMaxAmount() * 64);
                return;
            }
        }
        int max = core.ammo().stackSize(a);
        int left = amount;
        while (left > 0) {
            int n = Math.min(left, max);
            core.service().give(target, core.ammo().make(a, n, target), true, null);
            left -= n;
        }
        lang(s).send(s, "giveammo.given", "player", target.getName(), "amount", amount, "ammo", core.ammo().name(a));
        if (s != target) {
            lang(s).send(target, "giveammo.received", "amount", amount, "ammo", core.ammo().name(a));
        }
    }

    /** /ir turret setlevel [id] <level> */
    private void setLevel(CommandSender s, String label, String[] args) {
        Change c = change(s, label, args, "setlevel");
        if (c == null) {
            return;
        }
        Turret t = c.turret();
        TurretType type = core.types().get(t.typeId());
        int max = type == null ? 1 : type.maxLevel();
        int level = parseInt(c.value());
        if (level < 1 || level > max) {
            lang(s).send(s, "command.bad-level", "max", max);
            return;
        }
        core.upgrades().setLevel(t, level);
        lang(s).send(s, "setlevel.done", "id", t.shortId(), "level", t.level());
    }

    /** /ir turret setammo [id] <rounds> */
    private void setAmmo(CommandSender s, String label, String[] args) {
        Change c = change(s, label, args, "setammo");
        if (c == null) {
            return;
        }
        Turret t = c.turret();
        TurretType type = core.types().get(t.typeId());
        if (type == null || !core.ammo().needsAmmo(type)) {
            lang(s).send(s, "setammo.no-ammo");
            return;
        }
        long cap = core.ammo().capacity(t, type);
        long rounds;
        try {
            rounds = Long.parseLong(c.value());
        } catch (NumberFormatException e) {
            rounds = -1;
        }
        if (rounds < 0 || rounds > cap) {
            lang(s).send(s, "command.bad-rounds", "max", cap);
            return;
        }
        if (!core.ammo().setByCommand(t, rounds)) {
            lang(s).send(s, "ammo.busy");
            return;
        }
        lang(s).send(s, "setammo.done", "id", t.shortId(), "ammo", t.ammo(), "max", cap);
    }

    /** /ir turret sethealth [id] <health|full> */
    private void setHealth(CommandSender s, String label, String[] args) {
        Change c = change(s, label, args, "sethealth");
        if (c == null) {
            return;
        }
        Turret t = c.turret();
        TurretType type = core.types().get(t.typeId());
        if (type == null || !core.health().enabled(type)) {
            lang(s).send(s, "sethealth.no-health");
            return;
        }
        double max = core.health().max(t, type);
        double value;
        if (c.value().equalsIgnoreCase("full") || c.value().equalsIgnoreCase("max")) {
            value = max;
        } else {
            try {
                value = Double.parseDouble(c.value());
            } catch (NumberFormatException e) {
                value = -1;
            }
        }
        if (!(value > 0) || value > max) {
            lang(s).send(s, "command.bad-health", "max", tw.sunlittown.turrets.health.TurretHealth.fmt(max));
            return;
        }
        double now = core.health().set(t, value);
        lang(s).send(s, "sethealth.done", "id", t.shortId(),
                "health", tw.sunlittown.turrets.health.TurretHealth.fmt(now),
                "max_health", tw.sunlittown.turrets.health.TurretHealth.fmt(max));
    }

    private void types(CommandSender s) {
        lang(s).send(s, "types.header", "count", core.types().all().size());
        for (TurretType t : core.types().all()) {
            s.sendMessage(lang(s).get("types.line", "id", t.id(), "type", Lang.typeLabel(t),
                    "block", t.block(), "weapon", t.weapon().id(), "attack", t.attack(), "levels", t.maxLevel()));
        }
    }

    private void list(CommandSender s, String label, String[] args) {
        // /ir turret list [player|all] [page]
        String who = null;
        int page = 1;
        for (int i = 1; i < args.length; i++) {
            if (args[i].matches("\\d{1,6}")) {
                page = Math.max(1, Integer.parseInt(args[i]));
            } else {
                who = args[i];
            }
        }
        List<Turret> shown;
        String ownerLabel;
        if (who == null) {
            if (!(s instanceof Player p)) {
                lang(s).send(s, "usage.list", "label", label);
                return;
            }
            shown = new ArrayList<>(core.turrets().ownedBy(p.getUniqueId()));
            ownerLabel = p.getName();
        } else {
            boolean self = s instanceof Player p && p.getName().equalsIgnoreCase(who);
            if (!self && !s.hasPermission(P + "list.others")) {
                lang(s).send(s, "command.no-permission");
                return;
            }
            if (who.equalsIgnoreCase("network")) {
                listNetwork(s, label, page);
                return;
            }
            if (who.equalsIgnoreCase("all")) {
                shown = new ArrayList<>(core.turrets().all());
                ownerLabel = lang(s).raw("list.everyone");
            } else {
                shown = new ArrayList<>();
                for (Turret t : core.turrets().all()) {
                    if (t.ownerName().equalsIgnoreCase(who)) {
                        shown.add(t);
                    }
                }
                ownerLabel = who;
            }
        }
        shown.sort(Comparator.comparing(Turret::placedAt));
        int size = core.settings().listPageSize();
        int pages = Math.max(1, (shown.size() + size - 1) / size);
        page = Math.min(page, pages);
        lang(s).send(s, "list.header", "owner", ownerLabel, "count", shown.size(), "page", page, "pages", pages);
        if (shown.isEmpty()) {
            lang(s).send(s, "list.empty");
            return;
        }
        for (Turret t : shown.subList((page - 1) * size, Math.min(shown.size(), page * size))) {
            TurretType type = core.types().get(t.typeId());
            s.sendMessage(lang(s).get("list.line", "id", t.shortId(),
                    "type", type == null ? lang(s).get("unknown-type", "type", t.typeId()) : Lang.typeLabel(type),
                    "owner", t.ownerName(), "world", t.pos().world(), "x", t.pos().x(), "y", t.pos().y(), "z", t.pos().z(),
                    "state", lang(s).get(t.settings().enabled() ? "state.on" : "state.off")));
        }
        if (page < pages) {
            lang(s).send(s, "list.next-page", "label", label, "next", page + 1,
                    "who", who == null ? "" : who + " ");
        }
    }

    /**
     * /ir turret list network: every turret of every server sharing the database, read from the database off the main
     * thread (the network's turrets aren't all in this server's memory). With SQLite that is this server's turrets.
     */
    private void listNetwork(CommandSender s, String label, int page) {
        var storage = core.storage();
        if (storage == null || storage.closed()) {
            lang(s).send(s, "list.network-unavailable");
            return;
        }
        var platform = core.platform();
        platform.async(() -> {
            List<tw.sunlittown.ironroost.store.UnitRepository.TurretSummary> found;
            try {
                found = storage.units().listTurrets();
            } catch (java.sql.SQLException | RuntimeException e) {
                platform.sync(() -> lang(s).send(s, "list.network-failed", "error", String.valueOf(e.getMessage())));
                return;
            }
            platform.sync(() -> showNetwork(s, label, page, found));
        });
    }

    private void showNetwork(CommandSender s, String label, int wanted, List<tw.sunlittown.ironroost.store.UnitRepository.TurretSummary> found) {
        int size = core.settings().listPageSize();
        int pages = Math.max(1, (found.size() + size - 1) / size);
        int page = Math.min(wanted, pages);
        lang(s).send(s, "list.header", "owner", lang(s).raw("list.network"), "count", found.size(), "page", page, "pages", pages);
        if (found.isEmpty()) {
            lang(s).send(s, "list.empty");
            return;
        }
        for (var t : found.subList((page - 1) * size, Math.min(found.size(), page * size))) {
            TurretType type = core.types().get(t.typeId());
            s.sendMessage(lang(s).get("list.network-line", "id", t.unitId().toString().substring(0, 8),
                    "type", type == null ? lang(s).get("unknown-type", "type", t.typeId()) : Lang.typeLabel(type),
                    "owner", t.ownerName() == null ? "?" : t.ownerName(), "server", t.serverId(), "world", t.world(),
                    "x", t.x(), "y", t.y(), "z", t.z(), "level", t.level()));
        }
        if (page < pages) {
            lang(s).send(s, "list.next-page", "label", label, "next", page + 1, "who", "network ");
        }
    }

    /** The turret named by an id argument, or the one the player is looking at. Sends the reason if none. */
    private Turret find(CommandSender s, String label, String[] args, String sub) {
        if (args.length >= 2) {
            List<Turret> found = core.turrets().byIdPrefix(args[1]);
            if (found.size() == 1) {
                return found.getFirst();
            }
            lang(s).send(s, found.isEmpty() ? "command.turret-not-found" : "command.turret-ambiguous", "id", args[1]);
            return null;
        }
        if (s instanceof Player p) {
            Turret t = LookedAt.turret(core.platform(), core.turrets(), p, 6);
            if (t == null) {
                lang(s).send(s, "command.look-at-turret");
            }
            return t;
        }
        lang(s).send(s, "usage." + sub, "label", label);
        return null;
    }

    private void info(CommandSender s, String label, String[] args) {
        Turret t = find(s, label, args, "info");
        if (t == null) {
            return;
        }
        if (s instanceof Player p && !t.owner().equals(p.getUniqueId()) && !s.hasPermission(P + "list.others")
                && !core.service().mayManage(p, t)) {
            lang(s).send(s, "menu.not-yours", "owner", t.ownerName());
            return;
        }
        TurretType type = core.types().get(t.typeId());
        Object typeName = type == null ? lang(s).get("unknown-type", "type", t.typeId()) : Lang.typeLabel(type);
        lang(s).send(s, "info.header", "id", t.id().toString());
        Object ammoText;
        if (type == null || !core.ammo().needsAmmo(type)) {
            ammoText = lang(s).get("info.ammo-none");
        } else if (core.ammo().isInfinite(t)) {
            ammoText = lang(s).get("ammo.infinite");
        } else {
            ammoText = lang(s).get("info.ammo", "ammo", t.ammo(), "max", core.ammo().capacity(t, type));
        }
        Object healthText;
        if (type == null || !core.health().enabled(type)) {
            healthText = lang(s).get("info.health-none");
        } else {
            healthText = lang(s).get("info.health",
                    "health", tw.sunlittown.turrets.health.TurretHealth.fmt(Math.ceil(core.health().current(t, type) * 10) / 10),
                    "max", tw.sunlittown.turrets.health.TurretHealth.fmt(core.health().max(t, type)));
        }
        if (tw.sunlittown.turrets.TurretService.blockWasGone(t)) {
            lang(s).send(s, "info.block-gone", "id", t.shortId());
        }
        for (String line : lang(s).rawList("info.lines")) {
            s.sendMessage(lang(s).line(line, "type", typeName, "health", healthText, "owner", t.ownerName(), "level", t.level(),
                    "max_level", type == null ? t.level() : type.maxLevel(), "ammo", ammoText,
                    "world", t.pos().world(), "x", t.pos().x(), "y", t.pos().y(), "z", t.pos().z(),
                    "state", lang(s).get(t.settings().enabled() ? "state.on" : "state.off"),
                    "priority", lang(s).get("priority." + t.settings().priority().name().toLowerCase(Locale.ROOT)),
                    "players", onOff(t.settings().targets(tw.sunlittown.ironroost.target.TargetCategory.PLAYERS)),
                    "monsters", onOff(t.settings().targets(tw.sunlittown.ironroost.target.TargetCategory.MONSTERS)),
                    "animals", onOff(t.settings().targets(tw.sunlittown.ironroost.target.TargetCategory.ANIMALS)),
                    "others", onOff(t.settings().targets(tw.sunlittown.ironroost.target.TargetCategory.OTHERS))));
        }
    }

    private Object onOff(boolean on) {
        return LocalText.key(on ? "state.on" : "state.off");
    }

    private void tp(CommandSender s, String label, String[] args) {
        if (!(s instanceof Player p)) {
            lang(s).send(s, "command.players-only");
            return;
        }
        if (args.length < 2) {
            lang(s).send(s, "usage.tp", "label", label);
            return;
        }
        Turret t = find(s, label, args, "tp");
        if (t != null) {
            core.platform().teleport(p, t.pos());
            lang(s).send(s, "tp.done", "id", t.shortId());
        }
    }

    private void remove(CommandSender s, String label, String[] args) {
        Turret t = find(s, label, args, "remove");
        if (t == null) {
            return;
        }
        core.service().checkBlockGone(t);
        core.service().forget(t);
        boolean loaded = core.platform().worlds().isLoaded(t.pos());
        if (core.settings().adminRemoveClearsBlock() && loaded) {
            core.platform().worlds().setAir(t.pos());
        }
        if (loaded) {
            // what was put in comes out at the block, as when it is broken
            core.service().removed(t, tw.sunlittown.turrets.TurretService.Removal.BROKEN, null);
        }
        lang(s).send(s, "remove.removed", "id", t.shortId(), "owner", t.ownerName());
        if (!(s instanceof Player p && p.getUniqueId().equals(t.owner()))) {
            Player owner = core.platform().player(t.owner());
            if (owner != null) {
                lang(s).send(owner, "remove.owner-notice", "id", t.shortId(), "x", t.pos().x(), "y", t.pos().y(), "z", t.pos().z());
            }
        }
    }

    /** /ir turret trust|untrust <player> [id|all]: the looked-at turret, one by id, or all of your own. */
    private void trust(CommandSender s, String label, String[] args, boolean add) {
        String sub = add ? "trust" : "untrust";
        if (!(s instanceof Player p)) {
            lang(s).send(s, "command.players-only");
            return;
        }
        if (!core.rules().config().trusted().enabled()) {
            lang(s).send(s, "trusted.disabled");
            return;
        }
        if (args.length < 2) {
            lang(s).send(s, "usage." + sub, "label", label);
            return;
        }
        List<Turret> targets = new ArrayList<>();
        if (args.length >= 3 && args[2].equalsIgnoreCase("all")) {
            targets.addAll(core.turrets().ownedBy(p.getUniqueId()));
            if (targets.isEmpty()) {
                lang(s).send(s, "list.empty");
                return;
            }
        } else {
            Turret t = find(s, label, args.length >= 3 ? new String[]{sub, args[2]} : new String[]{sub}, sub);
            if (t == null) {
                return;
            }
            if (!tw.sunlittown.turrets.menu.RuleButtons.mayEditTrusted(core.service(), core.rules(), p, t)) {
                lang(s).send(s, "trusted.no-edit");
                return;
            }
            targets.add(t);
        }
        if (add) {
            tw.sunlittown.turrets.platform.Platform.KnownPlayer who = core.platform().knownPlayer(args[1]);
            if (who == null) {
                lang(s).send(s, "command.player-unknown", "player", args[1]);
                return;
            }
            for (Turret t : targets) {
                tw.sunlittown.turrets.menu.RuleButtons.addTrusted(core.menus(), core.service(), core.rules(), p, t,
                        who.id(), who.name());
            }
        } else {
            for (Turret t : targets) {
                UUID found = null;
                String name = args[1];
                for (var e : tw.sunlittown.turrets.rule.TrustedList.of(t).entrySet()) {
                    if (e.getValue().equalsIgnoreCase(args[1]) || e.getKey().toString().equalsIgnoreCase(args[1])) {
                        found = e.getKey();
                        name = e.getValue();
                    }
                }
                if (found != null && tw.sunlittown.turrets.rule.TrustedList.remove(t, found)) {
                    core.turrets().markDirty();
                    lang(s).send(s, "trusted.removed", "player", name);
                } else {
                    lang(s).send(s, "trusted.not-on-list", "player", args[1]);
                }
            }
        }
    }

    /** /ir turret trusted [id]: who is on a turret's trusted list. */
    private void trusted(CommandSender s, String label, String[] args) {
        Turret t = find(s, label, args, "trusted");
        if (t == null) {
            return;
        }
        if (s instanceof Player p && !core.service().mayManage(p, t) && !s.hasPermission(P + "list.others")) {
            lang(s).send(s, "menu.not-yours", "owner", t.ownerName());
            return;
        }
        var list = tw.sunlittown.turrets.rule.TrustedList.of(t);
        lang(s).send(s, "trusted.list-header", "id", t.shortId(), "count", list.size(),
                "max", core.rules().config().trusted().maxEntries());
        if (list.isEmpty()) {
            lang(s).send(s, "trusted.list-empty");
        } else {
            s.sendMessage(Lang.parse("<white><names>", "names", String.join(", ", list.values())));
        }
    }

    /** /ir turret pardon <player>: forgets that a player started fights, so peacekeeping turrets stop shooting them. */
    private void pardon(CommandSender s, String label, String[] args) {
        if (args.length < 2) {
            lang(s).send(s, "usage.pardon", "label", label);
            return;
        }
        tw.sunlittown.turrets.platform.Platform.KnownPlayer who = core.platform().knownPlayer(args[1]);
        if (who == null) {
            lang(s).send(s, "command.player-unknown", "player", args[1]);
            return;
        }
        core.rules().tracker().clear(who.id());
        lang(s).send(s, "pardon.done", "player", who.name());
    }

    private void reload(CommandSender s) {
        List<String> problems = core.reload();
        if (!core.reloadErrors().isEmpty()) {
            // refused: say so first and show what must be fixed, not whatever came first in the list
            problems = core.reloadErrors();
            lang(s).send(s, "reload.refused", "problems", problems.size());
        } else {
            lang(s).send(s, "reload.done", "types", core.types().all().size(), "problems", problems.size());
        }
        for (String p : problems.subList(0, Math.min(10, problems.size()))) {
            s.sendMessage(Lang.parse("<yellow>- <text>", "text", p));
        }
        if (problems.size() > 10) {
            lang(s).send(s, "reload.more-problems", "count", problems.size() - 10);
        }
    }

    // ------------------------------------------------------------------ tab completion

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String label, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            for (String sub : SHOWN) {
                if (s.hasPermission(P + sub)) {
                    out.add(sub);
                }
            }
        } else if (args.length == 2 && args[0].equalsIgnoreCase("give") && s.hasPermission(P + "give")) {
            for (Player p : core.platform().onlinePlayers()) {
                out.add(p.getName());
            }
        } else if (args.length == 3 && args[0].equalsIgnoreCase("give") && s.hasPermission(P + "give")) {
            out.addAll(core.types().ids());
        } else if (args.length == 2 && args[0].equalsIgnoreCase("giveammo") && s.hasPermission(P + "giveammo")) {
            for (Player p : core.platform().onlinePlayers()) {
                out.add(p.getName());
            }
        } else if (args.length == 3 && args[0].equalsIgnoreCase("giveammo") && s.hasPermission(P + "giveammo")) {
            out.addAll(core.ammo().catalog().items().keySet());
            out.add(tw.sunlittown.ironroost.ammo.AmmoCatalog.BOX_ID);
        } else if (args.length == 3 && args[0].equalsIgnoreCase("sethealth") && s.hasPermission(P + "sethealth")) {
            out.add("full");
        } else if (args.length == 3 && args[0].equalsIgnoreCase("setlevel") && s.hasPermission(P + "setlevel")) {
            List<Turret> found = core.turrets().byIdPrefix(args[1]);
            TurretType type = found.size() == 1 ? core.types().get(found.getFirst().typeId()) : null;
            for (int i = 1; i <= (type == null ? 1 : type.maxLevel()); i++) {
                out.add(String.valueOf(i));
            }
        } else if (args.length == 2 && List.of("trust", "untrust", "pardon").contains(args[0].toLowerCase(Locale.ROOT))
                && s.hasPermission(P + args[0].toLowerCase(Locale.ROOT))) {
            for (Player p : core.platform().onlinePlayers()) {
                out.add(p.getName());
            }
        } else if (args.length == 3 && List.of("trust", "untrust").contains(args[0].toLowerCase(Locale.ROOT))
                && s.hasPermission(P + args[0].toLowerCase(Locale.ROOT))) {
            out.add("all");
        } else if (args.length == 2 && List.of("info", "tp", "remove", "trusted", "setlevel", "setammo", "sethealth").contains(args[0].toLowerCase(Locale.ROOT))
                && s.hasPermission(P + args[0].toLowerCase(Locale.ROOT))) {
            UUID self = s instanceof Player p ? p.getUniqueId() : null;
            boolean all = s.hasPermission(P + "list.others") || s.hasPermission(P + "remove")
                    || s.hasPermission(P + "setlevel") || s.hasPermission(P + "setammo")
                    || s.hasPermission(P + "sethealth");
            for (Turret t : core.turrets().all()) {
                if (all || t.owner().equals(self)) {
                    out.add(t.shortId());
                }
            }
            // without an id the value comes first, for the turret looked at
            if (args[0].equalsIgnoreCase("sethealth")) {
                out.add("full");
            } else if (args[0].equalsIgnoreCase("setlevel") && s instanceof Player p) {
                Turret looked = LookedAt.turret(core.platform(), core.turrets(), p, 6);
                TurretType type = looked == null ? null : core.types().get(looked.typeId());
                for (int i = 1; type != null && i <= type.maxLevel(); i++) {
                    out.add(String.valueOf(i));
                }
            }
        } else if (args.length == 2 && args[0].equalsIgnoreCase("list") && s.hasPermission(P + "list.others")) {
            out.add("all");
            out.add("network");
            for (Player p : core.platform().onlinePlayers()) {
                out.add(p.getName());
            }
        }
        String prefix = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(o -> !o.toLowerCase(Locale.ROOT).startsWith(prefix));
        return out;
    }
}
