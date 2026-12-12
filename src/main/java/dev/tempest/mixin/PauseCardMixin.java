package dev.tempest.mixin;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.GameMenuScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Pause menu: a small "where you are" card in the top-left corner. */
@Mixin(GameMenuScreen.class)
public abstract class PauseCardMixin {
    @Shadow public abstract boolean shouldShowMenu();

    @Inject(method = "render", at = @At("TAIL"), require = 0)
    private void tempest$card(DrawContext ctx, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (shouldShowMenu() && dev.tempest.modules.ClientSettingsModule.pauseCardOn()) dev.tempest.gui.PauseCard.render(ctx, this);
    }
}
