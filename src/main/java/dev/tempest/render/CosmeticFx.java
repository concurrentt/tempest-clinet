package dev.tempest.render;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.RenderSetup;
import net.minecraft.util.Identifier;

import java.util.HashMap;
import java.util.Map;

/**
 * Shader capes and wings (assets/tempest/shaders/core/fx_cosmetic.fsh): the game's normal entity drawing, but the
 * colour is a moving effect - galaxy, aurora, lava or holographic. The texture only gives the shape.
 * Capes use the solid version, wings the see-through one. Anything that fails falls back to the normal look.
 */
public final class CosmeticFx {
    /** Effect names, index = the shader's FX number. */
    public static final String[] EFFECTS = {"None", "Galaxy", "Aurora", "Lava", "Holographic"};

    private static final Map<String, RenderPipeline> PIPES = new HashMap<>();
    private static final Map<String, RenderLayer> LAYERS = new HashMap<>();
    private static boolean broken;

    private CosmeticFx() { }

    public static int effectOf(String name) {
        for (int i = 1; i < EFFECTS.length; i++) if (EFFECTS[i].equalsIgnoreCase(name)) return i;
        return 0;
    }

    /** The effect for a Tempest cape texture (tempest:textures/cape/galaxy_fx.png ...), or 0. */
    public static int capeEffect(Identifier tex) {
        if (tex == null || !tex.getNamespace().equals("tempest")) return 0;
        String p = tex.getPath();
        if (!p.startsWith("textures/cape/") || !p.endsWith("_fx.png")) return 0;
        return switch (p.substring("textures/cape/".length(), p.length() - "_fx.png".length())) {
            case "galaxy" -> 1;
            case "aurora" -> 2;
            case "lava" -> 3;
            case "holographic" -> 4;
            default -> 0;
        };
    }

    private static RenderPipeline pipe(int fx, boolean translucent) {
        String key = fx + (translucent ? "t" : "s");
        RenderPipeline p = PIPES.get(key);
        if (p != null) return p;
        RenderPipeline.Builder b = RenderPipeline.builder(RenderPipelines.ENTITY_SNIPPET, RenderPipelines.GLOBALS_SNIPPET)
                .withLocation(Identifier.of("tempest", "pipeline/fx_cosmetic_" + key))
                .withFragmentShader(Identifier.of("tempest", "core/fx_cosmetic"))
                .withShaderDefine("FX", fx)
                .withSampler("Sampler1");
        if (translucent) {
            b.withShaderDefine("ALPHA_CUTOUT", 0.1f).withShaderDefine("PER_FACE_LIGHTING")
                    .withBlend(BlendFunction.TRANSLUCENT).withCull(false);
        }
        p = RenderPipelines.register(b.build());
        PIPES.put(key, p);
        if (!RenderSystem.getDevice().precompilePipeline(p).isValid()) throw new IllegalStateException("shader didn't compile");
        return p;
    }

    /** Cape layer (solid, like the normal cape) with effect {@code fx}; the normal layer if it can't be built. */
    public static RenderLayer cape(Identifier tex, int fx) {
        if (fx <= 0 || broken) return RenderLayers.entitySolid(tex);
        try {
            return LAYERS.computeIfAbsent("cape|" + fx + "|" + tex, k -> RenderLayer.of("tempest_fx_cape",
                    RenderSetup.builder(pipe(fx, false)).texture("Sampler0", tex).useLightmap().useOverlay().build()));
        } catch (Throwable t) {
            fail(t);
            return RenderLayers.entitySolid(tex);
        }
    }

    /** Wings layer (see-through, like the normal wings) with effect {@code fx}. */
    public static RenderLayer wings(Identifier tex, int fx) {
        if (fx <= 0 || broken) return RenderLayers.entityTranslucent(tex);
        try {
            return LAYERS.computeIfAbsent("wings|" + fx + "|" + tex, k -> RenderLayer.of("tempest_fx_wings",
                    RenderSetup.builder(pipe(fx, true)).texture("Sampler0", tex).useLightmap().useOverlay().translucent().build()));
        } catch (Throwable t) {
            fail(t);
            return RenderLayers.entityTranslucent(tex);
        }
    }

    private static void fail(Throwable t) {
        broken = true;
        System.err.println("[Tempest] Shader capes / wings turned off: " + t);
    }
}
