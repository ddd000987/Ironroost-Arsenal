package tw.sunlittown.turrets.menu;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.turrets.TurretService;
import tw.sunlittown.turrets.config.Lang;
import tw.sunlittown.turrets.health.TurretHealth;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.money.RepairService;
import tw.sunlittown.turrets.platform.Platform;
import tw.sunlittown.turrets.type.TurretType;

import java.util.ArrayList;
import java.util.List;

/** The repair button on the main page (only when config.yml repair.enabled is on). */
public final class RepairButtons {

    private final Menus menus;
    private final TurretService service;
    private final RepairService repair;
    private final TurretHealth health;
    private final Platform platform;

    private RepairButtons(Menus menus, TurretService service, RepairService repair, TurretHealth health, Platform platform) {
        this.menus = menus;
        this.service = service;
        this.repair = repair;
        this.health = health;
        this.platform = platform;
    }

    public static void registerAll(Menus menus, TurretService service, RepairService repair, TurretHealth health, Platform platform) {
        RepairButtons r = new RepairButtons(menus, service, repair, health, platform);
        menus.register(Menus.MAIN, "repair", r::button);
    }

    private Button button(MenuSession s, ButtonSpec spec) {
        Turret t = s.turret();
        TurretType type = service.types().get(t.typeId());
        if (!repair.offered(type)) {
            return null;
        }
        Player viewer = s.viewer();
        double missing = health.damageTaken(t);
        double now = health.current(t, type);
        double max = health.max(t, type);
        Object[] ph = {"health", TurretHealth.fmt(now), "max_health", TurretHealth.fmt(max)};
        if (missing <= 0.0001) {
            return Button.display(s.icon(spec, "full", ph));
        }
        RepairService.Quote q = repair.quote(viewer, t, missing);
        RepairService.Denial d = repair.check(viewer, t, missing);
        List<Component> extra = new ArrayList<>();
        Lang lang = s.lang();
        if (q.free()) {
            extra.add(lang.item("repair.price-free", "repair", TurretHealth.fmt(q.health())));
        } else {
            Object amount = repair.purse().price(viewer, q.price());
            extra.add(lang.item(q.partial() ? "repair.price-partial" : "repair.price",
                    "amount", amount, "repair", TurretHealth.fmt(q.health())));
        }
        if (d != null) {
            extra.add(Lang.noItalic(lang.get(d.langKey, "seconds", repair.secondsLeft(t), "amount",
                    repair.purse().price(viewer, q.price()))));
        }
        ItemStack icon = s.icon(spec, d == null ? null : "denied", null, extra, ph);
        double cap = missing;
        return new Button() {
            public ItemStack icon() { return icon; }
            public void click(MenuClick c) {
                if (service.turrets().byId(t.id()) == null) {
                    menus.platformClose(c.player());
                    menus.sounds().refused();
                    menus.lang().send(c.player(), "menu.turret-gone");
                    return;
                }
                if (!service.mayManage(c.player(), t)) {
                    menus.platformClose(c.player());
                    menus.sounds().refused();
                    menus.lang().send(c.player(), "menu.not-yours", "owner", t.ownerName());
                    return;
                }
                if (repair.repair(c.player(), t, cap)) {
                    menus.sounds().own();
                } else {
                    menus.sounds().refused();
                }
                s.open(Menus.MAIN);
            }
        };
    }
}
