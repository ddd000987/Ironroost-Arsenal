package tw.sunlittown.turrets.menu;

/**
 * Makes the button for one id in menus.yml. Returning null hides the button (for example when the player
 * isn't allowed to change that option). Later features register factories for the ids menus.yml already
 * reserves (peacekeeping, trusted, ammo, upgrade).
 */
@FunctionalInterface
public interface ButtonFactory {
    Button create(MenuSession session, ButtonSpec spec);
}
