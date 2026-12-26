package tw.sunlittown.ironroost.companion.fabric.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import tw.sunlittown.ironroost.companion.fabric.GunControls;

/** Hooks keybind processing for R-to-reload, Q drop protection, optional FPS mouse remapping, and fire release. */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {

    @Inject(method = "handleKeybinds", at = @At("HEAD"))
    private void ironroost$beforeHandleKeybinds(CallbackInfo ci) {
        GunControls.beforeHandleKeybinds((Minecraft) (Object) this);
    }

    /** The held left button shoots, so vanilla sees it as let go (and ends any block breaking under way). */
    @ModifyVariable(method = "continueAttack", at = @At("HEAD"), argsOnly = true)
    private boolean ironroost$noBreakingInFpsMode(boolean leftClick) {
        return leftClick && !GunControls.ownsMouseButtons((Minecraft) (Object) this);
    }

    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void ironroost$blockVanillaHoldUseInFpsMode(CallbackInfo ci) {
        Minecraft self = (Minecraft) (Object) this;
        if (GunControls.ownsMouseButtons(self) && !GunControls.isSyntheticUse()) {
            ci.cancel();
        }
    }
}
