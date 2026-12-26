package tw.sunlittown.ironroost.companion.fabric;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import tw.sunlittown.ironroost.companion.fabric.mixin.MinecraftInvoker;
import tw.sunlittown.ironroost.companion.CompanionProtocol;

/**
 * Handles companion keybindings (R to reload, B to switch fire mode, optional switch ammo & settings) plus Q drop
 * guarding, FPS LMB/RMB controls (with Hold-to-ADS), sniper scroll-wheel zoom, and zero-delay fire release.
 */
public final class GunControls {

    private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(
            Identifier.fromNamespaceAndPath(IronroostCompanionClient.MOD_ID, "general"));

    /** Ticks between two tries to aim again while the aim button stays down. */
    private static final int RE_AIM_TICKS = 4;

    private static KeyMapping reloadKey;
    private static KeyMapping switchModeKey;
    private static KeyMapping switchAmmoKey;
    private static KeyMapping configKey;
    private static KeyMapping toggleKey;

    private static boolean standardFireHeld;
    private static boolean fpsFireHeld;
    private static boolean fpsAimHeld;
    private static int fpsFallbackUseCooldown;
    private static int reAimIn;
    private static boolean usingBlock;
    private static boolean syntheticUse;

    private GunControls() {
    }

    public static boolean isSyntheticUse() {
        return syntheticUse;
    }

    public static void init() {
        reloadKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.ironroost_companion.reload",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_R,
                CATEGORY
        ));
        switchModeKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.ironroost_companion.switch_mode",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_B,
                CATEGORY
        ));
        switchAmmoKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.ironroost_companion.switch_ammo",
                InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.getValue(),
                CATEGORY
        ));
        configKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.ironroost_companion.config",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_I,
                CATEGORY
        ));
        toggleKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.ironroost_companion.toggle_mod",
                InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.getValue(),
                CATEGORY
        ));
    }

    /** Every client tick: a screen takes the mouse away, and Minecraft doesn't handle keybinds while one is open. */
    public static void tick(Minecraft client) {
        if (client.player == null || client.gui.screen() != null || client.gui.overlay() != null) {
            releaseAll();
        }
    }

    /** A new connection: nothing is held there yet. */
    public static void forget() {
        standardFireHeld = false;
        fpsFireHeld = false;
        fpsAimHeld = false;
        fpsFallbackUseCooldown = 0;
        usingBlock = false;
    }

    /** Called at the start of {@code Minecraft.handleKeybinds()} while no GUI screen is open. */
    public static void beforeHandleKeybinds(Minecraft client) {
        LocalPlayer player = client.player;
        if (player == null || client.gui.screen() != null) {
            return;
        }

        // Open companion settings screen
        while (configKey.consumeClick()) {
            client.gui.setScreen(new CompanionConfigScreen(null));
            return;
        }

        CompanionConfig cfg = CompanionConfig.get();
        while (toggleKey.consumeClick()) {
            CompanionNetwork.setModEnabled(client, !cfg.modEnabled);
        }
        if (!cfg.modEnabled) {
            for (KeyMapping key : new KeyMapping[] {reloadKey, switchModeKey, switchAmmoKey}) {
                while (key.consumeClick()) {
                    // not kept for when the mod is switched on again
                }
            }
            return;
        }
        GunItemInspector.HeldGun mainGun = GunItemInspector.mainHand(player);
        boolean reloadable = GunItemInspector.holdingReloadableGun(player);

        // 1. Block accidental Q drop while holding a reloadable gun
        if (reloadable && cfg.blockDropKeyOnGuns) {
            while (client.options.keyDrop.consumeClick()) {
                // intentionally swallowed so Q never accidentally reloads or drops a firearm
            }
        }

        // 2. Companion keybinds (R reload, B mode, optional switch ammo)
        while (reloadKey.consumeClick()) {
            if (reloadable) {
                triggerReload(client);
            }
        }
        while (switchModeKey.consumeClick()) {
            if (mainGun != null) {
                triggerSwitchMode(client);
            }
        }
        while (switchAmmoKey.consumeClick()) {
            if (mainGun != null && CompanionState.get().connected()) {
                CompanionNetwork.sendAction(CompanionProtocol.ACTION_SWITCH_AMMO, 0);
            }
        }

        // 3. Mouse control handling (FPS remap OR standard zero-delay release tracking)
        boolean dual = GunItemInspector.isDualWielding(player);
        boolean fpsEligible = cfg.fpsMouseControls && mainGun != null && !dual && !mainGun.consumed();

        if (fpsEligible) {
            handleFpsMouse(client, mainGun, cfg);
        } else {
            if (fpsFireHeld) {
                fpsFireHeld = false;
                CompanionNetwork.sendAction(CompanionProtocol.ACTION_FIRE_STOP, 0);
            }
            if (fpsAimHeld) {
                fpsAimHeld = false;
            }
            handleStandardReleaseTracking(client, mainGun);
        }
    }

    private static void triggerReload(Minecraft client) {
        if (CompanionState.get().connected()) {
            CompanionNetwork.sendAction(CompanionProtocol.ACTION_RELOAD, 0);
            return;
        }
        // Fallback for unmodified Ironroost-Arsenal servers: send raw DROP_ITEM packet without local drop or arm swing
        ClientPacketListener conn = client.getConnection();
        if (conn != null) {
            conn.send(new ServerboundPlayerActionPacket(
                    ServerboundPlayerActionPacket.Action.DROP_ITEM, BlockPos.ZERO, Direction.DOWN));
        }
    }

    private static void triggerSwitchMode(Minecraft client) {
        if (CompanionState.get().connected()) {
            CompanionNetwork.sendAction(CompanionProtocol.ACTION_SWITCH_MODE, 0);
            return;
        }
        ClientPacketListener conn = client.getConnection();
        if (conn != null) {
            conn.send(new ServerboundPlayerActionPacket(
                    ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ZERO, Direction.DOWN));
        }
    }

    /**
     * Optional FPS control mode: LMB shoots, RMB aims (Hold-to-ADS or Toggle). Drains vanilla attack/use key clicks
     * before Minecraft processes them so the actions cleanly invert without triggering vanilla block breaking.
     */
    private static void handleFpsMouse(Minecraft client, GunItemInspector.HeldGun gun, CompanionConfig cfg) {
        boolean attackPressed = false;
        while (client.options.keyAttack.consumeClick()) {
            attackPressed = true;
        }
        boolean usePressed = false;
        while (client.options.keyUse.consumeClick()) {
            usePressed = true;
        }
        boolean attackDown = client.options.keyAttack.isDown();
        boolean useDown = client.options.keyUse.isDown();

        // LMB -> Shoot
        if (CompanionState.get().connected()) {
            if ((attackPressed || attackDown) && !fpsFireHeld) {
                fpsFireHeld = true;
                CompanionNetwork.sendAction(CompanionProtocol.ACTION_FIRE_START, 0);
            } else if (!attackDown && fpsFireHeld) {
                fpsFireHeld = false;
                CompanionNetwork.sendAction(CompanionProtocol.ACTION_FIRE_STOP, 0);
            }
        } else {
            // Unmodified server fallback: synthesize UseItem on LMB
            if (attackPressed || (attackDown && fpsFallbackUseCooldown <= 0)) {
                useItem(client);
                fpsFallbackUseCooldown = 4;
            }
            if (fpsFallbackUseCooldown > 0) {
                fpsFallbackUseCooldown--;
            }
            fpsFireHeld = attackDown;
        }

        // RMB on a door, a chest and the like uses it (sneaking aims all the same)
        if (usingBlock) {
            usingBlock = useDown;
            return;
        }
        if (usePressed && !fpsAimHeld && !fpsFireHeld && CompanionState.get().connected() && looksAtUsableBlock(client)) {
            usingBlock = useDown;
            CompanionNetwork.sendAction(CompanionProtocol.ACTION_INTERACT, 0); // or the server takes the click for a shot
            useItem(client);
            return;
        }

        // RMB -> Scope (if the gun has a scope)
        if (gun.hasScope()) {
            if (cfg.holdToAim && CompanionState.get().connected()) {
                if ((usePressed || useDown) && !fpsAimHeld) {
                    fpsAimHeld = true;
                    reAimIn = RE_AIM_TICKS;
                    CompanionNetwork.sendAction(CompanionProtocol.ACTION_SCOPE_SET, 1);
                } else if (!useDown && fpsAimHeld) {
                    fpsAimHeld = false;
                    CompanionNetwork.sendAction(CompanionProtocol.ACTION_SCOPE_SET, 0);
                } else if (fpsAimHeld && --reAimIn <= 0) {
                    // a reload, a sniper's shot or sprinting ended the zoom or refused it: aim again once that is over
                    reAimIn = RE_AIM_TICKS;
                    CompanionProtocol.HudState hud = CompanionState.get().hudState();
                    if (hud.holdingGun() && hud.zoomStep() == 0 && !hud.reloading()) {
                        CompanionNetwork.sendAction(CompanionProtocol.ACTION_SCOPE_SET, 1);
                    }
                }
            } else if (usePressed) {
                if (CompanionState.get().connected()) {
                    CompanionNetwork.sendAction(CompanionProtocol.ACTION_SCOPE_SET, -1);
                } else {
                    ((MinecraftInvoker) client).ironroost$invokeStartAttack();
                }
            }
        }
    }

    private static void useItem(Minecraft client) {
        syntheticUse = true;
        try {
            ((MinecraftInvoker) client).ironroost$invokeStartUseItem();
        } finally {
            syntheticUse = false;
        }
    }

    /** True if the block in reach is one that a right click opens or switches. */
    private static boolean looksAtUsableBlock(Minecraft client) {
        if (client.level == null || client.player.isShiftKeyDown() || !(client.hitResult instanceof BlockHitResult hit)
                || hit.getType() != HitResult.Type.BLOCK) {
            return false;
        }
        BlockState state = client.level.getBlockState(hit.getBlockPos());
        return state.is(BlockTags.MOB_INTERACTABLE_DOORS) || state.is(BlockTags.FENCE_GATES) || state.is(BlockTags.BUTTONS)
                || state.is(BlockTags.TRAPDOORS) && !state.is(Blocks.IRON_TRAPDOOR)
                || state.is(Blocks.LEVER) || state.is(Blocks.ENDER_CHEST)
                || state.getMenuProvider(client.level, hit.getBlockPos()) != null;
    }

    /**
     * Standard Minecraft controls (RMB shoot, LMB aim): watches RMB release to send {@code ACTION_FIRE_STOP}
     * immediately, so that automatic fire and a missile lock end without the 0.1–0.3s the server needs to notice.
     */
    private static void handleStandardReleaseTracking(Minecraft client, GunItemInspector.HeldGun gun) {
        if (!CompanionState.get().connected() || gun == null) {
            if (standardFireHeld) {
                standardFireHeld = false;
                CompanionNetwork.sendAction(CompanionProtocol.ACTION_FIRE_STOP, 0);
            }
            return;
        }
        boolean useDown = client.options.keyUse.isDown();
        if (useDown && !standardFireHeld) {
            standardFireHeld = true;
        } else if (!useDown && standardFireHeld) {
            standardFireHeld = false;
            CompanionNetwork.sendAction(CompanionProtocol.ACTION_FIRE_STOP, 0);
        }
    }

    /** Called from {@code MouseHandlerMixin.onScroll}: steps multi-stage sniper zoom instead of changing hotbar slot. */
    public static boolean handleScopeScroll(double verticalDelta) {
        Minecraft client = Minecraft.getInstance();
        if (client.gui.screen() != null || client.gui.overlay() != null) {
            return false; // the wheel is the screen's
        }
        if (!CompanionConfig.get().scrollZoom || !CompanionState.get().connected() || verticalDelta == 0) {
            return false;
        }
        CompanionProtocol.HudState hud = CompanionState.get().hudState();
        if (!hud.holdingGun() || hud.zoomStep() <= 0) {
            return false;
        }
        CompanionProtocol.GunMeta meta = CompanionState.get().gunMeta(hud.mainTypeId());
        if (meta == null || meta.zoomLevels().length <= 1) {
            return false;
        }
        int next = hud.zoomStep() + (verticalDelta > 0 ? 1 : -1);
        next = Math.clamp(next, 1, meta.zoomLevels().length);
        if (next != hud.zoomStep()) {
            CompanionNetwork.sendAction(CompanionProtocol.ACTION_SCOPE_SET, next);
        }
        return true;
    }

    /** Suppresses vanilla hold-attack/hold-use loops in {@code handleKeybinds} when FPS remap owns the mouse buttons. */
    public static boolean ownsMouseButtons(Minecraft client) {
        if (!CompanionConfig.get().modEnabled || !CompanionConfig.get().fpsMouseControls || client.player == null || client.gui.screen() != null) {
            return false;
        }
        GunItemInspector.HeldGun mainGun = GunItemInspector.mainHand(client.player);
        return mainGun != null && !mainGun.consumed() && !GunItemInspector.isDualWielding(client.player);
    }

    /** Lets go of everything held. The aim comes first: that calls a missile lock off instead of firing it. */
    public static void releaseAll() {
        if (fpsAimHeld || fpsFireHeld && CompanionState.get().hudState().lockProgress() >= 0f) {
            fpsAimHeld = false;
            CompanionNetwork.sendAction(CompanionProtocol.ACTION_SCOPE_SET, 0);
        }
        if (standardFireHeld || fpsFireHeld) {
            standardFireHeld = false;
            fpsFireHeld = false;
            CompanionNetwork.sendAction(CompanionProtocol.ACTION_FIRE_STOP, 0);
        }
    }
}
