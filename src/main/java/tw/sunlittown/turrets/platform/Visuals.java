package tw.sunlittown.turrets.platform;

import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import tw.sunlittown.turrets.model.BlockPos;

import java.util.Collection;
import java.util.UUID;

/** Things players only look at: flying shells, blasts, damage numbers and the turning turret heads. */
public interface Visuals {

    /**
     * How a shell or missile looks in flight. item "NONE" = no item, only the trail. {@code look} is the bundled
     * projectile it is, which a resource pack may give a model; null for an item the server's files chose.
     */
    record ShellStyle(String item, String itemModel, ProjectileLook look, float scale, String trailParticle) {
    }

    /** A projectile that is shown while something else moves it. */
    interface Shown {
        Shown NOTHING = new Shown() {
            public void move(Location to) {
            }

            public void remove() {
            }
        };

        void move(Location to);

        void remove();

        /** Puts the flame of a motor behind it, which goes where it goes. */
        default void burn() {
        }
    }

    /**
     * What is seen of a unit's shots besides its shells. {@code casings}: guns throw out empty cases, at most
     * {@code casingsPerUnit} of one unit at a time and {@code mostInAir} on the whole server, and only for players at most
     * {@code viewDistance} blocks away. {@code flashes}: fire is seen at the muzzle.
     */
    record ShotStyle(boolean casings, int casingsPerUnit, int mostInAir, double viewDistance, boolean flashes) {
        public static final ShotStyle DEFAULT = new ShotStyle(true, 10, 120, 32, true);
        public static final ShotStyle NONE = new ShotStyle(false, 0, 0, 0, false);
    }

    /** When a shot lights up what is around its muzzle. */
    enum LightMode {
        NONE,
        /** With every shot of a slow gun, and about three times a second while a fast one fires. */
        PULSE,
        /** With every shot. */
        EVERY_SHOT,
        /** All the time a gun fires, and a moment with a shot of a slow one. */
        STEADY
    }

    /**
     * The light of a muzzle flash, seen by players at most {@code viewDistance} blocks away; at most {@code most} on the
     * whole server at a time.
     */
    record LightStyle(LightMode mode, double viewDistance, int most) {
        public static final LightStyle DEFAULT = new LightStyle(LightMode.STEADY, 32, 24);
    }

    default void shotStyle(ShotStyle style) {
    }

    /** A unit's gun throws out an empty case at a place, the way that location looks. */
    default void casing(UUID unit, Casing kind, Location at) {
    }

    /** Fire at a unit's muzzle, {@code size} blocks long, the way that location looks. */
    default void flash(UUID unit, Location at, double size) {
    }

    /** The same for everyone but {@code pilot}, who sees it from their drone ({@code DroneSeats.Seat#flash}). */
    default void flash(UUID unit, Location at, double size, UUID pilot) {
        flash(unit, at, size);
    }

    /**
     * A hit lands on somebody's shield: a sheet {@code size} blocks high that faces the way the location looks and fades at
     * once. {@code wearer} doesn't see it, for whom it would fill the screen.
     */
    default void barrier(Location at, double size, UUID wearer) {
    }

    /** A pale blue ring spreads over the ground from a place, {@code radius} blocks in half a second. */
    default void wave(Location at, double radius) {
    }

    default void lightStyle(LightStyle style) {
    }

    /**
     * The flash of a shot lights up what is around it: {@code level} is a light level of the game (1 to 15).
     * {@code pause}: ticks to the shooter's next shot if it goes on firing; 0 for one that fires shot by shot.
     */
    default void light(UUID shooter, Location at, int level, int pause) {
    }

    /** Shows a projectile that flies along {@code motion}, until it is removed. The trail is up to whoever moves it. */
    default Shown show(Location at, org.bukkit.util.Vector motion, ShellStyle style) {
        return Shown.NOTHING;
    }

    /**
     * Throws a shell in an arc from one point to another over the given ticks, then runs onLand (on the main
     * thread). arcHeight is how far above the straight line the middle of the flight goes. Removing what is returned ends
     * the flight without a landing.
     */
    Shown lob(Location from, Location to, int flightTicks, double arcHeight, ShellStyle style, Runnable onLand);

    record BlastStyle(String particle, int particleCount, String sound, float volume, float pitch) {
    }

    /** The look and sound of an explosion (no damage, no blocks broken). */
    void blast(Location at, double radius, BlastStyle style);

    /** The look and sound of a unit weapon's explosion, routed through the resource pack when bundled. */
    default void blast(String weaponId, Location at, double radius, BlastStyle style) {
        blast(at, radius, style);
    }

    /**
     * A real explosion that may break blocks and light fires. It must not hurt entities: the listeners cancel
     * its damage, because the plugin deals the shell's damage itself.
     */
    void breakBlocks(Location at, float power, boolean breakBlocks, boolean fire);

    void particle(Location at, String particle, int count, double spread);

    /** The same, also seen by players far away ({@link FarParticles}). */
    default void farParticle(Location at, String particle, int count, double spread) {
        particle(at, particle, count, spread);
    }

    /** Puffs of white smoke at the muzzle of something that fires with compressed air (0 = none). */
    default void puff(Location at, int count) {
        if (count > 0) {
            particle(at, "WHITE_SMOKE", count, 0.03);
        }
    }

    /** The same, seen by these players only. */
    default void particle(Collection<? extends Player> viewers, Location at, String particle, int count, double spread) {
    }

    /** A dot of light that flies from one place to the other in {@code ticks}, seen by these players only. */
    default void tracer(Collection<? extends Player> viewers, Location from, Location to, org.bukkit.Color color, int ticks) {
    }

    /**
     * A healing beam on this tick, for players with the resource pack. {@code patient}: whom it is on, or null for one
     * fired by hand. Returns those of {@code viewers} who don't see it: they are to be shown something else.
     */
    default java.util.List<Player> healBeam(UUID unit, UUID patient, Location from, Location to, Collection<? extends Player> viewers) {
        return java.util.List.copyOf(viewers);
    }

    /** The same for the ring around whoever a beam is on; {@code healed}: they get health back. */
    default java.util.List<Player> healRing(UUID unit, UUID patient, Location feet, double radius, boolean healed,
                                            Collection<? extends Player> viewers) {
        return java.util.List.copyOf(viewers);
    }

    /**
     * The mark over whom or where a player sent their drone, on this tick, with its tip at {@code tip}; nobody else sees it.
     * False if they don't either (no resource pack): they are to be shown something else.
     */
    default boolean orderMark(Player viewer, Location tip, OrderMark kind) {
        return false;
    }

    void sound(Location at, String sound, float volume, float pitch);

    record NumberStyle(int lifetimeTicks, double rise, double spread, float scale, boolean seeThrough,
                       float viewRange, boolean shadow) {
    }

    /** A floating number that rises and disappears. viewers null = everyone. */
    void number(Location at, Component text, NumberStyle style, Collection<? extends Player> viewers);

    /** The turning part on top of a turret. */
    record HeadStyle(String item, String itemModel, String customModelData, double height, float scale) {
        public HeadStyle(String item, String itemModel, double height, float scale) {
            this(item, itemModel, "", height, scale);
        }

        public HeadStyle {
            customModelData = customModelData == null ? "" : customModelData;
        }

        /** The height and scale of the bundled turrets, whose models cover the block and stand about two blocks tall. */
        public static final double LARGE_HEIGHT = 1.65;
        public static final float LARGE_SCALE = 1f;
        /** The bundled heads (custom model data) with the pack's other parts, named {@code _base} and {@code _shell}. */
        public static final java.util.Set<String> BUNDLED = java.util.Set.of("ironroost:turret/rapid",
                "ironroost:turret/machine_gun", "ironroost:turret/siege", "ironroost:turret/healing", "ironroost:turret/freeze",
                "ironroost:turret/anti_air", "ironroost:turret/rivet");

        /** The barrels each bundled head has as models of their own ({@code _left}, {@code _right}, {@code _rotor}). */
        private static final java.util.Map<String, java.util.List<String>> MOVING = java.util.Map.of(
                "ironroost:turret/rapid", java.util.List.of("left", "right"),
                "ironroost:turret/machine_gun", java.util.List.of("rotor"),
                "ironroost:turret/anti_air", java.util.List.of("rotor", "radar", "missile_1", "missile_2", "missile_3", "missile_4"));

        /** The bundled heads whose guns throw out an empty case with every shot. */
        private static final java.util.Map<String, Casing> CASINGS = java.util.Map.of(
                "ironroost:turret/machine_gun", Casing.RIFLE, "ironroost:turret/rapid", Casing.LIGHT,
                "ironroost:turret/siege", Casing.HEAVY, "ironroost:turret/anti_air", Casing.ANTI_AIR);

        /** The case this head throws out with a shot, or null. */
        public Casing casing() {
            return large() ? CASINGS.get(customModelData) : null;
        }

        /** The parts of this head that move on their own; none for most heads and every custom look. */
        public java.util.List<String> moving() {
            return itemModel == null || itemModel.isBlank()
                    ? MOVING.getOrDefault(customModelData, java.util.List.of()) : java.util.List.of();
        }

        /** True for two barrels that kick back one at a time. */
        public boolean twin() {
            return moving().contains("left");
        }

        /** True for barrels that turn around their middle while firing. */
        public boolean rotor() {
            return moving().contains("rotor");
        }

        /** True for a head with an antenna that always turns. */
        public boolean radar() {
            return moving().contains("radar");
        }

        /** True for a head with missiles in launch tubes. */
        public boolean tubes() {
            return moving().contains("missile_1");
        }

        /** True for a bundled head at its own height and size: only there does the armour around the block fit. */
        public boolean large() {
            return (itemModel == null || itemModel.isBlank()) && BUNDLED.contains(customModelData)
                    && Math.abs(height - LARGE_HEIGHT) < 0.02 && Math.abs(scale - LARGE_SCALE) < 0.02;
        }

        /** How wide and how high the part of a large turret above its block is, in blocks, without its barrels. */
        public float towerSide() {
            return antiAir() ? 1.5f : 1f;
        }

        public float towerHeight() {
            return antiAir() ? 1.5f : 1.1f;
        }

        /** Its missiles stand out at the sides and its antenna on top. */
        private boolean antiAir() {
            return customModelData.equals("ironroost:turret/anti_air");
        }
    }

    /**
     * Makes sure the turret's head is there and looks like this. True if it was made now: it then points where the
     * turret faces ({@code facing}, a yaw), as do the parts that stand still.
     */
    boolean head(UUID turret, BlockPos pos, HeadStyle style, float facing);

    /** False if it is known that nobody can see the turret's head now, so turning it can wait. */
    default boolean watched(UUID turret) {
        return true;
    }

    /** Turns the head to face a direction over some ticks. */
    void aim(UUID turret, float yaw, float pitch, int turnTicks);

    /** Turns the head to face a direction over some ticks, with an optional backward recoil offset in blocks. */
    default void aim(UUID turret, float yaw, float pitch, int turnTicks, float recoil) {
        aim(turret, yaw, pitch, turnTicks);
    }

    /**
     * Where a head's moving barrels are: how far the left and the right one are pushed back (blocks), and how far the
     * rotor has turned (degrees).
     */
    record Barrels(float left, float right, float turned) {
        public static final Barrels REST = new Barrels(0f, 0f, 0f);
    }

    /** {@link #aim(UUID, float, float, int, float)}, moving the head's own barrels over the same ticks. */
    default void aim(UUID turret, float yaw, float pitch, int turnTicks, float recoil, Barrels barrels) {
        aim(turret, yaw, pitch, turnTicks, recoil);
    }

    /** The head's antenna turns on for this many ticks; called again before they are over it never stops. */
    default void radar(UUID turret, int ticks) {
    }

    /**
     * Which of the head's launch tubes have a missile (bit n for tube n). One that is fired is gone at once; a new one
     * slides in from behind.
     */
    default void tubes(UUID turret, int loaded) {
    }

    void removeHead(UUID turret);

    /** The turret at this position was taken away: removes its head and any display entity of it still around. */
    default void forgetTurret(UUID turret, BlockPos pos) {
        removeHead(turret);
    }

    /** The placed turret an entity belongs to (the clickable upper half of a large turret), or null. */
    default UUID turretOf(org.bukkit.entity.Entity entity) {
        return null;
    }

    /** The entity that stands for the upper half of a large turret, or null when there is none now. */
    default org.bukkit.entity.Entity upperHalf(UUID turret) {
        return null;
    }

    /** Removes leftover turret display entities around a placed turret. */
    default void tidy(UUID turret, BlockPos pos) {
    }

    void removeAllHeads();
}
