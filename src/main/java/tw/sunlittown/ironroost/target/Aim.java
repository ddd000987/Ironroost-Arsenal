package tw.sunlittown.ironroost.target;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;

/** Where units aim at an entity. */
public final class Aim {

    private Aim() {
    }

    /** The middle of the entity's body. */
    public static Location point(LivingEntity e) {
        return e.getLocation().clone().add(0, e.getHeight() * 0.5, 0);
    }
}
