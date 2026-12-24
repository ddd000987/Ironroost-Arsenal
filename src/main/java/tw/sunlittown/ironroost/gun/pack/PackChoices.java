package tw.sunlittown.ironroost.gun.pack;

import tw.sunlittown.ironroost.store.PackChoice;

import java.util.UUID;

/** Where players' {@link PackChoice}s are kept (their profile in the database, shared by every server using it). */
public interface PackChoices {

    /** Keeps nothing: nobody ever chose. */
    PackChoices NONE = new PackChoices() {
        public PackChoice of(UUID player) { return null; }
        public boolean set(UUID player, PackChoice choice) { return false; }
    };

    /** The player's choice, or null while their data isn't read yet. */
    PackChoice of(UUID player);

    /** Saves the player's choice. False while their data isn't here, so it couldn't be saved. */
    boolean set(UUID player, PackChoice choice);
}
