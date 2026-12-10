package dev.tempest.mixin;

import dev.tempest.render.CosmeticFx;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.entity.feature.CapeFeatureRenderer;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Shader capes: a Tempest "FX" cape is drawn with its moving effect instead of the plain texture. */
@Mixin(CapeFeatureRenderer.class)
public abstract class CapeFxMixin {
    @Redirect(method = "render(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;ILnet/minecraft/client/render/entity/state/PlayerEntityRenderState;FF)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/RenderLayers;entitySolid(Lnet/minecraft/util/Identifier;)Lnet/minecraft/client/render/RenderLayer;"),
            require = 0)
    private RenderLayer tempest$fxCape(Identifier tex) {
        return CosmeticFx.cape(tex, CosmeticFx.capeEffect(tex));
    }
}
