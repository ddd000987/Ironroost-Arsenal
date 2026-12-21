package tw.sunlittown.ironroost.gun;

/**
 * Carries out one {@link GunAction} (plan 3.1, {@code GunService}). {@link GunsCore} has already checked that the player
 * holds this gun, may use it and that the action's deny-when/only-when allow it. One handler per action, set in
 * {@link GunsCore#registerHandlers}.
 */
@FunctionalInterface
public interface GunActionHandler {

    void handle(GunUse use);

    /** Does nothing: for the actions a later phase carries out. The key is still taken, so the base item does nothing either. */
    GunActionHandler NOT_YET = use -> { };
}
