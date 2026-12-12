package dev.tempest.modules;

import dev.tempest.module.ColorSetting;
import dev.tempest.module.Category;
import dev.tempest.module.ModeSetting;
import dev.tempest.module.Module;
import dev.tempest.module.NumberSetting;
import dev.tempest.mixin.OverlayTextureAccessor;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.math.MathHelper;

/**
 * Hurt Colour: the flash on players and mobs when they get hit, in any colour (or rainbow) instead of red, and as
 * strong or faint as you like. The game keeps that tint in a tiny 16x16 texture; this repaints its "hurt" half.
 */
public final class HurtColorModule extends Module {
    private static final int VANILLA = 0xB2FF0000;

    private final ModeSetting mode = add(new ModeSetting("mode", "Colour", "Custom", "Custom", "Theme", "Rainbow"));
    private final ColorSetting color = add(new ColorSetting("color", "Custom Colour", 0xFF39C6FF));
    private final NumberSetting strength = add(new NumberSetting("strength", "Strength", 70, 10, 100, 5));
    private final NumberSetting speed = add(new NumberSetting("speed", "Rainbow Speed", 1.0, 0.2, 3.0, 0.1));

    private int painted = VANILLA;

    public HurtColorModule() {
        super("hurt_color", "Hurt Colour", "Change the red flash on players and mobs when they're hit.", Category.VISUALS, false);
        keyHint = "Strength is how strongly they're tinted. Turn it off to get the normal red back.";
    }

    @Override
    public void onTick(MinecraftClient c) {
        int want;
        int a = MathHelper.clamp((int) Math.round(strength.get() * 2.55), 0, 255);
        switch (mode.get()) {
            case "Theme" -> want = dev.tempest.gui.Draw.accent();
            case "Rainbow" -> {
                float hue = (float) ((System.currentTimeMillis() / 1000.0 * 0.25 * speed.get()) % 1.0);
                want = MathHelper.hsvToRgb(hue, 0.85f, 1f);
            }
            default -> want = color.get();
        }
        paint(c, (a << 24) | (want & 0xFFFFFF));
    }

    @Override
    public void onDisable() { paint(MinecraftClient.getInstance(), VANILLA); }

    /** Repaints the hurt half of the overlay texture (only when the colour actually changes). */
    private void paint(MinecraftClient c, int argb) {
        if (argb == painted || c == null || c.gameRenderer == null) return;
        try {
            NativeImageBackedTexture tex = ((OverlayTextureAccessor) c.gameRenderer.getOverlayTexture()).tempest$texture();
            NativeImage img = tex.getImage();
            if (img == null) return;
            for (int yy = 0; yy < 8; yy++) for (int xx = 0; xx < 16; xx++) img.setColorArgb(xx, yy, argb);
            tex.upload();
            painted = argb;
        } catch (Throwable t) {
            painted = argb;                                     // don't retry every tick
        }
    }
}
