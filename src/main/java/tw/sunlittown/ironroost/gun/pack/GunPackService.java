package tw.sunlittown.ironroost.gun.pack;

import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import tw.sunlittown.ironroost.companion.CompanionProtocol;
import tw.sunlittown.ironroost.config.ConfigProblems;
import tw.sunlittown.ironroost.gun.ModelMode;
import tw.sunlittown.ironroost.store.PackChoice;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.platform.Platform;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Ironroost-Arsenal's gun resource pack at run time: on start, reload and rebuild it writes every
 * {@link PackStyle} to {@code plugins/Ironroost-Arsenal/resourcepack/Ironroost-Arsenal-pack-<style>.zip}; the style config.yml's
 * {@code theme} names it serves ({@code self-host}) or points players at ({@code url}) and sends a little after
 * they join, keeps each player's answer, and says per player whether the guns' pack sounds or vanilla sounds play.
 * The pack is added next to any other server pack (it has its own fixed id and never replaces the others).
 */
public final class GunPackService {

    /** Ironroost-Arsenal's pack id: the same on every server, so a client keeps one copy and a resend replaces it. */
    public static final UUID PACK_ID = UUID.nameUUIDFromBytes("ironroost:guns-resource-pack".getBytes(StandardCharsets.UTF_8));
    public static final String FOLDER = "resourcepack";
    public static final String OVERRIDES = "overrides";
    /** How long the pack waits for a player's data, which says whether they want it (ticks after the send delay). */
    private static final int CHOICE_WAIT_TICKS = 100;

    /** How long it waits for the companion mod, which may bring the pack, to say hello (ticks after the send delay). */
    private static final int MOD_WAIT_TICKS = 60;

    /** What {@link #prepare} worked out, put in use by {@link #apply}: the pack of each style, none when off. */
    public record Prepared(PackSettings settings, ModelMode mode, List<PackModel> models,
                           Map<String, PackBuilder.Result> styles) {
        /** True when config.yml's theme is one of the styles; when it isn't, no pack is sent. */
        boolean known() {
            return styles.containsKey(settings.theme());
        }

        /** The id of the style in use: the theme, or the default one standing in for an unknown theme. */
        String style() {
            return known() ? settings.theme() : PackSettings.DEFAULT_THEME;
        }

        /** The pack of the style in use (null when switched off). */
        PackBuilder.Result built() {
            return styles.get(style());
        }
    }

    /** {@code /ars gun pack status}. */
    public record Report(boolean enabled, Delivery delivery, String sha1, int bytes, int models, String address,
                         boolean serving, String serverProblem, Map<String, PackState> players) {
    }

    private final Platform platform;
    private final Supplier<Lang> lang;
    private final LongSupplier now;
    private final Map<UUID, PackState> states = new ConcurrentHashMap<>();
    private final Set<UUID> companions = ConcurrentHashMap.newKeySet();
    private final Map<UUID, CompanionPack> companionPacks = new ConcurrentHashMap<>();
    private PackChoices choices = PackChoices.NONE;

    private record CompanionPack(String style, String bundledSha1) {
    }
    private final Map<UUID, Long> due = new LinkedHashMap<>();
    private final Set<UUID> told = new HashSet<>();
    /** Players whose companion mod, if they have one, hasn't said hello since they joined. */
    private final Set<UUID> silent = new HashSet<>();
    private volatile PackSettings settings = PackSettings.defaults();
    private ModelMode mode = ModelMode.CUSTOM_MODEL_DATA;
    private List<PackModel> models = List.of();
    private volatile PackBuilder.Result built;
    private Map<String, PackBuilder.Result> styles = Map.of();
    private String style = PackSettings.DEFAULT_THEME;
    /** False while config.yml names a theme there is no style for: nothing is sent then. */
    private boolean known = true;
    private SelfHostServer server;
    private String serverProblem;
    private boolean warnedNoAddress;
    private boolean active = true;

    public GunPackService(Platform platform, Supplier<Lang> lang, LongSupplier now) {
        this.platform = platform;
        this.lang = lang;
        this.now = now;
    }

    /** Where players' own words about the pack are kept. */
    public void choices(PackChoices store) {
        choices = store;
    }

    public Path folder() {
        return platform.dataFolder().resolve(FOLDER);
    }

    /** The zip of the style in use. */
    public Path zipFile() {
        return folder().resolve(PackBuilder.zipName(style));
    }

    // ------------------------------------------------------------------ building

    /**
     * Reads the settings and builds the packs in memory, with the other files of a start or reload: problems and the
     * build's warnings go to {@code found}. Nothing is written or sent until {@link #apply}.
     */
    public Prepared prepare(org.bukkit.configuration.ConfigurationSection section, ModelMode mode, List<PackModel> models,
                            List<String> found) {
        PackSettings next = PackSettings.read(section, found);
        if (!next.enabled()) {
            return new Prepared(next, mode, models, Map.of());
        }
        Prepared p = new Prepared(next, mode, models, build(next, mode, models, found));
        if (!p.known()) {
            found.add(ConfigProblems.format("config.yml", PackSettings.PATH + ".theme", next.theme(),
                    "is not a pack style (there are " + String.join(", ", p.styles().keySet()) + "); no pack is sent"));
        }
        return p;
    }

    /** The pack of every style. A model a gun lacks is reported for the style in use only. */
    private Map<String, PackBuilder.Result> build(PackSettings s, ModelMode mode, List<PackModel> models,
                                                  List<String> found) {
        List<String> warnings = new ArrayList<>();
        Map<String, PackStyle> all = PackStyle.all(platform::resource, folder(), warnings);
        Map<String, Map<String, byte[]>> builtIn = new LinkedHashMap<>();
        all.values().stream().filter(PackStyle::bundled)
                .forEach(b -> builtIn.put(b.id(), PackBuilder.builtIn(platform::resource, b)));
        if (builtIn.values().stream().anyMatch(Map::isEmpty)) {
            warnings.add("The built-in resource pack files are missing from the plugin jar; the pack only has your overrides");
        }
        String used = all.containsKey(s.theme()) ? s.theme() : PackSettings.DEFAULT_THEME;
        Map<String, PackBuilder.Result> out = new LinkedHashMap<>();
        for (PackStyle style : all.values()) {
            PackStyle.Layers files = style.layers(all, builtIn, folder(), warnings);
            java.util.Set<String> missing = style.missing(all, files, builtIn, mode);
            if (!missing.isEmpty()) {
                warnings.add(style.missingWarning(missing));
            }
            PackBuilder.Result r = PackBuilder.build(files.builtIn(), files.owner(), s, style, missing, mode, models);
            if (style.id().equals(used)) {
                warnings.addAll(r.warnings());
            }
            out.put(style.id(), r);
        }
        // a folder several styles are based on is read once for each: say what is wrong with it once
        warnings.stream().distinct().forEach(w -> found.add("Resource pack: " + w));
        return out;
    }

    /**
     * Puts prepared packs in use: writes the zips (only those that changed), starts, moves or stops the web server, and
     * sends the new pack to everyone who had the old one when its SHA-1 changed.
     */
    public void apply(Prepared p) {
        String before = built == null ? null : built.sha1Hex();
        Delivery beforeDelivery = settings.delivery();
        settings = p.settings();
        mode = p.mode();
        models = List.copyOf(p.models());
        built = p.built();
        styles = p.styles();
        style = p.style();
        known = !p.settings().enabled() || p.known();
        warnedNoAddress = false;
        write();
        server();
        if (!sending()) {
            due.clear();
            return;
        }
        boolean changed = before != null && built != null && !before.equals(built.sha1Hex());
        for (Player pl : platform.onlinePlayers()) {
            UUID pid = pl.getUniqueId();
            CompanionPack cp = companionPacks.get(pid);
            if (cp != null && companionCoversServer(cp.style(), cp.bundledSha1())) {
                due.remove(pid);
                states.put(pid, PackState.LOADED);
                continue;
            }
            if (ownPack(pid)) {
                takeBack(pl); // it was required until now
                continue;
            }
            PackState st = states.getOrDefault(pid, PackState.NOT_SENT);
            if (st == PackState.NOT_SENT || beforeDelivery == Delivery.NONE) {
                due.putIfAbsent(pid, now.getAsLong() + settings.sendDelayTicks());
            } else if (st == PackState.FAILED || st == PackState.DISCARDED
                    || changed && (st == PackState.LOADED || st == PackState.SENT)) {
                send(pl); // a reload is how an owner fixes a wrong address or a broken pack: try those again
            }
        }
    }

    private void write() {
        styles.forEach((id, pack) -> {
            Path zip = folder().resolve(PackBuilder.zipName(id));
            try {
                PackBuilder.write(zip, pack.bytes());
            } catch (IOException e) {
                platform.logger().warning("Could not write " + zip + " (" + e.getMessage() + "); the pack is still served from memory");
            }
        });
    }

    /** {@code /ars gun pack rebuild}: builds again from the files (the overrides may have changed). Returns the warnings. */
    public RebuildResult rebuild() {
        if (!settings.enabled()) {
            return new RebuildResult(false, false, List.of(), 0);
        }
        List<String> warnings = new ArrayList<>();
        Prepared next = new Prepared(settings, mode, models, build(settings, mode, models, warnings));
        boolean sent = built == null || !built.sha1Hex().equals(next.built().sha1Hex());
        boolean changed = sent || !sha1s(styles).equals(sha1s(next.styles()));
        int resent = 0;
        if (changed) {
            List<UUID> had = !sent ? List.of() : states.entrySet().stream()
                    .filter(e -> e.getValue() != PackState.NOT_SENT && e.getValue() != PackState.DECLINED)
                    .map(Map.Entry::getKey).toList();
            apply(next);
            if (sending()) {
                for (UUID id : had) {
                    if (platform.player(id) != null && states.get(id) == PackState.SENT) {
                        resent++;
                    }
                }
            }
        }
        return new RebuildResult(true, changed, warnings, resent);
    }

    private static Map<String, String> sha1s(Map<String, PackBuilder.Result> packs) {
        Map<String, String> out = new LinkedHashMap<>();
        packs.forEach((id, pack) -> out.put(id, pack.sha1Hex()));
        return out;
    }

    public record RebuildResult(boolean enabled, boolean changed, List<String> warnings, int resent) {
    }

    private void server() {
        boolean want = active && settings.enabled() && settings.delivery() == Delivery.SELF_HOST && built != null && known;
        if (server != null && (!want || !server.listensOn(settings.bind(), settings.port()))) {
            server.stop();
            server = null;
        }
        if (!want) {
            serverProblem = null;
            return;
        }
        if (server == null && !platform.mayOpenPorts()) {
            serverProblem = "this platform may not open ports";
            return;
        }
        if (server == null) {
            try {
                server = SelfHostServer.start(settings.bind(), settings.port(), () -> {
                    PackBuilder.Result b = built;
                    return b == null ? null : b.bytes();
                });
                serverProblem = null;
                platform.logger().info("Serving the gun resource pack on " + settings.bind() + ":" + settings.port()
                        + (settings.publicAddress().isEmpty() ? ". Players download it from the host name they joined with, on"
                        + " that port; behind a proxy (Velocity, BungeeCord) set guns.resource-pack.self-host.public-address" : ""));
            } catch (IOException | RuntimeException | LinkageError e) {
                serverProblem = e instanceof LinkageError ? "this Java has no jdk.httpserver module"
                        : e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                platform.logger().warning("config.yml guns.resource-pack.self-host: could not listen on " + settings.bind() + ":"
                        + settings.port() + " (" + serverProblem + "). The pack is not sent; players see the guns as plain items."
                        + " Free the port or pick another, use delivery: url, or let players install the zip themselves (delivery: none)");
            }
        }
    }

    // ------------------------------------------------------------------ players

    /** True when Ironroost-Arsenal sends the pack itself (url, or self-host with the server running). */
    public boolean sending() {
        if (!active || !settings.enabled() || built == null || !known) {
            return false;
        }
        return switch (settings.delivery()) {
            case NONE -> false;
            case URL -> settings.url().toLowerCase(java.util.Locale.ROOT).matches("https?://.+");
            case SELF_HOST -> server != null;
        };
    }

    /** Guns switched on or off (config.yml {@code guns.enabled}): off sends nothing and serves nothing. */
    public void active(boolean on) {
        if (active != on) {
            active = on;
            server();
            if (!on) {
                due.clear();
            }
        }
    }

    public void playerJoined(Player p) {
        states.put(p.getUniqueId(), PackState.NOT_SENT);
        told.remove(p.getUniqueId());
        silent.add(p.getUniqueId());
        if (sending()) {
            due.put(p.getUniqueId(), now.getAsLong() + settings.sendDelayTicks());
        }
    }

    public void playerLeft(UUID player) {
        states.remove(player);
        companions.remove(player);
        companionPacks.remove(player);
        due.remove(player);
        told.remove(player);
        silent.remove(player);
    }

    /**
     * Called when a player's Fabric companion mod completes its handshake. Returns true if the mod's built-in resource
     * pack already covers this server's pack (so the server skips pushing the zip). Either way, the player hears pack
     * sounds and is never prompted in chat. A blank style means that none of the mod's packs is switched on: they are
     * then treated like a player without the mod.
     */
    public boolean companionJoined(Player p, String styleId, String bundledSha1) {
        if (p == null) {
            return false;
        }
        UUID id = p.getUniqueId();
        silent.remove(id);
        boolean covered = usesModPack(id);
        if (styleId == null || styleId.isBlank()) {
            companionLeft(id);
            if (covered) {
                sendInstead(id);
            }
            return false;
        }
        String normStyle = styleId.toLowerCase(java.util.Locale.ROOT);
        String normSha1 = bundledSha1 == null ? "" : bundledSha1.trim();
        companions.add(id);
        companionPacks.put(id, new CompanionPack(normStyle, normSha1));
        boolean matched = companionCoversServer(normStyle, normSha1);
        if (matched) {
            due.remove(id);
            if (!covered) {
                takeBack(p); // it would lie above the mod's own
            }
            states.put(id, PackState.LOADED);
        } else if (covered) {
            sendInstead(id);
        }
        return matched;
    }

    /** It was the mod's own pack that counted as loaded, and it no longer covers the server's: that one is sent. */
    private void sendInstead(UUID id) {
        states.put(id, PackState.NOT_SENT);
        if (sending()) {
            due.put(id, now.getAsLong() + settings.sendDelayTicks());
        }
    }

    public void companionLeft(UUID player) {
        if (player != null) {
            companions.remove(player);
            companionPacks.remove(player);
        }
    }

    /** True if {@code player} has the Fabric companion mod connected. */
    public boolean hasCompanion(UUID player) {
        return player != null && companions.contains(player);
    }

    /**
     * True when a companion mod's bundled assets match the server pack without missing server-side overrides or custom
     * gun models. When {@code delivery == NONE} the companion always replaces manual pack installation.
     */
    private boolean companionCoversServer(String companionStyle, String bundledSha1) {
        if (!sending()) {
            return true;
        }
        if (bundledSha1 == null || bundledSha1.isEmpty()) {
            return false;
        }
        if (built != null && built.sha1Hex().equalsIgnoreCase(bundledSha1)) {
            return true;
        }
        PackBuilder.Result chosen = styles.get(companionStyle);
        return chosen != null && chosen.sha1Hex().equalsIgnoreCase(bundledSha1);
    }

    /** Sends the pack to players whose delay ran out. Called every tick by the guns' tick. */
    public void tick() {
        if (due.isEmpty()) {
            return;
        }
        long t = now.getAsLong();
        List<UUID> ready = new ArrayList<>();
        due.forEach((id, at) -> {
            if (at <= t) {
                ready.add(id);
            }
        });
        for (UUID id : ready) {
            Player p = platform.player(id);
            long waited = t - due.get(id);
            if (!settings.required() && choices.of(id) == null && waited < CHOICE_WAIT_TICKS
                    || p != null && waited < MOD_WAIT_TICKS && silent.contains(id) && mayHaveMod(p)) {
                continue;
            }
            due.remove(id);
            silent.remove(id);
            if (ownPack(id)) {
                continue;
            }
            if (p != null && sending()) {
                send(p);
            }
        }
    }

    /**
     * True for a player whose companion mod may still say hello: their game listens on its channel, or runs on Fabric
     * and may not have named its channels yet, which it does only once it is in the world.
     */
    private static boolean mayHaveMod(Player p) {
        String brand = p.getClientBrandName();
        return p.getListeningPluginChannels().contains(CompanionProtocol.CHANNEL)
                || brand != null && brand.toLowerCase(java.util.Locale.ROOT).contains("fabric");
    }

    /** The address this player's client downloads from, or null when there is none to give. */
    public String address(Player p) {
        PackBuilder.Result b = built;
        if (b == null) {
            return null;
        }
        return switch (settings.delivery()) {
            case NONE -> null;
            case URL -> settings.url();
            case SELF_HOST -> {
                String base = settings.publicAddress();
                if (base.isEmpty()) {
                    InetSocketAddress joined = p == null ? null : p.getVirtualHost();
                    String host = joinedHost(joined == null ? null : joined.getHostString());
                    if (host == null) {
                        yield null;
                    }
                    base = "http://" + host + ":" + settings.port();
                }
                // the query only makes the address change with the content; the server ignores it
                yield base + SelfHostServer.PATH + "?v=" + b.sha1Hex().substring(0, 12);
            }
        };
    }

    private static final java.util.regex.Pattern HOST_NAME = java.util.regex.Pattern.compile("[A-Za-z0-9]([A-Za-z0-9.-]{0,251}[A-Za-z0-9])?");
    private static final java.util.regex.Pattern IPV6 = java.util.regex.Pattern.compile("[0-9A-Fa-f:.]{2,45}");

    /**
     * The host part of the address a client says it joined with, made safe to put in a download address: the client
     * writes it, so it may carry a mod's marker after a NUL ({@code play.example.com\0FML3\0}), a trailing dot from a
     * DNS record, or anything at all. Null when what is left is not a plain host name or IP address.
     */
    static String joinedHost(String raw) {
        if (raw == null) {
            return null;
        }
        String host = raw;
        int nul = host.indexOf('\0');
        if (nul >= 0) {
            host = host.substring(0, nul);
        }
        host = host.trim();
        while (host.endsWith(".")) {
            host = host.substring(0, host.length() - 1);
        }
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }
        if (host.contains(":")) {
            return IPV6.matcher(host).matches() ? "[" + host + "]" : null;
        }
        return HOST_NAME.matcher(host).matches() && !host.contains("..") ? host : null;
    }

    private void send(Player p) {
        String address = address(p);
        if (address == null) {
            if (!warnedNoAddress) {
                warnedNoAddress = true;
                platform.logger().warning("config.yml guns.resource-pack.self-host.public-address is empty and " + p.getName()
                        + "'s client didn't give a usable address it joined with, so the pack can't be sent to them. Set public-address");
            }
            return;
        }
        URI uri;
        try {
            uri = URI.create(address);
        } catch (IllegalArgumentException e) {
            platform.logger().warning("Resource pack address '" + address + "' is not a valid address; the pack is not sent");
            return;
        }
        Component prompt = lang.get().get("gun.pack.prompt");
        p.sendResourcePacks(ResourcePackRequest.resourcePackRequest()
                .packs(ResourcePackInfo.resourcePackInfo(PACK_ID, uri, built.sha1Hex()))
                .prompt(prompt)
                .required(settings.required())
                .replace(false)
                .build());
        states.put(p.getUniqueId(), PackState.SENT);
    }

    /** A client's answer about a pack; answers about other packs are ignored. */
    public void statusChanged(Player p, UUID pack, PlayerResourcePackStatusEvent.Status status) {
        if (!PACK_ID.equals(pack)) {
            return;
        }
        PackState st = PackState.of(status);
        if (st == null || st == PackState.DISCARDED && (ownPack(p.getUniqueId()) || usesModPack(p.getUniqueId()))) {
            return; // on the way, or taken back by the server itself
        }
        states.put(p.getUniqueId(), st);
        if (st.fellBack() && told.add(p.getUniqueId())) {
            lang.get().send(p, "gun.pack.fallback");
            if (st == PackState.DECLINED && maySwitchOff(p.getUniqueId())) {
                lang.get().send(p, "gun.pack.own-hint"); // nothing tells whether they have one, so they hear vanilla sounds
            }
        }
    }

    public PackState state(UUID player) {
        return states.getOrDefault(player, PackState.NOT_SENT);
    }

    /** True when players say themselves whether they have the pack ({@code delivery: none}): nothing else can tell. */
    public boolean playersChoose() {
        return settings.enabled() && settings.delivery() == Delivery.NONE;
    }

    /** True when the server sends its pack, but leaves it to this player whether they want it. */
    public boolean maySwitchOff(UUID player) {
        return sending() && !settings.required() && !usesModPack(player);
    }

    /** True when a player switched the server's pack off to use one of their own; a required pack can't be. */
    public boolean ownPack(UUID player) {
        return !settings.required() && choices.of(player) == PackChoice.OWN;
    }

    /**
     * A player switched the server's pack on or off in the settings menu. A pack the server sends always lies above the
     * player's own, so it is only by not having it that they see theirs. It is saved, and they are told.
     */
    public void useServerPack(Player p, boolean on) {
        UUID id = p.getUniqueId();
        if (!maySwitchOff(id)) {
            return;
        }
        if (!choices.set(id, on ? PackChoice.UNASKED : PackChoice.OWN)) {
            lang.get().send(p, "gun.pack.choice.syncing");
            return;
        }
        if (on) {
            due.put(id, now.getAsLong());
        } else {
            due.remove(id);
            takeBack(p);
        }
        lang.get().send(p, on ? "gun.pack.choice.server-on" : "gun.pack.choice.server-off");
    }

    /** Takes the pack the server sent off a player's client again. */
    private void takeBack(Player p) {
        PackState had = states.put(p.getUniqueId(), PackState.NOT_SENT);
        if (had == PackState.SENT || had == PackState.LOADED) {
            p.removeResourcePacks(PACK_ID);
        }
    }

    /** True when this player's companion mod shows its own pack, so that they need none from the server. */
    public boolean usesModPack(UUID player) {
        CompanionPack had = companionPacks.get(player);
        return had != null && companionCoversServer(had.style(), had.bundledSha1());
    }

    /** Saves whether a player has the pack. False when that isn't theirs to say, or while their data isn't here. */
    public boolean choose(UUID player, boolean has) {
        return playersChoose() && choices.set(player, has ? PackChoice.ON : PackChoice.OFF);
    }

    /**
     * True when this player is to be asked whether they have the pack, which happens once: with
     * {@code assume-loaded: true} everyone has it already.
     */
    boolean mayAsk(UUID player) {
        return playersChoose() && !settings.assumeLoaded() && !companions.contains(player)
                && choices.of(player) == PackChoice.UNASKED;
    }

    /** Asks a player, once ever, whether they installed the pack; a click on an answer in the chat is saved. */
    public void ask(Player p) {
        UUID id = p.getUniqueId();
        if (mayAsk(id) && choices.set(id, PackChoice.ASKED)) {
            Lang l = lang.get();
            l.send(p, "gun.pack.ask.question", "yes", answer(l, id, true), "no", answer(l, id, false));
        }
    }

    private Component answer(Lang l, UUID id, boolean has) {
        return l.get(has ? "gun.pack.ask.yes" : "gun.pack.ask.no")
                .clickEvent(ClickEvent.callback(clicked -> platform.sync(() -> {
                    Player p = platform.player(id);
                    if (p != null) {
                        answered(p, has);
                    }
                })));
    }

    /** A player said whether they have the pack (in the chat or the settings menu): it is saved, and they are told. */
    public void answered(Player p, boolean has) {
        if (playersChoose()) {
            lang.get().send(p, !choose(p.getUniqueId(), has) ? "gun.pack.choice.syncing"
                    : has ? "gun.pack.choice.on" : "gun.pack.choice.off");
        }
    }

    /**
     * Whether this player has the pack, as far as the server knows: what their game answered when Ironroost-Arsenal
     * sent it; with {@code delivery: none} what they said, else {@code assume-loaded}. Who switched the server's pack
     * off has one of their own. They hear the pack's sounds ({@code pack-sounds}) instead of the vanilla ones then.
     */
    public boolean usesPackSounds(UUID player) {
        if (player == null || !settings.enabled() || built == null) {
            return false;
        }
        if (companions.contains(player)) {
            return true;
        }
        if (settings.delivery() != Delivery.NONE) {
            return states.get(player) == PackState.LOADED || ownPack(player);
        }
        PackChoice said = choices.of(player);
        return said != null && said.answered() ? said != PackChoice.OFF : settings.assumeLoaded();
    }

    /** True when at least one online player hears pack sounds (otherwise sounds play the plain way, to everyone). */
    public boolean anyPackSounds() {
        for (Player p : platform.onlinePlayers()) {
            if (usesPackSounds(p.getUniqueId())) {
                return true;
            }
        }
        return false;
    }

    public Report report() {
        Map<String, PackState> players = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Player p : platform.onlinePlayers()) {
            players.put(p.getName(), state(p.getUniqueId()));
        }
        PackBuilder.Result b = built;
        String address = switch (settings.delivery()) {
            case NONE -> null;
            case URL -> settings.url();
            case SELF_HOST -> settings.publicAddress().isEmpty() ? null : settings.publicAddress() + SelfHostServer.PATH;
        };
        return new Report(settings.enabled(), settings.delivery(), b == null ? null : b.sha1Hex(), b == null ? 0 : b.bytes().length,
                b == null ? 0 : b.models().size(), address, server != null, serverProblem, players);
    }

    public PackSettings settings() {
        return settings;
    }

    /** The pack in use (null when switched off). */
    public PackBuilder.Result built() {
        return built;
    }

    /** The port the web server really listens on (-1 when it isn't running). */
    public int servingPort() {
        return server == null ? -1 : server.port();
    }

    /** Stops the web server (the plugin stopping). */
    public void stop() {
        if (server != null) {
            server.stop();
            server = null;
        }
        due.clear();
    }
}
