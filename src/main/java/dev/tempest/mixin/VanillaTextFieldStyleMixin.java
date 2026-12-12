package dev.tempest.mixin;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import dev.tempest.gui.VanillaStyle;
import dev.tempest.modules.ClientSettingsModule;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Vanilla text boxes (server address, world name, search...) get the Tempest look too, like the buttons and sliders. */
@Mixin(TextFieldWidget.class)
public abstract class VanillaTextFieldStyleMixin {
    @Redirect(method = "renderWidget", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/DrawContext;drawGuiTexture(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/util/Identifier;IIII)V"))
    private void tempest$field(DrawContext ctx, RenderPipeline pipeline, Identifier sprite, int x, int y, int w, int h) {
        if (!ClientSettingsModule.styledWidgetsOn()) { ctx.drawGuiTexture(pipeline, sprite, x, y, w, h); return; }
        TextFieldWidget self = (TextFieldWidget) (Object) this;
        VanillaStyle.textField(ctx, x, y, w, h, self.isFocused(), self.isHovered(), self.active);
    }
}
