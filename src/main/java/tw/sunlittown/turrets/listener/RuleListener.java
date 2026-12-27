package tw.sunlittown.turrets.listener;

import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import tw.sunlittown.turrets.TurretsCore;
import tw.sunlittown.turrets.model.BlockPos;
import tw.sunlittown.turrets.model.Turret;
import tw.sunlittown.turrets.rule.RuleBook;
import tw.sunlittown.turrets.rule.RulesConfig;

import java.util.List;

/** Tracks owners leaving and guards the blocks around turrets. */
public final class RuleListener implements Listener {

    private final TurretsCore core;

    public RuleListener(TurretsCore core) {
        this.core = core;
    }

    private RuleBook rules() {
        return core.rules();
    }

    private RulesConfig.NearTurret near() {
        return core.rules().config().nearTurret();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        rules().ownerLeft(e.getPlayer().getUniqueId());
        core.health().playerLeft(e.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        rules().ownerJoined(e.getPlayer().getUniqueId());
    }

    // ------------------------------------------------------------------ the area around turrets

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (core.platform().items().typeOf(e.getItemInHand()) != null) {
            return; // turrets have their own spacing rule
        }
        guard(e.getPlayer(), e.getBlockPlaced(), true, () -> e.setCancelled(true));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (core.turrets().at(TurretListener.pos(e.getBlock())) != null) {
            return; // the turret itself: TurretListener decides
        }
        guard(e.getPlayer(), e.getBlock(), false, () -> e.setCancelled(true));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent e) {
        if (near().buckets()) {
            guard(e.getPlayer(), e.getBlock(), true, () -> e.setCancelled(true));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent e) {
        if (near().buckets()) {
            guard(e.getPlayer(), e.getBlock(), false, () -> e.setCancelled(true));
        }
    }

    private void guard(Player p, Block b, boolean placing, Runnable cancel) {
        Turret t = rules().protectingFrom(p, TurretListener.pos(b), placing);
        if (t != null) {
            cancel.run();
            core.lang().send(p, placing ? "near-turret.no-place" : "near-turret.no-break", "owner", t.ownerName());
        }
    }

    private boolean isProtected(Block b) {
        return rules().terrainProtected(TurretListener.pos(b));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent e) {
        explode(e.blockList());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        explode(e.blockList());
    }

    private void explode(List<Block> blocks) {
        if (near().explosions()) {
            blocks.removeIf(b -> core.turrets().at(TurretListener.pos(b)) == null && isProtected(b));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent e) {
        if (near().pistons() && moves(e.getBlocks(), e.getDirection())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent e) {
        if (near().pistons() && moves(e.getBlocks(), e.getDirection())) {
            e.setCancelled(true);
        }
    }

    /** True if any moved block starts or ends inside a protected area. */
    boolean moves(List<Block> blocks, BlockFace dir) {
        for (Block b : blocks) {
            BlockPos from = TurretListener.pos(b);
            BlockPos to = new BlockPos(from.world(), from.x() + dir.getModX(), from.y() + dir.getModY(), from.z() + dir.getModZ());
            if (rules().terrainProtected(from) || rules().terrainProtected(to)) {
                return true;
            }
        }
        return false;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent e) {
        if (near().fire() && isProtected(e.getBlock())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMobChangeBlock(EntityChangeBlockEvent e) {
        if (near().mobs() && !(e.getEntity() instanceof Player) && isProtected(e.getBlock())) {
            e.setCancelled(true);
        }
    }
}
