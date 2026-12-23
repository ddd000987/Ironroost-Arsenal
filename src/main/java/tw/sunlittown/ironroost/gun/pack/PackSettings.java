package tw.sunlittown.ironroost.gun.pack;

import org.bukkit.configuration.ConfigurationSection;
import tw.sunlittown.ironroost.config.ConfigProblems;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * config.yml {@code guns.resource-pack} (plan 6.6): whether Ironroost builds its resource pack and how players get
 * it ({@code model-mode} is read by {@link tw.sunlittown.ironroost.gun.GunSettings}). Wrong values are reported and replaced by the default.
 */
public record PackSettings(boolean enabled, Delivery delivery, String url, String bind, int port, String publicAddress,
                           boolean required, int sendDelayTicks, int packFormat, boolean assumeLoaded, SoundMode sounds, Theme theme) {

    public enum Theme {
        MODERN("resourcepack/", "overrides", "Ironroost | Field Operations"),
        LASER("resourcepack-laser/", "overrides-laser", "Ironroost | Prism Array");

        final String root;
        final String overrides;
        final String title;

        Theme(String root, String overrides, String title) {
            this.root = root;
            this.overrides = overrides;
            this.title = title;
        }
    }

    public PackSettings(boolean enabled, Delivery delivery, String url, String bind, int port, String publicAddress,
                        boolean required, int sendDelayTicks, int packFormat, boolean assumeLoaded, SoundMode sounds) {
        this(enabled, delivery, url, bind, port, publicAddress, required, sendDelayTicks, packFormat, assumeLoaded,
                sounds, Theme.MODERN);
    }

    /**
     * How the guns' sounds reach players with and without the pack ({@code guns.resource-pack.sounds}).
     * <ul>
     * <li>{@code both} (default): every effect that has {@code pack-sounds} plays both its pack sound and its vanilla
     * sound to everyone. Players without the pack can't hear the pack sound (their game doesn't know it); the pack
     * silences the vanilla sounds those effects use, so players with the pack hear only the pack sound. Works with every
     * delivery, {@code none} included, so the server never has to know who has the pack. The vanilla sounds the
     * bundled guns use for this are rare ones (see {@link PackBuilder#RARE_FALLBACKS}); players with the pack no longer
     * hear those events anywhere.</li>
     * <li>{@code per-player}: each player hears one or the other, by what the server knows of their pack (G04R).</li>
     * </ul>
     */
    public enum SoundMode {
        BOTH, PER_PLAYER;

        static SoundMode of(String s) {
            String t = s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
            return switch (t) {
                case "both" -> BOTH;
                case "per-player" -> PER_PLAYER;
                default -> null;
            };
        }
    }

    /** The settings without a sound mode (the G04R ones), with sounds as {@link SoundMode#BOTH}. */
    public PackSettings(boolean enabled, Delivery delivery, String url, String bind, int port, String publicAddress,
                        boolean required, int sendDelayTicks, int packFormat, boolean assumeLoaded) {
        this(enabled, delivery, url, bind, port, publicAddress, required, sendDelayTicks, packFormat, assumeLoaded,
                SoundMode.BOTH);
    }

    public static final String PATH = "guns.resource-pack";
    /**
     * The resource pack format written to pack.mcmeta when none is set: 104, the resource pack version of 26.4 and
     * 26.4.1 (checked in the G04R review, plan R10). A wrong number only makes the client show the pack as "made for
     * another version"; it still loads.
     */
    public static final int DEFAULT_PACK_FORMAT = 104;
    public static final int DEFAULT_PORT = 8163;

    private static final Pattern MATERIAL = Pattern.compile("[a-z0-9_]+");

    /**
     * The shipped defaults. {@code delivery} is {@code none}: Ironroost is a public plugin, and a stranger's server
     * shouldn't open a web server on a new port just because the plugin was installed (plan 6.6, section 14). Self-hosting
     * is one line in config.yml.
     */
    public static PackSettings defaults() {
        return new PackSettings(true, Delivery.NONE, "", "0.0.0.0", DEFAULT_PORT, "", false, 20,
                DEFAULT_PACK_FORMAT, false);
    }

    /** Reads {@code section} (the {@code guns.resource-pack} section; null = all defaults). */
    public static PackSettings read(ConfigurationSection section, List<String> problems) {
        PackSettings d = defaults();
        if (section == null) {
            return d;
        }
        String file = "config.yml";
        String at = PATH + ".";
        boolean enabled = section.getBoolean("enabled", d.enabled());

        Delivery delivery = Delivery.of(section.getString("delivery", d.delivery().key()));
        if (delivery == null) {
            problems.add(ConfigProblems.format(file, at + "delivery", section.get("delivery"),
                    "is not a way to send the pack (use none, url or self-host); " + d.delivery().key() + " is used"));
            delivery = d.delivery();
        }
        String url = section.getString("url", "").trim();
        if (delivery == Delivery.URL && enabled && !url.toLowerCase(Locale.ROOT).matches("https?://.+")) {
            problems.add(ConfigProblems.format(file, at + "url", url,
                    "must be the http:// or https:// address where you uploaded Ironroost-pack.zip; nothing is sent until it is set"));
        }
        String bind = section.getString("self-host.bind", d.bind()).trim();
        if (bind.isEmpty()) {
            bind = d.bind();
        }
        int port = section.getInt("self-host.port", d.port());
        if (port < 1 || port > 65535) {
            problems.add(ConfigProblems.format(file, at + "self-host.port", section.getString("self-host.port"),
                    "must be a port from 1 to 65535; " + d.port() + " is used"));
            port = d.port();
        }
        String publicAddress = section.getString("self-host.public-address", "").trim();
        while (publicAddress.endsWith("/")) {
            publicAddress = publicAddress.substring(0, publicAddress.length() - 1);
        }
        if (!publicAddress.isEmpty() && !publicAddress.toLowerCase(Locale.ROOT).matches("https?://[^/\\s]+(/\\S*)?")) {
            problems.add(ConfigProblems.format(file, at + "self-host.public-address", publicAddress,
                    "must look like http://play.example.com:" + port + "; left empty, so the address each player joined with is used"));
            publicAddress = "";
        }
        int delay = section.getInt("send-delay-ticks", d.sendDelayTicks());
        if (delay < 0 || delay > 1200) {
            problems.add(ConfigProblems.format(file, at + "send-delay-ticks", section.get("send-delay-ticks"),
                    "must be from 0 to 1200; " + d.sendDelayTicks() + " is used"));
            delay = d.sendDelayTicks();
        }
        // model-mode is read (and checked) with the other gun settings (GunSettings)
        int format = section.getInt("pack-format", d.packFormat());
        if (format < 1) {
            problems.add(ConfigProblems.format(file, at + "pack-format", section.get("pack-format"),
                    "must be a whole number above 0; " + d.packFormat() + " is used"));
            format = d.packFormat();
        }
        SoundMode sounds = SoundMode.of(section.getString("sounds", "both"));
        if (sounds == null) {
            problems.add(ConfigProblems.format(file, at + "sounds", section.get("sounds"),
                    "must be both or per-player; both is used"));
            sounds = SoundMode.BOTH;
        }
        Theme theme;
        try {
            theme = Theme.valueOf(section.getString("theme", "modern").trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException badTheme) {
            problems.add(ConfigProblems.format(file, at + "theme", section.get("theme"),
                    "use modern or laser; using laser for an unrecognized theme"));
            theme = Theme.LASER;
        }
        return new PackSettings(enabled, delivery, url, bind, port, publicAddress, section.getBoolean("required", d.required()),
                delay, format, section.getBoolean("assume-loaded", d.assumeLoaded()), sounds, theme);
    }

    /** True for a base item id Ironroost can name a definition file after ({@code feather}, {@code iron_hoe} …). */
    public static boolean validMaterial(String material) {
        return material != null && MATERIAL.matcher(material).matches();
    }
}
