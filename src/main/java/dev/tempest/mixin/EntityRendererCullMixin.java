package dev.tempest.mixin;

import dev.tempest.modules.FpsSaverModule;
import net.minecraft.client.render.Frustum;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * FPS Saver: entities behind walls or too far away are skipped before anything about them is drawn.
 * Tempest Replay: while a replay plays, only its ghosts are drawn (the real entities are hidden).
 */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererCullMixin {
    @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true, require = 0)
    private void tempest$cull(Entity entity, Frustum frustum, double x, double y, double z, CallbackInfoReturnable<Boolean> cir) {
        if (FpsSaverModule.hide(entity) || dev.tempest.replay.ReplayPlayer.hides(entity)) cir.setReturnValue(false);
    }
}
