package tw.sunlittown.ironroost.gun.scope;

import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import tw.sunlittown.ironroost.gun.ZoomMath;

/**
 * Zoom with the walk speed ({@link ZoomMethod#WALKSPEED}, plan 6.4; found in the G00 review): Paper API only and no
 * slowdown. {@code Player#setWalkSpeed} sets the abilities walk speed the client divides by (which narrows the view
 * like WeaponMechanics' packet) and the movement speed attribute's base value together; a transient {@code ADD_NUMBER}
 * modifier puts the attribute back where it was, so the player keeps their speed.
 * <p>
 * Paper's code (checked at Paper b714792): {@code CraftPlayer#setWalkSpeed} accepts -1 to 1 and sets both values;
 * the attribute is only kept within its limits after the modifiers are added, so a negative base with the modifier
 * still gives the normal speed; the "moved too quickly" check allows at least 100 blocks a tick whatever the walk
 * speed, so nobody is kicked. Not tried on a client yet, so it is opt-in.
 * <p>
 * The walk speed is saved with the player. The walk speed before the zoom (and the one set) are kept in the player's
 * persistent data first, so the next join can put it back after a crash ({@link #restore}). When something else changed
 * the walk speed during the zoom (another plugin's /speed), that change is kept.
 */
public final class WalkSpeedZoom implements ZoomDriver {

    /** Where the walk speeds before and during a zoom are kept, so a crash can be undone. */
    public interface Memo {
        /** {walk speed before the zoom, walk speed set}, or null when no zoom is open. */
        float[] get(Player p);

        void put(Player p, float before, float set);

        void clear(Player p);
    }

    /** The modifier's key (the same as {@link AttributeZoom}'s: only one method is used at a time). */
    public static final NamespacedKey KEY = AttributeZoom.KEY;

    private final Memo memo;
    private final ZoomNightVision night;
    private final java.util.function.Function<Player, AttributeInstance> speedOf;

    /** With where the walk speeds are kept and where a player's movement speed attribute is (for tests). */
    public WalkSpeedZoom(Memo memo, ZoomNightVision night, java.util.function.Function<Player, AttributeInstance> speedOf) {
        this.memo = memo;
        this.night = night;
        this.speedOf = speedOf;
    }

    public WalkSpeedZoom(ZoomNightVision night) {
        this(new PlayerDataMemo(), night, p -> p.getAttribute(Attribute.MOVEMENT_SPEED));
    }

    @Override
    public ZoomMethod method() {
        return ZoomMethod.WALKSPEED;
    }

    @Override
    public void zoom(Player p, double level) {
        AttributeInstance speed = speedOf.apply(p);
        if (speed == null) {
            return;
        }
        if (level < ZoomMath.MIN_LEVEL) {
            end(p, speed);
            return;
        }
        float[] open = memo.get(p);
        float before = open == null ? p.getWalkSpeed() : open[0];
        double real = speed.getValue(); // the modifier keeps it as it was before the zoom
        double reachable = ZoomMath.walkSpeedLevel(Math.min(ZoomMath.MAX_LEVEL, level), real);
        if (reachable <= ZoomMath.MIN_LEVEL + 1e-9) {
            end(p, speed);
            return;
        }
        float set = (float) (2.0 * ZoomMath.abilitiesWalkSpeedFor(reachable, real));
        if (!Float.isFinite(set) || Math.abs(set) > 1f) {
            end(p, speed);
            return;
        }
        memo.put(p, before, set); // first, so that a save with the new walk speed always carries the old one
        speed.removeModifier(KEY);
        p.setWalkSpeed(set);
        double offset = before / 2.0 - set / 2.0;
        if (offset != 0) {
            speed.addTransientModifier(new AttributeModifier(KEY, offset, AttributeModifier.Operation.ADD_NUMBER));
        }
    }

    private void end(Player p, AttributeInstance speed) {
        float[] open = memo.get(p);
        speed.removeModifier(KEY);
        if (open == null) {
            return;
        }
        if (Math.abs(p.getWalkSpeed() - open[1]) < 1e-4f) {
            p.setWalkSpeed(clamp(open[0]));
        } // else: something else set the walk speed during the zoom; keep theirs
        memo.clear(p);
    }

    @Override
    public void nightVision(Player p, boolean on) {
        night.set(p, on);
    }

    @Override
    public void restore(Player p) {
        AttributeInstance speed = speedOf.apply(p);
        if (speed != null) {
            end(p, speed);
        }
        night.restore(p);
    }

    private static float clamp(float f) {
        return Float.isFinite(f) ? Math.max(-1f, Math.min(1f, f)) : 0.2f;
    }

    /** The walk speeds in the player's persistent data, saved with the player. */
    static final class PlayerDataMemo implements Memo {
        static final NamespacedKey BEFORE = new NamespacedKey("ironroost", "gun_zoom_walk_before");
        static final NamespacedKey SET = new NamespacedKey("ironroost", "gun_zoom_walk_set");

        public float[] get(Player p) {
            PersistentDataContainer d = p.getPersistentDataContainer();
            Float before = d.get(BEFORE, PersistentDataType.FLOAT);
            Float set = d.get(SET, PersistentDataType.FLOAT);
            return before == null || set == null ? null : new float[] {before, set};
        }

        public void put(Player p, float before, float set) {
            PersistentDataContainer d = p.getPersistentDataContainer();
            d.set(BEFORE, PersistentDataType.FLOAT, before);
            d.set(SET, PersistentDataType.FLOAT, set);
        }

        public void clear(Player p) {
            PersistentDataContainer d = p.getPersistentDataContainer();
            d.remove(BEFORE);
            d.remove(SET);
        }
    }
}
