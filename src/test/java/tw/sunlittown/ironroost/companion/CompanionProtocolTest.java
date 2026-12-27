package tw.sunlittown.ironroost.companion;

import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.ironroost.gun.GunHitFeedback;
import tw.sunlittown.ironroost.gun.pack.PackBundleExporter;
import tw.sunlittown.ironroost.gun.pack.PackState;
import tw.sunlittown.turrets.testkit.FakePlatform;
import tw.sunlittown.turrets.testkit.Mocks;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.random.RandomGenerator;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the Fabric companion wire protocol, resource-pack handshake skip, and asset exporter. */
class CompanionProtocolTest {

    @Test
    void roundTripsAllPacketsAndRejectsMalformedPayloads() {
        var hello = new CompanionProtocol.Hello(1, "0.11.0", "modern", "0123456789abcdef");
        assertEquals(hello, CompanionProtocol.decodeC2S(CompanionProtocol.encodeHello(hello)));

        var action = new CompanionProtocol.Action(CompanionProtocol.ACTION_SCOPE_SET, 2);
        assertEquals(action, CompanionProtocol.decodeC2S(CompanionProtocol.encodeAction(action)));

        assertNull(CompanionProtocol.decodeC2S(null));
        assertNull(CompanionProtocol.decodeC2S(new byte[0]));
        assertNull(CompanionProtocol.decodeC2S(new byte[] {99, 1, 2}));
        assertNull(CompanionProtocol.decodeC2S(new byte[] {CompanionProtocol.C2S_HELLO}));

        var gun = new CompanionProtocol.GunMeta("rifle",
                CompanionProtocol.FLAG_RELOADABLE | CompanionProtocol.FLAG_HAS_SCOPE,
                3, 30, 3000, new byte[] {2, 0}, new float[] {1.5f}, 3.9f, 0.5f, 0.5f, 1.5f, 1.5f);
        var cfg = new CompanionProtocol.ServerConfig(1, true, false, "modern", "abc", true, List.of(gun));
        var decodedCfg = (CompanionProtocol.ServerConfig) CompanionProtocol.decodeS2C(CompanionProtocol.encodeServerConfig(cfg));
        assertNotNull(decodedCfg);
        assertEquals("modern", decodedCfg.serverStyle());
        assertTrue(decodedCfg.packMatched());
        assertEquals(1, decodedCfg.guns().size());
        assertEquals("rifle", decodedCfg.guns().getFirst().id());
        assertArrayEquals(new float[] {1.5f}, decodedCfg.guns().getFirst().zoomLevels());

        var hud = new CompanionProtocol.HudState(true, "rifle", 24, 30, 120, 2, 2990, 3000,
                false, 0f, 1, 1.5f, "raised", false, "", 0, 0, 0, -1f, "ironroost.ammo-items.rifle-round.name", "Standard Ammo");
        assertEquals(hud, CompanionProtocol.decodeS2C(CompanionProtocol.encodeHudState(hud)));
        assertEquals(CompanionProtocol.HudState.EMPTY,
                CompanionProtocol.decodeS2C(CompanionProtocol.encodeHudState(CompanionProtocol.HudState.EMPTY)));

        assertEquals(new CompanionProtocol.Incompatible(CompanionProtocol.PROTOCOL_VERSION),
                CompanionProtocol.decodeS2C(CompanionProtocol.encodeIncompatible()));
        assertEquals(java.util.Arrays.stream(tw.sunlittown.ironroost.gun.FireMode.values()).map(tw.sunlittown.ironroost.gun.FireMode::key).toList(),
                CompanionProtocol.FIRE_MODES);

        var recoil = new CompanionProtocol.Recoil(0.25f, 1.4f, 0.4f);
        assertEquals(recoil, CompanionProtocol.decodeS2C(CompanionProtocol.encodeRecoil(recoil)));
        assertEquals(CompanionProtocol.HIT_HEADSHOT,
                CompanionProtocol.decodeS2C(CompanionProtocol.encodeHitmarker(CompanionProtocol.HIT_HEADSHOT)));

        var drone = new CompanionProtocol.DroneHud(true, 18.5f, 20f, 50, 100, 12.3f, 128f, false, "Zombie");
        assertEquals(drone, CompanionProtocol.decodeS2C(CompanionProtocol.encodeDroneHud(drone)));
    }

    @Test
    void companionHandshakeEnablesPackSoundsAndSendsServerConfig(@TempDir Path dir) {
        FakePlatform platform = new FakePlatform(dir);
        IronroostCore core = new IronroostCore(platform, RandomGenerator.getDefault());
        List<byte[]> sent = new ArrayList<>();
        core.companion().transport((player, payload) -> sent.add(payload));
        core.start();
        try {
            Mocks.TestPlayer tp = new Mocks.TestPlayer("Alex", UUID.randomUUID());
            platform.players.put(tp.id, tp.player);
            Player p = tp.player;
            core.playerJoined(p.getUniqueId());
            core.guns().playerJoined(p);

            assertFalse(core.guns().pack().usesPackSounds(p.getUniqueId()));
            String sha1 = core.guns().pack().built().sha1Hex();

            core.companion().onMessage(p, CompanionProtocol.encodeHello(
                    new CompanionProtocol.Hello(CompanionProtocol.PROTOCOL_VERSION, "0.11.0", "modern", sha1)));

            assertTrue(core.companion().connected(p.getUniqueId()));
            assertTrue(core.guns().pack().usesPackSounds(p.getUniqueId()));
            assertEquals(PackState.LOADED, core.guns().pack().state(p.getUniqueId()));
            assertFalse(sent.isEmpty());

            Object first = CompanionProtocol.decodeS2C(sent.getFirst());
            assertInstanceOf(CompanionProtocol.ServerConfig.class, first);
            var cfg = (CompanionProtocol.ServerConfig) first;
            assertTrue(cfg.packMatched());
            assertFalse(cfg.guns().isEmpty());

            int before = sent.size();
            core.companion().sendHitmarker(p, GunHitFeedback.Kind.HEADSHOT);
            assertEquals(before + 1, sent.size());
            assertEquals(CompanionProtocol.HIT_HEADSHOT, CompanionProtocol.decodeS2C(sent.getLast()));

            core.playerLeft(p.getUniqueId());
            core.guns().playerLeft(p);
            assertFalse(core.companion().connected(p.getUniqueId()));
        } finally {
            core.stop();
        }
    }

    @Test
    void exporterProducesPacksWithExactServerSha1(@TempDir Path dir) throws Exception {
        Path serverDir = dir.resolve("server");
        Path exportDir = dir.resolve("export");
        FakePlatform platform = new FakePlatform(serverDir);
        IronroostCore core = new IronroostCore(platform, RandomGenerator.getDefault());
        core.start();
        try {
            String serverSha1 = core.guns().pack().built().sha1Hex();
            Map<String, String> hashes = PackBundleExporter.export(
                    CompanionProtocolTest.class.getClassLoader()::getResourceAsStream, exportDir);
            assertEquals(serverSha1, hashes.get("vanilla"), "exported vanilla pack must match server SHA-1 byte for byte");
            assertTrue(hashes.containsKey("modern"));
            assertTrue(Files.isRegularFile(exportDir.resolve("resourcepacks/ironroost_modern/pack.mcmeta")));
            assertTrue(Files.isRegularFile(exportDir.resolve("resourcepacks/ironroost_modern/assets/minecraft/items/iron_spear.json")));
            assertTrue(Files.isRegularFile(exportDir.resolve("resourcepacks/ironroost_vanilla/pack.mcmeta")));
            assertTrue(Files.isRegularFile(exportDir.resolve("ironroost-pack-hashes.properties")));
        } finally {
            core.stop();
        }
    }
}
