package tw.sunlittown.turrets.platform;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.turrets.type.TurretType;

/** Particles and sounds. */
public interface Effects {
    void shoot(TurretType type, Location muzzle);

    /** A shot of a gun that has been firing without a stop for {@code firingFor} ticks. */
    default void shoot(TurretType type, Location muzzle, int firingFor) {
        shoot(type, muzzle);
    }

    /** A gun that fired without a stop has fallen silent, or a beam has gone out. */
    default void stopped(TurretType type, Location muzzle) {
    }

    /** The same for a unit that has no turret type (a drone). */
    default void stopped(TurretType.Effects effects, String where, Location muzzle) {
    }

    /** The next piece (from 0) of the sound a beam makes all the time it is on. */
    default void hum(TurretType type, Location muzzle, int piece) {
    }

    /** The same for a unit that has no turret type (a drone). */
    default void hum(TurretType.Effects effects, String where, Location muzzle, int piece) {
    }

    void beam(TurretType type, Location from, LivingEntity target, boolean hit);

    /** The sound of a hit, without a line. */
    default void struck(TurretType type, LivingEntity target) {
    }

    /** The same for a unit that has no turret type (a drone). */
    default void struck(TurretType.Effects effects, String where, LivingEntity target) {
    }

    /** The line of a shot at something that isn't a creature. */
    default void beam(TurretType type, Location from, Location to, boolean hit) {
    }

    /** The sound of a shot of this weapon, whose name the resource pack may know. */
    default void shoot(String weaponId, TurretType.Effects effects, Location muzzle) {
    }

    /** The sound of a shot leaving a unit that has no turret type (a drone); {@code where} names its file for warnings. */
    default void shoot(TurretType.Effects effects, String where, Location muzzle) {
    }

    /** The line of a shot of a unit that has no turret type (a drone). */
    default void beam(TurretType.Effects effects, String where, Location from, LivingEntity target, boolean hit) {
    }

    /** The line of such a shot at something that isn't a creature. */
    default void beam(TurretType.Effects effects, String where, Location from, Location to, boolean hit) {
    }

    /** A sound at a block (an empty name plays nothing). */
    void sound(tw.sunlittown.turrets.model.BlockPos pos, String sound, float volume, float pitch);
}
