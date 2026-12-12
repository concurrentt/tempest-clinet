package dev.tempest.modules;

import dev.tempest.gui.Draw;
import dev.tempest.module.BoolSetting;
import dev.tempest.module.Category;
import dev.tempest.module.ColorSetting;
import dev.tempest.module.ModeSetting;
import dev.tempest.module.Module;
import dev.tempest.module.ModuleManager;
import dev.tempest.module.NumberSetting;
import dev.tempest.mixin.BreakProgressAccessor;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.math.MathHelper;

/**
 * Break Ring: a small ring around the crosshair that fills up while you mine a block, so you can see exactly when
 * it'll break. Green when it's nearly done (optional), with an optional percentage.
 */
public final class BreakRingModule extends Module {
    private final NumberSetting size = add(new NumberSetting("size", "Size", 9, 5, 16, 1));
    private final NumberSetting thickness = add(new NumberSetting("thickness", "Thickness", 2, 1, 4, 1));
    private final ModeSetting colorMode = add(new ModeSetting("color_mode", "Colour", "Theme", "Theme", "Custom", "Fill Up"));
    private final ColorSetting color = add(new ColorSetting("color", "Custom Colour", 0xFFFFFFFF));
    private final BoolSetting percent = add(new BoolSetting("percent", "Show Percent", false));

    private static float shown, fade;
    private static long lastNs;

    public BreakRingModule() {
        super("break_ring", "Break Ring", "A ring at the crosshair that fills up while you mine a block.", Category.VISUALS, false);
        keyHint = "Fill Up goes from red to green as the block gets closer to breaking.";
    }

    /** Every frame, from the HUD. */
    public static void render(DrawContext ctx) {
        BreakRingModule m = ModuleManager.get(BreakRingModule.class);
        long now = System.nanoTime();
        float dt = lastNs == 0 ? 0.016f : Math.min(0.1f, (now - lastNs) / 1e9f);
        lastNs = now;
        if (m == null || !m.isEnabled()) { shown = 0; fade = 0; return; }
        MinecraftClient c = MinecraftClient.getInstance();
        if (c.interactionManager == null || c.player == null || c.options.hudHidden) return;
        boolean breaking = c.interactionManager.isBreakingBlock();
        float p = 0f;
        try { p = breaking ? ((BreakProgressAccessor) c.interactionManager).tempest$breakProgress() : 0f; } catch (Throwable ignored) { }
        p = MathHelper.clamp(p, 0f, 1f);
        // ease toward the real progress (it only moves 20 times a second), snap back when a new block starts
        if (p < shown - 0.2f) shown = p;
        shown += (p - shown) * (1f - (float) Math.exp(-dt * 22f));
        fade = MathHelper.clamp(fade + (breaking && p > 0f ? dt * 8f : -dt * 5f), 0f, 1f);
        if (fade <= 0.01f) return;

        int cx = ctx.getScaledWindowWidth() / 2, cy = ctx.getScaledWindowHeight() / 2;
        int r = m.size.getInt(), th = m.thickness.getInt();
        int alpha = Math.round(fade * 255);
        int col = switch (m.colorMode.get()) {
            case "Custom" -> m.color.get() & 0xFFFFFF;
            case "Fill Up" -> MathHelper.hsvToRgb(shown * 0.33f, 0.8f, 1f) & 0xFFFFFF;
            default -> Draw.accent() & 0xFFFFFF;
        };
        // track (faint full ring), then the filled arc from the top going clockwise
        arc(ctx, cx, cy, r, th, 1f, Draw.withAlpha(0x000000, Math.round(alpha * 0.45f)));
        arc(ctx, cx, cy, r, th, shown, Draw.withAlpha(col, alpha));
        if (m.percent.get()) {
            String s = Math.round(shown * 100) + "%";
            Draw.centered(ctx, c.textRenderer, s, cx, cy + r + 4, Draw.withAlpha(0xFFFFFF, alpha));
        }
    }

    /** An arc of a ring: small squares along the circle, enough that it looks smooth at any size. */
    private static void arc(DrawContext ctx, int cx, int cy, int r, int th, float amount, int argb) {
        int n = Math.max(24, (int) Math.round(Math.PI * 2 * r / Math.max(1, th) * 1.15));
        int steps = Math.round(n * amount);
        for (int i = 0; i < steps; i++) {
            double a = (i + 0.5) / n * Math.PI * 2 - Math.PI / 2;
            float px = cx + (float) Math.cos(a) * r, py = cy + (float) Math.sin(a) * r;
            int x0 = Math.round(px - th / 2f), y0 = Math.round(py - th / 2f);
            ctx.fill(x0, y0, x0 + th, y0 + th, argb);
        }
    }
}
