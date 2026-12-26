package tw.sunlittown.ironroost.shop;

import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.upgrade.Receipt;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * The trade log (config.yml {@code log:}, off by default): one line for each thing players buy, upgrade or pay to
 * repair, and for each thing an admin command hands out, in {@code logs/YYYY-MM-DD.log}. The columns, tab-separated:
 * time, BUY or GIVE, who did it, who got it (GIVE), kind, item, amount, level, price paid (BUY), store; {@code -} where
 * there is none. Lines are written in order by a thread of their own. Callers log only what really happened. Main
 * thread only.
 */
public final class TradeLog {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final Platform platform;
    private boolean purchases;
    private boolean gives;
    private ExecutorService writer;
    private boolean closed;
    private volatile boolean warned;

    public TradeLog(Platform platform) {
        this.platform = platform;
    }

    /** Reads config.yml's {@code log:} (after every start or accepted reload). */
    public void load(ConfigurationSection config) {
        purchases = config.getBoolean("log.purchases", false);
        gives = config.getBoolean("log.gives", false);
    }

    /**
     * A player bought, upgraded or paid to repair something. {@code level} 0 = it has none; {@code store} null = not
     * in a store.
     */
    public void bought(Player buyer, String kind, String item, long amount, int level, Receipt paid, String store) {
        if (purchases) {
            add("BUY", who(buyer.getName(), buyer.getUniqueId()), "-", kind, item, amount, level, price(paid), store);
        }
    }

    /** An admin command of {@code by} handed something to a player. {@code level} 0 = it has none. */
    public void gave(CommandSender by, UUID to, String toName, String kind, String item, long amount, int level) {
        if (gives) {
            String admin = by instanceof Player p ? who(p.getName(), p.getUniqueId()) : "CONSOLE";
            add("GIVE", admin, who(toName, to), kind, item, amount, level, "-", null);
        }
    }

    public void gave(CommandSender by, Player to, String kind, String item, long amount, int level) {
        gave(by, to.getUniqueId(), to.getName(), kind, item, amount, level);
    }

    private static String who(String name, UUID id) {
        return name + " (" + id + ")";
    }

    private static String price(Receipt paid) {
        if (paid.free()) {
            return "free";
        }
        StringBuilder out = new StringBuilder("money=")
                .append(BigDecimal.valueOf(paid.money()).stripTrailingZeros().toPlainString())
                .append(" vouchers=").append(paid.vouchers());
        if (!paid.items().isEmpty()) {
            out.append(" items=").append(paid.items().entrySet().stream().map(e -> e.getKey() + "x" + e.getValue())
                    .collect(Collectors.joining(",")));
        }
        return out.toString();
    }

    private void add(String what, String by, String to, String kind, String item, long amount, int level, String price,
                     String store) {
        LocalDateTime now = LocalDateTime.ofInstant(Instant.ofEpochMilli(platform.nowMillis()), ZoneId.systemDefault());
        String line = String.join("\t", TIME.format(now), what, by, to, kind, item, Long.toString(amount),
                level > 0 ? Integer.toString(level) : "-", price, store == null ? "-" : store);
        Path file = platform.dataFolder().resolve("logs").resolve(now.toLocalDate() + ".log");
        if (closed) { // the plugin is stopping: nothing is waiting, so the order holds
            write(file, line);
            return;
        }
        if (writer == null) {
            writer = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "Ironroost-Arsenal trade log");
                t.setDaemon(true);
                return t;
            });
        }
        writer.execute(() -> write(file, line));
    }

    private void write(Path file, String line) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, line + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND);
        } catch (IOException | RuntimeException e) {
            if (!warned) {
                warned = true;
                platform.logger().warning("The trade log " + file + " can't be written (" + e + "); lines are being lost.");
            }
        }
    }

    /** Writes every line still waiting (the plugin is stopping). */
    public void close() {
        closed = true;
        if (writer == null) {
            return;
        }
        writer.shutdown();
        try {
            if (!writer.awaitTermination(10, TimeUnit.SECONDS)) {
                platform.logger().warning("The trade log was still being written when the plugin stopped.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        writer = null;
    }
}
