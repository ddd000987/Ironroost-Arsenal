package tw.sunlittown.turrets.platform;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The bullets of guns, turrets and drones that hit at once, seen as a short streak of light that flies to the hit. It is
 * chosen where a file names the particle of a shot's line: {@code tracer}, or {@code tracer #RRGGBB} for another color.
 */
public final class Tracer {

    public static final String NAME = "tracer";
    /** The color of a tracer that names none. */
    public static final int COLOR = 0xFFE08A;
    /** Dots of a streak, and blocks between them. */
    public static final int DOTS = 3;
    static final double GAP = 0.6;
    /** Shorter lines than this get one dot. */
    static final double SHORT = 4;
    /** Blocks a tick it flies (faster on long lines, so that it doesn't trail far behind the hit), and ticks at most. */
    static final double SPEED = 6;
    static final int MAX_TICKS = 8;
    /** Players this near to a line are shown it. */
    static final double SEEN_FROM = 48;

    private static final Pattern WRITTEN = Pattern.compile("tracer(?:\\s+#?([0-9a-f]{6}))?", Pattern.CASE_INSENSITIVE);

    private Tracer() {
    }

    /** The color (0xRRGGBB) of the tracer {@code particle} names, or -1 when it names something else. */
    public static int color(String particle) {
        Matcher m = particle == null ? null : WRITTEN.matcher(particle.trim());
        return m == null || !m.matches() ? -1 : m.group(1) == null ? COLOR : Integer.parseInt(m.group(1), 16);
    }

    /** Ticks it takes for a line this long. */
    public static int ticks(double length) {
        return (int) Math.clamp(Math.ceil(length / SPEED), 1, MAX_TICKS);
    }

    /** Shows one flying from {@code start} to {@code end} to these players. Returns the ticks it flies. */
    public static int fly(Visuals visuals, Collection<? extends Player> viewers, World world, Vector start, Vector end,
                          int color, int dots) {
        Vector way = end.clone().subtract(start);
        double length = way.length();
        if (length < 1e-6) {
            return 0;
        }
        int ticks = ticks(length);
        int n = length < SHORT ? 1 : dots;
        Vector gap = way.multiply(GAP / length);
        for (int i = 0; i < n; i++) { // one behind the other, and the first one lands on the hit
            visuals.tracer(viewers, start.clone().add(gap.clone().multiply(i)).toLocation(world),
                    end.clone().subtract(gap.clone().multiply(n - 1 - i)).toLocation(world), Color.fromRGB(color), ticks);
        }
        return ticks;
    }

    /** Those of {@code players} who are near the line of {@code length} blocks from {@code from} along {@code direction}. */
    public static List<Player> near(Collection<? extends Player> players, Location from, Vector direction, double length) {
        List<Player> out = new ArrayList<>();
        for (Player p : players) {
            Location at = p.getLocation();
            if (from.getWorld() == null || !from.getWorld().equals(at.getWorld())) {
                continue;
            }
            Vector to = at.toVector().subtract(from.toVector());
            Vector nearest = direction.clone().multiply(Math.clamp(to.dot(direction), 0, length));
            if (to.distanceSquared(nearest) <= SEEN_FROM * SEEN_FROM) {
                out.add(p);
            }
        }
        return out;
    }
}
