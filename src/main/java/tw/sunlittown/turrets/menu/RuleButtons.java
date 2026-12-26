package tw.sunlittown.turrets.menu;

import tw.sunlittown.turrets.config.LocalText;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.turrets.TurretService;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.rule.Peacekeeping;
import tw.sunlittown.turrets.rule.RuleBook;

/** The peacekeeping switch. */
public final class RuleButtons {

    private final Menus menus;
    private final TurretService service;
    private final RuleBook rules;

    private RuleButtons(Menus menus, TurretService service, RuleBook rules) {
        this.menus = menus;
        this.service = service;
        this.rules = rules;
    }

    public static void registerAll(Menus menus, TurretService service, RuleBook rules) {
        RuleButtons r = new RuleButtons(menus, service, rules);
        menus.register(Menus.MAIN, "peacekeeping", r::peacekeeping);
    }

    // ------------------------------------------------------------------ peacekeeping

    private Button peacekeeping(MenuSession s, ButtonSpec spec) {
        Turret t = s.turret();
        Peacekeeping pk = rules.rules(t.typeId()).peacekeeping();
        if (!pk.enabled() || DefaultButtons.heals(service.types().get(t.typeId()))) {
            return null;
        }
        boolean on = rules.isPeacekeeping(t);
        ItemStack icon = s.icon(spec, on ? "on" : "off",
                "state", LocalText.key(on ? "state.on" : "state.off"),
                "seconds", pk.aggressionSeconds());
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                if (!stillThere(s, c.player())) {
                    return;
                }
                Peacekeeping now = rules.rules(t.typeId()).peacekeeping(); // a reload may have locked it since
                if (!now.enabled() || !service.isAdmin(c.player()) && !now.playerCanToggle()) {
                    menus.sounds().refused();
                    menus.lang().send(c.player(), "menu.locked");
                    return;
                }
                rules.setPeacekeeping(t, !rules.isPeacekeeping(t));
                s.open(c.view().page());
            }
        };
    }

    private boolean stillThere(MenuSession s, Player p) {
        if (service.turrets().byId(s.turret().id()) == null) {
            menus.platformClose(p);
            menus.sounds().refused();
            menus.lang().send(p, "menu.turret-gone");
            return false;
        }
        if (!service.mayManage(p, s.turret())) {
            menus.platformClose(p);
            menus.sounds().refused();
            menus.lang().send(p, "menu.not-yours", "owner", s.turret().ownerName());
            return false;
        }
        return true;
    }
}
