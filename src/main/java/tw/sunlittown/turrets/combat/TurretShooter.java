package tw.sunlittown.turrets.combat;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.ironroost.core.UnitKind;
import tw.sunlittown.ironroost.core.UnitRef;
import tw.sunlittown.ironroost.target.Aim;
import tw.sunlittown.ironroost.target.Priority;
import tw.sunlittown.ironroost.target.Shooter;
import tw.sunlittown.ironroost.target.TargetCategory;
import tw.sunlittown.ironroost.target.Targeting;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.rule.TrustedList;
import tw.sunlittown.turrets.type.LevelStats;
import tw.sunlittown.turrets.type.TurretType;

import java.util.UUID;

/** A turret as the shared target rules see it. Made fresh for each scan. */
public record TurretShooter(Turret turret, TurretType type, LevelStats stats) implements Shooter {

    @Override
    public UnitRef ref() {
        return new UnitRef(turret.id(), turret.owner(), UnitKind.TURRET, turret.typeId());
    }

    @Override
    public UUID owner() {
        return turret.owner();
    }

    @Override
    public String typeId() {
        return turret.typeId();
    }

    @Override
    public Targeting targeting() {
        return type.targeting();
    }

    @Override
    public boolean targets(TargetCategory category) {
        return turret.settings().targets(category);
    }

    @Override
    public Priority priority() {
        return turret.settings().priority();
    }

    @Override
    public boolean trusts(UUID player) {
        return TrustedList.contains(turret, player);
    }

    /** True if the gun can tilt far enough to point from the muzzle at the middle of this entity. */
    public boolean reaches(Location muzzle, LivingEntity e) {
        if (type.aimUp() >= 90 && type.aimDown() >= 90) {
            return true;
        }
        Location aim = Aim.point(e);
        double up = Math.toDegrees(Math.atan2(aim.getY() - muzzle.getY(),
                Math.hypot(aim.getX() - muzzle.getX(), aim.getZ() - muzzle.getZ())));
        return up <= type.aimUp() && -up <= type.aimDown();
    }

    @Override
    public double range() {
        return stats.range();
    }
}
