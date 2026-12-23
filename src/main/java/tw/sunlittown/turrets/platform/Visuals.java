package tw.sunlittown.turrets.platform;

import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import tw.sunlittown.turrets.model.BlockPos;

import java.util.Collection;
import java.util.UUID;

/** Things players only look at: flying shells, blasts, damage numbers and the turning turret heads. */
public interface Visuals {

    /** How a siege shell looks in flight. item "NONE" = no item, only the trail. */
    record ShellStyle(String item, String itemModel, float scale, String trailParticle) {
    }

    /**
     * Throws a shell in an arc from one point to another over the given ticks, then runs onLand (on the main
     * thread). arcHeight is how far above the straight line the middle of the flight goes.
     */
    void lob(Location from, Location to, int flightTicks, double arcHeight, ShellStyle style, Runnable onLand);

    record BlastStyle(String particle, int particleCount, String sound, float volume, float pitch) {
    }

    /** The look and sound of an explosion (no damage, no blocks broken). */
    void blast(Location at, double radius, BlastStyle style);

    /**
     * A real explosion that may break blocks and light fires. It must not hurt entities: the listeners cancel
     * its damage, because the plugin deals the shell's damage itself.
     */
    void breakBlocks(Location at, float power, boolean breakBlocks, boolean fire);

    void particle(Location at, String particle, int count, double spread);

    /** A lightning bolt that only shows and sounds: it hurts nothing and lights nothing. */
    default void lightning(Location at) {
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
    }

    /** Makes sure the turret's head is there and looks like this. */
    void head(UUID turret, BlockPos pos, HeadStyle style);

    /** Turns the head to face a direction over some ticks. */
    void aim(UUID turret, float yaw, float pitch, int turnTicks);

    /** Turns the head to face a direction over some ticks, with an optional backward recoil offset in blocks. */
    default void aim(UUID turret, float yaw, float pitch, int turnTicks, float recoil) {
        aim(turret, yaw, pitch, turnTicks);
    }

    void removeHead(UUID turret);

    void removeAllHeads();
}
