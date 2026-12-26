package tw.sunlittown.ironroost.companion;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Binary wire protocol shared between the Ironroost-Arsenal Paper plugin and the Fabric companion mod over the
 * {@value #CHANNEL} plugin messaging channel.
 * <p>
 * The mod compiles this very file (see companion-fabric/build.gradle), so it may only use the JDK. Raise
 * {@link #PROTOCOL_VERSION} with every change of the layout: the two sides then tell each other instead of misreading.
 * <p>
 * All multi-byte values use big-endian network order ({@link DataOutputStream}/{@link DataInputStream}). Every
 * incoming payload is bounds-checked so malformed packets from untrusted clients are silently dropped.
 */
public final class CompanionProtocol {

    public static final String CHANNEL = "ironroost:companion";
    public static final int PROTOCOL_VERSION = 2;

    // Client -> Server packet IDs
    public static final int C2S_HELLO = 1;
    public static final int C2S_ACTION = 2;

    // Server -> Client packet IDs
    public static final int S2C_SERVER_CONFIG = 1;
    public static final int S2C_HUD_STATE = 2;
    public static final int S2C_RECOIL = 3;
    public static final int S2C_HITMARKER = 4;
    public static final int S2C_DRONE_HUD = 5;
    /** The only answer to a mod with another {@link #PROTOCOL_VERSION}; this packet's layout never changes. */
    public static final int S2C_INCOMPATIBLE = 6;

    // C2S_ACTION action codes
    public static final int ACTION_RELOAD = 1;
    public static final int ACTION_SWITCH_MODE = 2;
    public static final int ACTION_SWITCH_AMMO = 3;
    /** {@code arg}: {@code 0} unscope, {@code 1..N} set zoom step, {@code -1} cycle next step. */
    public static final int ACTION_SCOPE_SET = 4;
    /** {@code arg}: {@code 0} main hand, {@code 1} off hand (dual wield). */
    public static final int ACTION_FIRE_START = 5;
    /** {@code arg}: {@code 0} main hand, {@code 1} off hand. */
    public static final int ACTION_FIRE_STOP = 6;
    /** The right click that follows uses a block (a door, a chest) and doesn't shoot. */
    public static final int ACTION_INTERACT = 7;
    /** The player switched the mod off: from now on they are treated as without it, until the next hello. */
    public static final int ACTION_GOODBYE = 8;

    // Hitmarker kind codes
    public static final int HIT_NORMAL = 0;
    public static final int HIT_HEADSHOT = 1;
    public static final int HIT_KILL = 2;

    // GunMeta flags
    public static final int FLAG_RELOADABLE = 1 << 0;
    public static final int FLAG_DUAL_WIELD = 1 << 1;
    public static final int FLAG_GUIDED = 1 << 2;
    public static final int FLAG_CONSUMED = 1 << 3;
    public static final int FLAG_HAS_SCOPE = 1 << 4;
    public static final int FLAG_MELEE = 1 << 5;
    public static final int FLAG_INJECTION = 1 << 6;

    /** The fire modes' ids, by the ordinal sent in {@link HudState#mainModeOrdinal()}. */
    public static final List<String> FIRE_MODES = List.of("semi", "burst", "auto", "direct", "top");

    private static final int MAX_STRING = 128;

    private CompanionProtocol() {
    }

    // ------------------------------------------------------------------ C2S records

    public record Hello(int protocolVersion, String modVersion, String style, String bundledSha1) {
    }

    public record Action(int actionType, int arg) {
    }

    // ------------------------------------------------------------------ S2C records

    public record GunMeta(
            String id,
            int flags,
            int reloadTriggerOrdinal,
            int magazine,
            int maxDurability,
            byte[] modes,
            float[] zoomLevels,
            float spreadBase,
            float spreadSneaking,
            float spreadZooming,
            float spreadMidair,
            float spreadSprinting
    ) {
        public boolean reloadable() { return (flags & FLAG_RELOADABLE) != 0; }
        public boolean dualWield() { return (flags & FLAG_DUAL_WIELD) != 0; }
        public boolean guided() { return (flags & FLAG_GUIDED) != 0; }
        public boolean consumed() { return (flags & FLAG_CONSUMED) != 0; }
        public boolean hasScope() { return (flags & FLAG_HAS_SCOPE) != 0; }
        public boolean melee() { return (flags & FLAG_MELEE) != 0; }
        public boolean injection() { return (flags & FLAG_INJECTION) != 0; }
    }

    public record ServerConfig(
            int protocolVersion,
            boolean gunsEnabled,
            boolean stateModels,
            String serverStyle,
            String serverPackSha1,
            boolean packMatched,
            List<GunMeta> guns
    ) {
    }

    public record HudState(
            boolean holdingGun,
            String mainTypeId,
            int mainMag,
            int mainMaxMag,
            int mainReserve,
            int mainModeOrdinal,
            int mainDurability,
            int mainMaxDurability,
            boolean reloading,
            float reloadProgress,
            int zoomStep,
            float zoomLevel,
            String stateModel,
            boolean dualWield,
            String offTypeId,
            int offMag,
            int offMaxMag,
            int offReserve,
            float lockProgress,
            String ammoKey,
            String ammoName
    ) {
        public static final HudState EMPTY = new HudState(
                false, "", 0, 0, 0, 0, 0, 0, false, 0f, 0, 0f, "", false, "", 0, 0, 0, -1f, "", "");
    }

    /** The server speaks another version of this protocol. */
    public record Incompatible(int serverVersion) {
    }

    public record Recoil(float yaw, float pitchUp, float smoothing) {
    }

    public record DroneHud(
            boolean piloting,
            float health,
            float maxHealth,
            int ammo,
            int capacity,
            float distance,
            float maxDistance,
            boolean alert,
            String lockedTarget
    ) {
        public static final DroneHud EMPTY = new DroneHud(false, 0, 0, 0, 0, 0, 0, false, "");
    }

    // ------------------------------------------------------------------ C2S encode / decode

    public static byte[] encodeHello(Hello h) {
        return write(out -> {
            out.writeByte(C2S_HELLO);
            out.writeInt(h.protocolVersion());
            out.writeUTF(trim(h.modVersion()));
            out.writeUTF(trim(h.style()));
            out.writeUTF(trim(h.bundledSha1()));
        });
    }

    public static byte[] encodeAction(Action a) {
        return write(out -> {
            out.writeByte(C2S_ACTION);
            out.writeByte(a.actionType());
            out.writeInt(a.arg());
        });
    }

    /** Parses a client-to-server packet; returns {@link Hello}, {@link Action}, or null if invalid/unknown. */
    public static Object decodeC2S(byte[] payload) {
        if (payload == null || payload.length == 0 || payload.length > 4096) {
            return null;
        }
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(payload))) {
            int id = in.readUnsignedByte();
            return switch (id) {
                case C2S_HELLO -> {
                    int proto = in.readInt();
                    String modVer = safeReadUtf(in);
                    String style = safeReadUtf(in);
                    String sha1 = safeReadUtf(in);
                    yield new Hello(proto, modVer, style, sha1);
                }
                case C2S_ACTION -> {
                    int action = in.readUnsignedByte();
                    int arg = in.readInt();
                    yield new Action(action, arg);
                }
                default -> null;
            };
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ S2C encode / decode

    public static byte[] encodeServerConfig(ServerConfig cfg) {
        return write(out -> {
            out.writeByte(S2C_SERVER_CONFIG);
            out.writeInt(cfg.protocolVersion());
            out.writeBoolean(cfg.gunsEnabled());
            out.writeBoolean(cfg.stateModels());
            out.writeUTF(trim(cfg.serverStyle()));
            out.writeUTF(trim(cfg.serverPackSha1()));
            out.writeBoolean(cfg.packMatched());
            out.writeShort(Math.min(cfg.guns().size(), Short.MAX_VALUE));
            for (GunMeta g : cfg.guns()) {
                out.writeUTF(trim(g.id()));
                out.writeByte(g.flags());
                out.writeByte(g.reloadTriggerOrdinal());
                out.writeShort(Math.clamp(g.magazine(), 0, Short.MAX_VALUE));
                out.writeInt(Math.max(0, g.maxDurability()));
                out.writeByte(Math.min(g.modes().length, 16));
                for (int i = 0; i < Math.min(g.modes().length, 16); i++) {
                    out.writeByte(g.modes()[i]);
                }
                out.writeByte(Math.min(g.zoomLevels().length, 16));
                for (int i = 0; i < Math.min(g.zoomLevels().length, 16); i++) {
                    out.writeFloat(g.zoomLevels()[i]);
                }
                out.writeFloat(g.spreadBase());
                out.writeFloat(g.spreadSneaking());
                out.writeFloat(g.spreadZooming());
                out.writeFloat(g.spreadMidair());
                out.writeFloat(g.spreadSprinting());
            }
        });
    }

    public static byte[] encodeHudState(HudState s) {
        return write(out -> {
            out.writeByte(S2C_HUD_STATE);
            out.writeBoolean(s.holdingGun());
            if (!s.holdingGun()) {
                return;
            }
            out.writeUTF(trim(s.mainTypeId()));
            out.writeShort(Math.clamp(s.mainMag(), 0, Short.MAX_VALUE));
            out.writeShort(Math.clamp(s.mainMaxMag(), 0, Short.MAX_VALUE));
            out.writeInt(s.mainReserve());
            out.writeByte(s.mainModeOrdinal());
            out.writeInt(s.mainDurability());
            out.writeInt(s.mainMaxDurability());
            out.writeBoolean(s.reloading());
            out.writeFloat(s.reloadProgress());
            out.writeByte(Math.clamp(s.zoomStep(), 0, 127));
            out.writeFloat(s.zoomLevel());
            out.writeUTF(trim(s.stateModel()));
            out.writeBoolean(s.dualWield());
            if (s.dualWield()) {
                out.writeUTF(trim(s.offTypeId()));
                out.writeShort(Math.clamp(s.offMag(), 0, Short.MAX_VALUE));
                out.writeShort(Math.clamp(s.offMaxMag(), 0, Short.MAX_VALUE));
                out.writeInt(s.offReserve());
            }
            out.writeFloat(s.lockProgress());
            out.writeUTF(trim(s.ammoKey()));
            out.writeUTF(trim(s.ammoName()));
        });
    }

    public static byte[] encodeIncompatible() {
        return write(out -> {
            out.writeByte(S2C_INCOMPATIBLE);
            out.writeInt(PROTOCOL_VERSION);
        });
    }

    public static byte[] encodeRecoil(Recoil r) {
        return write(out -> {
            out.writeByte(S2C_RECOIL);
            out.writeFloat(r.yaw());
            out.writeFloat(r.pitchUp());
            out.writeFloat(r.smoothing());
        });
    }

    public static byte[] encodeHitmarker(int kind) {
        return write(out -> {
            out.writeByte(S2C_HITMARKER);
            out.writeByte(kind);
        });
    }

    public static byte[] encodeDroneHud(DroneHud d) {
        return write(out -> {
            out.writeByte(S2C_DRONE_HUD);
            out.writeBoolean(d.piloting());
            if (!d.piloting()) {
                return;
            }
            out.writeFloat(d.health());
            out.writeFloat(d.maxHealth());
            out.writeInt(d.ammo());
            out.writeInt(d.capacity());
            out.writeFloat(d.distance());
            out.writeFloat(d.maxDistance());
            out.writeBoolean(d.alert());
            out.writeUTF(trim(d.lockedTarget()));
        });
    }

    /** Decodes a server-to-client packet (the mod's side); null if invalid or unknown. */
    public static Object decodeS2C(byte[] payload) {
        if (payload == null || payload.length == 0) {
            return null;
        }
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(payload))) {
            int id = in.readUnsignedByte();
            return switch (id) {
                case S2C_SERVER_CONFIG -> {
                    int proto = in.readInt();
                    boolean gunsEnabled = in.readBoolean();
                    boolean stateModels = in.readBoolean();
                    String serverStyle = safeReadUtf(in);
                    String sha1 = safeReadUtf(in);
                    boolean matched = in.readBoolean();
                    int count = in.readUnsignedShort();
                    List<GunMeta> list = new ArrayList<>(Math.min(count, 256));
                    for (int i = 0; i < count; i++) {
                        String gid = safeReadUtf(in);
                        int flags = in.readUnsignedByte();
                        int reloadTrig = in.readUnsignedByte();
                        int mag = in.readUnsignedShort();
                        int maxDur = in.readInt();
                        int mc = in.readUnsignedByte();
                        byte[] modes = new byte[mc];
                        in.readFully(modes);
                        int zc = in.readUnsignedByte();
                        float[] zooms = new float[zc];
                        for (int z = 0; z < zc; z++) {
                            zooms[z] = in.readFloat();
                        }
                        float sb = in.readFloat(), sn = in.readFloat(), sz = in.readFloat(), sm = in.readFloat(), sp = in.readFloat();
                        list.add(new GunMeta(gid, flags, reloadTrig, mag, maxDur, modes, zooms, sb, sn, sz, sm, sp));
                    }
                    yield new ServerConfig(proto, gunsEnabled, stateModels, serverStyle, sha1, matched, List.copyOf(list));
                }
                case S2C_HUD_STATE -> {
                    if (!in.readBoolean()) {
                        yield HudState.EMPTY;
                    }
                    String typeId = safeReadUtf(in);
                    int mag = in.readUnsignedShort();
                    int maxMag = in.readUnsignedShort();
                    int reserve = in.readInt();
                    int mode = in.readUnsignedByte();
                    int dur = in.readInt();
                    int maxDur = in.readInt();
                    boolean reloading = in.readBoolean();
                    float reloadProg = in.readFloat();
                    int zoomStep = in.readUnsignedByte();
                    float zoomLevel = in.readFloat();
                    String state = safeReadUtf(in);
                    boolean dual = in.readBoolean();
                    String offId = "";
                    int offMag = 0, offMaxMag = 0, offRes = 0;
                    if (dual) {
                        offId = safeReadUtf(in);
                        offMag = in.readUnsignedShort();
                        offMaxMag = in.readUnsignedShort();
                        offRes = in.readInt();
                    }
                    float lockProg = in.readFloat();
                    yield new HudState(true, typeId, mag, maxMag, reserve, mode, dur, maxDur, reloading, reloadProg,
                            zoomStep, zoomLevel, state, dual, offId, offMag, offMaxMag, offRes, lockProg,
                            safeReadUtf(in), safeReadUtf(in));
                }
                case S2C_INCOMPATIBLE -> new Incompatible(in.readInt());
                case S2C_RECOIL -> new Recoil(in.readFloat(), in.readFloat(), in.readFloat());
                case S2C_HITMARKER -> Integer.valueOf(in.readUnsignedByte());
                case S2C_DRONE_HUD -> {
                    if (!in.readBoolean()) {
                        yield DroneHud.EMPTY;
                    }
                    yield new DroneHud(true, in.readFloat(), in.readFloat(), in.readInt(), in.readInt(),
                            in.readFloat(), in.readFloat(), in.readBoolean(), safeReadUtf(in));
                }
                default -> null;
            };
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ helpers

    @FunctionalInterface
    private interface Writer {
        void write(DataOutputStream out) throws IOException;
    }

    private static byte[] write(Writer w) {
        ByteArrayOutputStream buf = new ByteArrayOutputStream(128);
        try (DataOutputStream out = new DataOutputStream(buf)) {
            w.write(out);
            out.flush();
            return buf.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String trim(String s) {
        if (s == null) {
            return "";
        }
        return s.length() > MAX_STRING ? s.substring(0, MAX_STRING) : s;
    }

    private static String safeReadUtf(DataInputStream in) throws IOException {
        String s = in.readUTF();
        return s.length() > MAX_STRING ? s.substring(0, MAX_STRING) : s;
    }
}
