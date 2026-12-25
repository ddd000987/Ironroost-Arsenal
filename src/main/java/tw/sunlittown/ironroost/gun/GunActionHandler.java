package tw.sunlittown.ironroost.gun;

/**
 * Carries out one {@link GunAction} ({@code GunService}). {@link GunsCore} has already checked that the player
 * holds this gun, may use it and that the action's deny-when/only-when allow it. One handler per action, set in
 * {@link GunsCore#registerHandlers}.
 */
@FunctionalInterface
public interface GunActionHandler {

    void handle(GunUse use);
}
