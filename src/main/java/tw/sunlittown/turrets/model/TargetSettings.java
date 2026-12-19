package tw.sunlittown.turrets.model;

import tw.sunlittown.ironroost.target.Priority;
import tw.sunlittown.ironroost.target.TargetCategory;

import java.util.EnumMap;
import java.util.Map;

/** The per-turret switches a player changes in the options menu. */
public final class TargetSettings {

    private boolean enabled;
    private final EnumMap<TargetCategory, Boolean> targets = new EnumMap<>(TargetCategory.class);
    private Priority priority;

    public TargetSettings(boolean enabled, Map<TargetCategory, Boolean> targets, Priority priority) {
        this.enabled = enabled;
        for (TargetCategory c : TargetCategory.values()) {
            this.targets.put(c, targets.getOrDefault(c, false));
        }
        this.priority = priority;
    }

    public TargetSettings copy() {
        return new TargetSettings(enabled, targets, priority);
    }

    public boolean enabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean targets(TargetCategory category) {
        return targets.get(category);
    }

    public void setTargets(TargetCategory category, boolean value) {
        targets.put(category, value);
    }

    public Priority priority() {
        return priority;
    }

    public void setPriority(Priority priority) {
        this.priority = priority;
    }
}
