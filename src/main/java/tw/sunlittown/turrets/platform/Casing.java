package tw.sunlittown.turrets.platform;

/**
 * An empty cartridge case a unit's gun throws out with a shot. Only a resource pack gives it a model: it goes by its mark
 * on an item that looks like nothing, so nobody without the pack (or with a style that has no cases) sees anything.
 */
public enum Casing {
    /** The machine-gun turret's rounds. */
    RIFLE("casing_rifle", 0.26f, 0.11, 0.13, 34, 16),
    /** The same from the machine-gun drone: as wide as one of its barrels, and thrown low, past the arms of its propellers. */
    DRONE_RIFLE("casing_rifle", 0.07f, 0.07, 0.04, 38, 16),
    /** The anti-air turret's: as wide as its finer barrels, and thrown flat, below its launch tubes. */
    ANTI_AIR("casing_rifle", 0.2f, 0.13, 0.02, 34, 16),
    /** The rapid turret's light shells. */
    LIGHT("casing_light", 0.43f, 0.10, 0.13, 27, 16),
    /** The siege turret's bombs: heavy, it drops behind the gun turning end over end. */
    HEAVY("casing_heavy", 0.6f, 0.07, 0.09, 13, 20);

    /** What every case falls faster by each tick (blocks). */
    static final double GRAVITY = 0.035;

    private final String model;
    private final float scale;
    private final double out;
    private final double up;
    private final double spin;
    private final int life;

    Casing(String model, float scale, double out, double up, double spin, int life) {
        this.model = model;
        this.scale = scale;
        this.out = out;
        this.up = up;
        this.spin = spin;
        this.life = life;
    }

    /** The custom model data string the pack knows it by. */
    public String mark() {
        return "ironroost:projectile/" + model;
    }

    /** Its size: 1 draws 16 model units as one block. */
    public float scale() {
        return scale;
    }

    /** How fast it leaves sideways and upwards (blocks a tick). */
    double out() {
        return out;
    }

    double up() {
        return up;
    }

    /** Degrees it turns in a tick. */
    double spin() {
        return spin;
    }

    /** Ticks it is seen: long enough to reach the ground from a turret. */
    int life() {
        return life;
    }
}
