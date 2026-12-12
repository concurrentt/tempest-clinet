package dev.tempest.render;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.tempest.modules.CustomSkyModule;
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

/**
 * Custom Sky, drawn by a shader (assets/tempest/shaders/core/shader_sky.*): a box around the camera inside the
 * game's own sky pass, and the GPU paints every pixel of it from the direction you're looking - stars, the
 * Milky Way, nebulae, auroras, a black hole, sun, moon and clouds, all worked out per pixel, animated, sharp at any
 * resolution. The settings ride along on the box's corners (UV and colour), so no extra uniforms are needed.
 * Blocks drawn later cover it, exactly like the vanilla sky.
 */
public final class ShaderSky {
    /** Scene names, in the shader's order. */
    public static final String[] NAMES = {"Dynamic", "Clear Day", "Golden Sunset", "Deep Space", "Northern Lights",
            "Galaxy", "Nebula", "Black Hole", "Total Eclipse", "Ringed Planet"};
    /** Horizon colour of each scene (the fog is pulled towards it); Dynamic / Clear Day follow the time of day. */
    private static final int[] HORIZON = {0xB4CFEA, 0xB4CFEA, 0xE8A45C, 0x050608, 0x07110F, 0x060609, 0x12070A, 0x070606,
            0x4A2A20, 0x121826};
    /** Top-of-sky colour (the vanilla sky dome underneath is tinted to it). */
    private static final int[] TOP = {0x3F78C8, 0x3F78C8, 0x5A7FA6, 0x010102, 0x020406, 0x010103, 0x030103, 0x010101,
            0x05070F, 0x040713};

    private static final float S = 60f;
    private static final long T0 = System.nanoTime();
    private static RenderPipeline pipeline;
    private static RenderLayer layer;
    private static boolean failed, checked;

    /** Lightning: brightens the sky for a moment (set by WeatherFxModule, fades by itself). */
    public static volatile float flash;

    private ShaderSky() { }

    /**
     * What the sky shader needs, for anything else that draws the sky (water reflections, the main menu):
     * time, the packed scene code (without the sun), the sun angle, and r/g/b = turn, brightness / 2, clouds.
     * Uses Custom Sky's settings when it's on in the Overworld, otherwise the Dynamic sky.
     */
    public record Params(float time, int code, float angle, int rgb) { }

    public static Params params(MinecraftClient mc, float tickDelta) {
        CustomSkyModule m = dev.tempest.module.ModuleManager.get(CustomSkyModule.class);
        boolean on = CustomSkyModule.active() != null;
        double speed = m == null ? 1.0 : m.speed.get();
        float time = (float) (((System.nanoTime() - T0) / 1e9) * speed % 3600.0);
        // outside the Overworld (the End) there's no blue sky to reflect: use the dark space sky
        boolean overworld = mc.world == null || mc.world.getRegistryKey() == net.minecraft.world.World.OVERWORLD;
        int scene = on ? m.sceneIndex() : overworld ? 0 : 3;
        int stars = m == null ? 4 : MathHelper.clamp((int) Math.round(m.stars.get() * 4), 0, 7);
        boolean meteors = on && m.meteors.get();
        int code = scene | (meteors ? 64 : 0) | (stars << 7);
        float angle = mc.world == null ? 0.02f : MathHelper.clamp(sunAngle(mc, tickDelta), 0f, 0.9999f);
        float rot = on ? m.rotation.getFloat() : 0f, bright = (m == null ? 1f : m.brightness.getFloat()) * (1f + flash * 1.4f);
        float clouds = overcast(mc, m == null ? 0.42f : m.clouds.getFloat(), tickDelta);
        int r = MathHelper.clamp(Math.round(rot / 360f * 255f), 0, 255);
        int g = MathHelper.clamp(Math.round(bright / 2f * 255f), 0, 255);
        int b = MathHelper.clamp(Math.round(clouds * 255f), 0, 255);
        return new Params(time, code, angle, (r << 16) | (g << 8) | b);
    }

    public static int index(String name) {
        for (int i = 0; i < NAMES.length; i++) if (NAMES[i].equals(name)) return i;
        return 0;
    }

    /** False if the shader couldn't be built on this PC (then the old picture sky is used instead). */
    public static boolean works() { return !failed; }

    private static boolean setUp() {
        if (failed) return false;
        if (layer != null) return true;
        try {
            pipeline = RenderPipelines.register(RenderPipeline.builder(RenderPipelines.TRANSFORMS_AND_PROJECTION_SNIPPET)
                    .withLocation(Identifier.of("tempest", "pipeline/shader_sky"))
                    .withVertexShader(Identifier.of("tempest", "core/shader_sky"))
                    .withFragmentShader(Identifier.of("tempest", "core/shader_sky"))
                    .withVertexFormat(VertexFormats.POSITION_TEXTURE_COLOR, VertexFormat.DrawMode.QUADS)
                    .withBlend(BlendFunction.TRANSLUCENT)
                    .withDepthWrite(false)
                    .withCull(false)
                    .build());
            layer = RenderLayer.of("tempest_shader_sky", RenderSetup.builder(pipeline).build());
            return true;
        } catch (Throwable t) {
            fail(t);
            return false;
        }
    }

    private static void fail(Throwable t) {
        failed = true;
        System.err.println("[Tempest] Shader sky turned off (using the picture sky instead): " + t);
    }

    /** The sun's angle (0..1 of a day, 0 = noon) the same way the game works it out. */
    public static float sunAngle(MinecraftClient mc, float tickDelta) {
        double d = MathHelper.fractionalPart((mc.world.getTimeOfDay() + tickDelta) / 24000.0 - 0.25);
        double e = 0.5 - Math.cos(d * Math.PI) / 2.0;
        return (float) ((d * 2.0 + e) / 3.0);
    }

    /** How much it's day (0 night .. 1 day), matching the shader. */
    private static float dayAmount(float angle) {
        float sunY = (float) Math.cos(angle * Math.PI * 2) / 1.0072f;
        float x = MathHelper.clamp((sunY + 0.16f) / 0.30f, 0f, 1f);
        return x * x * (3f - 2f * x);
    }

    private static int lerpRgb(int a, int b, float t) {
        int r = Math.round(((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * t);
        int g = Math.round(((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * t);
        int bl = Math.round((a & 255) + ((b & 255) - (a & 255)) * t);
        return (r << 16) | (g << 8) | bl;
    }

    /** Rain fills the sky with cloud (the shader draws it overcast instead of a clear sky behind a grey veil). */
    private static float overcast(MinecraftClient mc, float clouds, float tickDelta) {
        if (mc.world == null) return clouds;
        return Math.max(clouds, mc.world.getRainGradient(tickDelta) * 0.95f);
    }

    /** Only Dynamic follows the clock; the other scenes always look the same, so their fog colour is fixed. */
    public static int horizon(int scene, MinecraftClient mc) {
        scene = MathHelper.clamp(scene, 0, NAMES.length - 1);
        if (scene == 0 && mc.world != null) {
            float d = dayAmount(sunAngle(mc, 0f));
            int base = lerpRgb(0x090D1C, HORIZON[0], d);
            return lerpRgb(base, 0xD8905C, 4f * d * (1f - d) * 0.65f);       // warm fog around sunrise / sunset
        }
        return HORIZON[scene];
    }

    public static int top(int scene, MinecraftClient mc) {
        scene = MathHelper.clamp(scene, 0, NAMES.length - 1);
        if (scene == 0 && mc.world != null) return lerpRgb(0x020309, TOP[0], dayAmount(sunAngle(mc, 0f)));
        return TOP[scene];
    }

    /** Draws the sky. Returns false if it couldn't (the caller then draws the picture sky). */
    public static boolean render(CustomSkyModule m, MinecraftClient mc, float alpha) {
        if (!setUp()) return false;
        try {
            if (!checked) {
                checked = true;
                if (!RenderSystem.getDevice().precompilePipeline(pipeline).isValid()) {
                    fail(new IllegalStateException("shader didn't compile"));
                    return false;
                }
            }
            float tickDelta = mc.getRenderTickCounter().getTickProgress(false);
            float time = (float) (((System.nanoTime() - T0) / 1e9) * m.speed.get() % 3600.0);
            int scene = m.sceneIndex();
            int stars = MathHelper.clamp((int) Math.round(m.stars.get() * 4), 0, 7);
            int code = scene | (m.meteors.get() ? 64 : 0) | (stars << 7) | (m.quality.is("Performance") ? 1024 : 0);
            float angle = MathHelper.clamp(sunAngle(mc, tickDelta), 0f, 0.9999f);
            float v = code + angle;
            int r = MathHelper.clamp(Math.round(m.rotation.getFloat() / 360f * 255f), 0, 255);
            int g = MathHelper.clamp(Math.round(m.brightness.getFloat() * (1f + flash * 1.4f) / 2f * 255f), 0, 255);
            int b = MathHelper.clamp(Math.round(overcast(mc, m.clouds.getFloat(), tickDelta) * 255f), 0, 255);
            int a = MathHelper.clamp(Math.round(alpha * 255f), 0, 255);
            int argb = (a << 24) | (r << 16) | (g << 8) | b;

            BufferBuilder buf = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_TEXTURE_COLOR);
            float[][] faces = {
                    {-S, -S, -S, S, -S, -S, S, -S, S, -S, -S, S},   // bottom
                    {-S, S, -S, -S, S, S, S, S, S, S, S, -S},       // top
                    {-S, -S, -S, -S, S, -S, S, S, -S, S, -S, -S},   // north
                    {-S, -S, S, S, -S, S, S, S, S, -S, S, S},       // south
                    {-S, -S, -S, -S, -S, S, -S, S, S, -S, S, -S},   // west
                    {S, -S, -S, S, S, -S, S, S, S, S, -S, S}};      // east
            for (float[] f : faces) {
                for (int i = 0; i < 4; i++) buf.vertex(f[i * 3], f[i * 3 + 1], f[i * 3 + 2]).texture(time, v).color(argb);
            }
            BuiltBuffer built = buf.endNullable();
            if (built != null) layer.draw(built);
            return true;
        } catch (Throwable t) {
            fail(t);
            return false;
        }
    }
}
