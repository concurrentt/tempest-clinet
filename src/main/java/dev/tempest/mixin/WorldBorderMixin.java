package dev.tempest.mixin;

import dev.tempest.modules.WorldBorderModule;
import net.minecraft.client.render.WorldBorderRendering;
import net.minecraft.client.render.state.WorldBorderRenderState;
import net.minecraft.client.texture.AbstractTexture;
import net.minecraft.client.texture.TextureManager;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.border.WorldBorder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** World Border module: Tempest's own wall texture (a server pack can't blank it) and its own fade distance / colour. */
@Mixin(WorldBorderRendering.class)
public abstract class WorldBorderMixin {
    @Inject(method = "updateRenderState", at = @At("RETURN"), require = 0)
    private void tempest$visibility(WorldBorder border, float tickDelta, Vec3d pos, double viewDistance, WorldBorderRenderState state, CallbackInfo ci) {
        WorldBorderModule.adjust(border, pos, state);
    }

    @Redirect(method = "render", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/texture/TextureManager;getTexture(Lnet/minecraft/util/Identifier;)Lnet/minecraft/client/texture/AbstractTexture;"))
    private AbstractTexture tempest$texture(TextureManager manager, Identifier id) {
        return WorldBorderModule.texture(manager.getTexture(id));
    }
}
