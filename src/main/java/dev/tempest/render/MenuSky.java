package dev.tempest.render;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.tempest.module.ModuleManager;
import dev.tempest.modules.CustomSkyModule;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;

/**
 * Main menu background "Live Sky": your Custom Sky scene drawn live by the sky shader (core/menu_sky), the camera
 * slowly turning. Dynamic runs through a whole day every few minutes. Returns false if it can't be drawn here
 * (then a picture background is used).
 */
public final class MenuSky {
    private static final Identifier WHITE = Identifier.of("tempest", "textures/gui/white.png");
    private static final long T0 = System.nanoTime();
    private static RenderPipeline pipeline;
    private static boolean failed, checked;

    private MenuSky() { }

    public static boolean draw(DrawContext ctx, int width, int height) {
        if (failed) return false;
        try {
            if (pipeline == null) {
                pipeline = RenderPipelines.register(RenderPipeline.builder(RenderPipelines.POSITION_TEX_COLOR_SNIPPET)
                        .withLocation(Identifier.of("tempest", "pipeline/menu_sky"))
                        .withVertexShader(Identifier.of("tempest", "core/menu_sky"))
                        .withFragmentShader(Identifier.of("tempest", "core/menu_sky"))
                        .build());
            }
            if (!checked) {
                checked = true;
                if (!RenderSystem.getDevice().precompilePipeline(pipeline).isValid()) throw new IllegalStateException("shader didn't compile");
            }
            CustomSkyModule m = ModuleManager.get(CustomSkyModule.class);
            float secs = (float) ((System.nanoTime() - T0) / 1e9);
            float time = (float) (secs * (m == null ? 1.0 : Math.max(0.2, m.speed.get())) % 3600.0);
            int scene = m == null ? 3 : m.sceneIndex();
            int stars = m == null ? 4 : MathHelper.clamp((int) Math.round(m.stars.get() * 4), 0, 7);
            int code = scene | 64 | (stars << 7) | (m != null && m.quality.is("Performance") ? 1024 : 0);
            // Dynamic: a whole day every 4 minutes, starting at golden hour; Clear Day: late morning
            float angle = scene == 0 ? (float) ((0.2 + secs / 240.0) % 1.0) : scene == 1 ? 0.08f : 0.0f;
            angle = MathHelper.clamp(angle, 0f, 0.9999f);
            float bright = m == null ? 1f : m.brightness.getFloat();
            float clouds = m == null ? 0.42f : m.clouds.getFloat();
            int g = MathHelper.clamp(Math.round(bright / 2f * 255f), 0, 255);
            int b = MathHelper.clamp(Math.round(clouds * 255f), 0, 255);
            int color = 0xFF000000 | (g << 8) | b;
            ctx.drawTexture(pipeline, WHITE, 0, 0, time, code + angle, width, height, 0, 0, 1, 1, color);
            return true;
        } catch (Throwable t) {
            failed = true;
            System.err.println("[Tempest] Live Sky menu background turned off: " + t);
            return false;
        }
    }
}
