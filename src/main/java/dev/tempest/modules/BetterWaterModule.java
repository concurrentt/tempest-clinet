package dev.tempest.modules;

import dev.tempest.module.Category;
import dev.tempest.module.ModeSetting;
import dev.tempest.module.Module;
import dev.tempest.module.ModuleManager;
import dev.tempest.module.NumberSetting;
import dev.tempest.render.ShaderSky;
import dev.tempest.render.WorldFx;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.fluid.FluidState;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;

/**
 * Better Water: a shader layer on top of the water's surface - moving ripples that reflect the sky (your Custom Sky
 * scene: sunsets, auroras, Synthwave, stars...), more mirror-like at low angles, with a sun glint and sparkles.
 * The surfaces around you are found a few times a second from the height map (cheap), then drawn every frame.
 */
public final class BetterWaterModule extends Module {
    private final NumberSetting strength = add(new NumberSetting("strength", "Reflections", 0.85, 0.2, 1.0, 0.05));
    private final NumberSetting ripples = add(new NumberSetting("ripples", "Ripples", 1.0, 0, 1.75, 0.25));
    private final ModeSetting range = add(new ModeSetting("range", "Range", "48", "24", "32", "48", "64"));

    // surfaces: runs of water along x at one height
    private static float[] runs = new float[0];       // x0, x1, z, height per run
    private static int runCount;
    private static int scanTimer;
    private static BlockPos lastScanAt;

    public BetterWaterModule() {
        super("better_water", "Better Water", "Shimmering water with ripples that reflect the sky - sunsets, auroras, stars.",
                Category.VISUALS, false);
        keyHint = "The reflections show your Custom Sky scene (or a normal day/night sky). Range is how far out it reaches.";
    }

    private int rangeBlocks() { return Integer.parseInt(range.get()); }

    @Override
    public void onTick(MinecraftClient c) {
        if (c.world == null || c.player == null) { runCount = 0; return; }
        BlockPos at = c.player.getBlockPos();
        boolean moved = lastScanAt == null || lastScanAt.getSquaredDistance(at) > 9;
        if (--scanTimer > 0 && !moved) return;
        scanTimer = 10;
        lastScanAt = at;
        scan(c, at, rangeBlocks());
    }

    @Override
    public void onDisable() { runCount = 0; }

    /** Finds the water surfaces open to the sky around you and joins them into runs along x. */
    private static void scan(MinecraftClient c, BlockPos at, int r) {
        int need = (2 * r + 1) * (2 * r + 1);
        float[] out = runs.length >= need * 4 ? runs : new float[need * 4];
        int n = 0;
        BlockPos.Mutable p = new BlockPos.Mutable();
        int py = at.getY();
        for (int dz = -r; dz <= r; dz++) {
            int z = at.getZ() + dz;
            float runH = Float.NaN;
            int runX0 = 0;
            for (int dx = -r; dx <= r + 1; dx++) {
                int x = at.getX() + dx;
                float h = Float.NaN;
                if (dx <= r && dx * dx + dz * dz <= (r + 1) * (r + 1) && c.world.isChunkLoaded(x >> 4, z >> 4)) {
                    int top = c.world.getTopY(Heightmap.Type.MOTION_BLOCKING, x, z) - 1;
                    if (Math.abs(top - py) < 48) {
                        p.set(x, top, z);
                        FluidState fs = c.world.getFluidState(p);
                        if (!fs.isEmpty() && fs.isIn(FluidTags.WATER)) h = top + fs.getHeight(c.world, p);
                    }
                }
                if (!Float.isNaN(runH) && (Float.isNaN(h) || h != runH)) {      // close the current run
                    out[n * 4] = runX0; out[n * 4 + 1] = x; out[n * 4 + 2] = z; out[n * 4 + 3] = runH;
                    n++;
                    runH = Float.NaN;
                }
                if (!Float.isNaN(h) && Float.isNaN(runH)) { runH = h; runX0 = x; }
            }
        }
        runs = out;
        runCount = n;
    }

    /** Every frame (WorldFx). */
    public static void render(MinecraftClient c, float td) {
        BetterWaterModule m = ModuleManager.get(BetterWaterModule.class);
        if (m == null || !m.isEnabled() || runCount == 0) return;
        var camera = c.gameRenderer.getCamera();
        if (camera.getSubmersionType() != net.minecraft.block.enums.CameraSubmersionType.NONE) return;
        if (WorldFx.layer(WorldFx.Kind.WATER) == null) return;
        Vec3d cam = camera.getCameraPos();
        ShaderSky.Params sp = ShaderSky.params(c, td);
        int rip = MathHelper.clamp((int) Math.round(m.ripples.get() * 4), 0, 7);
        int ri = switch (m.range.get()) { case "24" -> 0; case "32" -> 1; case "48" -> 2; default -> 3; };
        int code = sp.code() | (rip << 10) | (ri << 13);
        float v = code + sp.angle();
        int a = MathHelper.clamp((int) Math.round(m.strength.get() * 255), 0, 255);
        int argb = (a << 24) | sp.rgb();
        int light = WorldFx.camPacked(cam);
        float time = sp.time();
        BufferBuilder b = WorldFx.begin();
        float[] rr = runs;
        for (int i = 0; i < runCount; i++) {
            float x0 = (float) (rr[i * 4] - cam.x), x1 = (float) (rr[i * 4 + 1] - cam.x);
            float z0 = (float) (rr[i * 4 + 2] - cam.z), z1 = z0 + 1f;
            float y = (float) (rr[i * 4 + 3] + 0.004 - cam.y);
            b.vertex(x0, y, z0).texture(time, v).color(argb).light(light);
            b.vertex(x0, y, z1).texture(time, v).color(argb).light(light);
            b.vertex(x1, y, z1).texture(time, v).color(argb).light(light);
            b.vertex(x1, y, z0).texture(time, v).color(argb).light(light);
        }
        WorldFx.draw(WorldFx.Kind.WATER, b);
    }
}
