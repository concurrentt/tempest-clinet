package dev.tempest.mixin;

import dev.tempest.render.WorldFx;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.util.math.MatrixStack;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tempest's shader world effects (water, mist, snow / rain, target ring) are drawn right after the game's water
 * and glass: inside the main world pass, just before tripwires. If that spot can't be found, the second block
 * outline call (also after the water) is used. WorldFx makes sure it only happens once a frame.
 */
@Mixin(WorldRenderer.class)
public abstract class WorldFxMixin {
    @Inject(method = "method_62214", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/render/BlockRenderLayerGroup;TRIPWIRE:Lnet/minecraft/client/render/BlockRenderLayerGroup;",
            opcode = Opcodes.GETSTATIC), require = 0)
    private void tempest$afterWater(CallbackInfo ci) {
        WorldFx.afterTranslucentMain();
    }

    @Inject(method = "renderTargetBlockOutline", at = @At("HEAD"), require = 0)
    private void tempest$afterWaterFallback(VertexConsumerProvider.Immediate immediate, MatrixStack matrices, boolean translucent,
                                            @Coerce Object state, CallbackInfo ci) {
        if (translucent) WorldFx.afterTranslucentFallback();
    }
}
