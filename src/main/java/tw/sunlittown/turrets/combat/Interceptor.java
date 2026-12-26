package tw.sunlittown.turrets.combat;

import org.bukkit.Location;
import tw.sunlittown.ironroost.target.AirThreat;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.type.LevelStats;
import tw.sunlittown.turrets.type.TurretType;

/** An attack that also shoots down things in the air that aren't creatures; those come before its normal targets. */
public interface Interceptor extends AttackBehavior {

    /** What the turret should turn to now, or null: the nearest one that threatens it and that it can see. */
    AirThreat threat(Turret turret, TurretType type, LevelStats stats, Location muzzle, long now);

    /** How many ordinary shots the next one at it counts for, or 0 while it can't be fired: the turret only turns to it. */
    int interceptCost(Turret turret, TurretType type, LevelStats stats, Location muzzle, AirThreat threat);

    /** Fires that shot at it ({@link FireContext#targets()} is empty). */
    void intercept(FireContext ctx, AirThreat threat);

    /** Ticks between two such shots. */
    int interceptTicks(TurretType type);
}
