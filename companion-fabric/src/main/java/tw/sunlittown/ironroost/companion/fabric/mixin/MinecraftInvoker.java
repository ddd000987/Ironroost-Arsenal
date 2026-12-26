package tw.sunlittown.ironroost.companion.fabric.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Calls Minecraft's private click methods. An interface, because code outside may not refer to a mixin class. */
@Mixin(Minecraft.class)
public interface MinecraftInvoker {

    @Invoker("startAttack")
    boolean ironroost$invokeStartAttack();

    @Invoker("startUseItem")
    void ironroost$invokeStartUseItem();
}
