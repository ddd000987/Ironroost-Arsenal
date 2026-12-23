package tw.sunlittown.turrets.platform;

import net.kyori.adventure.text.Component;

/** A small window that asks a player to type one line. */
public record TextPrompt(Component title, Component label, String initial, Component ok, Component cancel) {

    /** The longest answer: enough for a player name, a number or a group. */
    public static final int MAX_LENGTH = 32;
}
