package tw.sunlittown.ironroost;

import org.bukkit.entity.LivingEntity;
import tw.sunlittown.ironroost.api.UnitView;
import tw.sunlittown.ironroost.api.event.UnitDamageEvent;
import tw.sunlittown.turrets.platform.Platform;

import java.util.function.Supplier;

/** Lets other plugins have their say on a hit of a turret or drone ({@link UnitDamageEvent}). */
public final class UnitDamage {

    private UnitDamage() {
    }

    /**
     * The damage to deal, or NaN if the hit was refused (cancelled, or its damage set to 0). The unit's picture is only
     * taken when somebody listens.
     */
    public static double ask(Platform platform, Supplier<UnitView> unit, LivingEntity target, double damage) {
        if (!(damage > 0) || !platform.listening(UnitDamageEvent.getHandlerList())) {
            return damage;
        }
        UnitDamageEvent e = platform.callEvent(new UnitDamageEvent(unit.get(), target, damage));
        return e.isCancelled() || !(e.damage() > 0) ? Double.NaN : e.damage();
    }
}
