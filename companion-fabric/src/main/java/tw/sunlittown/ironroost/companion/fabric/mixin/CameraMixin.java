package tw.sunlittown.ironroost.companion.fabric.mixin;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import tw.sunlittown.ironroost.companion.fabric.CompanionState;

/** Applies smooth native client-side FOV zoom (arbitrary sniper magnifications) and per-frame high-FPS recoil. */
@Mixin(Camera.class)
public abstract class CameraMixin {

    @Inject(method = "calculateFov", at = @At("RETURN"), cancellable = true)
    private void ironroost$applyZoomAndRecoil(float tickDelta, CallbackInfoReturnable<Float> cir) {
        Minecraft mc = Minecraft.getInstance();
        CompanionState state = CompanionState.get();
        state.onRenderFrame(mc.player);

        float zoom = state.currentZoom();
        if (zoom > 1.001f) {
            float baseFov = cir.getReturnValueF();
            cir.setReturnValue(Math.max(4.0f, baseFov / zoom));
        }
    }
}
