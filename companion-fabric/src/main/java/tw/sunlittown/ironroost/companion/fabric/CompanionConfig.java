package tw.sunlittown.ironroost.companion.fabric;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Persistent JSON client settings stored at {@code .minecraft/config/ironroost-companion.json}. */
public final class CompanionConfig {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("ironroost-companion.json");

    /** Off: the game behaves as if the mod weren't installed (the bundled resource packs stay as they are). */
    public boolean modEnabled = true;
    public boolean blockDropKeyOnGuns = true;
    public boolean fpsMouseControls = true;
    public boolean holdToAim = true;
    public boolean scrollZoom = true;
    public boolean smoothZoom = true;
    public boolean smoothRecoil = true;
    public boolean showWeaponHud = true;
    public boolean showDynamicCrosshair = true;
    public boolean showScopeOverlay = true;
    public boolean showDroneHud = true;
    public Corner panelCorner = Corner.BOTTOM_RIGHT;
    /** Size of the weapon panel in percent, one of {@link #SCALES}. */
    public int panelScale = 100;

    static final int[] SCALES = {75, 100, 125, 150};

    /** The corner of the screen the weapon panel is in. */
    public enum Corner {
        BOTTOM_RIGHT(true, true), BOTTOM_LEFT(false, true), TOP_LEFT(false, false), TOP_RIGHT(true, false);

        final boolean right, bottom;

        Corner(boolean right, boolean bottom) {
            this.right = right;
            this.bottom = bottom;
        }

        Corner next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    int nextScale() {
        for (int scale : SCALES) {
            if (scale > panelScale) {
                return scale;
            }
        }
        return SCALES[0];
    }

    private static CompanionConfig instance;

    public static CompanionConfig get() {
        if (instance == null) {
            instance = load();
        }
        return instance;
    }

    private static CompanionConfig load() {
        if (Files.isRegularFile(FILE)) {
            try {
                CompanionConfig loaded = GSON.fromJson(Files.readString(FILE, StandardCharsets.UTF_8), CompanionConfig.class);
                if (loaded != null) {
                    if (loaded.panelCorner == null) {
                        loaded.panelCorner = Corner.BOTTOM_RIGHT;
                    }
                    loaded.panelScale = Math.clamp(loaded.panelScale, SCALES[0], SCALES[SCALES.length - 1]);
                    return loaded;
                }
            } catch (Exception ignored) {
                // fall back to defaults on broken json
            }
        }
        CompanionConfig defaults = new CompanionConfig();
        defaults.save();
        return defaults;
    }

    public void save() {
        try {
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, GSON.toJson(this), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }
}
