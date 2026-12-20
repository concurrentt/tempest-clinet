package dev.tempest.modules;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import dev.tempest.module.Category;
import dev.tempest.module.ColorSetting;
import dev.tempest.module.ModeSetting;
import dev.tempest.module.Module;
import dev.tempest.module.ModuleManager;
import dev.tempest.module.NumberSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.GpuSampler;
import net.minecraft.client.render.state.WorldBorderRenderState;
import net.minecraft.client.texture.AbstractTexture;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.border.WorldBorder;

/**
 * World Border: always shows the world border, even when a server's resource pack hides it (cpvp.gg and many PvP
 * servers ship a see-through border texture). Tempest draws the wall with its own texture, so no pack can blank it,
 * and lets you pick how far away it shows up, how strong it is and its colour.
 */
public final class WorldBorderModule extends Module {
    private final ModeSetting style = add(new ModeSetting("style", "Style", "Stripes", "Stripes", "Grid", "Solid"));
    private final ModeSetting colorMode = add(new ModeSetting("color_mode", "Colour", "Game", "Game", "Theme", "Custom"));
    private final ColorSetting color = add(new ColorSetting("color", "Custom Colour", 0xFF35A8FF));
    private final NumberSetting range = add(new NumberSetting("range", "Shows From (blocks)", 16, 4, 64, 1));
    private final NumberSetting opacity = add(new NumberSetting("opacity", "Opacity", 80, 15, 100, 5));

    private static final Identifier TEX_ID = Identifier.of("tempest", "dynamic/world_border");
    private static BorderTexture texture;
    private static String textureStyle;

    public WorldBorderModule() {
        super("world_border", "World Border", "Always see the world border, even when a server pack hides it.", Category.VISUALS, false);
        keyHint = "Shows From is how close you need to be before the wall fades in. Game colour keeps blue / green / red for a still, growing or shrinking border.";
    }

    private static WorldBorderModule on() {
        WorldBorderModule m = ModuleManager.get(WorldBorderModule.class);
        return m != null && m.isEnabled() ? m : null;
    }

    /** Called after the game works out how visible the border is this frame. */
    public static void adjust(WorldBorder border, Vec3d pos, WorldBorderRenderState state) {
        WorldBorderModule m = on();
        if (m == null || border == null || pos == null) return;
        try {
            double inside = border.getDistanceInsideBorder(pos.x, pos.z);      // negative once you're outside it
            double r = Math.max(1, m.range.get());
            double fade = inside <= 0 ? 1 : MathHelper.clamp(1 - inside / r, 0, 1);
            fade = fade * fade * (3 - 2 * fade);                              // smooth fade-in as you walk up
            state.alpha = MathHelper.clamp(fade * m.opacity.get() / 100.0, 0, 1);
            switch (m.colorMode.get()) {
                case "Theme" -> state.tint = 0xFF000000 | (dev.tempest.gui.Draw.accent() & 0xFFFFFF);
                case "Custom" -> state.tint = 0xFF000000 | (m.color.get() & 0xFFFFFF);
                default -> { }
            }
        } catch (Throwable ignored) { }
    }

    /** The texture the wall is drawn with: Tempest's own while the module is on, otherwise whatever the game picks. */
    public static AbstractTexture texture(AbstractTexture vanilla) {
        WorldBorderModule m = on();
        if (m == null) return vanilla;
        try {
            String st = m.style.get();
            if (texture == null || !st.equals(textureStyle)) {
                NativeImage img = paint(st);
                if (texture == null) {
                    texture = new BorderTexture(img);
                    MinecraftClient.getInstance().getTextureManager().registerTexture(TEX_ID, texture);
                } else {
                    texture.setImage(img);
                    texture.upload();
                }
                textureStyle = st;
            }
            return texture;
        } catch (Throwable t) {
            return vanilla;
        }
    }

    /** 64x64, white (the game tints it), tiles across 2 blocks. */
    private static NativeImage paint(String style) {
        final int n = 64;
        NativeImage img = new NativeImage(n, n, false);
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                float a;
                switch (style) {
                    case "Grid" -> {
                        int gx = Math.min(x % 32, 32 - x % 32), gy = Math.min(y % 32, 32 - y % 32);
                        float line = 1f - MathHelper.clamp((Math.min(gx, gy) - 1f) / 1.5f, 0f, 1f);
                        a = 0.16f + 0.84f * line;
                    }
                    case "Solid" -> {
                        int gy = Math.min(y % 32, 32 - y % 32);
                        a = 0.42f + (gy < 1 ? 0.25f : 0f);                       // faint line every block keeps depth readable
                    }
                    default -> {                                                // diagonal stripes, like the game's
                        float t = ((x + y) % 16) / 16f;
                        float d = Math.abs(t - 0.5f) * 2f;                       // 0 in the stripe middle, 1 between stripes
                        float stripe = 1f - MathHelper.clamp((d - 0.45f) / 0.12f, 0f, 1f);
                        a = 0.12f + 0.88f * stripe;
                    }
                }
                int al = MathHelper.clamp(Math.round(a * 255), 0, 255);
                img.setColorArgb(x, y, (al << 24) | 0xFFFFFF);
            }
        }
        return img;
    }

    /** Repeats across the wall (the game scrolls the texture coordinates past 0..1). */
    private static final class BorderTexture extends NativeImageBackedTexture {
        BorderTexture(NativeImage img) { super(() -> "Tempest world border", img); }

        @Override
        public GpuSampler getSampler() {
            try { return RenderSystem.getSamplerCache().getRepeated(FilterMode.LINEAR); }
            catch (Throwable t) { return super.getSampler(); }
        }
    }
}
