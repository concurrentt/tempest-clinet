package dev.tempest.mixin;

import dev.tempest.modules.MiddleClickFriendModule;
import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MinecraftClient.class)
public class MinecraftClientMixin {
    @Inject(method = "doItemPick", at = @At("HEAD"), cancellable = true, require = 0)
    private void tempest$middleClickFriend(CallbackInfo ci) {
        if (MiddleClickFriendModule.onMiddleClick((MinecraftClient) (Object) this)) {
            ci.cancel();
        }
    }

    /**
     * Window title: "Minecraft 1.21.11 - Tempest Client" instead of "Minecraft* 1.21.11 - Singleplayer".
     * It has to start with "Minecraft": Medal, OBS game capture and Discord spot the game by its window title, and
     * a title of just "Tempest Client" made Medal not see it (so no clipping).
     */
    @Inject(method = "getWindowTitle", at = @At("RETURN"), cancellable = true, require = 0)
    private void tempest$windowTitle(CallbackInfoReturnable<String> cir) {
        String t = cir.getReturnValue();
        if (t != null && t.startsWith("Minecraft")) {
            cir.setReturnValue(t.replaceFirst("^Minecraft\\*?\\s*(\\S+).*$", "Minecraft $1 - Tempest Client"));
        }
    }
}
