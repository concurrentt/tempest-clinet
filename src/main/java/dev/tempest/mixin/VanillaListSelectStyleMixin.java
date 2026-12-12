package dev.tempest.mixin;

import dev.tempest.gui.Draw;
import dev.tempest.modules.ClientSettingsModule;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.EntryListWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Vanilla lists (packs, languages...): the picked row gets a soft rounded accent box instead of a hard white frame. */
@Mixin(EntryListWidget.class)
public abstract class VanillaListSelectStyleMixin {
    /** The outer frame (white when the list has focus, grey when not). */
    @Redirect(method = "drawSelectionHighlight", require = 0, at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/client/gui/DrawContext;fill(IIIII)V"))
    private void tempest$frame(DrawContext ctx, int x1, int y1, int x2, int y2, int color) {
        if (!ClientSettingsModule.styledWidgetsOn()) { ctx.fill(x1, y1, x2, y2, color); return; }
        boolean focused = color == -1;
        int w = x2 - x1, h = y2 - y1;
        Draw.panel(ctx, x1, y1, w, h, Math.max(2, Math.min(6, h / 3)), Draw.withAlpha(Draw.accent(), focused ? 0x38 : 0x22),
                Draw.withAlpha(Draw.accent(), focused ? 0xD0 : 0x70));
    }

    /** The black inside that turned the fill into a frame - not needed with the box above. */
    @Redirect(method = "drawSelectionHighlight", require = 0, at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/client/gui/DrawContext;fill(IIIII)V"))
    private void tempest$inside(DrawContext ctx, int x1, int y1, int x2, int y2, int color) {
        if (!ClientSettingsModule.styledWidgetsOn()) ctx.fill(x1, y1, x2, y2, color);
    }
}
