package dev.tempest.gui;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;

/** Tempest look for vanilla widgets (used by mixin/VanillaButtonStyleMixin, VanillaSliderStyleMixin, ScreenBackgroundMixin). */
public final class VanillaStyle {
    private VanillaStyle() { }

    /**
     * Tempest glass button for every vanilla screen (options, pause menu...): rounded, a soft top-lit fill, a faint top
     * highlight, and on hover it brightens with an accent edge (eased, not instant). The label is drawn by vanilla.
     */
    public static void button(DrawContext c, int x, int y, int w, int h, boolean hovered, boolean active) {
        float p = active ? Draw.hoverProgress("vb:" + x + ":" + y + ":" + w + ":" + h, hovered) : 0f;
        int r = Math.min(5, h / 2);
        if (!active) {
            Draw.panel(c, x, y, w, h, r, 0x700D0E13, 0x14FFFFFF);
            return;
        }
        int acc = Draw.accent();
        if (p > 0.02f) Draw.roundRect(c, x - 1, y - 1, w + 2, h + 2, r + 1, Draw.withAlpha(acc, Math.round(0x28 * p)));
        int top = Draw.lerpColor(0xB01C1F2B, 0xD82A2F40, p), bot = Draw.lerpColor(0xB0101219, 0xD81A1D28, p);
        Draw.roundRectV(c, x, y, w, h, r, top, bot);
        Draw.ring(c, x, y, w, h, r, Draw.lerpColor(0x30FFFFFF, Draw.withAlpha(acc, 0xD0), p));
        if (w > 2 * r + 2) c.fill(x + r, y + 1, x + w - r, y + 2, Draw.withAlpha(0xFFFFFF, 0x10 + Math.round(0x14 * p)));
    }

    /** Text box: a darker inset field; the edge lights up with the accent while you're typing in it. */
    public static void textField(DrawContext c, int x, int y, int w, int h, boolean focused, boolean hovered, boolean active) {
        float f = Draw.hoverProgress("vtf:" + x + ":" + y + ":" + w, focused);
        float p = Draw.hoverProgress("vtfh:" + x + ":" + y + ":" + w, hovered && active);
        int r = Math.min(4, h / 2);
        int acc = Draw.accent();
        if (f > 0.02f) Draw.roundRect(c, x - 1, y - 1, w + 2, h + 2, r + 1, Draw.withAlpha(acc, Math.round(0x30 * f)));
        Draw.roundRect(c, x, y, w, h, r, active ? Draw.lerpColor(0xD00A0B10, 0xE0101219, Math.max(f, p * 0.5f)) : 0x900A0B10);
        int border = Draw.lerpColor(Draw.lerpColor(0x34FFFFFF, 0x60FFFFFF, p), Draw.withAlpha(acc, 0xE0), f);
        Draw.ring(c, x, y, w, h, r, active ? border : 0x18FFFFFF);
    }

    /** Whole slider: rectangle, filled part, a thin knob and the centred value text. */
    public static void slider(DrawContext c, int x, int y, int w, int h, double value, Text message, boolean hovered, boolean active) {
        button(c, x, y, w, h, hovered, active);
        int r = Math.min(5, h / 2);
        int inner = w - 2;
        int fillW = (int) Math.round(Math.max(0, Math.min(1, value)) * inner);
        int acc = Draw.accent();
        if (fillW > 2) Draw.roundRectV(c, x + 1, y + 1, fillW, h - 2, Math.max(0, r - 1),
                Draw.withAlpha(acc, active ? (hovered ? 0x70 : 0x50) : 0x20), Draw.withAlpha(acc, active ? (hovered ? 0x48 : 0x30) : 0x14));
        int kx = Math.max(x + 2, Math.min(x + w - 4, x + 1 + fillW - 1));
        Draw.roundRect(c, kx - 1, y + 2, 4, h - 4, 2, active ? 0xFFFFFFFF : 0xFF6C7080);
        TextRenderer tr = MinecraftClient.getInstance().textRenderer;
        Text t = message;
        int tw = tr.getWidth(t);
        if (tw > w - 8) {
            String s = Draw.ellipsize(tr, t.getString(), w - 8);
            c.drawText(tr, s, x + (w - tr.getWidth(s)) / 2, y + (h - 8) / 2, active ? 0xFFFFFFFF : 0xFFA0A0A0, true);
        } else {
            c.drawText(tr, t, x + (w - tw) / 2, y + (h - 8) / 2, active ? 0xFFFFFFFF : 0xFFA0A0A0, true);
        }
    }
}
