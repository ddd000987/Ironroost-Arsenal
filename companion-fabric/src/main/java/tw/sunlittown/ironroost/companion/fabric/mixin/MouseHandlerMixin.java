package tw.sunlittown.ironroost.companion.fabric.mixin;

import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import tw.sunlittown.ironroost.companion.fabric.CompanionState;
import tw.sunlittown.ironroost.companion.fabric.GunControls;

/** Scales mouse sensitivity while scoped and lets the scroll wheel step sniper zoom levels. */
@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {

    @Shadow
    private double accumulatedDX;

    @Shadow
    private double accumulatedDY;

    @Inject(method = "turnPlayer", at = @At("HEAD"))
    private void ironroost$scaleScopedSensitivity(double movementTime, CallbackInfo ci) {
        float zoom = CompanionState.get().currentZoom();
        if (zoom > 1.01f) {
            double scale = 1.0 / zoom;
            this.accumulatedDX *= scale;
            this.accumulatedDY *= scale;
        }
    }

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void ironroost$scrollSniperZoom(long window, double horizontal, double vertical, CallbackInfo ci) {
        if (GunControls.handleScopeScroll(vertical)) {
            ci.cancel();
        }
    }
}
