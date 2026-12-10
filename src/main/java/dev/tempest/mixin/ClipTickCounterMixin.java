package dev.tempest.mixin;

import dev.tempest.replay.ClipExporter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Clips, making a video: takes over the game's clock so every frame drawn is exactly one video frame later
 * (1/30 or 1/60 of a second of game time), however long the frame really took. That's what makes exports smooth.
 */
@Mixin(targets = "net.minecraft.client.render.RenderTickCounter$Dynamic")
public abstract class ClipTickCounterMixin {
    @Shadow private float tickProgress;
    @Shadow private float dynamicDeltaTicks;
    @Shadow private long lastTimeMillis;

    @Inject(method = "beginRenderTick(JZ)I", at = @At("HEAD"), cancellable = true, require = 0)
    private void tempest$exportClock(long timeMillis, boolean tick, CallbackInfoReturnable<Integer> cir) {
        if (!ClipExporter.active()) return;
        int n = ClipExporter.ticksThisFrame();
        this.lastTimeMillis = timeMillis;
        this.tickProgress = ClipExporter.tickProgress();
        this.dynamicDeltaTicks = ClipExporter.frameDelta();
        cir.setReturnValue(n);
    }
}
