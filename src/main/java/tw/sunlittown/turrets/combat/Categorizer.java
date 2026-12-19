package tw.sunlittown.turrets.combat;

import org.bukkit.entity.Ambient;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.WaterMob;
import tw.sunlittown.turrets.config.Targeting;
import tw.sunlittown.turrets.model.TargetCategory;

/** Puts an entity in one of the four target groups, or none if it must never be shot. */
public final class Categorizer {

    private Categorizer() {
    }

    /** The group, or null if the entity's type is in {@code excluded-entity-types}. */
    public static TargetCategory of(LivingEntity e, Targeting t) {
        if (e instanceof Player) {
            return TargetCategory.PLAYERS;
        }
        String type = e.getType() == null ? "" : e.getType().name();
        if (t.excludedEntityTypes().contains(type)) {
            return null;
        }
        TargetCategory override = t.categoryOverrides().get(type);
        if (override != null) {
            return override;
        }
        if (e instanceof Enemy) {
            return TargetCategory.MONSTERS;
        }
        if (e instanceof Animals || e instanceof WaterMob || e instanceof Ambient) {
            return TargetCategory.ANIMALS;
        }
        return TargetCategory.OTHERS;
    }
}
