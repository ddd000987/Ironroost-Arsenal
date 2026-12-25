package tw.sunlittown.ironroost.gun.explode;

import tw.sunlittown.ironroost.gun.GunPart;
import tw.sunlittown.ironroost.gun.GunReader;

/**
 * Throwing and how explosive projectiles fly: {@code shoot.consume-item}, {@code item.stack-size},
 * {@code shoot.projectile.entity-collisions} and {@code shoot.projectile.bounce} (WeaponMechanics'
 * {@code Consume_Item_On_Shoot}, {@code Disable_Entity_Collisions} and {@code Bouncy}, MIT, see NOTICE).
 *
 * @param consumeItem      true = every throw uses up one of the items in hand (a grenade); the magazine and reload
 *                         aren't used
 * @param stackSize        how many such items stack in one slot (1 for guns that aren't used up)
 * @param entityCollisions false = the projectile flies through living entities (a grenade doesn't stop on someone)
 * @param bounce           how it bounces off blocks and rolls; {@link Bounce#NONE} = it stops where it hits
 * @param sticky           true = it sticks where it hits: to a block, or to a living entity it then moves with
 *                         (WeaponMechanics' {@code Sticky}, MIT; a sticky grenade)
 */
public record ThrowSpec(boolean consumeItem, int stackSize, boolean entityCollisions, Bounce bounce, boolean sticky) {

    /** A throw that doesn't stick. */
    public ThrowSpec(boolean consumeItem, int stackSize, boolean entityCollisions, Bounce bounce) {
        this(consumeItem, stackSize, entityCollisions, bounce, false);
    }

    /**
     * @param maxBounces       bounces before it stops (-1 = as many as it likes)
     * @param speedKept        share of the speed along the face it hits that it keeps (WeaponMechanics'
     *                         {@code Default_Speed_Multiplier})
     * @param reboundKept      share of the speed into that face it comes back with
     * @param rollSpeedKept    share of the speed kept each tick while rolling on the ground (0 = it doesn't roll)
     * @param rollStartPerTick below this speed (blocks a tick) a landing turns into rolling instead of a bounce
     */
    public record Bounce(boolean enabled, int maxBounces, double speedKept, double reboundKept,
                         double rollSpeedKept, double rollStartPerTick) {
        public static final Bounce NONE = new Bounce(false, 0, 0, 0, 0, 0);
    }

    public static final ThrowSpec NONE = new ThrowSpec(false, 1, true, Bounce.NONE);

    public static final GunPart<ThrowSpec> PART = new GunPart<>() {
        public Class<ThrowSpec> type() {
            return ThrowSpec.class;
        }

        public ThrowSpec read(GunReader in) {
            boolean consume = in.bool("shoot.consume-item", false);
            int stack = 1;
            if (in.has("item.stack-size")) {
                if (consume) {
                    stack = in.integer("item.stack-size", 1, 1, 64);
                } else {
                    in.warn("item.stack-size", in.value("item.stack-size"),
                            "only guns with shoot.consume-item: true stack (each other gun keeps its own magazine); using 1");
                }
            }
            if (consume && in.has("reload.ammo") && !in.strings("reload.ammo").equals(java.util.List.of("none"))) {
                in.warn("reload.ammo", in.value("reload.ammo"),
                        "is not used by a gun with shoot.consume-item: true (each throw uses up the item itself)");
            }
            boolean collide = in.bool("shoot.projectile.entity-collisions", true);
            Bounce bounce = Bounce.NONE;
            String b = "shoot.projectile.bounce.";
            if (in.has("shoot.projectile.bounce")) {
                double kept = in.number(b + "speed-multiplier", 0.45, 0, 1);
                bounce = new Bounce(in.bool(b + "enabled", true), in.integer(b + "max-bounces", -1, -1, 1000),
                        kept, in.number(b + "rebound-multiplier", kept, 0, 1), in.number(b + "roll-speed-multiplier", 0.8, 0, 1),
                        in.number(b + "roll-start-speed", 6, 0, 100) / 20.0);
            }
            boolean sticky = in.bool("shoot.projectile.sticky", false);
            if (sticky && bounce.enabled()) {
                in.warn("shoot.projectile.sticky", true, "a sticky projectile doesn't bounce; bounce is ignored");
                bounce = Bounce.NONE;
            }
            if (!consume && !collide && !bounce.enabled() && !sticky && stack == 1
                    && !in.has("shoot.projectile.entity-collisions")) {
                return NONE;
            }
            return new ThrowSpec(consume, stack, collide, bounce, sticky);
        }
    };
}
