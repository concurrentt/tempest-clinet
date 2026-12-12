package dev.tempest.render;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BuiltBuffer;
import net.minecraft.client.render.OutputTarget;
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
    private static boolean mainHookSeen;
    public static final long T0 = System.nanoTime();

    /**
     * Where the effects are drawn: with Fabulous graphics the game keeps its water and glass in a separate picture that
     * is laid over everything at the end, so ours go into that same picture - otherwise the game's water would cover
     * them (Better Water itself, and e.g. a Target Ring or rain over a lake). On Fast / Fancy that picture doesn't exist
     * and this is just the normal screen.
     */
    private static final OutputTarget TRANSLUCENT_TARGET = new OutputTarget("tempest_translucent", () -> {
        MinecraftClient c = MinecraftClient.getInstance();
        net.minecraft.client.gl.Framebuffer f = null;
        try { if (c.worldRenderer != null) f = c.worldRenderer.getTranslucentFramebuffer(); } catch (Throwable ignored) { }
        return f != null ? f : c.getFramebuffer();
    });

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
                .withVertexShader(Identifier.of("tempest", k == Kind.WATER ? "core/fx_water" : "core/fx_world"))
                .withFragmentShader(Identifier.of("tempest", "core/" + frag))
                .withVertexFormat(k == Kind.WATER ? VertexFormats.POSITION_COLOR_TEXTURE_OVERLAY_LIGHT_NORMAL
                        : VertexFormats.POSITION_TEXTURE_COLOR_LIGHT, VertexFormat.DrawMode.QUADS)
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
                RenderSetup.Builder setup = RenderSetup.builder(p);
                setup.outputTarget(TRANSLUCENT_TARGET);
                l = RenderLayer.of("tempest_" + k.name().toLowerCase(), setup.build());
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

    /** Better Water has more to send per corner (its biome colour, rain), so it uses the bigger entity format. */
    public static BufferBuilder beginWater() {
        return Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR_TEXTURE_OVERLAY_LIGHT_NORMAL);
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
    /** From the main spot (right after the game's water and glass). */
    public static void afterTranslucentMain() {
        mainHookSeen = true;
        afterTranslucent();
    }

    /** From the backup spot: only used if the main one never runs (another mod changed that code). */
    public static void afterTranslucentFallback() {
        if (!mainHookSeen) afterTranslucent();
    }

    private static long lastDrawMs;

    /** When the effects were last drawn (0 = never) - lets Better Water tell you if another mod blocks the hook. */
    public static long lastDrawMs() { return lastDrawMs; }

    private static void afterTranslucent() {
        if (lastFrame == frame && frame != 0) return;     // drawn already this frame
        lastFrame = frame;
        lastDrawMs = System.currentTimeMillis();
        MinecraftClient c = MinecraftClient.getInstance();
        if (c.world == null || c.player == null || c.gameRenderer == null) return;
        float td = c.getRenderTickCounter().getTickProgress(false);
        boolean pack = dev.tempest.util.ShaderPacks.inUse();     // a shader pack has its own water and fog
        if (!pack) try { dev.tempest.modules.BetterWaterModule.render(c, td); } catch (Throwable t) { broken(Kind.WATER, String.valueOf(t)); }
        try { dev.tempest.modules.WeatherFxModule.render(c, td, !pack); } catch (Throwable t) { broken(Kind.WEATHER, String.valueOf(t)); }
        try { dev.tempest.modules.TargetRingModule.render(c, td); } catch (Throwable t) { broken(Kind.RING, String.valueOf(t)); }
    }
}
