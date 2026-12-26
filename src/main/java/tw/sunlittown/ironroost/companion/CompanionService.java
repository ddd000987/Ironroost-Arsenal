package tw.sunlittown.ironroost.companion;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.ironroost.drone.DronePilots;
import tw.sunlittown.ironroost.gun.DualWieldSpec;
import tw.sunlittown.ironroost.gun.FireMode;
import tw.sunlittown.ironroost.gun.GuidedSpec;
import tw.sunlittown.ironroost.gun.GunAction;
import tw.sunlittown.ironroost.gun.GunHitFeedback;
import tw.sunlittown.ironroost.gun.GunHolder;
import tw.sunlittown.ironroost.gun.GunReloading;
import tw.sunlittown.ironroost.gun.GunSituation;
import tw.sunlittown.ironroost.gun.GunStack;
import tw.sunlittown.ironroost.gun.GunTrigger;
import tw.sunlittown.ironroost.gun.GunType;
import tw.sunlittown.ironroost.gun.GunsCore;
import tw.sunlittown.ironroost.gun.InjectionSpec;
import tw.sunlittown.ironroost.gun.MeleeSpec;
import tw.sunlittown.ironroost.gun.reload.ReloadJob;
import tw.sunlittown.ironroost.gun.shoot.SpreadSpec;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Coordinates the optional Fabric companion mod with {@link IronroostCore}:
 * <ul>
 *   <li>Handles {@link CompanionProtocol#C2S_HELLO} handshakes so players with the companion's built-in resource pack
 *       skip downloading the server pack and automatically receive pack sounds, fast ammo bars, and pilot visuals.</li>
 *   <li>Translates {@link CompanionProtocol#C2S_ACTION} packets into gun reloads, mode/ammo switches, direct scope
 *       stepping, and zero-delay fire start/stop signals.</li>
 *   <li>Streams compact, change-deduplicated HUD states, per-shot smooth recoil vectors, hitmarker cues, and drone
 *       pilot telemetry to connected companion clients.</li>
 * </ul>
 * Completely optional: vanilla clients without the mod continue to work unchanged.
 */
public final class CompanionService {

    /** Sends a raw payload on {@link CompanionProtocol#CHANNEL} to one player. */
    @FunctionalInterface
    public interface Transport {
        Transport NOOP = (player, payload) -> { };

        void send(Player player, byte[] payload);
    }

    private static final class Session {
        final UUID playerId;
        final int protocolVersion;
        final String modVersion;
        final String style;
        final String bundledSha1;
        final Reserve mainReserve = new Reserve();
        final Reserve offReserve = new Reserve();
        long windowStart = Long.MIN_VALUE;
        int actions;
        boolean packMatched;
        boolean fireHeldMain;
        boolean fireHeldOff;
        /** The aim button holds a guided launcher up, held down or switched on ({@code aimToggled}). */
        boolean aimHeld;
        boolean aimToggled;
        byte[] lastHud;
        byte[] lastDrone;

        Session(UUID playerId, int protocolVersion, String modVersion, String style, String bundledSha1) {
            this.playerId = playerId;
            this.protocolVersion = protocolVersion;
            this.modVersion = modVersion;
            this.style = style;
            this.bundledSha1 = bundledSha1;
        }
    }

    /** The rounds a player carries for a gun, counted now and then instead of on every tick. */
    private static final class Reserve {
        private String typeId = "";
        private String ammoId = "";
        private int magazine;
        private long countedAt;
        private int rounds;

        int of(Player p, GunType type, GunStack stack, long now, GunReloading reloading) {
            boolean stale = !type.id().equals(typeId) || !stack.ammoId().equals(ammoId) || now - countedAt >= RESERVE_TICKS
                    || stack.magazine() > magazine; // rounds were loaded
            magazine = stack.magazine();
            if (stale) {
                typeId = type.id();
                ammoId = stack.ammoId();
                countedAt = now;
                rounds = reloading.reserveRounds(p, type, stack);
            }
            return rounds;
        }
    }

    /** Ticks between two counts of the ammo a player carries. */
    private static final int RESERVE_TICKS = 10;
    /** The actions a client may send in a second; quick clicking with everything held stays well below. */
    private static final int MAX_ACTIONS = 80;

    /** Ticks between two hellos of one player. */
    private static final int HELLO_TICKS = 10;

    private final IronroostCore core;
    private volatile Transport transport = Transport.NOOP;
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();
    /** When each player's last accepted hello came; the first one is logged. */
    private final Map<UUID, Long> hellos = new ConcurrentHashMap<>();
    /** Players whose mod speaks another protocol version; they play as if they had none. */
    private final Set<UUID> incompatible = ConcurrentHashMap.newKeySet();

    public CompanionService(IronroostCore core) {
        this.core = core;
    }

    public void transport(Transport transport) {
        this.transport = transport == null ? Transport.NOOP : transport;
    }

    /** True when {@code player} has completed the companion handshake on this session. */
    public boolean connected(UUID player) {
        return player != null && sessions.containsKey(player);
    }

    public int connectedCount() {
        return sessions.size();
    }

    /** Handles an incoming plugin message from {@code player}. */
    public void onMessage(Player player, byte[] payload) {
        if (player == null || !core.running()) {
            return;
        }
        Object msg = CompanionProtocol.decodeC2S(payload);
        if (msg instanceof CompanionProtocol.Hello hello) {
            handleHello(player, hello);
        } else if (msg instanceof CompanionProtocol.Action action) {
            handleAction(player, action);
        }
    }

    private void handleHello(Player player, CompanionProtocol.Hello hello) {
        if (hello.protocolVersion() != CompanionProtocol.PROTOCOL_VERSION) {
            if (incompatible.add(player.getUniqueId())) {
                core.platform().logger().info(player.getName() + "'s companion mod speaks protocol " + hello.protocolVersion()
                        + ", this plugin " + CompanionProtocol.PROTOCOL_VERSION + ": they play as without it until both are of the same version");
                transport.send(player, CompanionProtocol.encodeIncompatible());
            }
            return;
        }
        long now = core.clock().now();
        Long last = hellos.get(player.getUniqueId());
        if (last != null && now - last < HELLO_TICKS) {
            return; // the mod asks again when it gets no answer
        }
        hellos.put(player.getUniqueId(), now);
        if (!sessions.containsKey(player.getUniqueId())) {
            letGo(player); // a zoom of the server's own would stay on top of the mod's
        }
        Session s = new Session(player.getUniqueId(), hello.protocolVersion(), hello.modVersion(),
                hello.style(), hello.bundledSha1());
        s.packMatched = core.guns().pack().companionJoined(player, hello.style(), hello.bundledSha1());
        sessions.put(player.getUniqueId(), s);
        if (last == null) {
            core.platform().logger().info(player.getName() + " joined with the companion mod (protocol "
                    + s.protocolVersion + ", its pack " + (s.packMatched ? "is used" : "doesn't cover this server's") + ")");
        }
        sendConfig(player, s);
        syncPlayer(player, s, now, true);
    }

    /** The mod was switched off in its settings: everything it took over is the server's again. */
    private void handleGoodbye(Player player) {
        letGo(player);
        sessions.remove(player.getUniqueId());
        core.guns().pack().companionJoined(player, "", "");
    }

    /** Ends the zoom, a missile lock and automatic fire, so that neither side keeps half of them. */
    private void letGo(Player player) {
        Session s = sessions.get(player.getUniqueId());
        if (s != null) {
            s.aimHeld = false;
        }
        core.guns().locks().letGo(player);
        core.guns().scoping().companionScope(player, 0);
        GunHolder main = core.guns().holderIfAny(player.getUniqueId());
        if (main == null) {
            return;
        }
        for (GunHolder h : main.hands()) {
            h.setLastShootPress(Long.MIN_VALUE);
            h.setFiring(false);
        }
    }

    private void handleAction(Player player, CompanionProtocol.Action action) {
        Session s = sessions.get(player.getUniqueId());
        if (s == null) {
            return;
        }
        GunsCore guns = core.guns();
        long now = core.clock().now();
        if (now - s.windowStart >= 20 || s.windowStart == Long.MIN_VALUE) {
            s.windowStart = now;
            s.actions = 0;
        }
        boolean letsGo = action.actionType() == CompanionProtocol.ACTION_FIRE_STOP
                || action.actionType() == CompanionProtocol.ACTION_GOODBYE
                || action.actionType() == CompanionProtocol.ACTION_SCOPE_SET && action.arg() == 0;
        if (++s.actions > MAX_ACTIONS && !letsGo) {
            return; // no player is that fast; letting go always counts, or a gun would keep firing
        }
        switch (action.actionType()) {
            case CompanionProtocol.ACTION_RELOAD -> guns.keys().companionAction(player, GunAction.RELOAD);
            case CompanionProtocol.ACTION_SWITCH_MODE -> guns.keys().companionAction(player, GunAction.SWITCH_MODE);
            case CompanionProtocol.ACTION_SWITCH_AMMO -> guns.keys().companionAction(player, GunAction.SWITCH_AMMO);
            case CompanionProtocol.ACTION_SCOPE_SET -> scope(player, s, action.arg());
            case CompanionProtocol.ACTION_FIRE_START -> {
                boolean off = action.arg() == 1;
                if (off) {
                    s.fireHeldOff = true;
                    guns.keys().input(player, GunTrigger.Key.LEFT_CLICK);
                } else if (holdsGuided(player)) {
                    guns.keys().companionAction(player, GunAction.SCOPE); // fires, once the lock is there
                    if (s.aimToggled && !guns.locks().locking(player.getUniqueId())) {
                        s.aimHeld = false; // the next press of the aim button aims again
                    }
                } else {
                    s.fireHeldMain = true;
                    guns.keys().input(player, GunTrigger.Key.RIGHT_CLICK);
                }
            }
            case CompanionProtocol.ACTION_FIRE_STOP -> {
                boolean off = action.arg() == 1;
                GunHolder main = guns.holderIfAny(player.getUniqueId());
                if (off) {
                    s.fireHeldOff = false;
                    GunHolder offHand = main == null ? null : main.offHandIfAny();
                    if (offHand != null) {
                        offHand.setLastShootPress(Long.MIN_VALUE);
                        offHand.setFiring(false);
                    }
                } else {
                    s.fireHeldMain = false;
                    if (main != null) {
                        if (!s.aimHeld) { // else it is the launch button that was let go, not the one that locks on
                            guns.locks().letGo(player);
                        }
                        main.setFiring(false);
                    }
                }
            }
            case CompanionProtocol.ACTION_GOODBYE -> handleGoodbye(player);
            case CompanionProtocol.ACTION_INTERACT -> guns.keys().usesBlockNext(player);
            default -> {
                // ignore unknown future action codes
            }
        }
    }

    private boolean holdsGuided(Player p) {
        GunType t = core.guns().hands().typeInHand(p);
        return t != null && GuidedSpec.of(t) != null;
    }

    /** The mod's aim button: a guided launcher is raised and locks on while it is held, any other gun zooms. */
    private void scope(Player p, Session s, int step) {
        boolean guided = holdsGuided(p);
        if (guided && (step > 0 || step < 0 && !s.aimHeld)) {
            s.aimHeld = true;
            s.aimToggled = step < 0;
            core.guns().keys().companionAction(p, GunAction.SHOOT);
            return;
        }
        if (s.aimHeld) {
            s.aimHeld = false;
            core.guns().locks().letGo(p);
        }
        if (!guided) {
            core.guns().scoping().companionScope(p, step);
        }
    }

    /** Called every server tick from {@link IronroostCore} (after guns and drones have ticked). */
    public void tick() {
        if (sessions.isEmpty() || !core.running()) {
            return;
        }
        long now = core.clock().now();
        for (Session s : List.copyOf(sessions.values())) {
            Player p = core.platform().player(s.playerId);
            if (p == null) {
                sessions.remove(s.playerId);
                continue;
            }
            if (s.aimHeld) {
                if (p.isDead() || !holdsGuided(p)) {
                    s.aimHeld = false;
                } else {
                    core.guns().keys().companionAction(p, GunAction.SHOOT);
                }
            }
            keepHeldFireAlive(p, s, now);
            syncPlayer(p, s, now, false);
        }
    }

    private void keepHeldFireAlive(Player p, Session s, long now) {
        if (!s.fireHeldMain && !s.fireHeldOff) {
            return;
        }
        GunHolder main = core.guns().holderIfAny(p.getUniqueId());
        if (main == null || !main.holding() || p.isDead()) {
            s.fireHeldMain = false;
            s.fireHeldOff = false;
            return;
        }
        if (s.fireHeldMain) {
            boolean auto = main.current() != null && main.current().mode() == FireMode.AUTO;
            if (auto) {
                main.setLastShootPress(now);
                if (!main.firing()) {
                    core.guns().keys().input(p, GunTrigger.Key.RIGHT_CLICK);
                }
            }
        }
        if (s.fireHeldOff) {
            GunHolder off = main.offHandIfAny();
            if (off != null && off.holding() && off.current() != null && off.current().mode() == FireMode.AUTO) {
                off.setLastShootPress(now);
                if (!off.firing()) {
                    core.guns().keys().input(p, GunTrigger.Key.LEFT_CLICK);
                }
            }
        }
    }

    /** Broadcasts updated server gun metadata after a reload. */
    public void onReload() {
        if (sessions.isEmpty()) {
            return;
        }
        for (Session s : List.copyOf(sessions.values())) {
            Player p = core.platform().player(s.playerId);
            if (p != null) {
                s.packMatched = core.guns().pack().companionJoined(p, s.style, s.bundledSha1);
                sendConfig(p, s);
                s.lastHud = null;
            }
        }
    }

    /** Sends a per-shot recoil vector to a companion client. Returns true if handled by the companion. */
    public boolean sendRecoil(Player player, float yaw, float pitchUp, float smoothing) {
        if (player == null || !connected(player.getUniqueId())) {
            return false;
        }
        transport.send(player, CompanionProtocol.encodeRecoil(new CompanionProtocol.Recoil(yaw, pitchUp, smoothing)));
        return true;
    }

    /** Sends a confirmed hit/headshot/kill marker to a companion client. */
    public void sendHitmarker(Player player, GunHitFeedback.Kind kind) {
        if (player == null || kind == null || !connected(player.getUniqueId())) {
            return;
        }
        int code = switch (kind) {
            case HIT -> CompanionProtocol.HIT_NORMAL;
            case HEADSHOT -> CompanionProtocol.HIT_HEADSHOT;
            case KILL -> CompanionProtocol.HIT_KILL;
        };
        transport.send(player, CompanionProtocol.encodeHitmarker(code));
    }

    public void playerLeft(UUID playerId) {
        if (playerId != null) {
            sessions.remove(playerId);
            incompatible.remove(playerId);
            hellos.remove(playerId);
            core.guns().pack().companionLeft(playerId);
        }
    }

    public void clear() {
        sessions.clear();
        incompatible.clear();
        hellos.clear();
    }

    // ------------------------------------------------------------------ serialization

    private void sendConfig(Player player, Session session) {
        GunsCore guns = core.guns();
        List<CompanionProtocol.GunMeta> metas = new ArrayList<>();
        for (GunType t : guns.registry().types()) {
            int flags = 0;
            if (!GunsCore.consumed(t) && !MeleeSpec.of(t).enabled() && !InjectionSpec.of(t).enabled()
                    && t.reload().magazine() > 0) {
                flags |= CompanionProtocol.FLAG_RELOADABLE;
            }
            if (DualWieldSpec.allows(t)) flags |= CompanionProtocol.FLAG_DUAL_WIELD;
            if (GuidedSpec.of(t) != null) flags |= CompanionProtocol.FLAG_GUIDED;
            if (GunsCore.consumed(t)) flags |= CompanionProtocol.FLAG_CONSUMED;
            if (t.scope().hasScope()) flags |= CompanionProtocol.FLAG_HAS_SCOPE;
            if (MeleeSpec.of(t).enabled()) flags |= CompanionProtocol.FLAG_MELEE;
            if (InjectionSpec.of(t).enabled()) flags |= CompanionProtocol.FLAG_INJECTION;

            List<FireMode> modeList = t.shoot().modes();
            byte[] modes = new byte[modeList.size()];
            for (int i = 0; i < modeList.size(); i++) {
                modes[i] = (byte) modeList.get(i).ordinal();
            }
            List<Double> zoomList = t.scope().zoom();
            float[] zooms = new float[zoomList.size()];
            for (int i = 0; i < zoomList.size(); i++) {
                zooms[i] = zoomList.get(i).floatValue();
            }
            SpreadSpec sp = t.shoot().fire().spread();
            metas.add(new CompanionProtocol.GunMeta(
                    t.id(),
                    flags,
                    t.keys().trigger(GunAction.RELOAD).ordinal(),
                    t.reload().magazine(),
                    guns.maxDurability(t),
                    modes,
                    zooms,
                    (float) sp.base(),
                    sp.multipliers().getOrDefault(GunSituation.SNEAKING, 1.0).floatValue(),
                    sp.multipliers().getOrDefault(GunSituation.ZOOMING, 1.0).floatValue(),
                    sp.multipliers().getOrDefault(GunSituation.IN_MIDAIR, 1.0).floatValue(),
                    sp.multipliers().getOrDefault(GunSituation.SPRINTING, 1.0).floatValue()
            ));
        }
        var pack = guns.pack();
        String sha1 = pack.built() == null ? "" : pack.built().sha1Hex();
        CompanionProtocol.ServerConfig cfg = new CompanionProtocol.ServerConfig(
                CompanionProtocol.PROTOCOL_VERSION,
                guns.settings().enabled(),
                guns.settings().stateModels(),
                pack.settings().theme(),
                sha1,
                session.packMatched,
                metas
        );
        transport.send(player, CompanionProtocol.encodeServerConfig(cfg));
    }

    private void syncPlayer(Player p, Session s, long now, boolean force) {
        byte[] hudBytes = CompanionProtocol.encodeHudState(buildHudState(p, s, now));
        if (force || !Arrays.equals(hudBytes, s.lastHud)) {
            s.lastHud = hudBytes;
            transport.send(p, hudBytes);
        }
        byte[] droneBytes = CompanionProtocol.encodeDroneHud(buildDroneHud(p));
        if (force || !Arrays.equals(droneBytes, s.lastDrone)) {
            s.lastDrone = droneBytes;
            transport.send(p, droneBytes);
        }
    }

    private CompanionProtocol.HudState buildHudState(Player p, Session session, long now) {
        GunsCore guns = core.guns();
        if (!guns.settings().enabled()) {
            return CompanionProtocol.HudState.EMPTY;
        }
        GunHolder main = guns.holderIfAny(p.getUniqueId());
        if (main == null || !main.holding()) {
            return CompanionProtocol.HudState.EMPTY;
        }
        GunStack stack = main.current();
        GunType type = stack == null ? null : guns.registry().get(stack.typeId());
        if (type == null) {
            return CompanionProtocol.HudState.EMPTY;
        }
        int maxMag = type.reload().magazine();
        int reserve = session.mainReserve.of(p, type, stack, now, guns.reloading());
        int maxDur = guns.maxDurability(type);
        int dur = maxDur > 0 ? Math.min(maxDur, stack.durability()) : 0;

        // working the pump or bolt after a shot is no reload
        boolean reloading = main.job() == null ? main.reloading() : main.job().kind() == ReloadJob.Kind.RELOAD;
        float reloadProgress = 0f;
        if (reloading && main.reloadEndsAt() > main.reloadStartedAt()) {
            reloadProgress = Math.clamp((float) (now - main.reloadStartedAt())
                    / (float) (main.reloadEndsAt() - main.reloadStartedAt()), 0f, 1f);
        }
        int zoomStep = main.zoomStep();
        float zoomLevel = (float) guns.scoping().wantedLevel(p, main);
        String stateModel = guns.stateOf(p, main, type);

        GunHolder off = main.offHandIfAny();
        boolean dual = off != null && off.holding() && off.current() != null;
        String offId = "";
        int offMag = 0, offMaxMag = 0, offReserve = 0;
        if (dual) {
            GunStack offStack = off.current();
            GunType offType = guns.registry().get(offStack.typeId());
            if (offType != null) {
                offId = offType.id();
                offMag = offStack.magazine();
                offMaxMag = offType.reload().magazine();
                offReserve = session.offReserve.of(p, offType, offStack, now, guns.reloading());
            } else {
                dual = false;
            }
        }
        AmmoLabel ammo = ammoLabel(guns.reloading().ammoInUse(type, stack));
        float lockProgress = guns.locks().lockProgress(p.getUniqueId(), type);

        return new CompanionProtocol.HudState(
                true,
                type.id(),
                stack.magazine(),
                maxMag,
                reserve,
                stack.mode().ordinal(),
                dur,
                maxDur,
                reloading,
                reloadProgress,
                zoomStep,
                zoomLevel,
                stateModel,
                dual,
                offId,
                offMag,
                offMaxMag,
                offReserve,
                lockProgress,
                ammo.key(),
                ammo.name()
        );
    }

    /** An ammo kind's name: the resource pack's translation key (or ""), and the text where that isn't known. */
    private record AmmoLabel(String key, String name) {
    }

    private static AmmoLabel ammoLabel(Component name) {
        Component c = name;
        while (c instanceof TextComponent t && t.content().isEmpty() && t.children().size() == 1) {
            c = t.children().getFirst(); // only colors around it
        }
        if (c instanceof TranslatableComponent t && t.arguments().isEmpty() && t.children().isEmpty()) {
            return new AmmoLabel(t.key(), t.fallback() == null ? "" : t.fallback());
        }
        return new AmmoLabel("", PlainTextComponentSerializer.plainText().serialize(c));
    }

    private CompanionProtocol.DroneHud buildDroneHud(Player p) {
        DronePilots.PilotTelemetry t = core.drones().pilots().telemetry(p.getUniqueId());
        if (t == null) {
            return CompanionProtocol.DroneHud.EMPTY;
        }
        return new CompanionProtocol.DroneHud(
                true,
                (float) t.health(),
                (float) t.maxHealth(),
                t.ammo(),
                t.capacity(),
                (float) t.distance(),
                (float) t.maxDistance(),
                t.alert(),
                t.lockedTarget()
        );
    }
}
