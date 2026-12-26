package tw.sunlittown.ironroost.companion.fabric.mixin;

import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import tw.sunlittown.ironroost.companion.fabric.CompanionHud;

/** Doesn't draw the gun while the player looks through its scope, as vanilla does with the spyglass. */
@Mixin(FirstPersonHandsAndItemsRenderer.class)
public abstract class HandsRendererMixin {

    @Inject(method = "submitHandsWithItems", at = @At("HEAD"), cancellable = true)
    private void ironroost$hideGunBehindScope(CallbackInfo ci) {
        if (CompanionHud.scopeShown()) {
            ci.cancel();
        }
    }
}
