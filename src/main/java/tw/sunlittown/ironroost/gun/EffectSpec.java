package tw.sunlittown.ironroost.gun;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A potion effect a weapon gives (G07): an injection's on the player who uses it, a flashbang's on whoever its blast
 * reaches. Written {@code "<effect> <seconds> [level]"}, for example {@code "blindness 5"} or
 * {@code "minecraft:regeneration 10 2"} (level 1 is the effect's first level).
 *
 * @param effect    the effect's key ({@code minecraft:blindness})
 * @param ticks     how long it lasts
 * @param amplifier the server's amplifier (0 = level I)
 */
public record EffectSpec(String effect, int ticks, int amplifier) {

    /** Reads a list of effects, skipping (and warning about) the lines that can't be read. */
    public static List<EffectSpec> read(GunReader in, String path) {
        List<EffectSpec> out = new ArrayList<>();
        for (String line : in.strings(path)) {
            String[] p = line.trim().split("\\s+");
            Double seconds = p.length >= 2 ? number(p[1]) : null;
            Double level = p.length >= 3 ? number(p[2]) : Double.valueOf(1);
            if (p.length < 2 || p.length > 3 || p[0].isEmpty() || seconds == null || level == null || seconds <= 0
                    || seconds > 3600 || level < 1 || level > 10 || level != Math.rint(level)) {
                in.warn(path, line, "must be '<effect> <seconds> [level]' (seconds 0 to 3600, level 1 to 10); skipped");
                continue;
            }
            String key = p[0].toLowerCase(Locale.ROOT);
            if (!key.matches("([a-z0-9_.-]+:)?[a-z0-9_./-]+")) {
                in.warn(path, line, "is not an effect name; skipped");
                continue;
            }
            out.add(new EffectSpec(key.contains(":") ? key : "minecraft:" + key,
                    (int) Math.max(1, Math.round(seconds * 20)), (int) (level - 1)));
        }
        return List.copyOf(out);
    }

    /** This effect for a share of its time (a flashbang seen from far away blinds for less); at least one tick. */
    public EffectSpec scaled(double share) {
        return new EffectSpec(effect, (int) Math.max(1, Math.round(ticks * Math.max(0, Math.min(1, share)))), amplifier);
    }

    /** Gives this effect to an entity. */
    public boolean give(GunPort port, org.bukkit.entity.LivingEntity target) {
        return port.addEffect(target, effect, ticks, amplifier);
    }

    private static Double number(String s) {
        try {
            double d = Double.parseDouble(s);
            return Double.isFinite(d) ? d : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
