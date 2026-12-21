package tw.sunlittown.ironroost.gun.scope;

import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.gun.ZoomMath;

/**
 * Zoom with a movement speed modifier ({@link ZoomMethod#ATTRIBUTE}, plan 6.4): Paper API only, so it works on every
 * server; the player slows down while zoomed and the view gets at most about 1.8x narrower ({@link ZoomMath}). The
 * modifier is transient, so it is never saved with the player.
 */
public final class AttributeZoom implements ZoomDriver {

    /** The modifier's key. */
    public static final NamespacedKey KEY = new NamespacedKey("ironroost", "gun_zoom");

    private final ZoomNightVision night;
    private final java.util.function.Function<Player, AttributeInstance> speedOf;

    public AttributeZoom(ZoomNightVision night) {
        this(night, p -> p.getAttribute(Attribute.MOVEMENT_SPEED));
    }

    /** With where a player's movement speed attribute is (tests have no attribute registry). */
    public AttributeZoom(ZoomNightVision night, java.util.function.Function<Player, AttributeInstance> speedOf) {
        this.night = night;
        this.speedOf = speedOf;
    }

    @Override
    public ZoomMethod method() {
        return ZoomMethod.ATTRIBUTE;
    }

    @Override
    public void zoom(Player p, double level) {
        AttributeInstance speed = speedOf.apply(p);
        if (speed == null) {
            return;
        }
        speed.removeModifier(KEY);
        if (level >= ZoomMath.MIN_LEVEL) {
            double m = ZoomMath.attributeModifier(Math.min(ZoomMath.MAX_LEVEL, level));
            if (m != 0) {
                speed.addTransientModifier(new AttributeModifier(KEY, m, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
            }
        }
    }

    @Override
    public void nightVision(Player p, boolean on) {
        night.set(p, on);
    }

    @Override
    public void restore(Player p) {
        AttributeInstance speed = speedOf.apply(p);
        if (speed != null && speed.getModifier(KEY) != null) {
            speed.removeModifier(KEY);
        }
        night.restore(p);
    }
}
