package dev.tempest.mixin;

import dev.tempest.gui.Draw;
import dev.tempest.modules.ClientSettingsModule;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.tooltip.TooltipBackgroundRenderer;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tooltips (items, buttons...): a dark rounded card with a soft accent edge instead of the purple frame.
 *  Items with their own tooltip style (from a data / resource pack) keep it. */
@Mixin(TooltipBackgroundRenderer.class)
public abstract class VanillaTooltipStyleMixin {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true, require = 0)
    private static void tempest$tooltip(DrawContext ctx, int x, int y, int w, int h, Identifier style, CallbackInfo ci) {
        if (style != null || !ClientSettingsModule.styledWidgetsOn()) return;
        ci.cancel();
        int bx = x - 4, by = y - 4, bw = w + 8, bh = h + 8;
        Draw.panel(ctx, bx, by, bw, bh, 4, 0xF20E0F15, Draw.withAlpha(Draw.accent(), 0x78));
        ctx.fill(bx + 4, by + 1, bx + bw - 4, by + 2, Draw.withAlpha(Draw.accent(), 0x40));     // faint light along the top
    }
}
