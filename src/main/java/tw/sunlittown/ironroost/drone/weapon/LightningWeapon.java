package tw.sunlittown.ironroost.drone.weapon;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import tw.sunlittown.ironroost.combat.DamageResult;
import tw.sunlittown.ironroost.combat.Impact;
import tw.sunlittown.ironroost.target.Aim;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The lightning drone ({@code lightning}): each action calls down one bolt on its target. The bolt itself is only a
 * picture and a sound (it never hurts or lights anything on its own). The discharge hits the target and everyone
 * within {@code splash-radius} of it that the rules allow there, each once and with the same damage roll, in the
 * owner's name; the target itself must pass the rules again too. A target really hit may be set alight and, if it is a
 * player, given the {@code on-hit} effects. With {@code blast-chance} a blast follows: its look and sound only, unless
 * {@code break-blocks} or {@code set-fire} is on. Paid for once per discharge.
 *
 * <p>Its behaviour is rewritten from the lightning drone of MathiasMC's BattleDrones (GPL-3.0); no file was copied whole.
 */
public final class LightningWeapon implements DroneWeapon {

    public static final String ID = "lightning";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public int fire(DroneShot shot) {
        if (!shot.targets().isEmpty()) {
            shot.shootEffect();
        }
        int hits = 0;
        for (LivingEntity target : shot.targets()) {
            Location at = Aim.point(target);
            shot.visuals().lightning(target.getLocation());
            shot.fired(); // the discharge started: paid for, whatever it reaches
            double damage = shot.values().rollDamage(shot.random());
            double radius = Math.max(0, shot.number(ID, "splash-radius", 1.3));
            Impact impact = new Impact(0);
            Set<LivingEntity> victims = new LinkedHashSet<>();
            victims.add(target);
            if (radius > 0) {
                for (LivingEntity e : shot.nearby(target.getLocation(), radius)) {
                    if (Hits.near(e, target.getLocation(), radius)) {
                        victims.add(e);
                    }
                }
            }
            for (LivingEntity e : victims) {
                if (!impact.first(e.getUniqueId()) || !shot.mayHit(e, at, Hits.splash(shot, ID), target)) {
                    continue;
                }
                DamageResult r = shot.strike(e, damage, at);
                if (r.effective()) {
                    hits++;
                }
                if (e == target) {
                    Hits.ignite(shot, ID, e, r);
                    Hits.onHit(shot, ID, e, r);
                }
            }
            double blast = shot.number(ID, "blast-chance", 0);
            if (blast > 0 && (blast >= 1 || shot.random().nextDouble() < blast)) {
                Hits.blast(shot, ID, target.getLocation(), target, impact, false);
            }
        }
        return hits;
    }
}
