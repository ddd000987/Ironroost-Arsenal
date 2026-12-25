package tw.sunlittown.turrets.menu;

import net.kyori.adventure.text.Component;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.ironroost.target.HealTargets;
import tw.sunlittown.ironroost.target.HealTargets.Option;
import tw.sunlittown.turrets.config.Lang;

import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/**
 * The "whom to heal" switches ({@code heal-<option>}) of the turret and drone pages, and the "whom to protect" ones
 * ({@code protect-<option>}) of shield drones. They are there only for such units, in the places the attack switches
 * have for the others.
 */
public final class HealButtons {

    /** The healing or shield unit a page is about: the server's rules, its saved choices, and how a click changes them. */
    public record Unit(HealTargets rules, Map<String, String> choices, Function<Option, Boolean> flip) {
    }

    private HealButtons() {
    }

    /**
     * @param unit  the healing unit of a session, or null when the page isn't about one
     * @param towns whether a plugin with towns or lands is there (without one the town switch isn't shown)
     */
    public static void register(Menus menus, String page, Function<MenuSession, Unit> unit, BooleanSupplier towns) {
        for (Option o : Option.values()) {
            menus.register(page, o.setting(), (s, spec) -> button(s, spec, unit, towns, o, "menu.heal-nobody"));
        }
    }

    /** The same for shield drones, whose order isn't a switch. */
    public static void registerProtect(Menus menus, String page, Function<MenuSession, Unit> unit, BooleanSupplier towns) {
        for (Option o : Option.values()) {
            if (o != Option.OWNER_FIRST) {
                menus.register(page, "protect-" + o.key(), (s, spec) -> button(s, spec, unit, towns, o, "menu.protect-nobody"));
            }
        }
    }

    private static Button button(MenuSession s, ButtonSpec spec, Function<MenuSession, Unit> unit, BooleanSupplier towns,
                                 Option o, String nobody) {
        Unit u = unit.apply(s);
        boolean town = towns.getAsBoolean();
        if (u == null || o == Option.TOWN && !town) {
            return null;
        }
        boolean on = u.rules().on(o, u.choices());
        List<Component> extra = o != Option.OWNER_FIRST && u.rules().nobody(u.choices(), town)
                ? List.of(Lang.noItalic(s.lang().get(nobody))) : List.of();
        ItemStack icon = s.icon(spec, on ? "on" : "off", null, extra);
        return Button.of(icon, c -> {
            if (!u.rules().mayChange(o)) {
                s.menus().sounds().refused();
                s.lang().send(c.player(), "menu.locked");
            } else if (u.flip().apply(o)) {
                s.redraw();
            }
        });
    }
}
