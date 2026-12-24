package tw.sunlittown.ironroost.gun.pack;

import org.bukkit.event.player.PlayerResourcePackStatusEvent;

/** Where one player stands with Ironroost-Arsenal's pack (plan 6.6, "狀態"). */
public enum PackState {
    /** Not sent (yet): waiting for the send delay, or nothing to send. */
    NOT_SENT,
    /** Sent; the client hasn't said it loaded it. */
    SENT,
    /** The client loaded it: this player hears the pack's sounds. */
    LOADED,
    /** The player said no. */
    DECLINED,
    /** Download or loading failed (bad address, wrong SHA-1, broken zip …). */
    FAILED,
    /** The client dropped the pack (another server pack replaced it, or the player removed it). */
    DISCARDED;

    /** The state a client's answer puts the player in; null for the steps on the way (accepted, downloaded). */
    public static PackState of(PlayerResourcePackStatusEvent.Status status) {
        return switch (status) {
            case SUCCESSFULLY_LOADED -> LOADED;
            case DECLINED -> DECLINED;
            case FAILED_DOWNLOAD, INVALID_URL, FAILED_RELOAD -> FAILED;
            case DISCARDED -> DISCARDED;
            case ACCEPTED, DOWNLOADED -> null;
        };
    }

    /** True when the player is left with vanilla looks and sounds and should be told once. */
    public boolean fellBack() {
        return this == DECLINED || this == FAILED;
    }

    /** The language key of its name in {@code /ars gun pack status}. */
    public String langKey() {
        return "gun.pack.state." + name().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
    }
}
