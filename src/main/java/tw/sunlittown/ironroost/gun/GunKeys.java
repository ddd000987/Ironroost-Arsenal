package tw.sunlittown.ironroost.gun;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Which key does what on one gun (plan 6.3). Built from the gun's file by {@link GunTypeLoader}, which refuses two
 * actions on the same trigger ({@link #conflicts}).
 * <p>
 * Routing a pressed key ({@link #actionFor}): while sneaking, an action bound to the sneaking trigger of that key
 * ({@code sneak-swap-hands}) wins; otherwise the action bound to the plain trigger ({@code swap-hands}) runs, sneaking
 * or not. A key with no action is left to the server and to the rest of Ironroost-Arsenal: the swap-hands key then works as
 * the drone hotkey (plan risk R8).
 */
public final class GunKeys {

    /** The bindings when a file names none (plan 6.3). */
    public static final Map<GunAction, GunTrigger> DEFAULTS;

    static {
        Map<GunAction, GunTrigger> d = new EnumMap<>(GunAction.class);
        d.put(GunAction.SHOOT, GunTrigger.RIGHT_CLICK);
        d.put(GunAction.SCOPE, GunTrigger.LEFT_CLICK);
        d.put(GunAction.RELOAD, GunTrigger.DROP);
        d.put(GunAction.SWITCH_MODE, GunTrigger.SWAP_HANDS);
        d.put(GunAction.SWITCH_AMMO, GunTrigger.SNEAK_SWAP_HANDS);
        DEFAULTS = Collections.unmodifiableMap(d);
    }

    private final Map<GunTrigger, GunAction> byTrigger = new EnumMap<>(GunTrigger.class);
    private final Map<GunAction, GunTrigger> byAction = new EnumMap<>(GunAction.class);

    /**
     * Keys from action → trigger. Actions bound to {@link GunTrigger#NONE} (or left out) have no key. If two actions
     * share a trigger, the first in {@link GunAction} order keeps it; {@link #conflicts} lists the clash so the loader
     * can refuse the file.
     */
    public GunKeys(Map<GunAction, GunTrigger> bindings) {
        for (GunAction a : GunAction.values()) {
            GunTrigger t = bindings.get(a);
            if (t == null || t == GunTrigger.NONE) {
                continue;
            }
            byAction.put(a, t);
            byTrigger.putIfAbsent(t, a);
        }
    }

    /** The trigger of an action, or {@link GunTrigger#NONE}. */
    public GunTrigger trigger(GunAction action) {
        return byAction.getOrDefault(action, GunTrigger.NONE);
    }

    /** The action a key starts for a player sneaking or not, if any. */
    public Optional<GunAction> actionFor(GunTrigger.Key key, boolean sneaking) {
        if (sneaking) {
            GunAction a = byTrigger.get(GunTrigger.of(key, true));
            if (a != null) {
                return Optional.of(a);
            }
        }
        return Optional.ofNullable(byTrigger.get(GunTrigger.of(key, false)));
    }

    /** True if some action uses this key (plain or sneaking). */
    public boolean uses(GunTrigger.Key key) {
        return byTrigger.containsKey(GunTrigger.of(key, false)) || byTrigger.containsKey(GunTrigger.of(key, true));
    }

    /** Pairs of actions bound to the same trigger, as "trigger: first, second" (empty when none clash). */
    public List<String> conflicts() {
        Map<GunTrigger, List<String>> users = new EnumMap<>(GunTrigger.class);
        byAction.forEach((action, trigger) -> users.computeIfAbsent(trigger, k -> new java.util.ArrayList<>()).add(action.key()));
        return users.entrySet().stream().filter(e -> e.getValue().size() > 1)
                .map(e -> e.getKey().configName() + ": " + String.join(", ", e.getValue())).toList();
    }

    @Override
    public String toString() {
        return byAction.toString();
    }
}
