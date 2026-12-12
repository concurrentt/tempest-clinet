package dev.tempest.mixin;

import net.minecraft.block.Block;
import net.minecraft.fluid.Fluid;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Clips: in the clip viewer world blocks stay exactly as recorded - no flowing water, falling sand or spreading fire. */
@Mixin(ServerWorld.class)
public abstract class ClipViewerTicksMixin {
    @Inject(method = "tickBlock", at = @At("HEAD"), cancellable = true, require = 0)
    private void tempest$noBlockTicks(BlockPos pos, Block block, CallbackInfo ci) {
        if (tempest$frozen()) ci.cancel();
    }

    @Inject(method = "tickFluid", at = @At("HEAD"), cancellable = true, require = 0)
    private void tempest$noFluidTicks(BlockPos pos, Fluid fluid, CallbackInfo ci) {
        if (tempest$frozen()) ci.cancel();
    }

    /** Only ever in the clip viewer's own world, never in one of your worlds (even if the viewer got stuck open). */
    private boolean tempest$frozen() {
        if (!dev.tempest.replay.ClipViewer.frozen()) return false;
        try {
            return dev.tempest.replay.ClipViewer.WORLD_NAME.equals(((ServerWorld) (Object) this).getServer().getSaveProperties().getLevelName());
        } catch (Throwable t) {
            return false;
        }
    }
}
