package tw.sunlittown.turrets.menu;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import tw.sunlittown.ironroost.ammo.AmmoItem;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.config.LocalText;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;

/**
 * What an ammo bay shows, for turrets and drones: how many rounds the unit holds, as a number and as a bar.
 *
 * @param rounds   the rounds it holds
 * @param capacity the most it can hold
 * @param infinite it needs none (the bar is full)
 */
public record AmmoGauge(long rounds, long capacity, boolean infinite) {

    /** How many parts of one cell of the bar can be lit; the states {@code 1} to {@code 4} of the gauge button. */
    private static final int PARTS = 4;
    private static final int TEXT_BAR = 30;

    /** From 0 (empty) to 1 (full, or more rounds than fit since the capacity was lowered). */
    double share() {
        if (infinite) {
            return 1;
        }
        return rounds <= 0 ? 0 : rounds >= capacity ? 1 : (double) rounds / capacity;
    }

    /** {@code share} of {@code parts}: at least one while there is any ammo, and all of them only when it is full. */
    static int lit(double share, int parts) {
        return share <= 0 ? 0 : share >= 1 ? parts : Math.clamp(Math.round(share * parts), 1, parts - 1);
    }

    /** The number: {@code 350/600}, or that it never runs out. */
    public Object number() {
        return infinite ? LocalText.key("ammo.infinite") : rounds + "/" + capacity;
    }

    /** What the texts about a unit's ammo can use: {@code <ammo>}, {@code <percent>}, {@code <bar>} and {@code more}. */
    public Object[] placeholders(Object... more) {
        int lit = lit(share(), TEXT_BAR);
        Object[] own = {"ammo", number(), "percent", lit(share(), 100), "bar",
                Component.text("|".repeat(lit), NamedTextColor.GREEN)
                        .append(Component.text("|".repeat(TEXT_BAR - lit), NamedTextColor.DARK_GRAY))};
        Object[] all = Arrays.copyOf(own, own.length + more.length);
        System.arraycopy(more, 0, all, own.length, more.length);
        return all;
    }

    /** The bar: one button for each of the slots menus.yml gives it. */
    public List<Button> bar(MenuSession s, ButtonSpec spec) {
        int slots = Menus.slots(spec.section().get("slots")).size();
        int lit = lit(share(), slots * PARTS);
        List<Button> out = new ArrayList<>();
        for (int i = 0; i < slots; i++) {
            int part = Math.clamp(lit - i * PARTS, 0, PARTS);
            out.add(Button.display(s.icon(spec, part == 0 ? null : Integer.toString(part), placeholders())));
        }
        return out;
    }

    /** One line of the info button per kind the unit takes, by its name. */
    public static List<Component> kindLines(Lang lang, String key, List<AmmoItem> accepted, Function<AmmoItem, Object> name) {
        return accepted.stream().map(a -> lang.item(key, "ammo", name.apply(a), "rounds", a.rounds())).toList();
    }
}
