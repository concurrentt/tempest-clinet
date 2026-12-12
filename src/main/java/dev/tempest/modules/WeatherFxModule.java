package dev.tempest.modules;

import dev.tempest.module.BoolSetting;
import dev.tempest.module.Category;
import dev.tempest.module.ModeSetting;
import dev.tempest.module.Module;
import dev.tempest.module.ModuleManager;
import dev.tempest.module.NumberSetting;
import dev.tempest.render.ShaderSky;
import dev.tempest.render.WorldFx;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LightningEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;
import net.minecraft.world.biome.Biome;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Random;

/**
 * Weather Effects, drawn by shaders: soft glowing snowflakes when it snows, heavier rain (extra streaks) when it
 * rains, lightning that flashes the whole sky (and now and then distant flashes in a thunderstorm), and mist that
 * rolls along the ground in the morning. Snow and rain only fall where the sky is open above them.
 */
public final class WeatherFxModule extends Module {
    private final BoolSetting snow = add(new BoolSetting("snow", "Glowing Snow", true));
    private final NumberSetting snowAmount = add(new NumberSetting("snow_amount", "Snow Amount", 1.0, 0.2, 2.0, 0.1));
    private final BoolSetting rain = add(new BoolSetting("rain", "Heavier Rain", true));
    private final NumberSetting rainAmount = add(new NumberSetting("rain_amount", "Rain Amount", 1.0, 0.2, 2.0, 0.1));
    private final BoolSetting lightning = add(new BoolSetting("lightning", "Lightning Flashes", true));
    private final ModeSetting mist = add(new ModeSetting("mist", "Ground Mist", "Mornings", "Off", "Mornings", "Always"));
    private final NumberSetting mistDensity = add(new NumberSetting("mist_density", "Mist Thickness", 0.55, 0.1, 1.0, 0.05));

    private static final Random RNG = new Random();
    private static float flash;                 // 0..1, fades
    private static long lastFrameNs = System.nanoTime();
    private static long nextHeatFlashMs;
    private static double mistBase = Double.NaN;

    public WeatherFxModule() {
        super("weather_fx", "Weather Effects", "Glowing snow, heavier rain, lightning flashes and morning mist.", Category.VISUALS, false);
        keyHint = "Snow and rain only show where it's actually snowing / raining. Mist rolls in around sunrise (or always).";
    }

    private static WeatherFxModule on() {
        WeatherFxModule m = ModuleManager.get(WeatherFxModule.class);
        return m != null && m.isEnabled() ? m : null;
    }

    /** A lightning bolt arrived (ClientWorldCrystalMixin / addEntity). */
    public static void onEntity(Entity e) {
        WeatherFxModule m = on();
        if (m == null || !m.lightning.get() || !(e instanceof LightningEntity)) return;
        flash = 1f;
    }

    @Override
    public void onTick(MinecraftClient c) {
        if (c.world == null) return;
        // distant flashes now and then in a thunderstorm
        if (lightning.get() && c.world.isThundering()) {
            long now = System.currentTimeMillis();
            if (nextHeatFlashMs == 0) nextHeatFlashMs = now + 4000 + RNG.nextInt(8000);
            if (now >= nextHeatFlashMs) {
                flash = Math.max(flash, 0.35f + RNG.nextFloat() * 0.3f);
                nextHeatFlashMs = now + 5000 + RNG.nextInt(12000);
            }
        } else {
            nextHeatFlashMs = 0;
        }
    }

    @Override
    public void onDisable() { flash = 0; ShaderSky.flash = 0; }

    // ------------------------------------------------------------------ HUD: the screen lights up for a moment
    public static void hud(DrawContext ctx) {
        float f = update();
        if (f <= 0f) return;
        int a = MathHelper.clamp(Math.round(f * 70), 0, 255);
        ctx.fill(0, 0, ctx.getScaledWindowWidth(), ctx.getScaledWindowHeight(), (a << 24) | 0xDCE6FF);
    }

    /** Fades the flash; called from both the HUD and the world drawing, so it still fades with the HUD hidden (F1). */
    private static float update() {
        long now = System.nanoTime();
        float dt = Math.min(0.1f, (now - lastFrameNs) / 1e9f);
        lastFrameNs = now;
        if (flash <= 0.001f) { flash = 0; ShaderSky.flash = 0; return 0f; }
        flash *= (float) Math.exp(-dt * 3.2);
        // a quick double flicker, then it fades
        float f = flash * (0.75f + 0.25f * (float) Math.sin(now / 1.6e7));
        ShaderSky.flash = f;
        return f;
    }

    // ------------------------------------------------------------------ in the world (WorldFx)
    public static void render(MinecraftClient c, float td, boolean withMist) {
        WeatherFxModule m = on();
        if (m == null || c.world == null) return;
        update();
        var camera = c.gameRenderer.getCamera();
        Vec3d cam = camera.getCameraPos();
        if (withMist && !m.mist.is("Off") && c.world.getRegistryKey() == World.OVERWORLD) m.drawMist(c, cam, td);
        float rainLevel = c.world.getRainGradient(td);
        if (rainLevel < 0.05f) return;
        BlockPos at = BlockPos.ofFloored(cam);
        Biome.Precipitation pr = c.world.getBiome(at).value().getPrecipitation(at, c.world.getSeaLevel());
        if (pr == Biome.Precipitation.SNOW && m.snow.get()) m.drawFalling(c, cam, camera.getRotation(), true, rainLevel);
        else if (pr == Biome.Precipitation.RAIN && m.rain.get()) m.drawFalling(c, cam, camera.getRotation(), false, rainLevel);
    }

    /** Snowflakes / raindrops in a box around you, tied to the world (they don't slide when you move). */
    private void drawFalling(MinecraftClient c, Vec3d cam, Quaternionf rot, boolean isSnow, float level) {
        if (WorldFx.layer(WorldFx.Kind.WEATHER) == null) return;
        float t = WorldFx.seconds();
        int count = (int) ((isSnow ? 700 : 1100) * (isSnow ? snowAmount.get() : rainAmount.get()) * level);
        float bw = isSnow ? 30f : 26f, bh = isSnow ? 20f : 22f;
        float fall = isSnow ? 1.4f : 17f;
        Vector3f right = rot.transform(new Vector3f(1, 0, 0));
        Vector3f up = rot.transform(new Vector3f(0, 1, 0));
        Vector3f look = rot.transform(new Vector3f(0, 0, -1));
        if (!isSnow) {                                                   // streaks stand upright, facing you
            up.set(0, 1, 0);
            right.set(-look.z, 0, look.x);
            if (right.lengthSquared() < 1e-4) right.set(1, 0, 0);
            right.normalize();
        }
        int kind = isSnow ? 0 : 1;
        int alpha = Math.round((isSnow ? 230 : 120) * Math.min(1f, level * 1.3f));
        int rgb = isSnow ? 0xEEF4FF : 0xA8B8D8;
        int argb = (alpha << 24) | rgb;
        BufferBuilder b = WorldFx.begin();
        BlockPos.Mutable p = new BlockPos.Mutable();
        for (int i = 0; i < count; i++) {
            float hx = hash(i * 3 + 1), hy = hash(i * 3 + 2), hz = hash(i * 3 + 3);
            float speed = fall * (0.75f + 0.5f * hash(i * 7 + 11));
            double wx = hx * bw + (isSnow ? Math.sin(t * 0.8 + i) * 0.6 : 0);
            double wz = hz * bw + (isSnow ? Math.cos(t * 0.6 + i * 1.3) * 0.6 : 0);
            double wy = hy * bh - t * speed;
            float rx = (float) (MathHelper.floorMod(wx - cam.x, bw) - bw / 2);
            float rz = (float) (MathHelper.floorMod(wz - cam.z, bw) - bw / 2);
            float ry = (float) (MathHelper.floorMod(wy - cam.y, bh) - bh / 2);
            // only where the sky is open above
            int bx = MathHelper.floor(cam.x + rx), bz = MathHelper.floor(cam.z + rz);
            if (c.world.getTopY(Heightmap.Type.MOTION_BLOCKING, bx, bz) > cam.y + ry) continue;
            float size = isSnow ? 0.07f + 0.07f * hash(i * 5 + 3) : 0.03f;
            float len = isSnow ? size : 0.55f + 0.35f * hash(i * 5 + 4);
            quad(b, rx, ry, rz, right, up, size, len, kind, argb);
        }
        WorldFx.draw(WorldFx.Kind.WEATHER, b);
    }

    private static void quad(BufferBuilder b, float x, float y, float z, Vector3f r, Vector3f u, float w, float h, int kind, int argb) {
        float rx = r.x * w, ry = r.y * w, rz = r.z * w, ux = u.x * h, uy = u.y * h, uz = u.z * h;
        b.vertex(x - rx - ux, y - ry - uy, z - rz - uz).texture(0, 0).color(argb).light(kind);
        b.vertex(x + rx - ux, y + ry - uy, z + rz - uz).texture(1, 0).color(argb).light(kind);
        b.vertex(x + rx + ux, y + ry + uy, z + rz + uz).texture(1, 1).color(argb).light(kind);
        b.vertex(x - rx + ux, y - ry + uy, z - rz + uz).texture(0, 1).color(argb).light(kind);
    }

    private static float hash(int n) {
        n = (n << 13) ^ n;
        n = n * (n * n * 15731 + 789221) + 1376312589;
        return (n & 0x7fffffff) / (float) 0x7fffffff;
    }

    // ------------------------------------------------------------------ mist
    /** How much mist there is now (0..1): around sunrise, or always. */
    private float mistAmount(MinecraftClient c) {
        if (mist.is("Always")) return 1f;
        long tod = Math.floorMod(c.world.getTimeOfDay(), 24000L);
        float x = tod >= 21500 ? (tod - 21500) / 1500f : tod < 1500 ? 1f : tod < 3500 ? 1f - (tod - 1500) / 2000f : 0f;
        x = MathHelper.clamp(x, 0f, 1f);
        return x * x * (3f - 2f * x);
    }

    private void drawMist(MinecraftClient c, Vec3d cam, float td) {
        float amt = mistAmount(c) * mistDensity.getFloat();
        if (amt < 0.02f || WorldFx.layer(WorldFx.Kind.MIST) == null) return;
        // the ground under you (eased, so walking up a hill doesn't make the mist jump)
        double ground = c.world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, MathHelper.floor(cam.x), MathHelper.floor(cam.z));
        if (Double.isNaN(mistBase) || Math.abs(mistBase - ground) > 24) mistBase = ground;
        mistBase += (ground - mistBase) * 0.02;
        // colour: soft white, warmed by the sunrise / tinted by the sky, darker at night
        float angle = ShaderSky.sunAngle(c, td);
        float sunY = (float) Math.cos(angle * Math.PI * 2);
        float day = MathHelper.clamp((sunY + 0.15f) / 0.35f, 0f, 1f);
        int base = 0xE8E6E2;
        int sky = CustomSkyModule.active() != null ? ShaderSky.horizon(ModuleManager.get(CustomSkyModule.class).sceneIndex(), c) : 0xF2DCC8;
        int col = lerp(lerp(base, sky, 0.3f), 0x1A2030, 1f - day);
        float t = WorldFx.seconds();
        int light = WorldFx.camPacked(cam);
        int a = MathHelper.clamp(Math.round(amt * 1.6f * 255), 0, 255);   // 3 layers now, so each is a bit thicker
        int argb = (a << 24) | col;
        float R = 64f;
        BufferBuilder b = WorldFx.begin();
        int layers = 3;
        for (int i = 0; i < layers; i++) {
            float layer = i / (float) (layers - 1);
            float y = (float) (mistBase - 0.6 + layer * 3.2 - cam.y);
            b.vertex(-R, y, -R).texture(t, layer).color(argb).light(light);
            b.vertex(-R, y, R).texture(t, layer).color(argb).light(light);
            b.vertex(R, y, R).texture(t, layer).color(argb).light(light);
            b.vertex(R, y, -R).texture(t, layer).color(argb).light(light);
        }
        WorldFx.draw(WorldFx.Kind.MIST, b);
    }

    private static int lerp(int a, int b, float t) {
        int r = Math.round(((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * t);
        int g = Math.round(((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * t);
        int bl = Math.round((a & 255) + ((b & 255) - (a & 255)) * t);
        return (r << 16) | (g << 8) | bl;
    }
}
