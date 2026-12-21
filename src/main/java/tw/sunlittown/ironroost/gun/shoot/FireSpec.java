package tw.sunlittown.ironroost.gun.shoot;

import tw.sunlittown.ironroost.gun.GunReader;
import tw.sunlittown.ironroost.gun.projectile.ProjectileSpec;

/**
 * The rate of fire, projectiles and spread of a gun's {@code shoot:} section (G02; WeaponMechanics' {@code Shoot},
 * MIT, see NOTICE).
 *
 * @param shotsPerSecond      automatic mode: shots a second while the key is held (1 to 100)
 * @param delayTicks          semi and burst modes: ticks at least between two pulls of the trigger
 * @param burstShots          burst mode: shots per pull
 * @param burstTicks          burst mode: ticks between the shots of one burst
 * @param projectilesPerShot  bullets one shot sends (pellets of a shotgun); one round is used either way
 * @param spread              how far each bullet strays
 * @param projectile          how the bullets fly
 */
public record FireSpec(int shotsPerSecond, int delayTicks, int burstShots, int burstTicks, int projectilesPerShot,
                       SpreadSpec spread, ProjectileSpec projectile) {

    public static final FireSpec DEFAULTS = new FireSpec(10, 0, 3, 2, 1, SpreadSpec.NONE, ProjectileSpec.DEFAULTS);

    public static FireSpec read(GunReader in) {
        FireSpec d = DEFAULTS;
        int sps = in.integer("shoot.shots-per-second", d.shotsPerSecond, 1, 100);
        int delay = in.integer("shoot.delay-between-shots", d.delayTicks, 0, 20 * 60);
        int burstShots = in.integer("shoot.burst.shots", d.burstShots, 1, 100);
        int burstTicks = in.integer("shoot.burst.ticks-between", d.burstTicks, 1, 100);
        int pellets = in.integer("shoot.projectiles-per-shot", d.projectilesPerShot, 1, 100);
        return new FireSpec(sps, delay, burstShots, burstTicks, pellets, SpreadSpec.read(in, "shoot.spread"),
                ProjectileSpec.read(in));
    }
}
