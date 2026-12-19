package tw.sunlittown.turrets.platform;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.turrets.type.TurretType;

/** Particles and sounds. */
public interface Effects {
    void shoot(TurretType type, Location muzzle);

    void beam(TurretType type, Location from, LivingEntity target, boolean hit);

    /** A sound at a block (an empty name plays nothing). */
    void sound(tw.sunlittown.turrets.model.BlockPos pos, String sound, float volume, float pitch);
}
