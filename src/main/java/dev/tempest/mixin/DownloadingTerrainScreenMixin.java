package dev.tempest.mixin;

import dev.tempest.modules.FastScreensModule;
import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fast Screens -> Skip World Loading. In 1.21.11 the "Loading terrain" screen is LevelLoadingScreen (the old
 * DownloadingTerrainScreen this used to hook is gone, so the setting did nothing). Vanilla waits for a whole ring of
 * chunks around you; this closes it as soon as the chunk you're standing in has arrived, so you never see the void.
 * The game's own "player loaded" step runs on its own, so closing early is safe.
 */
@Mixin(targets = "net.minecraft.client.gui.screen.world.LevelLoadingScreen")
public abstract class DownloadingTerrainScreenMixin {

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true, require = 0)
    private void tempest$fastClose(CallbackInfo ci) {
        if (!FastScreensModule.skipWorldLoading()) return;
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.player == null || client.world == null) return;
        int cx = client.player.getBlockX() >> 4, cz = client.player.getBlockZ() >> 4;
        if (!client.world.getChunkManager().isChunkLoaded(cx, cz)) return;
        client.setScreen(null);
        ci.cancel();
    }
}
