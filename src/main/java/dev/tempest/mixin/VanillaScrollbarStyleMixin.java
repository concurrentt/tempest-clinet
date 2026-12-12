package dev.tempest.mixin;

import dev.tempest.gui.Draw;
import dev.tempest.modules.ClientSettingsModule;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.ScrollableWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Vanilla lists (options, packs, controls...): a slim rounded scrollbar instead of the grey block one. */
@Mixin(ScrollableWidget.class)
public abstract class VanillaScrollbarStyleMixin {
    @Shadow protected abstract boolean overflows();
    @Shadow protected abstract int getScrollbarX();
    @Shadow protected abstract int getScrollbarThumbY();
    @Shadow protected abstract int getScrollbarThumbHeight();

    @Inject(method = "drawScrollbar", at = @At("HEAD"), cancellable = true, require = 0)
    private void tempest$scrollbar(DrawContext ctx, int mouseX, int mouseY, CallbackInfo ci) {
        if (!ClientSettingsModule.styledWidgetsOn()) return;
        ci.cancel();
        if (!overflows()) return;
        ScrollableWidget self = (ScrollableWidget) (Object) this;
        int x = getScrollbarX() + 1, w = 4, top = self.getY(), h = self.getHeight();
        boolean hover = mouseX >= x - 2 && mouseX < x + w + 2 && mouseY >= top && mouseY < top + h;
        Draw.roundRect(ctx, x, top + 2, w, Math.max(4, h - 4), 2, 0x22FFFFFF);
        int ty = getScrollbarThumbY(), th = getScrollbarThumbHeight();
        Draw.roundRect(ctx, x, ty, w, Math.max(6, th), 2, hover ? (Draw.accent() | 0xFF000000) : Draw.withAlpha(Draw.accent(), 0xB0));
    }
}
