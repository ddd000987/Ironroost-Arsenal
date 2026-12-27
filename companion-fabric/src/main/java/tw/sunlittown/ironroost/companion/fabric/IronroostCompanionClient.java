package tw.sunlittown.ironroost.companion.fabric;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.fabricmc.fabric.api.resource.v1.pack.PackActivationType;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * Entry point for the Ironroost-Arsenal Fabric client companion mod.
 * <p>
 * Registers the exported {@code vanilla} (enabled by default) and {@code modern} (selectable) built-in resource packs
 * so players never need to manually download or install the server resource pack, then initializes companion
 * networking, R-to-reload controls, smooth zoom/recoil, and tactical HUD elements.
 */
public final class IronroostCompanionClient implements ClientModInitializer {

    public static final String MOD_ID = "ironroost_companion";

    private static final Properties PACK_HASHES = new Properties();

    @Override
    public void onInitializeClient() {
        loadPackHashes();
        CompanionConfig.get();
        registerBuiltinPacks();
        CompanionNetwork.init();
        GunControls.init();
        CompanionHud.init();
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            CompanionNetwork.tick(client);
            GunControls.tick(client);
        });
    }

    private static void registerBuiltinPacks() {
        ModContainer mod = FabricLoader.getInstance().getModContainer(MOD_ID).orElseThrow();
        ResourceLoader.registerBuiltinPack(
                Identifier.fromNamespaceAndPath(MOD_ID, "ironroost_modern"),
                mod,
                Component.translatable("pack.ironroost_companion.modern"),
                PackActivationType.NORMAL
        );
        ResourceLoader.registerBuiltinPack(
                Identifier.fromNamespaceAndPath(MOD_ID, "ironroost_vanilla"),
                mod,
                Component.translatable("pack.ironroost_companion.vanilla"),
                PackActivationType.DEFAULT_ENABLED
        );
    }

    private static void loadPackHashes() {
        try (InputStream in = IronroostCompanionClient.class.getResourceAsStream("/ironroost-pack-hashes.properties")) {
            if (in != null) {
                PACK_HASHES.load(in);
            }
        } catch (IOException ignored) {
        }
    }

    /** Exact SHA-1 hex of the bundled resource pack for {@code style}, matching {@code GunPackService}. */
    public static String packHash(String style) {
        if (style == null) {
            return "";
        }
        return PACK_HASHES.getProperty(style, "");
    }
}
