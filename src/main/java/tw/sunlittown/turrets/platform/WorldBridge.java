package tw.sunlittown.turrets.platform;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.turrets.model.BlockPos;

import java.util.Collection;

/** The world access turrets need, kept small so tests can stand in for a real world. */
public interface WorldBridge {

    /** True if the world exists and the chunk holding this block is loaded. */
    boolean isLoaded(BlockPos pos);

    /** True if the block at this position is the given material (by name, e.g. LODESTONE). */
    boolean isBlock(BlockPos pos, String material);

    void setAir(BlockPos pos);

    /** True if nothing solid is in the way there (air, grass, snow layers…), so the upper half of a turret fits. */
    default boolean isOpen(BlockPos pos) {
        return true;
    }

    /** The point turrets shoot from: the block's centre, {@code height} blocks above its bottom. */
    Location muzzle(BlockPos pos, double height);

    /** Living entities within {@code radius} of the point (a rough box search; exact distance is checked later). */
    Collection<LivingEntity> nearby(Location centre, double radius);

    /** True if no solid block stands between the point and the entity. */
    boolean clearLine(Location from, LivingEntity target);

    void drop(BlockPos pos, ItemStack item);
}
