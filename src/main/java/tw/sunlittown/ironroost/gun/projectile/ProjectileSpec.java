package tw.sunlittown.ironroost.gun.projectile;

import tw.sunlittown.ironroost.gun.GunReader;
import tw.sunlittown.turrets.platform.Tracer;

import java.util.Locale;

/**
 * How a gun's bullets fly ({@code shoot.projectile-speed} and {@code shoot.projectile:}; WeaponMechanics'
 * {@code Projectile_Settings}, MIT, see NOTICE). Fast bullets ({@link #hitscan}) hit at once along a straight line;
 * slower ones are simulated tick by tick with gravity and drag, as WeaponMechanics does: each tick the vertical speed
 * drops by {@code gravity / 200} blocks, then the speed is multiplied by {@code drag}, then the bullet moves.
 *
 * @param speed       blocks a second when fired
 * @param gravity     WeaponMechanics' units (9.8 is a real bullet's drop; 0 flies straight)
 * @param drag        speed kept each tick, 0 to 1 (1 never slows)
 * @param size        the bullet's width in blocks, for hitting entities
 * @param range       blocks a bullet flies at most
 * @param maxTicks    ticks a simulated bullet lives at most
 * @param trail       what is seen along the bullet's path: {@link Tracer} (a flying dot of light), which may be
 *                    followed by its color ({@code tracer #FFE08A}), or a particle ("" draws nothing)
 * @param look        how a simulated bullet is shown besides its trail
 * @param lookItem    the item shown by {@link Look#ITEM}
 * @param pierce      living entities a bullet goes through before it stops (0 = it stops at the first)
 * @param pierceDamage share of the damage kept after each entity it went through
 * @param ricochet    times a bullet glances off a block before it stops (0 = it stops at the first block)
 * @param ricochetSpeed share of the speed (and, for bullets that hit at once, of the range left) kept on each ricochet
 */
public record ProjectileSpec(double speed, double gravity, double drag, double size, double range, int maxTicks,
                             String trail, Look look, String lookItem, int pierce, double pierceDamage, int ricochet,
                             double ricochetSpeed) {

    /** A projectile that stops at the first thing it hits (no piercing, no ricochets). */
    public ProjectileSpec(double speed, double gravity, double drag, double size, double range, int maxTicks,
                          String trail, Look look, String lookItem) {
        this(speed, gravity, drag, size, range, maxTicks, trail, look, lookItem, 0, 1, 0, 1);
    }

    /** At this speed (blocks a second) or faster a bullet hits at once. */
    public static final double HITSCAN_SPEED = 60;

    public static final ProjectileSpec DEFAULTS = new ProjectileSpec(80, 9.8, 0.99, 0.1, 128, 600, Tracer.NAME, Look.NONE,
            "iron_nugget");

    /** How a simulated bullet looks in flight. */
    public enum Look {
        /** Only its trail. */
        NONE,
        /** An item display that follows the bullet. */
        ITEM,
        /** The gun's own item follows it, with its model from the resource pack (a thrown grenade). */
        GUN;

        static Look parse(String s) {
            try {
                return valueOf(s.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
    }

    /** True if bullets hit at once instead of flying. */
    public boolean hitscan() {
        return speed >= HITSCAN_SPEED;
    }

    /** Blocks a tick at the start. */
    public double speedPerTick() {
        return speed / 20.0;
    }

    /** This projectile with another speed (an airstrike's bombs fall at their own speed). */
    public ProjectileSpec withSpeed(double newSpeed) {
        return new ProjectileSpec(newSpeed, gravity, drag, size, range, maxTicks, trail, look, lookItem, pierce,
                pierceDamage, ricochet, ricochetSpeed);
    }

    /** This projectile, shown as an item. */
    public ProjectileSpec shownAs(String item) {
        return new ProjectileSpec(speed, gravity, drag, size, range, maxTicks, trail, Look.ITEM, item, pierce,
                pierceDamage, ricochet, ricochetSpeed);
    }

    /** Vertical blocks a tick taken away each tick. */
    public double gravityPerTick() {
        return gravity / 200.0;
    }

    public static ProjectileSpec read(GunReader in) {
        ProjectileSpec d = DEFAULTS;
        double speed = in.number("shoot.projectile-speed", d.speed, 1, 2000);
        String p = "shoot.projectile.";
        double gravity = in.number(p + "gravity", d.gravity, 0, 200);
        double drag = in.number(p + "drag", d.drag, 0, 1);
        double size = in.number(p + "size", d.size, 0, 3);
        double range = in.number(p + "range", d.range, 1, 512);
        int maxTicks = in.integer(p + "max-ticks", d.maxTicks, 1, 20 * 60);
        String trail = in.string(p + "trail", d.trail).trim();
        if (trail.toLowerCase(Locale.ROOT).startsWith(Tracer.NAME) && Tracer.color(trail) < 0) {
            in.warn(p + "trail", trail, "must be tracer or tracer #RRGGBB; using tracer");
            trail = Tracer.NAME;
        }
        String lookText = in.string(p + "look", "none");
        Look look = Look.parse(lookText);
        if (look == null) {
            in.warn(p + "look", lookText, "must be none, item or gun; using none");
            look = Look.NONE;
        }
        String item = in.string(p + "look-item", d.lookItem).trim();
        // bullets that go through entities and glance off blocks (WeaponMechanics' Through and Bouncy, MIT)
        int pierce = in.integer(p + "pierce.entities", 0, 0, 32);
        double pierceDamage = in.number(p + "pierce.damage-multiplier", 0.75, 0, 1);
        int ricochet = in.integer(p + "ricochet.max-bounces", 0, 0, 16);
        double ricochetSpeed = in.number(p + "ricochet.speed-multiplier", 0.6, 0.05, 1);
        return new ProjectileSpec(speed, gravity, drag, size, range, maxTicks, trail, look, item, pierce, pierceDamage,
                ricochet, ricochetSpeed);
    }
}
