package dev.tempest.mixin;

import dev.tempest.replay.ClipExporter;
import dev.tempest.replay.ReplayPlayer;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.RenderTickCounter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Clips: places the camera on the cinematic path every frame (before the camera is set up), and while making a
 * video grabs each frame right after the world is drawn (so no HUD or clip controls end up in it).
 */
@Mixin(GameRenderer.class)
public abstract class ClipRenderMixin {
    @Inject(method = "render", at = @At("HEAD"), require = 0)
    private void tempest$clipCamera(RenderTickCounter counter, boolean tick, CallbackInfo ci) {
        dev.tempest.render.WorldFx.newFrame();
        ReplayPlayer.onRender(counter);
    }

    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/render/GameRenderer;renderWorld(Lnet/minecraft/client/render/RenderTickCounter;)V",
            shift = At.Shift.AFTER), require = 0)
    private void tempest$clipFrame(RenderTickCounter counter, boolean tick, CallbackInfo ci) {
        ClipExporter.afterWorld(MinecraftClient.getInstance());
    }
}
