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
import net.minecraft.block.BlockState;
import net.minecraft.client.color.world.BiomeColors;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.fluid.FluidState;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;

/**
 * Better Water: a shader layer on top of the water's surface - moving ripples that reflect the sky (your Custom Sky
 * scene: sunsets, auroras, eclipses...), more mirror-like at low angles, with a sun glint and sparkles.
 * The water takes the colour of its biome (bluer in oceans, teal in warm seas, murky green in swamps), and when it
 * rains, raindrops ripple the surface. The surfaces around you are found a few times a second from the height map
 * (cheap), then drawn every frame.
 */
public final class BetterWaterModule extends Module {
    private final NumberSetting strength = add(new NumberSetting("strength", "Reflections", 0.85, 0.2, 1.0, 0.05));
    private final NumberSetting ripples = add(new NumberSetting("ripples", "Ripples", 1.0, 0, 1.75, 0.25));
    private final ModeSetting range = add(new ModeSetting("range", "Range", "48", "24", "32", "48", "64"));
    private final BoolSetting foam = add(new BoolSetting("foam", "Shore Foam", true));

    // surfaces: runs of water along x at one height
    private static float[] runs = new float[0];       // x0, x1, z, height per run
    private static int[] tints = new int[0];          // biome water colour at the start and end of each run
    private static int runCount;
    // shore foam: water blocks next to land - x, z, height, side (0 -x, 1 +x, 2 -z, 3 +z)
    private static float[] edges = new float[0];
    private static int edgeCount;
    private static int scanTimer;
    private static BlockPos lastScanAt;

    public BetterWaterModule() {
        super("better_water", "Better Water", "Deeper, clearer water with ripples that reflect the sky and the sun.",
                Category.VISUALS, false);
        keyHint = "Reflects your Custom Sky scene (or a normal day/night sky) and takes the biome's water colour. "
                + "Range is how far out it reaches; Shore Foam adds foam where water meets land.";
    }

    private int rangeBlocks() { return Integer.parseInt(range.get()); }

    private long onSinceMs;
    private boolean warned;

    @Override
    public void onEnable() { onSinceMs = System.currentTimeMillis(); warned = false; }

    @Override
    public void onTick(MinecraftClient c) {
        if (c.world == null || c.player == null) { runCount = 0; onSinceMs = System.currentTimeMillis(); return; }
        // there's water to draw but the world drawing never reached our hook: say so once (another mod replaced it)
        long now = System.currentTimeMillis();
        if (onSinceMs == 0) onSinceMs = now;
        if (!warned && runCount > 0 && now - onSinceMs > 8000 && now - WorldFx.lastDrawMs() > 8000
                && c.currentScreen == null && !dev.tempest.util.ShaderPacks.inUse()) {
            warned = true;
            dev.tempest.gui.TempestToast.showIcon("bucket", "Better Water can't draw",
                    "Another mod changed how the world is drawn", 0xFF5C6C, 6000);
            System.err.println("[Tempest] Better Water: the world-effects hook never ran (a rendering mod may replace it)");
        }
        BlockPos at = c.player.getBlockPos();
        boolean moved = lastScanAt == null || lastScanAt.getSquaredDistance(at) > 9;
        if (--scanTimer > 0 && !moved) return;
        scanTimer = 10;
        lastScanAt = at;
        scan(c, at, rangeBlocks(), foam.get());
    }

    @Override
    public void onDisable() { runCount = 0; edgeCount = 0; }

    /** Finds the water surfaces open to the sky around you and joins them into runs along x. */
    private static void scan(MinecraftClient c, BlockPos at, int r, boolean withFoam) {
        int need = (2 * r + 1) * (2 * r + 1);
        float[] out = runs.length >= need * 4 ? runs : new float[need * 4];
        int[] tint = tints.length >= need * 2 ? tints : new int[need * 2];
        int n = 0, ne = 0;
        float[] eo = edges;
        BlockPos.Mutable p = new BlockPos.Mutable();
        BlockPos.Mutable q = new BlockPos.Mutable();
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
                        // land right next to the surface (not water, not air): foam along that side
                        if (withFoam && !Float.isNaN(h) && dx * dx + dz * dz <= 28 * 28) {
                            for (int side = 0; side < 4; side++) {
                                int nx = x + (side == 0 ? -1 : side == 1 ? 1 : 0), nz = z + (side == 2 ? -1 : side == 3 ? 1 : 0);
                                BlockState bs = c.world.getBlockState(q.set(nx, top, nz));
                                if (bs.isAir() || !bs.getFluidState().isEmpty()) continue;
                                if (ne * 4 + 4 > eo.length) eo = java.util.Arrays.copyOf(eo, Math.max(1024, eo.length * 2));
                                eo[ne * 4] = x; eo[ne * 4 + 1] = z; eo[ne * 4 + 2] = h; eo[ne * 4 + 3] = side;
                                ne++;
                            }
                        }
                    }
                }
                if (!Float.isNaN(runH) && (Float.isNaN(h) || h != runH)) {      // close the current run
                    out[n * 4] = runX0; out[n * 4 + 1] = x; out[n * 4 + 2] = z; out[n * 4 + 3] = runH;
                    int y = (int) Math.floor(runH);
                    tint[n * 2] = waterColor(c, q.set(runX0, y, z));
                    tint[n * 2 + 1] = x - 1 == runX0 ? tint[n * 2] : waterColor(c, q.set(x - 1, y, z));
                    n++;
                    runH = Float.NaN;
                }
                if (!Float.isNaN(h) && Float.isNaN(runH)) { runH = h; runX0 = x; }
            }
        }
        runs = out;
        tints = tint;
        runCount = n;
        edges = eo;
        edgeCount = ne;
    }

    private static int waterColor(MinecraftClient c, BlockPos pos) {
        try { return BiomeColors.getWaterColor(c.world, pos) & 0xFFFFFF; } catch (Throwable t) { return 0x3F76E4; }
    }

    /** Every frame (WorldFx). */
    public static void render(MinecraftClient c, float td) {
        BetterWaterModule m = ModuleManager.get(BetterWaterModule.class);
        if (m == null || !m.isEnabled() || runCount == 0) return;
        if (!m.foam.get()) edgeCount = 0;
        var camera = c.gameRenderer.getCamera();
        if (camera.getSubmersionType() != net.minecraft.block.enums.CameraSubmersionType.NONE) return;
        if (WorldFx.layer(WorldFx.Kind.WATER) == null) return;
        Vec3d cam = camera.getCameraPos();
        ShaderSky.Params sp = ShaderSky.params(c, td);
        int rip = MathHelper.clamp((int) Math.round(m.ripples.get() * 4), 0, 7);
        int ri = switch (m.range.get()) { case "24" -> 0; case "32" -> 1; case "48" -> 2; default -> 3; };
        int code = sp.code() | (rip << 10) | (ri << 13);
        float v = code + sp.angle();
        int a = MathHelper.clamp((int) Math.round(m.strength.get() * 255), 0, 255) << 24;
        // sky turn / brightness / clouds in one short, rain on the water in the other
        int sky = sp.rgb();
        int rain = MathHelper.clamp(Math.round(c.world.getRainGradient(td) * 255f), 0, 255);
        if (c.world.getBiome(c.player.getBlockPos()).value().getPrecipitation(c.player.getBlockPos(), c.world.getSeaLevel())
                != net.minecraft.world.biome.Biome.Precipitation.RAIN) rain = 0;
        int extra = (((sky >> 16) & 255) | (((sky >> 8) & 255) << 8)) | (((sky & 255) | (rain << 8)) << 16);
        int light = WorldFx.camPacked(cam);
        float time = sp.time();
        BufferBuilder b = WorldFx.beginWater();
        float[] rr = runs;
        int[] tt = tints;
        for (int i = 0; i < runCount; i++) {
            float x0 = (float) (rr[i * 4] - cam.x), x1 = (float) (rr[i * 4 + 1] - cam.x);
            float z0 = (float) (rr[i * 4 + 2] - cam.z), z1 = z0 + 1f;
            float y = (float) (rr[i * 4 + 3] + 0.004 - cam.y);
            int c0 = a | tt[i * 2], c1 = a | tt[i * 2 + 1];
            b.vertex(x0, y, z0).color(c0).texture(time, v).overlay(extra).light(light).normal(0f, 1f, 0f);
            b.vertex(x0, y, z1).color(c0).texture(time, v).overlay(extra).light(light).normal(0f, 1f, 0f);
            b.vertex(x1, y, z1).color(c1).texture(time, v).overlay(extra).light(light).normal(0f, 1f, 0f);
            b.vertex(x1, y, z0).color(c1).texture(time, v).overlay(extra).light(light).normal(0f, 1f, 0f);
        }
        // shore foam: a strip along each side that touches land; Normal.x = 1 marks foam, Normal.z goes 0 (shore) -> 1
        float[] ee = edges;
        final float W = 0.45f;
        for (int i = 0; i < edgeCount; i++) {
            float bx = (float) (ee[i * 4] - cam.x), bz = (float) (ee[i * 4 + 1] - cam.z);
            float y = (float) (ee[i * 4 + 2] + 0.006 - cam.y);
            int side = (int) ee[i * 4 + 3];
            int col = a | 0xFFFFFF;
            float ax, az, bx2, bz2;                       // the shore line, from (ax, az) to (bx2, bz2), and inward (ix, iz)
            float ix = 0, iz = 0;
            switch (side) {
                case 0 -> { ax = bx; az = bz; bx2 = bx; bz2 = bz + 1; ix = W; }
                case 1 -> { ax = bx + 1; az = bz; bx2 = bx + 1; bz2 = bz + 1; ix = -W; }
                case 2 -> { ax = bx; az = bz; bx2 = bx + 1; bz2 = bz; iz = W; }
                default -> { ax = bx; az = bz + 1; bx2 = bx + 1; bz2 = bz + 1; iz = -W; }
            }
            b.vertex(ax, y, az).color(col).texture(time, v).overlay(extra).light(light).normal(1f, 0f, 0f);
            b.vertex(bx2, y, bz2).color(col).texture(time, v).overlay(extra).light(light).normal(1f, 0f, 0f);
            b.vertex(bx2 + ix, y, bz2 + iz).color(col).texture(time, v).overlay(extra).light(light).normal(1f, 0f, 1f);
            b.vertex(ax + ix, y, az + iz).color(col).texture(time, v).overlay(extra).light(light).normal(1f, 0f, 1f);
        }
        WorldFx.draw(WorldFx.Kind.WATER, b);
    }
}
