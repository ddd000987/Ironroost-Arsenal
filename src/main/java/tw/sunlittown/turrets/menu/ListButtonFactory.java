package tw.sunlittown.turrets.menu;

import java.util.List;

/**
 * Makes the buttons for a list area in menus.yml (a button id with {@code slots:} instead of {@code slot:}),
 * such as the players on a trusted list. The menu shows as many as fit and adds pages for the rest.
 */
@FunctionalInterface
public interface ListButtonFactory {
    List<Button> create(MenuSession session, ButtonSpec spec);
}
