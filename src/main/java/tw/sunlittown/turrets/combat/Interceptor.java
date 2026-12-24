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

    /** True if the gun reaches it from there; until then the turret only turns to it. */
    boolean inReach(TurretType type, LevelStats stats, Location muzzle, AirThreat threat);

    /** Fires one shot at it ({@link FireContext#targets()} is empty). */
    void intercept(FireContext ctx, AirThreat threat);

    /** Ticks between two such shots. */
    int interceptTicks(TurretType type);
}
