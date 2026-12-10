package dev.tempest.modules;

import dev.tempest.gui.Draw;
import dev.tempest.module.Category;
import dev.tempest.module.ColorSetting;
import dev.tempest.module.ModeSetting;
import dev.tempest.module.Module;
import dev.tempest.module.ModuleManager;
import dev.tempest.module.NumberSetting;
import dev.tempest.render.WorldFx;
import dev.tempest.util.CombatTracker;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * Target Ring: a glowing ring around whoever you're fighting (the last player or mob you hit, for a few seconds).
 * Ring: a band that slides up and down them with a soft wall of light rising from it. Orbit: three light trails
 * circling them. Halo: a ring floating over their head. Drawn by a shader so it glows; only you see it.
 */
public final class TargetRingModule extends Module {
    private final ModeSetting style = add(new ModeSetting("style", "Style", "Ring", "Ring", "Orbit", "Halo"));
    private final ModeSetting colorMode = add(new ModeSetting("color_mode", "Colour", "Theme", "Theme", "Custom", "Rainbow", "Health"));
    private final ColorSetting color = add(new ColorSetting("color", "Custom Colour", 0xFFFF4D6D));
    private final NumberSetting size = add(new NumberSetting("size", "Size", 1.0, 0.6, 1.6, 0.05));
    private final NumberSetting speed = add(new NumberSetting("speed", "Speed", 1.0, 0.3, 2.5, 0.1));
    private final NumberSetting keep = add(new NumberSetting("keep", "Keep For (seconds)", 6, 2, 15, 1));

    private static LivingEntity shown;
    private static float fade;
    private static long lastNs = System.nanoTime();

    public TargetRingModule() {
        super("target_ring", "Target Ring", "A glowing ring around whoever you're fighting.", Category.VISUALS, false);
        keyHint = "Shows on the last player or mob you hit. Health colour goes green to red as they lose health.";
    }

    private static final int SEG = 64;

    public static void render(MinecraftClient c, float td) {
        TargetRingModule m = ModuleManager.get(TargetRingModule.class);
        long now = System.nanoTime();
        float dt = Math.min(0.1f, (now - lastNs) / 1e9f);
        lastNs = now;
        if (m == null || !m.isEnabled()) { shown = null; fade = 0; return; }
        LivingEntity t = CombatTracker.target();
        boolean valid = t != null && t.isAlive() && !t.isRemoved() && t.getEntityWorld() == c.world
                && System.currentTimeMillis() - CombatTracker.targetTime() < m.keep.get() * 1000
                && t.squaredDistanceTo(c.player) < 24 * 24 && t != c.player;
        if (valid) { if (t != shown) { shown = t; fade = 0; } fade = Math.min(1f, fade + dt * 4f); }
        else fade = Math.max(0f, fade - dt * 3f);
        if (shown == null || fade <= 0.01f) { if (fade <= 0.01f) shown = null; return; }
        if (WorldFx.layer(WorldFx.Kind.RING) == null) return;

        Vec3d cam = c.gameRenderer.getCamera().getCameraPos();
        Vec3d pos = shown.getLerpedPos(td);
        float ex = (float) (pos.x - cam.x), ey = (float) (pos.y - cam.y), ez = (float) (pos.z - cam.z);
        float h = shown.getHeight(), r = Math.max(0.45f, shown.getWidth() * 0.85f) * m.size.getFloat();
        float time = WorldFx.seconds() * m.speed.getFloat();
        int tcode = (int) ((time * 100f) % 30000f);
        int rgb;
        boolean rainbow = m.colorMode.is("Rainbow");
        if (m.colorMode.is("Custom")) rgb = m.color.get() & 0xFFFFFF;
        else if (m.colorMode.is("Health")) {
            float hp = MathHelper.clamp(shown.getHealth() / Math.max(1f, shown.getMaxHealth()), 0f, 1f);
            rgb = MathHelper.hsvToRgb(hp * 0.33f, 0.85f, 1f) & 0xFFFFFF;
        } else rgb = Draw.accent() & 0xFFFFFF;
        int a = MathHelper.clamp(Math.round(fade * 255), 0, 255);
        int argb = (a << 24) | rgb;
        int flag = rainbow ? 16 : 0;

        BufferBuilder b = WorldFx.begin();
        switch (m.style.get()) {
            case "Orbit" -> {
                for (int k = 0; k < 3; k++) {
                    float y = ey + h * (0.25f + 0.3f * k) + 0.08f * (float) Math.sin(time * 2.0 + k);
                    float head = time * (2.2f + 0.35f * k) * (k == 1 ? -1 : 1) + k * 2.1f;
                    trail(b, ex, y, ez, r * (1.05f - 0.07f * k), head, k == 1 ? -1.9f : 1.9f, 0.09f, argb, 2 | flag, tcode);
                }
            }
            case "Halo" -> {
                float y = ey + h + 0.28f + 0.04f * (float) Math.sin(time * 2.5);
                band(b, ex, y, ez, 0.3f * m.size.getFloat(), 0.07f, argb, flag, tcode);
                band(b, ex, ey + 0.02f, ez, r, 0.10f, (Math.round(a * 0.45f) << 24) | rgb, flag, tcode);
            }
            default -> {
                float bob = 0.5f + 0.5f * (float) Math.sin(time * 1.8);
                float y = ey + 0.05f + bob * (h - 0.1f);
                band(b, ex, y, ez, r, 0.11f, argb, flag, tcode);
                wall(b, ex, y, ez, r, 0.42f, argb, 1 | flag, tcode);
            }
        }
        WorldFx.draw(WorldFx.Kind.RING, b);
    }

    /** A flat ring (annulus) of width w at height y. */
    private static void band(BufferBuilder b, float cx, float y, float cz, float r, float w, int argb, int flags, int tcode) {
        int light = (tcode << 16) | flags;
        for (int i = 0; i < SEG; i++) {
            float u0 = i / (float) SEG, u1 = (i + 1) / (float) SEG;
            float a0 = u0 * MathHelper.TAU, a1 = u1 * MathHelper.TAU;
            float c0 = MathHelper.cos(a0), s0 = MathHelper.sin(a0), c1 = MathHelper.cos(a1), s1 = MathHelper.sin(a1);
            float ri = r - w / 2, ro = r + w / 2;
            b.vertex(cx + c0 * ri, y, cz + s0 * ri).texture(u0, 0).color(argb).light(light);
            b.vertex(cx + c0 * ro, y, cz + s0 * ro).texture(u0, 1).color(argb).light(light);
            b.vertex(cx + c1 * ro, y, cz + s1 * ro).texture(u1, 1).color(argb).light(light);
            b.vertex(cx + c1 * ri, y, cz + s1 * ri).texture(u1, 0).color(argb).light(light);
        }
    }

    /** A wall of light rising from the ring, fading upward. */
    private static void wall(BufferBuilder b, float cx, float y, float cz, float r, float hgt, int argb, int flags, int tcode) {
        int light = (tcode << 16) | flags;
        for (int i = 0; i < SEG; i++) {
            float u0 = i / (float) SEG, u1 = (i + 1) / (float) SEG;
            float a0 = u0 * MathHelper.TAU, a1 = u1 * MathHelper.TAU;
            float x0 = cx + MathHelper.cos(a0) * r, z0 = cz + MathHelper.sin(a0) * r;
            float x1 = cx + MathHelper.cos(a1) * r, z1 = cz + MathHelper.sin(a1) * r;
            b.vertex(x0, y, z0).texture(u0, 0).color(argb).light(light);
            b.vertex(x1, y, z1).texture(u1, 0).color(argb).light(light);
            b.vertex(x1, y + hgt, z1).texture(u1, 1).color(argb).light(light);
            b.vertex(x0, y + hgt, z0).texture(u0, 1).color(argb).light(light);
        }
    }

    /** A ribbon trailing behind a point going round (head angle, arc length in radians, +-direction). */
    private static void trail(BufferBuilder b, float cx, float y, float cz, float r, float head, float arc, float w, int argb,
                              int flags, int tcode) {
        int light = (tcode << 16) | flags;
        int n = 24;
        for (int i = 0; i < n; i++) {
            float u0 = i / (float) n, u1 = (i + 1) / (float) n;
            float a0 = head - arc * u0, a1 = head - arc * u1;
            float x0 = cx + MathHelper.cos(a0) * r, z0 = cz + MathHelper.sin(a0) * r;
            float x1 = cx + MathHelper.cos(a1) * r, z1 = cz + MathHelper.sin(a1) * r;
            b.vertex(x0, y - w, z0).texture(u0, 0).color(argb).light(light);
            b.vertex(x1, y - w, z1).texture(u1, 0).color(argb).light(light);
            b.vertex(x1, y + w, z1).texture(u1, 1).color(argb).light(light);
            b.vertex(x0, y + w, z0).texture(u0, 1).color(argb).light(light);
        }
    }
}
