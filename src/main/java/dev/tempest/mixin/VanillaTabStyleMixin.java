package dev.tempest.mixin;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import dev.tempest.gui.Draw;
import dev.tempest.modules.ClientSettingsModule;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.TabButtonWidget;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Vanilla tabs (Create World: Game / World / More): rounded glass tabs with an accent underline. */
@Mixin(TabButtonWidget.class)
public abstract class VanillaTabStyleMixin {
    @Redirect(method = "renderWidget", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/DrawContext;drawGuiTexture(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/util/Identifier;IIII)V"))
    private void tempest$tab(DrawContext ctx, RenderPipeline pipeline, Identifier sprite, int x, int y, int w, int h) {
        if (!ClientSettingsModule.styledWidgetsOn()) { ctx.drawGuiTexture(pipeline, sprite, x, y, w, h); return; }
        TabButtonWidget self = (TabButtonWidget) (Object) this;
        boolean cur = self.isCurrentTab(), hv = self.isSelected();
        float p = Draw.hoverProgress("vtab" + System.identityHashCode(self), hv || cur);
        int fill = cur ? Draw.withAlpha(Draw.lerpColor(0xFF1C1E28, Draw.accent(), 0.18f), 0xE8) : Draw.lerpColor(0x9A15161C, 0xD0222430, p);
        int edge = cur ? Draw.withAlpha(Draw.accent(), 0x90) : Draw.lerpColor(0x26FFFFFF, 0x60FFFFFF, p);
        Draw.panel(ctx, x + 1, y + 2, w - 2, h - 2, 6, fill, edge);
    }

    @Redirect(method = "drawCurrentTabLine", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/DrawContext;fill(IIIII)V"))
    private void tempest$line(DrawContext ctx, int x1, int y1, int x2, int y2, int color) {
        if (!ClientSettingsModule.styledWidgetsOn()) { ctx.fill(x1, y1, x2, y2, color); return; }
        ctx.fill(x1, y1, x2, y2, Draw.accent() | 0xFF000000);
    }
}
