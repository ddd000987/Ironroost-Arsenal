package tw.sunlittown.turrets.menu;

import org.bukkit.entity.Player;
import tw.sunlittown.turrets.config.LocalText;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.rule.TrustEdits;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** The viewer's own trusted list (who is on it, and adding players), reached from their turrets, drones and settings. */
public final class TrustButtons {

    public static final String TRUSTED = "trusted";
    public static final String TRUSTED_ADD = "trusted-add";

    private final TrustEdits trust;
    private final Platform platform;

    private TrustButtons(TrustEdits trust, Platform platform) {
        this.trust = trust;
        this.platform = platform;
    }

    /** {@code parent} is the page above the list when it was opened directly. */
    public static void registerAll(Menus menus, TrustEdits trust, Platform platform, String parent) {
        TrustButtons b = new TrustButtons(trust, platform);
        // somebody else's turret goes by its owner's list, which only the owner changes
        menus.register(Menus.MAIN, "trusted", (s, spec) -> s.turret().owner().equals(s.viewer().getUniqueId())
                ? link(s, spec, trust) : null);
        menus.registerList(TRUSTED, "entries", b::entries);
        menus.register(TRUSTED, "info", (s, spec) -> Button.display(s.icon(spec, null, "count", b.count(s),
                "max", trust.shownMax(s.viewer()))));
        menus.register(TRUSTED, "add", (s, spec) -> trust.enabled() ? Button.of(s.icon(spec, null), c -> s.open(TRUSTED_ADD)) : null);
        Nav.register(menus, TRUSTED, parent);
        PlayerPicker.register(menus, platform, TRUSTED_ADD, b::offered, (s, name) -> {
            s.menus().sounds().answered(trust.add(s.viewer(), name));
            s.redraw();
        });
        Nav.register(menus, TRUSTED_ADD, TRUSTED);
    }

    /** A button to the viewer's trusted list; null (hidden) while trusted lists are switched off. */
    public static Button link(MenuSession s, ButtonSpec spec, TrustEdits trust) {
        if (!trust.enabled()) {
            return null;
        }
        return Button.of(s.icon(spec, null, "count", trust.book().of(s.viewer().getUniqueId()).size(),
                "max", trust.shownMax(s.viewer())), c -> s.open(TRUSTED));
    }

    private int count(MenuSession s) {
        return trust.book().of(s.viewer().getUniqueId()).size();
    }

    private boolean offered(MenuSession s, Player other) {
        UUID me = s.viewer().getUniqueId();
        return trust.enabled() && !other.getUniqueId().equals(me) && !trust.book().of(me).containsKey(other.getUniqueId());
    }

    private List<Button> entries(MenuSession s, ButtonSpec spec) {
        List<Button> out = new ArrayList<>();
        if (!trust.enabled()) {
            return out;
        }
        trust.book().of(s.viewer().getUniqueId()).forEach((id, name) -> out.add(Button.of(s.headIcon(spec, id, name, null,
                "player", name, "online", LocalText.key(platform.player(id) != null ? "trusted.online" : "trusted.offline")), c -> {
            s.menus().sounds().answered(trust.remove(c.player(), id.toString()));
            s.redraw();
        })));
        if (out.isEmpty()) {
            out.add(Button.display(s.icon(spec, "none")));
        }
        return out;
    }
}
