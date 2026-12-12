package dev.tempest.modules;

import dev.tempest.module.BoolSetting;
import dev.tempest.module.Category;
import dev.tempest.module.ModeSetting;
import dev.tempest.module.Module;
import dev.tempest.module.ModuleManager;
import dev.tempest.module.NumberSetting;
import dev.tempest.render.ShaderSky;
import dev.tempest.render.SkyRenderer;
import dev.tempest.render.SkyScenes;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.world.World;
import org.joml.Vector4f;

/**
 * Custom Sky: the sky is painted by a shader on the GPU (render/ShaderSky + shaders/core/shader_sky) - Dynamic
 * (real sky that follows the time of day: blue day, clouds, golden sunsets, starry nights with the Milky Way and
 * moon), Clear Day, Golden Sunset, Deep Space, Northern Lights, Galaxy, Nebula, Black Hole, Total Eclipse
 * and Ringed Planet. All animated, sharp at any resolution. If a PC can't build the shader, the old picture sky is used.
 */
public class CustomSkyModule extends Module {
    public final ModeSetting scene = add(new ModeSetting("scene", "Scene", "Dynamic", ShaderSky.NAMES));
    private final KeyBinding nextKey = bindKey("next_sky", "Next Sky Key", InputUtil.UNKNOWN_KEY.getCode());
    public final NumberSetting brightness = add(new NumberSetting("brightness", "Brightness", 1.0, 0.3, 1.8, 0.05));
    public final NumberSetting stars = add(new NumberSetting("stars", "Stars", 1.0, 0, 1.75, 0.25));
    public final NumberSetting clouds = add(new NumberSetting("clouds", "Clouds (day skies)", 0.42, 0, 0.9, 0.02));
    public final NumberSetting speed = add(new NumberSetting("speed", "Animation Speed", 1.0, 0, 4.0, 0.1));
    public final NumberSetting rotation = add(new NumberSetting("rotation", "Turn Scene", 0, 0, 355, 5));
    public final BoolSetting meteors = add(new BoolSetting("meteors", "Shooting Stars", true));
    public final ModeSetting showAt = add(new ModeSetting("show_at", "Show", "Always", "Always", "Night Only"));
    public final BoolSetting hideClouds = add(new BoolSetting("hide_clouds", "Hide Minecraft Clouds", true));
    public final NumberSetting horizon = add(new NumberSetting("horizon", "Fog Matches Sky", 0.85, 0, 1, 0.05));
    /** Performance: fewer cloud / star / air layers in the shader - for slower graphics cards. */
    public final ModeSetting quality = add(new ModeSetting("quality", "Quality", "High", "High", "Performance"));

    public CustomSkyModule() {
        super("custom_sky", "Custom Sky", "Shader skies: real day/night sky, auroras, galaxies, nebulae, a black hole and more.",
                Category.VISUALS, false);
        keyHint = "Click Scene to cycle the skies, or bind Next Sky Key to switch in game. Dynamic follows the time of day. "
                + "Quality: Performance if the sky costs you FPS.";
    }

    @Override
    public void onTick(MinecraftClient c) {
        while (nextKey.wasPressed()) {
            if (!isEnabled()) setEnabled(true);
            else scene.cycle(1);
            if (c.inGameHud != null) c.inGameHud.setOverlayMessage(Text.literal("Sky: " + scene.get()), false);
        }
    }

    public int sceneIndex() { return ShaderSky.index(scene.get()); }

    /** For the picture sky (only used when the shader can't run): the closest old scene. */
    public SkyScenes.Scene current() { return SkyScenes.byName(scene.get()); }

    // ------------------------------------------------------------------ drawing (SkyRenderingMixin)
    /** Right after the vanilla sky dome: the shader sky, or the picture sky if the shader can't run here. */
    public static void draw() {
        CustomSkyModule m = active();
        if (m == null) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null || mc.player.isSubmergedInWater() || mc.player.isInLava()) return;
        if (ShaderSky.works()) {
            float td = mc.getRenderTickCounter().getTickProgress(false);
            float clear = 1f - 0.85f * mc.world.getRainGradient(td);
            float a = clear;
            if (m.showAt.is("Night Only")) {
                float ang = ShaderSky.sunAngle(mc, td);
                float sunY = (float) Math.cos(ang * Math.PI * 2);
                float n = Math.max(0f, Math.min(1f, (0.12f - sunY) / 0.3f));
                a *= n * n * (3f - 2f * n);
            }
            if (a < 0.01f) return;
            if (ShaderSky.render(m, mc, a)) return;
        }
        SkyRenderer.render();
    }

    // ------------------------------------------------------------------ hooks used by the mixins
    /** The module, if it is on and the player is in the Overworld. */
    public static CustomSkyModule active() {
        CustomSkyModule m = ModuleManager.get(CustomSkyModule.class);
        if (m == null || !m.isEnabled()) return null;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc == null || mc.world == null || mc.world.getRegistryKey() != World.OVERWORLD) return null;
        return m;
    }

    private static boolean fullSky(CustomSkyModule m) { return m != null && !m.showAt.is("Night Only"); }

    /** The shader sky draws its own sun and moon (Dynamic / day skies) - hide the vanilla ones. */
    public static boolean hideCelestial() { return fullSky(active()); }

    public static boolean hideClouds() { CustomSkyModule m = active(); return m != null && m.hideClouds.get(); }

    public static boolean hideSunsetGlow() { return fullSky(active()); }

    /** New colour for the vanilla sky dome (keeps vanilla's alpha byte). */
    public static int skyColor(int vanilla) {
        CustomSkyModule m = active();
        if (m == null || !fullSky(m)) return vanilla;
        int rgb = ShaderSky.works() ? ShaderSky.top(m.sceneIndex(), MinecraftClient.getInstance()) : SkyScenes.rgb(m.current().top);
        return (vanilla & 0xFF000000) | rgb;
    }

    /** Pulls the fog / clear colour toward the scene's horizon colour. Leaves underwater and lava fog alone. */
    public static void applyFog(Vector4f c) {
        CustomSkyModule m = active();
        if (m == null || c == null || !fullSky(m)) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player != null && (mc.player.isSubmergedInWater() || mc.player.isInLava())) return;
        int rgb = ShaderSky.works() ? ShaderSky.horizon(m.sceneIndex(), mc) : SkyScenes.rgb(m.current().horizon);
        float k = m.horizon.getFloat();
        float r = ((rgb >> 16) & 255) / 255f, g = ((rgb >> 8) & 255) / 255f, b = (rgb & 255) / 255f;
        c.set(c.x + (r - c.x) * k, c.y + (g - c.y) * k, c.z + (b - c.z) * k, c.w);
    }
}
