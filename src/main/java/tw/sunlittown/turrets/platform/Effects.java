package tw.sunlittown.turrets.platform;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.turrets.type.TurretType;

/** Particles and sounds. */
public interface Effects {
    void shoot(TurretType type, Location muzzle);

    void beam(TurretType type, Location from, LivingEntity target, boolean hit);

    /** The sound of a shot leaving a unit that has no turret type (a drone); {@code where} names its file for warnings. */
    default void shoot(TurretType.Effects effects, String where, Location muzzle) {
    }

    /** The line of a shot of a unit that has no turret type (a drone). */
    default void beam(TurretType.Effects effects, String where, Location from, LivingEntity target, boolean hit) {
    }

    /** A sound at a block (an empty name plays nothing). */
    void sound(tw.sunlittown.turrets.model.BlockPos pos, String sound, float volume, float pitch);
}
