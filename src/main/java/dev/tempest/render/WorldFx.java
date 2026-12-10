package dev.tempest.render;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BuiltBuffer;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderSetup;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.Map;

/**
 * Shader-drawn world effects (Better Water, Weather Effects' mist / snow / rain, Target Ring). Each is its own small
 * GPU program (assets/tempest/shaders/core/fx_*.fsh, sharing fx_world.vsh); they're all drawn once a frame right
 * after the game's water and glass (mixin/WorldFxMixin), with positions relative to the camera. Settings ride along
 * on the vertices. If one doesn't build on a PC it's switched off on its own and the game carries on.
 */
public final class WorldFx {
    public enum Kind { WATER, MIST, WEATHER, RING }

    private static final Map<Kind, RenderLayer> LAYERS = new HashMap<>();
    private static final Map<Kind, RenderPipeline> PIPES = new HashMap<>();
    private static final Map<Kind, Boolean> BROKEN = new HashMap<>();
    private static final Map<Kind, Boolean> CHECKED = new HashMap<>();
    private static long lastFrame = -1;
    private static long frame;
    public static final long T0 = System.nanoTime();

    private WorldFx() { }

    /** A new frame is starting (from ClipRenderMixin, GameRenderer.render). */
    public static void newFrame() { frame++; }

    /** Seconds since the game started (for animation). */
    public static float seconds() { return (float) (((System.nanoTime() - T0) / 1e9) % 3600.0); }

    private static RenderPipeline build(Kind k) {
        String frag = switch (k) { case WATER -> "fx_water"; case MIST -> "fx_mist"; case WEATHER -> "fx_weather"; case RING -> "fx_ring"; };
        BlendFunction blend = switch (k) { case RING -> BlendFunction.ADDITIVE; case WEATHER -> BlendFunction.LIGHTNING; default -> BlendFunction.TRANSLUCENT; };
        return RenderPipelines.register(RenderPipeline.builder(RenderPipelines.TRANSFORMS_PROJECTION_FOG_SNIPPET)
                .withLocation(Identifier.of("tempest", "pipeline/" + frag))
                .withVertexShader(Identifier.of("tempest", "core/fx_world"))
                .withFragmentShader(Identifier.of("tempest", "core/" + frag))
                .withVertexFormat(VertexFormats.POSITION_TEXTURE_COLOR_LIGHT, VertexFormat.DrawMode.QUADS)
                .withBlend(blend)
                .withDepthWrite(false)
                .withCull(false)
                .build());
    }

    /** The layer for an effect, or null if it can't be drawn on this PC. */
    public static RenderLayer layer(Kind k) {
        if (Boolean.TRUE.equals(BROKEN.get(k))) return null;
        try {
            RenderLayer l = LAYERS.get(k);
            if (l == null) {
                RenderPipeline p = build(k);
                PIPES.put(k, p);
                l = RenderLayer.of("tempest_" + k.name().toLowerCase(), RenderSetup.builder(p).build());
                LAYERS.put(k, l);
            }
            if (!Boolean.TRUE.equals(CHECKED.get(k))) {
                CHECKED.put(k, true);
                if (!RenderSystem.getDevice().precompilePipeline(PIPES.get(k)).isValid()) { broken(k, "shader didn't compile"); return null; }
            }
            return l;
        } catch (Throwable t) {
            broken(k, String.valueOf(t));
            return null;
        }
    }

    public static void broken(Kind k, String why) {
        BROKEN.put(k, true);
        System.err.println("[Tempest] " + k + " effect turned off: " + why);
    }

    public static BufferBuilder begin() {
        return Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_TEXTURE_COLOR_LIGHT);
    }

    public static void draw(Kind k, BufferBuilder b) {
        BuiltBuffer built = b.endNullable();
        RenderLayer l = layer(k);
        if (built == null) return;
        if (l == null) { built.close(); return; }
        try { l.draw(built); } catch (Throwable t) { broken(k, String.valueOf(t)); }
    }

    /** Camera x / z modulo 256 blocks, in 1/64ths, packed the way BufferBuilder.light() takes it (see fx_noise). */
    public static int camPacked(Vec3d cam) {
        int x = (int) (MathHelper.floorMod(cam.x, 256.0) * 64.0) & 0x3FFF;
        int z = (int) (MathHelper.floorMod(cam.z, 256.0) * 64.0) & 0x3FFF;
        return (z << 16) | x;
    }

    // ------------------------------------------------------------------ once a frame, after water / glass
    public static void afterTranslucent() {
        if (lastFrame == frame) return;           // drawn already this frame (two hooks, whichever comes first)
        lastFrame = frame;
        MinecraftClient c = MinecraftClient.getInstance();
        if (c.world == null || c.player == null || c.gameRenderer == null) return;
        float td = c.getRenderTickCounter().getTickProgress(false);
        try { dev.tempest.modules.BetterWaterModule.render(c, td); } catch (Throwable t) { broken(Kind.WATER, String.valueOf(t)); }
        try { dev.tempest.modules.WeatherFxModule.render(c, td); } catch (Throwable t) { broken(Kind.WEATHER, String.valueOf(t)); }
        try { dev.tempest.modules.TargetRingModule.render(c, td); } catch (Throwable t) { broken(Kind.RING, String.valueOf(t)); }
    }
}
