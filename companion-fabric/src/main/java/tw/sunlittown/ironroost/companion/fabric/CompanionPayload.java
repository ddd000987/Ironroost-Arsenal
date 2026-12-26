package tw.sunlittown.ironroost.companion.fabric;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import tw.sunlittown.ironroost.companion.CompanionProtocol;

/**
 * The bytes of one {@link CompanionProtocol} packet as Minecraft sends them, compatible with Paper's
 * {@code Player#sendPluginMessage}.
 */
public record CompanionPayload(byte[] data) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<CompanionPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.parse(CompanionProtocol.CHANNEL));

    public static final StreamCodec<RegistryFriendlyByteBuf, CompanionPayload> CODEC = StreamCodec.of(
            (buf, payload) -> buf.writeBytes(payload.data()),
            buf -> {
                byte[] bytes = new byte[buf.readableBytes()];
                buf.readBytes(bytes);
                return new CompanionPayload(bytes);
            });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
