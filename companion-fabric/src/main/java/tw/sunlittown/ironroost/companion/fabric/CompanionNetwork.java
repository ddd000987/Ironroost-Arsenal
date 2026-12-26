package tw.sunlittown.ironroost.companion.fabric;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tw.sunlittown.ironroost.companion.CompanionProtocol;

/**
 * Registers the {@code ironroost:companion} custom payload channel, sends the handshake once the server listens, and dispatches
 * server updates into {@link CompanionState}.
 */
public final class CompanionNetwork {

    private static final Logger LOGGER = LoggerFactory.getLogger("Ironroost Companion");
    /** Ticks between two handshakes while the server hasn't answered, and how many are sent. */
    private static final int RETRY_TICKS = 40, MAX_HELLOS = 5;
    /** Ticks after joining before a server without the channel counts as one without companion support. */
    private static final int NO_CHANNEL_TICKS = 200;
    /** How often the selected resource packs are compared with what the server was told. */
    private static final int STYLE_CHECK_TICKS = 20;

    private static int ticksInPlay;
    private static int hellos;
    private static int nextHello;
    private static boolean reported;
    private static boolean incompatible;
    private static String toldStyle = "";

    private CompanionNetwork() {
    }

    public static void init() {
        PayloadTypeRegistry.clientboundPlay().register(CompanionPayload.TYPE, CompanionPayload.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(CompanionPayload.TYPE, CompanionPayload.CODEC);

        ClientPlayNetworking.registerGlobalReceiver(CompanionPayload.TYPE, (payload, context) -> {
            Object msg = CompanionProtocol.decodeS2C(payload.data());
            if (msg == null) {
                return;
            }
            context.client().execute(() -> handleMessage(msg));
        });

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            CompanionState.get().reset();
            GunControls.forget();
            ticksInPlay = 0;
            hellos = 0;
            nextHello = 0;
            reported = false;
            incompatible = false;
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> CompanionState.get().reset());
    }

    /**
     * Every client tick: shakes hands as soon as the server has said that it listens. That can't be done in the join
     * event: a server names its channels only after the login packet, and it drops answers to a client that hasn't named
     * its own yet, which Fabric does right after that event.
     */
    public static void tick(Minecraft client) {
        if (client.player == null || client.getConnection() == null || incompatible) {
            return;
        }
        ticksInPlay++;
        if (!CompanionConfig.get().modEnabled) {
            return;
        }
        if (!ClientPlayNetworking.canSend(CompanionPayload.TYPE)) {
            if (ticksInPlay == NO_CHANNEL_TICKS) {
                LOGGER.info("This server has no Ironroost companion support; only the basic controls and HUD work");
            }
            return;
        }
        if (CompanionState.get().connected()) {
            if (ticksInPlay % STYLE_CHECK_TICKS == 0 && !detectActiveStyle(client).equals(toldStyle)) {
                sendHello(client); // the player switched one of the bundled packs on or off
            }
            return;
        }
        if (ticksInPlay < nextHello) {
            return;
        }
        if (hellos < MAX_HELLOS) {
            hellos++;
            nextHello = ticksInPlay + RETRY_TICKS;
            sendHello(client);
        } else if (!reported) {
            reported = true;
            LOGGER.warn("The server didn't answer {} companion handshakes; only the basic controls and HUD work", MAX_HELLOS);
        }
    }

    /**
     * Switches everything the mod does on or off, without joining again. Off, the server is told as well: it then takes
     * the zoom, the recoil and the held keys back, as for a player without the mod.
     */
    public static void setModEnabled(Minecraft client, boolean on) {
        CompanionConfig cfg = CompanionConfig.get();
        if (cfg.modEnabled == on) {
            return;
        }
        if (!on) {
            GunControls.releaseAll();
            if (client.getConnection() != null && hellos > 0 && ClientPlayNetworking.canSend(CompanionPayload.TYPE)) {
                ClientPlayNetworking.send(new CompanionPayload(CompanionProtocol.encodeAction(
                        new CompanionProtocol.Action(CompanionProtocol.ACTION_GOODBYE, 0))));
            }
            CompanionState.get().reset();
        }
        cfg.modEnabled = on;
        cfg.save();
        hellos = 0;
        nextHello = 0;
        reported = false;
        incompatible = false;
        if (client.player != null) {
            client.gui.hud.getChat().addClientSystemMessage(Component.translatable(
                    on ? "message.ironroost_companion.mod_on" : "message.ironroost_companion.mod_off"));
        }
    }

    private static void sendHello(Minecraft client) {
        String style = detectActiveStyle(client);
        toldStyle = style;
        String sha1 = IronroostCompanionClient.packHash(style);
        String modVersion = FabricLoader.getInstance()
                .getModContainer(IronroostCompanionClient.MOD_ID)
                .map(c -> c.getMetadata().getVersion().getFriendlyString())
                .orElse("0.11.0");
        ClientPlayNetworking.send(new CompanionPayload(CompanionProtocol.encodeHello(
                new CompanionProtocol.Hello(CompanionProtocol.PROTOCOL_VERSION, modVersion, style, sha1))));
    }

    public static void sendAction(int actionType, int arg) {
        if (CompanionState.get().connected() && ClientPlayNetworking.canSend(CompanionPayload.TYPE)) {
            ClientPlayNetworking.send(new CompanionPayload(CompanionProtocol.encodeAction(
                    new CompanionProtocol.Action(actionType, arg))));
        }
    }

    private static void handleMessage(Object msg) {
        if (!CompanionConfig.get().modEnabled) {
            return; // still on its way when the mod was switched off
        }
        CompanionState state = CompanionState.get();
        if (msg instanceof CompanionProtocol.Incompatible other) {
            onIncompatible(other.serverVersion());
        } else if (msg instanceof CompanionProtocol.ServerConfig cfg) {
            if (!state.connected()) {
                LOGGER.info("Connected to Ironroost-Arsenal (protocol {}, {} guns, bundled pack {})", cfg.protocolVersion(),
                        cfg.guns().size(), cfg.packMatched() ? "in use" : "not covering the server's");
            }
            state.onServerConfig(cfg);
        } else if (msg instanceof CompanionProtocol.HudState hud) {
            state.onHudState(hud);
        } else if (msg instanceof CompanionProtocol.Recoil recoil) {
            state.onRecoil(recoil);
        } else if (msg instanceof Integer hitKind) {
            state.onHitmarker(hitKind);
        } else if (msg instanceof CompanionProtocol.DroneHud drone) {
            state.onDroneHud(drone);
        }
    }

    /** The server and this mod don't understand each other: the player is told which one is behind, once. */
    private static void onIncompatible(int serverVersion) {
        if (incompatible) {
            return;
        }
        incompatible = true;
        CompanionState.get().reset();
        LOGGER.warn("The server speaks companion protocol {}, this mod {}; only the basic controls and HUD work",
                serverVersion, CompanionProtocol.PROTOCOL_VERSION);
        Minecraft.getInstance().gui.hud.getChat().addClientSystemMessage(Component.translatable(
                serverVersion > CompanionProtocol.PROTOCOL_VERSION ? "message.ironroost_companion.mod_outdated"
                        : "message.ironroost_companion.server_outdated"));
    }

    /** The bundled pack in use ({@code modern} or {@code vanilla}; the upper one if both are), or "" for neither. */
    private static String detectActiveStyle(Minecraft client) {
        String style = "";
        for (String id : client.getResourcePackRepository().getSelectedIds()) { // lowest first
            if (id.contains("ironroost_vanilla")) {
                style = "vanilla";
            } else if (id.contains("ironroost_modern")) {
                style = "modern";
            }
        }
        return style;
    }
}
