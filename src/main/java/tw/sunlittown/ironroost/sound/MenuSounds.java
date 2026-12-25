package tw.sunlittown.ironroost.sound;

import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.config.ConfigProblems;
import tw.sunlittown.ironroost.gun.pack.PackSoundRouter;
import tw.sunlittown.turrets.menu.Button;
import tw.sunlittown.turrets.menu.MenuClick;
import tw.sunlittown.turrets.menu.MenuView;
import tw.sunlittown.turrets.platform.Platform;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The sounds of the menus (opening, clicks, closing), of buying in the shop and of a drone coming out and going away (config.yml {@code sounds:}).
 * One click makes one sound: that of what it did, else that of a button. Main thread only.
 */
public final class MenuSounds {

    /** What there is to hear: its event in the resource pack, and the vanilla sounds without the pack. */
    public enum Cue {
        OPEN("menu", "menu.open", vanilla("minecraft:block.note_block.chime", 0.25f, 1.6f)),
        CLOSE("menu", "menu.close", vanilla("minecraft:block.note_block.chime", 0.2f, 0.9f)),
        CLICK("menu", "menu.click", vanilla("minecraft:ui.button.click", 0.2f, 1.7f)),
        BACK("menu", "menu.back", vanilla("minecraft:ui.button.click", 0.2f, 1.3f)),
        ON("menu", "menu.on", vanilla("minecraft:block.note_block.hat", 0.4f, 1.8f)),
        OFF("menu", "menu.off", vanilla("minecraft:block.note_block.hat", 0.4f, 1.1f)),
        REFUSED("menu", "menu.refused", vanilla("minecraft:block.note_block.bass", 0.4f, 0.7f)),
        PURCHASE("purchase", "menu.purchase", vanilla("minecraft:entity.experience_orb.pickup", 0.4f, 1.0f),
                vanilla("minecraft:block.note_block.bell", 0.5f, 1.6f)),
        DRONE_OUT("drone-out-and-away", "drone.out", vanilla("minecraft:block.beacon.activate", 0.5f, 1.7f)),
        DRONE_AWAY("drone-out-and-away", "drone.away", vanilla("minecraft:block.beacon.deactivate", 0.5f, 1.7f));

        private final String setting;
        private final PackSoundRouter.Cue packed;
        private final List<PackSoundRouter.Cue> vanilla;

        Cue(String setting, String event, PackSoundRouter.Cue... vanilla) {
            this.setting = setting;
            this.packed = new PackSoundRouter.Cue("ironroost:" + event, 1, 1);
            this.vanilla = List.of(vanilla);
        }

        private static PackSoundRouter.Cue vanilla(String name, float volume, float pitch) {
            return new PackSoundRouter.Cue(name, volume, pitch);
        }
    }

    private static final Set<String> SETTINGS = Set.of("menu", "purchase", "drone-out-and-away");

    private final Platform platform;
    private PackSoundRouter router;
    /** How loud each cue is; a cue that is switched off is missing. */
    private Map<Cue, Float> volumes = new EnumMap<>(Cue.class);
    /** During a click: whether something has settled how it sounds, and as what (null: it makes a sound of its own). */
    private boolean clicking, settled, done, closes;
    private Cue as;

    public MenuSounds(Platform platform) {
        this.platform = platform;
        load(null, List.of());
    }

    /** {@code router}: who hears the resource pack's sounds. */
    public void router(PackSoundRouter router) {
        this.router = router;
    }

    /** Reads {@code sounds:} of config.yml (null: everything as by default). */
    public void load(ConfigurationSection s, List<String> problems) {
        Map<String, Float> read = new java.util.HashMap<>();
        for (String key : SETTINGS) {
            if (s == null || s.getBoolean(key + ".enabled", true)) {
                read.put(key, volume(s, key, problems));
            }
        }
        Map<Cue, Float> out = new EnumMap<>(Cue.class);
        for (Cue cue : Cue.values()) {
            Float v = read.get(cue.setting);
            if (v != null && v > 0) {
                out.put(cue, v);
            }
        }
        volumes = out;
    }

    /** The {@code volume} of a part of {@code sounds:}, from 0 to 1. */
    public static float volume(ConfigurationSection s, String key, List<String> problems) {
        double v = s == null ? 1 : s.getDouble(key + ".volume", 1);
        if (v >= 0 && v <= 1) {
            return (float) v;
        }
        problems.add(ConfigProblems.format("config.yml", "sounds." + key + ".volume", v, "must be from 0 to 1; using 1"));
        return 1;
    }

    // ------------------------------------------------------------------ clicks

    /** Clicks a button and plays what it came to. */
    public void click(MenuClick c, Button b) {
        String before = c.view().state(c.slot());
        during(c.player(), () -> b.click(c), () -> switch (b.kind()) {
            case SHOWN -> null;
            case BACK -> Cue.BACK;
            case PLAIN -> turned(before, stateNow(c));
        });
    }

    /** Runs another kind of click (ammo put into a bay …), which only sounds if it did something. */
    public void act(Player p, Runnable click) {
        during(p, click, () -> done ? Cue.CLICK : null);
    }

    private void during(Player p, Runnable click, Supplier<Cue> plain) {
        clicking = true;
        settled = false;
        done = false;
        closes = false;
        as = null;
        try {
            click.run();
        } finally {
            clicking = false;
        }
        Cue cue = settled ? as : closes ? Cue.CLOSE : plain.get();
        if (cue != null) {
            play(p, cue);
        }
    }

    /** The state the clicked button has on the page the player sees now, if that is still the same page. */
    private String stateNow(MenuClick c) {
        MenuView now = platform.shownMenu(c.player());
        return now != null && now.page().equals(c.view().page()) ? now.state(c.slot()) : null;
    }

    /** How a button sounds whose state went from {@code before} to {@code after}: like a switch if it is one. */
    private static Cue turned(String before, String after) {
        boolean was = "on".equals(before) || "off".equals(before) || "mixed".equals(before);
        if (was && !before.equals(after)) {
            if ("on".equals(after)) {
                return Cue.ON;
            }
            if ("off".equals(after)) {
                return Cue.OFF;
            }
        }
        return Cue.CLICK;
    }

    /** What the player clicked for can't be done. Nothing outside a click. */
    public void refused() {
        if (clicking && !settled) {
            settled = true;
            as = Cue.REFUSED;
        }
    }

    /** What the player clicked for was done. Nothing outside a click. */
    public void done() {
        done = true;
    }

    /** What the player clicked for makes a sound of its own, now or in a moment. Nothing outside a click. */
    public void own() {
        settled = true;
        as = null;
    }

    /** {@link #done} or {@link #refused}. */
    public void answered(boolean ok) {
        if (ok) {
            done();
        } else {
            refused();
        }
    }

    /** What the player clicked for closes the menu: it sounds like that, unless it has a sound of its own. */
    public void closes() {
        closes = true;
    }

    /** The player opened a menu while they had none open. */
    public void opened(Player p) {
        if (!clicking) {
            play(p, Cue.OPEN);
        }
    }

    /** The player closed the menu themself. */
    public void closed(Player p) {
        play(p, Cue.CLOSE);
    }

    // ------------------------------------------------------------------ what clicks, commands and keys do

    /** Somebody bought something. */
    public void purchase(Player p) {
        own();
        play(p, Cue.PURCHASE);
    }

    /** A drone came out ({@code out}) or was put away, there: everybody near hears it. */
    public void drone(Location at, boolean out) {
        Cue cue = out ? Cue.DRONE_OUT : Cue.DRONE_AWAY;
        Float volume = volumes.get(cue);
        if (volume == null || at == null) {
            return;
        }
        own();
        List<PackSoundRouter.Cue> vanilla = cue.vanilla.stream().map(v -> louder(v, volume)).toList();
        if (router != null) {
            router.play(at, vanilla, List.of(louder(cue.packed, volume)));
        } else {
            vanilla.forEach(v -> platform.visuals().sound(at, v.name(), v.volume(), v.pitch()));
        }
    }

    private void play(Player p, Cue cue) {
        Float volume = volumes.get(cue);
        Location at = p.getLocation();
        if (volume == null || at == null) {
            return;
        }
        List<PackSoundRouter.Cue> heard = router != null && router.hasPack(p) ? List.of(cue.packed) : cue.vanilla;
        for (PackSoundRouter.Cue s : heard) {
            p.playSound(at, s.name(), s.volume() * volume, s.pitch());
        }
    }

    private static PackSoundRouter.Cue louder(PackSoundRouter.Cue c, float by) {
        return new PackSoundRouter.Cue(c.name(), c.volume() * by, c.pitch());
    }
}
