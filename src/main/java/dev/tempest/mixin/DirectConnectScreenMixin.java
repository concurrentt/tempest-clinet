package dev.tempest.mixin;

import dev.tempest.gui.ServerPreview;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.multiplayer.DirectConnectScreen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Direct Connection: a live preview of the server you're typing, between the title and the address box. */
@Mixin(DirectConnectScreen.class)
public abstract class DirectConnectScreenMixin extends Screen {
    @Shadow private TextFieldWidget addressField;
    @Unique private final ServerPreview tempest$preview = new ServerPreview();

    protected DirectConnectScreenMixin(Text title) { super(title); }

    @Inject(method = "render", at = @At("TAIL"), require = 0)
    private void tempest$drawPreview(DrawContext ctx, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (addressField == null) return;
        int w = Math.min(300, this.width - 20);
        int top = 36, bottom = addressField.getY() - 22;          // room between the title and the "Server Address" label
        int y = Math.max(top, top + (bottom - top - ServerPreview.H) / 2);
        tempest$preview.draw(ctx, this.textRenderer, addressField.getText(), this.width / 2 - w / 2, y, w, 1f);
    }
}
