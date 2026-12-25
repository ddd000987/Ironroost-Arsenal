package tw.sunlittown.ironroost.gun;

import com.destroystokyo.paper.entity.ai.Goal;
import com.destroystokyo.paper.entity.ai.GoalKey;
import com.destroystokyo.paper.entity.ai.GoalType;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Mob;
import org.bukkit.entity.PiglinAbstract;
import org.bukkit.entity.memory.MemoryKey;

import java.util.EnumSet;
import java.util.List;

/**
 * Keeps a mob where it is: a goal that comes before all of its own and does nothing, and no speed, for the mobs that
 * don't think in goals (piglins, villagers). Neither is saved with the mob.
 */
final class StandStill implements Goal<Mob> {

    private static final NamespacedKey SPEED = new NamespacedKey(ModelMode.NAMESPACE, "dazed");
    private static final List<Attribute> SPEEDS = List.of(Attribute.MOVEMENT_SPEED, Attribute.FLYING_SPEED);
    /** The game's own goals start at 0; a lower number goes first. */
    private static final int FIRST = -1;

    private final Mob mob;
    private final GoalKey<Mob> key;
    private final EnumSet<GoalType> types;

    private StandStill(Mob mob, String name, EnumSet<GoalType> types) {
        this.mob = mob;
        this.key = GoalKey.of(Mob.class, new NamespacedKey(ModelMode.NAMESPACE, name));
        this.types = types;
    }

    /** Holds a mob until what is returned is run. */
    static Runnable hold(Mob mob) {
        // the server keeps goals that pick a target in a list of their own, so that takes a second one
        List<StandStill> goals = List.of(
                new StandStill(mob, "dazed", EnumSet.of(GoalType.MOVE, GoalType.LOOK, GoalType.JUMP)),
                new StandStill(mob, "dazed_target", EnumSet.of(GoalType.TARGET)));
        mob.getPathfinder().stopPathfinding();
        if (mob instanceof PiglinAbstract) {
            mob.setMemory(MemoryKey.ANGRY_AT, null); // they keep a grudge apart from their target
        }
        goals.forEach(g -> Bukkit.getMobGoals().addGoal(mob, FIRST, g));
        for (Attribute a : SPEEDS) {
            AttributeInstance speed = mob.getAttribute(a);
            if (speed != null) {
                speed.removeModifier(SPEED);
                speed.addTransientModifier(new AttributeModifier(SPEED, -1, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
            }
        }
        return () -> {
            goals.forEach(g -> Bukkit.getMobGoals().removeGoal(mob, g));
            for (Attribute a : SPEEDS) {
                AttributeInstance speed = mob.getAttribute(a);
                if (speed != null) {
                    speed.removeModifier(SPEED);
                }
            }
        };
    }

    @Override
    public boolean shouldActivate() {
        return true;
    }

    @Override
    public void tick() {
        if (mob instanceof Creeper creeper && creeper.getFuseTicks() > 0) {
            creeper.setFuseTicks(0); // one that was swelling would go on by itself
        }
    }

    @Override
    public GoalKey<Mob> getKey() {
        return key;
    }

    @Override
    public EnumSet<GoalType> getTypes() {
        return types;
    }
}
