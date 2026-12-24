package tw.sunlittown.ironroost.hooks;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.PacketEventsAPI;
import com.github.retrooper.packetevents.event.PacketListener;
import com.github.retrooper.packetevents.event.PacketListenerCommon;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.potion.PotionTypes;
import com.github.retrooper.packetevents.util.PEVersion;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityEffect;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerAbilities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerRemoveEntityEffect;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import tw.sunlittown.ironroost.gun.ZoomMath;
import tw.sunlittown.ironroost.gun.scope.ZoomDriver;
import tw.sunlittown.ironroost.gun.scope.ZoomMethod;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Zoom through PacketEvents ({@link ZoomMethod#PACKETEVENTS}, plan 6.4): the only class of Ironroost-Arsenal that names
 * PacketEvents, loaded only by {@link #create} after the PacketEvents plugin was found enabled (PacketEvents stays an
 * optional soft dependency and is never packed). Rewritten from WeaponMechanics' {@code ScopeHandler#updateZoom},
 * {@code #useNightVision}, {@code OutAbilitiesListener}, {@code OutEntityEffectListener} and
 * {@code OutRemoveEntityEffectListener} (MIT, see NOTICE).
 * <p>
 * The view is narrowed by a made-up walk speed in the player-abilities packet ({@link ZoomMath#packetWalkSpeed});
 * the player keeps their speed and the zoom can go to 10x. Every abilities packet the server sends while zoomed gets
 * the made-up walk speed too, so the zoom stays when the server updates the abilities (game mode, flying …). Night
 * vision is a made-up effect packet; the player's own night vision effect is not touched, and packets about it are held
 * back while the scope's is shown (and shown again afterwards).
 */
public final class PacketEventsZoom implements ZoomDriver {

    /** The oldest PacketEvents this was written for (plan 6.4). */
    static final PEVersion OLDEST = new PEVersion(2, 15, 0);

    private final Map<UUID, Float> zoomed = new ConcurrentHashMap<>();
    private final Set<UUID> night = ConcurrentHashMap.newKeySet();
    private final PacketListenerCommon listener;

    private PacketEventsZoom() {
        listener = PacketEvents.getAPI().getEventManager().registerListener(new Listener(), PacketListenerPriority.NORMAL);
    }

    /**
     * The driver, or null with the reason in {@code why[0]} when PacketEvents can't be used (not loaded, too old).
     * Call only when the PacketEvents plugin is enabled.
     */
    public static ZoomDriver create(String[] why) {
        PacketEventsAPI<?> api = PacketEvents.getAPI();
        if (api == null || !api.isInitialized()) {
            why[0] = "PacketEvents is not initialised";
            return null;
        }
        PEVersion v = api.getVersion();
        if (v != null && v.isOlderThan(OLDEST)) {
            why[0] = "PacketEvents " + v + " is older than " + OLDEST;
            return null;
        }
        return new PacketEventsZoom();
    }

    @Override
    public ZoomMethod method() {
        return ZoomMethod.PACKETEVENTS;
    }

    @Override
    public void zoom(Player p, double level) {
        if (level >= ZoomMath.MIN_LEVEL) {
            zoomed.put(p.getUniqueId(), ZoomMath.packetWalkSpeed(Math.min(ZoomMath.MAX_LEVEL, level)));
        } else if (zoomed.remove(p.getUniqueId()) == null) {
            return;
        }
        Float fov = zoomed.get(p.getUniqueId());
        WrapperPlayServerPlayerAbilities abilities = new WrapperPlayServerPlayerAbilities(p.isInvulnerable(), p.isFlying(),
                p.getAllowFlight(), p.getGameMode() == GameMode.CREATIVE, p.getFlySpeed() / 2,
                fov != null ? fov : p.getWalkSpeed() / 2); // Bukkit's speeds are twice the packet's
        PacketEvents.getAPI().getPlayerManager().sendPacketSilently(p, abilities);
    }

    @Override
    public void nightVision(Player p, boolean on) {
        UUID id = p.getUniqueId();
        var players = PacketEvents.getAPI().getPlayerManager();
        if (on) {
            if (!night.add(id)) {
                return;
            }
            WrapperPlayServerEntityEffect effect = new WrapperPlayServerEntityEffect(p.getEntityId(),
                    PotionTypes.NIGHT_VISION, 0, -1, (byte) 0);
            effect.setVisible(false);
            effect.setShowIcon(false);
            players.sendPacketSilently(p, effect);
        } else if (night.remove(id)) {
            players.sendPacketSilently(p, new WrapperPlayServerRemoveEntityEffect(p.getEntityId(), PotionTypes.NIGHT_VISION));
            PotionEffect own = p.getPotionEffect(PotionEffectType.NIGHT_VISION);
            if (own != null) { // the player's own night vision: show it again
                WrapperPlayServerEntityEffect effect = new WrapperPlayServerEntityEffect(p.getEntityId(),
                        PotionTypes.NIGHT_VISION, own.getAmplifier(), own.getDuration(), (byte) 0);
                effect.setVisible(own.hasParticles());
                effect.setShowIcon(own.hasIcon());
                effect.setAmbient(own.isAmbient());
                players.sendPacketSilently(p, effect);
            }
        }
    }

    @Override
    public void close() {
        zoomed.clear();
        night.clear();
        try {
            PacketEvents.getAPI().getEventManager().unregisterListener(listener);
        } catch (RuntimeException | LinkageError e) {
            // PacketEvents is shutting down; its listeners go with it
        }
    }

    /** Keeps the zoom and the made-up night vision in the packets the server sends (netty threads). */
    private final class Listener implements PacketListener {
        @Override
        public void onPacketSend(PacketSendEvent event) {
            var type = event.getPacketType();
            if (type != PacketType.Play.Server.PLAYER_ABILITIES && type != PacketType.Play.Server.ENTITY_EFFECT
                    && type != PacketType.Play.Server.REMOVE_ENTITY_EFFECT) {
                return;
            }
            Object user = event.getPlayer();
            if (!(user instanceof Player p)) {
                return;
            }
            UUID id = p.getUniqueId();
            if (type == PacketType.Play.Server.PLAYER_ABILITIES) {
                Float fov = zoomed.get(id);
                if (fov != null) {
                    WrapperPlayServerPlayerAbilities w = new WrapperPlayServerPlayerAbilities(event);
                    w.setFOVModifier(fov);
                    w.write();
                    event.markForReEncode(true); // the change must be sent even where re-encoding is off by default
                }
            } else if (night.contains(id)) {
                if (type == PacketType.Play.Server.ENTITY_EFFECT) {
                    WrapperPlayServerEntityEffect w = new WrapperPlayServerEntityEffect(event);
                    if (w.getEntityId() == p.getEntityId() && w.getPotionType() == PotionTypes.NIGHT_VISION) {
                        event.setCancelled(true);
                    }
                } else {
                    WrapperPlayServerRemoveEntityEffect w = new WrapperPlayServerRemoveEntityEffect(event);
                    if (w.getEntityId() == p.getEntityId() && w.getPotionType() == PotionTypes.NIGHT_VISION) {
                        event.setCancelled(true);
                    }
                }
            }
        }
    }
}
