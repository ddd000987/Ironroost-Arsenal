package tw.sunlittown.ironroost.gun;

import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.IronroostCore;
import tw.sunlittown.ironroost.gun.pack.Delivery;
import tw.sunlittown.ironroost.gun.pack.GunPackService;
import tw.sunlittown.ironroost.gun.pack.PackBuilder;
import tw.sunlittown.ironroost.gun.pack.PackState;
import tw.sunlittown.turrets.testkit.Mocks;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.*;

/** G04R: the three ways to deliver the pack, its fixed id, the SHA-1, the required flag and resending after a change. */
class PackDeliveryTest {

    @TempDir
    Path dir;

    private final List<IronroostCore> started = new ArrayList<>();

    static final String URL = "https://files.example.com/Ironroost-Arsenal-pack.zip";

    @AfterEach
    void stopCores() {
        Throwable failure = null;
        for (int i = started.size() - 1; i >= 0; i--) {
            try {
                started.get(i).stop();
            } catch (Throwable t) {
                if (failure == null) {
                    failure = t;
                } else {
                    failure.addSuppressed(t);
                }
            }
        }
        started.clear();
        if (failure instanceof RuntimeException e) {
            throw e;
        }
        if (failure instanceof Error e) {
            throw e;
        }
    }

    private GunWorld start(String... resourcePack) {
        return track(PackWorld.start(dir, resourcePack));
    }

    private GunWorld start(boolean opensPorts, String... resourcePack) {
        return track(PackWorld.start(dir, opensPorts, resourcePack));
    }

    private GunWorld track(GunWorld w) {
        started.add(w.core);
        return w;
    }

    private IronroostCore track(IronroostCore core) {
        started.add(core);
        return core;
    }

    @Test
    void thePackIsBuiltInThePluginFolderOnStart() throws Exception {
        GunWorld w = start("delivery: none");
        Path zip = dir.resolve("resourcepack").resolve(PackBuilder.zipName("modern"));
        assertTrue(Files.isRegularFile(zip));
        GunPackService pack = w.guns().pack();
        assertEquals(HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-1").digest(Files.readAllBytes(zip))),
                pack.built().sha1Hex());
        assertEquals(14, pack.built().models().size(), "the eight guns of G02 to G05 and six weapons of G07 are bundled, each with its model");
        w.core.stop();
        long written = Files.getLastModifiedTime(zip).toMillis();
        IronroostCore again = track(new IronroostCore(w.platform, new SplittableRandom(1)));
        again.start();
        assertEquals(pack.built().sha1Hex(), again.guns().pack().built().sha1Hex(), "a restart gives the same SHA-1: no new download");
        assertEquals(written, Files.getLastModifiedTime(zip).toMillis(), "and the file is not rewritten");
        again.stop();
    }

    @Test
    void urlDeliverySendsTheOwnersAddressAfterTheDelay() {
        GunWorld w = start("delivery: url", "url: " + URL, "send-delay-ticks: 5");
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", "play.example.com");
        w.ticks(4);
        assertEquals(List.of(), PackWorld.sent(ann), "not before the delay");
        assertEquals(PackState.NOT_SENT, w.guns().pack().state(ann.id));
        w.ticks(2);
        List<ResourcePackRequest> sent = PackWorld.sent(ann);
        assertEquals(1, sent.size());
        ResourcePackRequest r = sent.get(0);
        assertFalse(r.replace(), "added next to the server.properties pack, never replacing it");
        assertFalse(r.required(), "required: false is the default");
        assertNotNull(r.prompt());
        ResourcePackInfo info = r.packs().get(0);
        assertEquals(GunPackService.PACK_ID, info.id());
        assertEquals(URI.create(URL), info.uri());
        assertEquals(w.guns().pack().built().sha1Hex(), info.hash());
        assertEquals(PackState.SENT, w.guns().pack().state(ann.id));
        w.ticks(40);
        assertEquals(1, PackWorld.sent(ann).size(), "sent once");
    }

    @Test
    void requiredIsPassedToTheClient() {
        GunWorld w = start("delivery: url", "url: " + URL, "required: true", "send-delay-ticks: 0");
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        w.tick();
        assertTrue(PackWorld.sent(ann).get(0).required());
    }

    @Test
    void urlDeliveryWithoutAnAddressSendsNothingAndSaysSo() {
        GunWorld w = start("delivery: url", "url: \"\"", "send-delay-ticks: 0");
        assertTrue(w.core.turrets().problems().stream().anyMatch(p -> p.contains("guns.resource-pack.url")),
                w.core.turrets().problems().toString());
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        w.ticks(3);
        assertEquals(List.of(), PackWorld.sent(ann));
    }

    @Test
    void noneDeliverySendsNothing() {
        GunWorld w = start("delivery: none", "send-delay-ticks: 0");
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", "play.example.com");
        w.ticks(3);
        assertEquals(List.of(), PackWorld.sent(ann));
        assertFalse(w.guns().pack().usesPackSounds(ann.id), "assume-loaded is off by default");
        assertNotNull(w.guns().pack().built(), "the zip is still built for the owner to merge");
    }

    @Test
    void theShippedDefaultSendsNothingAndOpensNoPort() throws Exception {
        assertEquals(Delivery.NONE, tw.sunlittown.ironroost.gun.pack.PackSettings.defaults().delivery(),
                "a public plugin must not open a port on a stranger's server by itself (plan 6.6, 14)");
        assertFalse(tw.sunlittown.ironroost.gun.pack.PackSettings.defaults().assumeLoaded());
        assertEquals(tw.sunlittown.ironroost.gun.pack.PackSettings.SoundMode.BOTH,
                tw.sunlittown.ironroost.gun.pack.PackSettings.defaults().sounds());
        org.bukkit.configuration.file.YamlConfiguration shipped = new org.bukkit.configuration.file.YamlConfiguration();
        try (var in = getClass().getClassLoader().getResourceAsStream("config.yml")) {
            shipped.loadFromString(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
        }
        assertEquals("none", shipped.getString("guns.resource-pack.delivery"), "config.yml ships delivery: none");
        assertEquals("both", shipped.getString("guns.resource-pack.sounds"), "config.yml ships sounds: both");
        assertFalse(shipped.getBoolean("guns.resource-pack.assume-loaded", true), "config.yml ships assume-loaded: false");
        // a real server (ports allowed) with only the shipped settings
        GunWorld w = start(true, "send-delay-ticks: 0");
        try {
            assertEquals(Delivery.NONE, w.guns().pack().settings().delivery());
            assertFalse(w.guns().pack().settings().assumeLoaded());
            assertEquals(tw.sunlittown.ironroost.gun.pack.PackSettings.SoundMode.BOTH, w.guns().pack().settings().sounds());
            assertTrue(w.guns().pack().bothSounds());
            assertEquals(-1, w.guns().pack().servingPort(), "no web server");
            assertNull(w.guns().pack().report().serverProblem());
            Mocks.TestPlayer ann = PackWorld.join(w, "Ann", "play.example.com");
            w.ticks(3);
            assertEquals(List.of(), PackWorld.sent(ann));
            assertFalse(w.guns().pack().usesPackSounds(ann.id));
            assertFalse(w.guns().pack().anyPackSounds());
            assertNotNull(w.guns().pack().built(), "the zip is still built, for the owner to merge or host");
        } finally {
            w.core.stop();
        }
    }

    @Test
    void selfHostUsesTheAddressThePlayerJoinedWith() throws Exception {
        try (var socket = new java.net.ServerSocket(0)) {
            int port = socket.getLocalPort();
            socket.close(); // free: the pack's web server takes it
            GunWorld w = start(true, "delivery: self-host", "self-host:", "  bind: 127.0.0.1", "  port: " + port, "send-delay-ticks: 0");
            try {
                assertEquals(Delivery.SELF_HOST, w.guns().pack().settings().delivery());
                assertEquals(port, w.guns().pack().servingPort());
                Mocks.TestPlayer ann = PackWorld.join(w, "Ann", "play.example.com");
                w.tick();
                ResourcePackInfo info = PackWorld.sent(ann).get(0).packs().get(0);
                String sha = w.guns().pack().built().sha1Hex();
                assertEquals(URI.create("http://play.example.com:" + port + "/Ironroost-Arsenal-pack.zip?v=" + sha.substring(0, 12)), info.uri());
                assertEquals(sha, info.hash());
            } finally {
                w.core.stop();
            }
            assertEquals(-1, w.guns().pack().servingPort(), "the web server stops with the plugin");
        }
    }

    @Test
    void aPublicAddressWinsOverTheJoinedAddress() {
        GunWorld w = start(true, "delivery: self-host", "self-host:", "  bind: 127.0.0.1", "  port: " + freePort(),
                "  public-address: http://packs.example.com:9000/", "send-delay-ticks: 0");
        try {
            Mocks.TestPlayer ann = PackWorld.join(w, "Ann", "play.example.com");
            w.tick();
            assertTrue(PackWorld.sent(ann).get(0).packs().get(0).uri().toString()
                    .startsWith("http://packs.example.com:9000/Ironroost-Arsenal-pack.zip?v="));
        } finally {
            w.core.stop();
        }
    }

    @Test
    void anIpv6JoinAddressGetsBrackets() {
        GunWorld w = start(true, "delivery: self-host", "self-host:", "  bind: 127.0.0.1", "  port: " + freePort(), "send-delay-ticks: 0");
        try {
            Mocks.TestPlayer ann = PackWorld.join(w, "Ann", "2001:db8::1");
            w.tick();
            assertTrue(PackWorld.sent(ann).get(0).packs().get(0).uri().toString().startsWith("http://[2001:db8::1]:"));
        } finally {
            w.core.stop();
        }
    }

    @Test
    void aJoinAddressWithAModMarkerOrJunkIsCleanedOrRefused() {
        GunWorld w = start(true, "delivery: self-host", "self-host:", "  bind: 127.0.0.1", "  port: " + freePort(), "send-delay-ticks: 0");
        try {
            Mocks.TestPlayer ann = PackWorld.join(w, "Ann", "play.example.com\0FML3\0");
            Mocks.TestPlayer bob = PackWorld.join(w, "Bob", "evil.example/steal?x=");
            w.tick();
            assertTrue(PackWorld.sent(ann).get(0).packs().get(0).uri().toString().startsWith("http://play.example.com:"),
                    PackWorld.sent(ann).toString());
            assertEquals(List.of(), PackWorld.sent(bob), "a join address that isn't a host name gives no download address");
            assertTrue(w.platform.warnings.stream().anyMatch(m -> m.contains("public-address")), w.platform.warnings.toString());
        } finally {
            w.core.stop();
        }
    }

    @Test
    void withoutAnyAddressNothingIsSentAndTheOwnerIsTold() {
        GunWorld w = start(true, "delivery: self-host", "self-host:", "  bind: 127.0.0.1", "  port: " + freePort(), "send-delay-ticks: 0");
        try {
            Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
            w.tick();
            assertEquals(List.of(), PackWorld.sent(ann));
            assertTrue(w.platform.warnings.stream().anyMatch(m -> m.contains("public-address")), w.platform.warnings.toString());
        } finally {
            w.core.stop();
        }
    }

    @Test
    void rebuildingAfterAChangeSendsTheNewPackToThoseWhoHadIt() throws Exception {
        GunWorld w = start("delivery: url", "url: " + URL, "send-delay-ticks: 0");
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        Mocks.TestPlayer bob = PackWorld.join(w, "Bob", null);
        w.tick();
        w.guns().pack().statusChanged(ann.player, GunPackService.PACK_ID,
                org.bukkit.event.player.PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED);
        w.guns().pack().statusChanged(bob.player, GunPackService.PACK_ID,
                org.bukkit.event.player.PlayerResourcePackStatusEvent.Status.DECLINED);
        String before = w.guns().pack().built().sha1Hex();

        var same = w.guns().pack().rebuild();
        assertFalse(same.changed());
        assertEquals(1, PackWorld.sent(ann).size(), "nothing new: nothing sent");

        Path tex = dir.resolve("resourcepack/overrides/assets/ironroost/textures/item/gun/rifle.png");
        Files.createDirectories(tex.getParent());
        Files.write(tex, new byte[] {9, 9, 9});
        var r = w.guns().pack().rebuild();
        assertTrue(r.changed());
        assertEquals(1, r.resent());
        assertNotEquals(before, w.guns().pack().built().sha1Hex());
        List<ResourcePackRequest> annGot = PackWorld.sent(ann);
        assertEquals(2, annGot.size(), "the player who loaded it gets the new one");
        assertEquals(GunPackService.PACK_ID, annGot.get(1).packs().get(0).id(), "same id: the client replaces its copy");
        assertEquals(w.guns().pack().built().sha1Hex(), annGot.get(1).packs().get(0).hash());
        assertEquals(1, PackWorld.sent(bob).size(), "who declined isn't asked again");
    }

    @Test
    void aReloadThatChangesThePackResendsItToo() throws Exception {
        GunWorld w = start("delivery: url", "url: " + URL, "send-delay-ticks: 0");
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        w.tick();
        w.guns().pack().statusChanged(ann.player, GunPackService.PACK_ID,
                org.bukkit.event.player.PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED);
        assertEquals(List.of(), w.core.turrets().reload().stream().filter(p -> p.contains("refused")).toList());
        assertEquals(1, PackWorld.sent(ann).size(), "a reload with the same files sends nothing");
        String text = Files.readString(dir.resolve("config.yml")).replace("pack-format: 104", "pack-format: 99");
        Files.writeString(dir.resolve("config.yml"), text);
        w.core.turrets().reload();
        assertEquals(2, PackWorld.sent(ann).size());
    }

    @Test
    void aReloadSendsAgainToThoseWhoseDownloadFailedButNotToThoseWhoDeclined() {
        GunWorld w = start("delivery: url", "url: " + URL, "send-delay-ticks: 0");
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        Mocks.TestPlayer bob = PackWorld.join(w, "Bob", null);
        Mocks.TestPlayer cat = PackWorld.join(w, "Cat", null);
        w.tick();
        w.guns().pack().statusChanged(ann.player, GunPackService.PACK_ID,
                org.bukkit.event.player.PlayerResourcePackStatusEvent.Status.FAILED_DOWNLOAD);
        w.guns().pack().statusChanged(bob.player, GunPackService.PACK_ID,
                org.bukkit.event.player.PlayerResourcePackStatusEvent.Status.DECLINED);
        w.guns().pack().statusChanged(cat.player, GunPackService.PACK_ID,
                org.bukkit.event.player.PlayerResourcePackStatusEvent.Status.DISCARDED);
        w.core.turrets().reload();
        assertEquals(2, PackWorld.sent(ann).size());
        assertEquals(1, PackWorld.sent(bob).size(), "who declined isn't asked again");
        assertEquals(2, PackWorld.sent(cat).size());
    }

    @Test
    void gunsSwitchedOffSendNothing() {
        GunWorld w = start("delivery: url", "url: " + URL, "send-delay-ticks: 0");
        try {
            String text = Files.readString(dir.resolve("config.yml"));
            text = text.contains("\n  enabled: true") ? text.replaceFirst("\n  enabled: true", "\n  enabled: false")
                    : text.replaceFirst("(?m)^guns:\\n", "guns:\n  enabled: false\n");
            Files.writeString(dir.resolve("config.yml"), text);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        w.core.turrets().reload();
        assertFalse(w.guns().settings().enabled());
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        w.ticks(3);
        assertEquals(List.of(), PackWorld.sent(ann));
    }

    @Test
    void theStatusCommandShowsTheSha1TheWayAndEachPlayer() {
        GunWorld w = start("delivery: url", "url: " + URL, "send-delay-ticks: 0");
        Mocks.TestPlayer admin = Mocks.admin(w.platform, "Ada").with(GunCommand.PERM_PACK);
        w.guns().playerJoined(admin.player);
        w.tick();
        GunCommand cmd = new GunCommand(w.guns());
        cmd.onCommand(admin.player, null, "ars gun", new String[] {"pack", "status"});
        String all = String.join("\n", admin.messages);
        assertTrue(all.contains(w.guns().pack().built().sha1Hex()), all);
        assertTrue(all.contains(URL), all);
        assertTrue(all.contains("Ada"), all);
        Mocks.TestPlayer ann = PackWorld.join(w, "Ann", null);
        ann.messages.clear();
        cmd.onCommand(ann.player, null, "ars gun", new String[] {"pack", "status"});
        assertFalse(String.join("\n", ann.messages).contains(w.guns().pack().built().sha1Hex()), "needs ironroost.arsenal.gun.command.pack");
        assertEquals(List.of("status", "rebuild"), cmd.onTabComplete(admin.player, new String[] {"pack", ""}));
        assertFalse(cmd.onTabComplete(ann.player, new String[] {""}).contains("pack"));
    }

    static int freePort() {
        try (var socket = new java.net.ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
