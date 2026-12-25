package tw.sunlittown.ironroost.gun;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.gun.pack.SelfHostServer;
import tw.sunlittown.turrets.testkit.Mocks;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The built-in web server serves the zip and nothing else, answers only GET, and steps aside when its port is taken. */
class SelfHostTest {

    @TempDir
    Path dir;

    record Answer(int code, byte[] body) {
    }

    static Answer request(int port, String method, String path) throws IOException {
        HttpURLConnection c = (HttpURLConnection) URI.create("http://127.0.0.1:" + port + path).toURL().openConnection(java.net.Proxy.NO_PROXY);
        c.setRequestMethod(method);
        c.setConnectTimeout(5000);
        c.setReadTimeout(5000);
        int code = c.getResponseCode();
        byte[] body;
        try (InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream()) {
            body = in == null ? new byte[0] : in.readAllBytes();
        }
        c.disconnect();
        return new Answer(code, body);
    }

    @Test
    void itServesOnlyTheZipAndOnlyToGet() throws Exception {
        byte[][] zip = {{1, 2, 3, 4}};
        SelfHostServer server = SelfHostServer.start("127.0.0.1", 0, () -> zip[0]);
        try {
            int port = server.port();
            Answer ok = request(port, "GET", "/Ironroost-Arsenal-pack.zip");
            assertEquals(200, ok.code());
            assertArrayEquals(new byte[] {1, 2, 3, 4}, ok.body());
            assertEquals(200, request(port, "GET", "/Ironroost-Arsenal-pack.zip?v=0123456789ab").code(), "the cache-busting query is ignored");
            zip[0] = new byte[] {5, 6};
            assertArrayEquals(new byte[] {5, 6}, request(port, "GET", "/Ironroost-Arsenal-pack.zip").body(), "a rebuilt pack is served at once");
            for (String path : List.of("/", "/index.html", "/Ironroost-Arsenal-pack.zip/../config.yml", "/plugins/Ironroost-Arsenal/config.yml",
                    "/ironroost-pack.zip")) {
                assertEquals(404, request(port, "GET", path).code(), path);
            }
            for (String method : List.of("POST", "PUT", "DELETE", "HEAD", "OPTIONS")) {
                assertEquals(405, request(port, method, "/Ironroost-Arsenal-pack.zip").code(), method);
            }
            zip[0] = null;
            assertEquals(503, request(port, "GET", "/Ironroost-Arsenal-pack.zip").code(), "no pack yet");
        } finally {
            server.stop();
        }
    }

    @Test
    void stalledConnectionsDoNotBlockDownloadsAndAreClosed() throws Exception {
        SelfHostServer server = SelfHostServer.start("127.0.0.1", 0, () -> new byte[] {1, 2}, java.time.Duration.ofSeconds(8));
        List<java.net.Socket> stalled = new java.util.ArrayList<>();
        try {
            for (int i = 0; i < 4; i++) {
                java.net.Socket s = new java.net.Socket(java.net.Proxy.NO_PROXY);
                s.connect(new java.net.InetSocketAddress("127.0.0.1", server.port()), 5000);
                s.getOutputStream().write("GET /".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                s.getOutputStream().flush();
                stalled.add(s);
            }
            Thread.sleep(500); // the server is now waiting for the rest of all four requests
            assertEquals(200, request(server.port(), "GET", "/Ironroost-Arsenal-pack.zip").code(), "not kept waiting");
            for (java.net.Socket s : stalled) {
                s.setSoTimeout(20_000);
                int read;
                try {
                    read = s.getInputStream().read();
                } catch (java.net.SocketException reset) {
                    read = -1;
                }
                assertEquals(-1, read, "the server closed it after the time limit");
            }
        } finally {
            for (java.net.Socket s : stalled) {
                s.close();
            }
            server.stop();
        }
    }

    @Test
    void stoppingFreesThePort() throws Exception {
        SelfHostServer server = SelfHostServer.start("127.0.0.1", 0, () -> new byte[] {1});
        int port = server.port();
        server.stop();
        try (ServerSocket again = new ServerSocket(port, 1, java.net.InetAddress.getByName("127.0.0.1"))) {
            assertEquals(port, again.getLocalPort());
        }
    }

    @Test
    void aTakenPortSwitchesSelfHostOffWithAWarningAndNothingBreaks() throws Exception {
        try (ServerSocket taken = new ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))) {
            GunWorld w = PackWorld.start(dir, true, "delivery: self-host", "self-host:", "  bind: 127.0.0.1", "  port: " + taken.getLocalPort(),
                    "send-delay-ticks: 0");
            try {
                assertEquals(-1, w.guns().pack().servingPort());
                assertFalse(w.guns().pack().sending());
                assertNotNull(w.guns().pack().report().serverProblem());
                assertTrue(w.platform.warnings.stream().anyMatch(m -> m.contains("could not listen")), w.platform.warnings.toString());
                Mocks.TestPlayer ann = PackWorld.join(w, "Ann", "play.example.com");
                w.ticks(3);
                assertEquals(List.of(), PackWorld.sent(ann), "nothing is sent while nothing serves it");
                w.hold(ann, "pistol", 0);
                assertTrue(w.guns().keys().input(ann.player, GunTrigger.Key.RIGHT_CLICK).handled(), "guns work without the pack");
            } finally {
                w.core.stop();
            }
        }
    }

    @Test
    void theServerFollowsTheSettingsOnReload() throws Exception {
        int first = PackDeliveryTest.freePort();
        GunWorld w = PackWorld.start(dir, true, "delivery: self-host", "self-host:", "  bind: 127.0.0.1", "  port: " + first, "send-delay-ticks: 0");
        try {
            assertEquals(first, w.guns().pack().servingPort());
            assertEquals(200, request(first, "GET", "/Ironroost-Arsenal-pack.zip").code());
            int second = PackDeliveryTest.freePort();
            java.nio.file.Files.writeString(dir.resolve("config.yml"),
                    java.nio.file.Files.readString(dir.resolve("config.yml")).replace("port: " + first, "port: " + second));
            w.core.turrets().reload();
            assertEquals(second, w.guns().pack().servingPort(), "moved to the new port");
            assertEquals(200, request(second, "GET", "/Ironroost-Arsenal-pack.zip").code());
            java.nio.file.Files.writeString(dir.resolve("config.yml"),
                    java.nio.file.Files.readString(dir.resolve("config.yml")).replace("delivery: self-host", "delivery: none"));
            w.core.turrets().reload();
            assertEquals(-1, w.guns().pack().servingPort(), "delivery: none serves nothing");
        } finally {
            w.core.stop();
        }
    }

    @Test
    void testsNeverOpenPortsUnlessTheyAsk() {
        GunWorld w = PackWorld.start(dir, "delivery: self-host", "send-delay-ticks: 0");
        assertEquals(-1, w.guns().pack().servingPort());
        assertEquals("this platform may not open ports", w.guns().pack().report().serverProblem());
    }
}
