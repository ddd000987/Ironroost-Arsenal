package tw.sunlittown.ironroost.gun;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The sounds and particles of a gun's {@code effects:} section that G02 plays: a shot leaving the muzzle
 * ({@code effects.shoot}) and the click of an empty magazine ({@code effects.empty}). A sound is written
 * {@code "<sound> [volume] [pitch]"}, a particle {@code "<particle> [count] [spread]"}. Later phases add the reload
 * sounds (G03) and the resource pack's sounds (G04R).
 *
 * @param muzzle {@code effects.shoot.muzzle}: blocks from the shooter to the gun's muzzle, where its shots are seen to
 *               start ({@link Muzzle})
 * @param light  {@code effects.shoot.light}: the light level of a shot, 0 to 15 (0 = none)
 * @param air    {@code effects.shoot.air-powered}: shots leave without fire or an empty case
 */
public record ShotEffects(List<Sound> shoot, List<Particle> shootParticles, List<Sound> empty, double muzzle,
                          int light, boolean air) {

    public ShotEffects(List<Sound> shoot, List<Particle> shootParticles, List<Sound> empty, double muzzle, int light) {
        this(shoot, shootParticles, empty, muzzle, light, false);
    }

    public ShotEffects(List<Sound> shoot, List<Particle> shootParticles, List<Sound> empty) {
        this(shoot, shootParticles, empty, Muzzle.DEFAULT_REACH, 0);
    }

    public record Sound(String name, float volume, float pitch) {
    }

    public record Particle(String name, int count, double spread) {
    }

    public static final ShotEffects NONE = new ShotEffects(List.of(), List.of(), List.of());

    public ShotEffects {
        shoot = List.copyOf(shoot);
        shootParticles = List.copyOf(shootParticles);
        empty = List.copyOf(empty);
    }

    public static final GunPart<ShotEffects> PART = new GunPart<>() {
        public Class<ShotEffects> type() {
            return ShotEffects.class;
        }

        public ShotEffects read(GunReader in) {
            return new ShotEffects(sounds(in, "effects.shoot.sounds"), particles(in, "effects.shoot.particles"),
                    in.has("effects.empty.sounds") ? sounds(in, "effects.empty.sounds")
                            : List.of(new Sound("minecraft:block.dispenser.fail", 0.6f, 1.6f)),
                    in.number("effects.shoot.muzzle", Muzzle.DEFAULT_REACH, 0, 4),
                    (int) in.number("effects.shoot.light", 0, 0, 15), in.bool("effects.shoot.air-powered", false));
        }
    };

    public static List<Sound> sounds(GunReader in, String path) {
        List<Sound> out = new ArrayList<>();
        for (String line : in.strings(path)) {
            String[] p = line.trim().split("\\s+");
            if (p.length == 0 || p[0].isEmpty() || p.length > 3) {
                in.warn(path, line, "must be '<sound> [volume] [pitch]'; skipped");
                continue;
            }
            Float volume = p.length > 1 ? number(p[1]) : Float.valueOf(1f);
            Float pitch = p.length > 2 ? number(p[2]) : Float.valueOf(1f);
            if (volume == null || pitch == null || volume < 0 || pitch < 0) {
                in.warn(path, line, "must be '<sound> [volume] [pitch]' with numbers of 0 or more; skipped");
                continue;
            }
            out.add(new Sound(soundKey(p[0]), volume, pitch));
        }
        return out;
    }

    public static List<Particle> particles(GunReader in, String path) {
        List<Particle> out = new ArrayList<>();
        for (String line : in.strings(path)) {
            String[] p = line.trim().split("\\s+");
            if (p.length == 0 || p[0].isEmpty() || p.length > 3) {
                in.warn(path, line, "must be '<particle> [count] [spread]'; skipped");
                continue;
            }
            Float count = p.length > 1 ? number(p[1]) : Float.valueOf(1f);
            Float spread = p.length > 2 ? number(p[2]) : Float.valueOf(0f);
            if (count == null || spread == null || count < 0 || spread < 0) {
                in.warn(path, line, "must be '<particle> [count] [spread]' with numbers of 0 or more; skipped");
                continue;
            }
            out.add(new Particle(p[0].toUpperCase(Locale.ROOT), Math.round(count), spread));
        }
        return out;
    }

    /** {@code entity.firework_rocket.blast} as the server names it ({@code minecraft:} added when no namespace is given). */
    static String soundKey(String s) {
        String t = s.trim().toLowerCase(Locale.ROOT);
        return t.contains(":") ? t : "minecraft:" + t;
    }

    private static Float number(String s) {
        try {
            float f = Float.parseFloat(s);
            return Float.isFinite(f) ? f : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
