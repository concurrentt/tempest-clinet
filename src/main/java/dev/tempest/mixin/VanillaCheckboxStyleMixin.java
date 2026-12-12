package dev.tempest.mixin;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import dev.tempest.gui.Draw;
import dev.tempest.modules.ClientSettingsModule;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.CheckboxWidget;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Vanilla tick boxes: a rounded box that fills with the accent colour and a white tick. */
@Mixin(CheckboxWidget.class)
public abstract class VanillaCheckboxStyleMixin {
    @Redirect(method = "drawIcon", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/DrawContext;drawGuiTexture(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/util/Identifier;IIIII)V"))
    private void tempest$box(DrawContext ctx, RenderPipeline pipeline, Identifier sprite, int x, int y, int w, int h, int color) {
        if (!ClientSettingsModule.styledWidgetsOn()) { ctx.drawGuiTexture(pipeline, sprite, x, y, w, h, color); return; }
        CheckboxWidget self = (CheckboxWidget) (Object) this;
        boolean on = self.isChecked(), focus = self.isFocused() || self.isHovered();
        float p = Draw.hoverProgress("vcb" + System.identityHashCode(self), on);
        int a = (color >>> 24) & 0xFF;
        int fill = Draw.lerpColor(focus ? 0xE0262935 : 0xC81A1B22, Draw.accent() | 0xFF000000, p);
        int edge = Draw.lerpColor(focus ? 0x90FFFFFF : 0x40FFFFFF, Draw.accent() | 0xFF000000, p);
        Draw.panel(ctx, x, y, w, h, Math.max(2, w / 4), scale(fill, a), scale(edge, a));
        if (p > 0.05f) tick(ctx, x, y, w, scale(Draw.withAlpha(0xFFFFFF, Math.round(255 * p)), a));
    }

    private static int scale(int argb, int a) {
        return (Math.round(((argb >>> 24) & 0xFF) * a / 255f) << 24) | (argb & 0xFFFFFF);
    }

    /** A tick drawn from small squares along two lines. */
    private static void tick(DrawContext ctx, int x, int y, int s, int col) {
        int t = Math.max(1, Math.round(s / 9f));
        float ax = x + s * 0.24f, ay = y + s * 0.52f, bx = x + s * 0.42f, by = y + s * 0.70f, cx = x + s * 0.76f, cy = y + s * 0.30f;
        line(ctx, ax, ay, bx, by, t, col);
        line(ctx, bx, by, cx, cy, t, col);
    }

    private static void line(DrawContext ctx, float x0, float y0, float x1, float y1, int t, int col) {
        int steps = Math.max(1, Math.round(Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0))));
        for (int i = 0; i <= steps; i++) {
            int px = Math.round(x0 + (x1 - x0) * i / steps), py = Math.round(y0 + (y1 - y0) * i / steps);
            ctx.fill(px, py, px + t, py + t, col);
        }
    }
}
