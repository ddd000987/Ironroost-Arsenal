package tw.sunlittown.turrets.combat;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.turrets.model.TargetCategory;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.type.LevelStats;
import tw.sunlittown.turrets.type.TurretType;

/** One candidate target as seen by one turret. */
public record TargetContext(Turret turret, TurretType type, LevelStats stats, LivingEntity candidate,
                            TargetCategory category, double distanceSquared, Location muzzle) {
}
