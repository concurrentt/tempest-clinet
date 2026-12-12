package dev.tempest.mixin;

import dev.tempest.gui.Draw;
import dev.tempest.modules.ClientSettingsModule;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.gui.widget.EntryListWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Vanilla lists: the hard grey lines above and below become thin lines that glow in the middle and fade at the ends. */
@Mixin(EntryListWidget.class)
public abstract class VanillaListEdgeStyleMixin {
    @Inject(method = "drawHeaderAndFooterSeparators", at = @At("HEAD"), cancellable = true, require = 0)
    private void tempest$edges(DrawContext ctx, CallbackInfo ci) {
        if (!ClientSettingsModule.styledWidgetsOn()) return;
        ci.cancel();
        ClickableWidget self = (ClickableWidget) (Object) this;
        int x = self.getX(), w = self.getWidth();
        line(ctx, x, self.getY() - 1, w);
        line(ctx, x, self.getBottom(), w);
    }

    private static void line(DrawContext ctx, int x, int y, int w) {
        final int n = 24;
        int acc = Draw.accent();
        for (int i = 0; i < n; i++) {
            int x0 = x + w * i / n, x1 = x + w * (i + 1) / n;
            float t = (i + 0.5f) / n, k = 1f - Math.abs(t - 0.5f) * 2f;         // 0 at the ends, 1 in the middle
            int col = Draw.lerpColor(0x00FFFFFF, Draw.withAlpha(Draw.lerpColor(0xFFFFFF, acc, 0.6f), 0x90), k * k * (3 - 2 * k));
            ctx.fill(x0, y, x1, y + 1, col);
        }
    }
}
