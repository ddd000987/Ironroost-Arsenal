package tw.sunlittown.ironroost.gun.pack;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.function.Supplier;

/**
 * The small web server of {@code delivery: self-host} (plan 6.6), on the JDK's built-in {@code com.sun.net.httpserver}.
 * It listens only on the configured address and port and answers only {@code GET /Ironroost-Arsenal-pack.zip} with the
 * current zip; any other path is 404 and any other method 405. It never connects anywhere itself.
 */
public final class SelfHostServer {

    /** The one path served. */
    /** The address's path; it stays the same whichever style is sent. */
    public static final String PATH = "/Ironroost-Arsenal-pack.zip";

    /** How long one request may take, sending the zip included, before its connection is closed. */
    private static final Duration LIMIT = Duration.ofMinutes(5);

    private final HttpServer server;
    private final String bind;
    private final int port;

    private SelfHostServer(HttpServer server, String bind, int port) {
        this.server = server;
        this.bind = bind;
        this.port = port;
    }

    /**
     * Starts serving {@code zip} (read on every request, so a rebuilt pack is served at once). Throws
     * {@link IOException} when the address can't be used (the port is taken, the address isn't this machine's …).
     * A Java without the {@code jdk.httpserver} module throws {@link LinkageError}; the caller handles both.
     */
    public static SelfHostServer start(String bind, int port, Supplier<byte[]> zip) throws IOException {
        return start(bind, port, zip, LIMIT);
    }

    /** As {@link #start(String, int, Supplier)} with another time limit for one request. */
    public static SelfHostServer start(String bind, int port, Supplier<byte[]> zip, Duration limit) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(bind, port), 16);
        server.createContext("/", exchange -> handle(exchange, zip));
        // a virtual thread for every request, so a connection that stalls never keeps the others waiting; interrupting
        // one that takes too long closes its connection
        server.setExecutor(task -> {
            Thread worker = Thread.ofVirtual().name("Ironroost-Arsenal resource pack").start(task);
            Thread.ofVirtual().start(() -> {
                try {
                    if (!worker.join(limit)) {
                        worker.interrupt();
                    }
                } catch (InterruptedException ignored) {
                    // nobody interrupts this watcher
                }
            });
        });
        server.start();
        return new SelfHostServer(server, bind, port);
    }

    static void handle(HttpExchange exchange, Supplier<byte[]> zip) throws IOException {
        try (exchange) {
            if (!"GET".equals(exchange.getRequestMethod())) {
                exchange.getResponseHeaders().set("Allow", "GET");
                exchange.sendResponseHeaders(405, -1);
                return;
            }
            if (!PATH.equals(exchange.getRequestURI().getPath())) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            byte[] bytes = zip.get();
            if (bytes == null) {
                exchange.sendResponseHeaders(503, -1);
                return;
            }
            exchange.getResponseHeaders().set("Content-Type", "application/zip");
            exchange.getResponseHeaders().set("Cache-Control", "no-cache");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        }
    }

    public boolean listensOn(String bind, int port) {
        return this.bind.equals(bind) && this.port == port;
    }

    /** The port actually listened on (differs from the setting only when it was 0, in tests). */
    public int port() {
        return server.getAddress().getPort();
    }

    public void stop() {
        server.stop(0); // closes every connection, which ends the requests under way
    }
}
