package tw.sunlittown.ironroost.papi;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Ironroost-Arsenal's PlaceholderAPI expansion ({@code %ironroostarsenal_<name>%}, names in {@link PlaceholderValues#NAMES}). Only
 * loaded when PlaceholderAPI is enabled, so servers without it never touch its classes; PlaceholderAPI itself is
 * never packed in the jar.
 */
public final class IronroostExpansion extends PlaceholderExpansion {

    private final PlaceholderValues values;
    private final String version;

    public IronroostExpansion(PlaceholderValues values, String version) {
        this.values = values;
        this.version = version;
    }

    @Override
    public @NotNull String getIdentifier() {
        return "ironroostarsenal";
    }

    @Override
    public @NotNull String getAuthor() {
        return "SunlitTown";
    }

    @Override
    public @NotNull String getVersion() {
        return version;
    }

    /** Stays registered across /papi reload: it lives inside Ironroost-Arsenal, not in PlaceholderAPI's expansions folder. */
    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public @NotNull List<String> getPlaceholders() {
        return PlaceholderValues.NAMES.stream().map(n -> "%ironroostarsenal_" + n + "%").toList();
    }

    @Override
    public String onRequest(OfflinePlayer player, @NotNull String params) {
        if (player == null) {
            return null;
        }
        try {
            return values.value(player.getUniqueId(), params);
        } catch (RuntimeException e) {
            // chat and scoreboard plugins may ask from their own threads while the main thread changes the data
            return "";
        }
    }
}
