package tw.sunlittown.turrets.menu;

import org.bukkit.entity.Player;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.platform.TextPrompt;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.BiPredicate;

/**
 * Pages that pick a player: {@code entries} are online players' heads, and {@code by-name} (where menus.yml has it)
 * asks for the name of someone who isn't online.
 */
public final class PlayerPicker {

    /** What happens with the picked name; it opens the next page or draws this one again. */
    @FunctionalInterface
    public interface Picked {
        void accept(MenuSession session, String playerName);
    }

    private PlayerPicker() {
    }

    public static void register(Menus menus, Platform platform, String page, BiPredicate<MenuSession, Player> offered,
                                Picked picked) {
        menus.registerList(page, "entries", (s, spec) -> {
            List<Player> players = new ArrayList<>(platform.onlinePlayers());
            players.removeIf(p -> !offered.test(s, p));
            players.sort(Comparator.comparing(p -> p.getName().toLowerCase(Locale.ROOT)));
            List<Button> out = new ArrayList<>();
            for (Player p : players) {
                String name = p.getName();
                out.add(Button.of(s.headIcon(spec, p.getUniqueId(), name, null, "player", name), c -> picked.accept(s, name)));
            }
            return out;
        });
        menus.register(page, "by-name", (s, spec) -> Button.of(s.icon(spec, null),
                c -> ask(s, platform, "player", "", name -> picked.accept(s, name))));
    }

    /**
     * Asks the player to type something ({@code prompt.<key>} in the language files) and passes on what they typed;
     * the page they were on is drawn again when they cancel or type nothing.
     */
    public static void ask(MenuSession s, Platform platform, String key, String initial, java.util.function.Consumer<String> answer) {
        var lang = s.lang();
        platform.askText(s.viewer(), new TextPrompt(lang.get("prompt." + key + ".title"), lang.get("prompt." + key + ".label"),
                initial, lang.get("prompt.ok"), lang.get("prompt.cancel")), text -> {
            if (text == null || text.isBlank()) {
                s.redraw();
            } else {
                answer.accept(text.trim());
            }
        });
    }
}
