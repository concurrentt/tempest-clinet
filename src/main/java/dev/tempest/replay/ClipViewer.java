package dev.tempest.replay;

import dev.tempest.gui.Draw;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.GameMenuScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.server.integrated.IntegratedServerLoader;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.World;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.dimension.DimensionOptions;
import net.minecraft.world.dimension.DimensionOptionsRegistryHolder;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.gen.chunk.FlatChunkGenerator;
import net.minecraft.world.gen.chunk.FlatChunkGeneratorConfig;
import net.minecraft.world.gen.chunk.FlatChunkGeneratorLayer;
import net.minecraft.world.level.LevelInfo;
import net.minecraft.world.level.storage.LevelStorage;
import net.minecraft.world.rule.GameRules;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * Watching a clip on its own, like ReplayMod: no joining the server or world it came from. A throwaway empty world
 * is made (kept in tempest-clips/.viewer, deleted afterwards), the clip's saved blocks are built in it at the same
 * coordinates, and the clip plays there. Exit puts you back in the Clips list.
 */
public final class ClipViewer {
    private enum State { IDLE, CREATING, BUILDING, ARRIVING, WATCHING }

    private static final String LEVEL = "tempest_clip";
    /** The viewer world's name (the block-tick freeze only applies to a world with this name). */
    public static final String WORLD_NAME = "Tempest Clip";
    private static final int BATCH = 25_000;

    private static volatile State state = State.IDLE;
    private static Clip clip;
    private static int ticks, settle;
    // building
    private static long[] positions = new long[0];
    private static int[] ids = new int[0];
    private static int total, placed;
    private static CompletableFuture<Void> batch;
    private static RegistryKey<World> dim = World.OVERWORLD;
    private static double cx, cy, cz;

    private ClipViewer() { }

    /** The clip viewer world is open (or opening). */
    public static boolean active() { return state != State.IDLE; }

    /** Block and fluid ticks are switched off in the viewer world (water doesn't flow, sand doesn't fall). */
    public static boolean frozen() { return state != State.IDLE; }

    public static Path dir() { return ReplayFile.dir().resolve(".viewer"); }

    // ---------------------------------------------------------------- open
    /** Opens the clip in the viewer world (leaves the world you're in first, if any). */
    public static void open(MinecraftClient c, Clip k) {
        if (active() || k == null || k.length() < 2) return;
        if (ReplayPlayer.active()) ReplayPlayer.stop(c);
        if (c.world != null) c.disconnect(ClientWorld.QUITTING_MULTIPLAYER_TEXT);
        clip = k;
        ticks = 0;
        placed = 0;
        batch = null;
        deleteWorld();
        try {
            LevelStorage storage = LevelStorage.create(dir());
            DataConfiguration data = DataConfiguration.SAFE_MODE;
            GameRules rules = new GameRules(data.enabledFeatures());
            rules.setValue(GameRules.ADVANCE_TIME, false, null);
            rules.setValue(GameRules.ADVANCE_WEATHER, false, null);
            rules.setValue(GameRules.RANDOM_TICK_SPEED, 0, null);
            rules.setValue(GameRules.DO_MOB_SPAWNING, false, null);
            rules.setValue(GameRules.DO_TILE_DROPS, false, null);
            rules.setValue(GameRules.ANNOUNCE_ADVANCEMENTS, false, null);
            LevelInfo info = new LevelInfo(WORLD_NAME, GameMode.SPECTATOR, false, Difficulty.PEACEFUL, true, rules, data);
            state = State.CREATING;
            // a new folder name each time: if Windows still had the last viewer world locked when it was deleted,
            // its leftover blocks can never show up in this clip
            String level = LEVEL + "_" + Long.toString(System.currentTimeMillis(), 36);
            new IntegratedServerLoader(c, storage).createAndStart(level, info, new GeneratorOptions(0L, false, false),
                    ClipViewer::emptyWorld, new ReplayLibraryScreen(new TitleScreen()));
        } catch (Throwable t) {
            state = State.IDLE;
            clip = null;
            c.setScreen(new ReplayLibraryScreen(new TitleScreen()));
        }
    }

    /** Overworld and Nether, both completely empty (one layer of air), plains / nether wastes for the sky colours. */
    private static DimensionOptionsRegistryHolder emptyWorld(RegistryWrapper.WrapperLookup reg) {
        var biomes = reg.getOrThrow(RegistryKeys.BIOME);
        var structures = reg.getOrThrow(RegistryKeys.STRUCTURE_SET);
        var features = reg.getOrThrow(RegistryKeys.PLACED_FEATURE);
        DimensionOptionsRegistryHolder base = WorldPresets.createDemoOptions(reg);
        Map<RegistryKey<DimensionOptions>, DimensionOptions> out = new LinkedHashMap<>();
        for (var e : base.dimensions().entrySet()) {
            if (e.getKey() == DimensionOptions.END) continue;
            RegistryKey<Biome> biome = e.getKey() == DimensionOptions.NETHER ? BiomeKeys.NETHER_WASTES : BiomeKeys.PLAINS;
            FlatChunkGeneratorConfig cfg = FlatChunkGeneratorConfig.getDefaultConfig(biomes, structures, features)
                    .with(List.of(new FlatChunkGeneratorLayer(1, Blocks.AIR)), Optional.empty(), biomes.getOrThrow(biome));
            out.put(e.getKey(), new DimensionOptions(e.getValue().dimensionTypeEntry(), new FlatChunkGenerator(cfg)));
        }
        return new DimensionOptionsRegistryHolder(out);
    }

    // ---------------------------------------------------------------- every client tick
    public static void tick(MinecraftClient c) {
        switch (state) {
            case IDLE -> { }
            case CREATING -> {
                if (c.world != null && c.player != null && c.getServer() != null) { begin(c); return; }
                if (c.world == null && ++ticks > 20 * 90) reset();               // never loaded: give up
            }
            case BUILDING -> {
                if (lost(c)) return;
                showLoading(c);
                if (batch != null && !batch.isDone()) return;
                if (placed >= total) { arrive(c); return; }
                int from = placed, to = Math.min(total, placed + BATCH);
                IntegratedServer srv = c.getServer();
                RegistryKey<World> key = dim;
                long[] pos = positions;
                int[] id = ids;
                batch = srv.submit(() -> {
                    ServerWorld w = world(srv, key);
                    BlockPos.Mutable p = new BlockPos.Mutable();
                    int flags = Block.NOTIFY_LISTENERS | Block.FORCE_STATE_AND_SKIP_CALLBACKS_AND_DROPS;
                    for (int i = from; i < to && i < pos.length; i++) {
                        p.set(pos[i]);
                        try { w.setBlockState(p, Block.getStateFromRawId(id[i]), flags); } catch (Throwable ignored) { }
                    }
                });
                placed = to;
            }
            case ARRIVING -> {
                if (lost(c)) return;
                showLoading(c);
                ticks++;
                boolean there = c.world.getRegistryKey().equals(dim)
                        && c.world.getChunkManager().isChunkLoaded(((int) Math.floor(cx)) >> 4, ((int) Math.floor(cz)) >> 4);
                if (!there) { settle = 0; if (ticks < 20 * 20) return; }
                if (++settle < 30) return;                                       // let the chunks finish drawing
                state = State.WATCHING;
                if (ReplayPlayer.start(c, clip, true)) c.setScreen(new ReplayScreen());
                else leave(c);
            }
            case WATCHING -> {
                if (lost(c)) return;
                if (!ReplayPlayer.active()) leave(c);
            }
        }
    }

    /** The viewer world went away on its own (crash, kicked to the menu...). */
    private static boolean lost(MinecraftClient c) {
        if (c.world != null && c.getServer() != null) return false;
        reset();
        deleteWorld();
        return true;
    }

    /** First tick in the viewer world: set it up, then build the clip's blocks a batch at a time. */
    private static void begin(MinecraftClient c) {
        state = State.BUILDING;
        ticks = 0;
        Identifier d = Identifier.tryParse(clip.dimension);
        dim = d != null && d.equals(World.NETHER.getValue()) ? World.NETHER : World.OVERWORLD;
        // where the camera starts: you, at the start of the clip
        Clip.Snap me = null;
        for (Clip.Snap s : clip.frames.get(0).snaps) if (s.id == clip.selfId) me = s;
        if (me == null && !clip.frames.get(0).snaps.isEmpty()) me = clip.frames.get(0).snaps.get(0);
        Clip.Terrain t = clip.terrain;
        if (me != null) { cx = me.x; cy = me.y; cz = me.z; }
        else if (t != null) { cx = ((t.sx0 + t.nx / 2) << 4) + 8; cy = ((t.sy0 + t.ny / 2) << 4) + 8; cz = ((t.sz0 + t.nz / 2) << 4) + 8; }
        else { cx = 0; cy = 80; cz = 0; }
        // every block to place
        total = 0;
        if (t != null) {
            int n = 0;
            for (char[] s : t.sections) if (s != null) for (char v : s) if (v != Clip.AIR) n++;
            positions = new long[n];
            ids = new int[n];
            for (int a = 0; a < t.nx; a++) for (int b = 0; b < t.ny; b++) for (int k = 0; k < t.nz; k++) {
                char[] s = t.sections[(a * t.ny + b) * t.nz + k];
                if (s == null) continue;
                int bx = (t.sx0 + a) << 4, by = (t.sy0 + b) << 4, bz = (t.sz0 + k) << 4;
                for (int idx = 0; idx < 4096; idx++) {
                    if (s[idx] == Clip.AIR) continue;
                    positions[total] = BlockPos.asLong(bx + (idx & 15), by + (idx >> 8), bz + ((idx >> 4) & 15));
                    ids[total++] = s[idx];
                }
            }
        }
        IntegratedServer srv = c.getServer();
        RegistryKey<World> key = dim;
        long time = clip.timeOfDay;
        int x0 = t == null ? 0 : t.sx0, z0 = t == null ? 0 : t.sz0, nx = t == null ? 0 : t.nx, nz = t == null ? 0 : t.nz;
        batch = srv.submit(() -> {
            ServerWorld w = world(srv, key);
            try { srv.getOverworld().setTimeOfDay(time); } catch (Throwable ignored) { }
            try { w.setWeather(12000, 0, false, false); } catch (Throwable ignored) { }
            for (int a = 0; a < nx; a++) for (int k = 0; k < nz; k++) w.setChunkForced(x0 + a, z0 + k, true);
            for (ServerPlayerEntity p : srv.getPlayerManager().getPlayerList()) p.changeGameMode(GameMode.SPECTATOR);
        });
    }

    /** Blocks are built: move you there (the chunks get sent fully lit) and wait for them to show up. */
    private static void arrive(MinecraftClient c) {
        state = State.ARRIVING;
        ticks = 0;
        settle = 0;
        IntegratedServer srv = c.getServer();
        RegistryKey<World> key = dim;
        double x = cx, y = cy + 2, z = cz;
        srv.submit(() -> {
            ServerWorld w = world(srv, key);
            for (ServerPlayerEntity p : srv.getPlayerManager().getPlayerList())
                p.teleport(w, x, y, z, Set.of(), p.getYaw(), p.getPitch(), false);
        });
        positions = new long[0];
        ids = new int[0];
    }

    private static ServerWorld world(IntegratedServer srv, RegistryKey<World> key) {
        ServerWorld w = srv.getWorld(key);
        return w != null ? w : srv.getOverworld();
    }

    private static void showLoading(MinecraftClient c) {
        Screen s = c.currentScreen;
        if (s == null || s instanceof GameMenuScreen) c.setScreen(new LoadingScreen());   // (the pause menu would pause it)
    }

    // ---------------------------------------------------------------- leaving
    /** Closes the viewer world and goes back to the Clips list. */
    public static void leave(MinecraftClient c) {
        if (!active()) return;
        reset();
        c.send(() -> {
            if (ReplayPlayer.active()) ReplayPlayer.stop(c);
            if (c.world != null) c.disconnect(ClientWorld.QUITTING_MULTIPLAYER_TEXT);
            deleteWorld();
            c.setScreen(new ReplayLibraryScreen(new TitleScreen()));
        });
    }

    private static void reset() {
        state = State.IDLE;
        clip = null;
        batch = null;
        positions = new long[0];
        ids = new int[0];
        total = placed = 0;
    }

    /** Deletes the throwaway world (also cleans up after a crash). */
    public static void deleteWorld() {
        Path d = dir();
        if (!Files.exists(d)) return;
        try (var walk = Files.walk(d)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> { try { Files.deleteIfExists(p); } catch (Exception ignored) { } });
        } catch (Exception ignored) { }
    }

    // ---------------------------------------------------------------- loading screen
    /** "Loading clip" with a progress bar while the blocks are built. */
    static final class LoadingScreen extends Screen {
        LoadingScreen() { super(Text.literal("Loading clip")); }

        @Override public boolean shouldPause() { return false; }
        @Override public boolean shouldCloseOnEsc() { return false; }
        @Override public void renderBackground(DrawContext ctx, int mx, int my, float delta) { }

        private int cancelX() { return width / 2 - 40; }
        private int cancelY() { return height / 2 + 30; }

        @Override
        public void render(DrawContext ctx, int mx, int my, float delta) {
            TextRenderer tr = textRenderer;
            Draw.menuBackground(ctx, width, height);
            ctx.fill(0, 0, width, height, 0x80000000);
            int cxs = width / 2, cys = height / 2;
            Draw.centered(ctx, tr, "Loading clip", cxs, cys - 30, 0xFFFFFFFF);
            float p = state == State.BUILDING ? (total == 0 ? 1f : placed / (float) total) * 0.85f
                    : state == State.ARRIVING ? 0.85f + Math.min(1f, settle / 30f) * 0.15f : 0f;
            int bw = 220, bx = cxs - bw / 2, by = cys - 10;
            Draw.roundRect(ctx, bx, by, bw, 6, 3, 0xFF2E2848);
            int fw = Math.round(bw * Math.min(1f, p));
            if (fw > 0) Draw.roundRect(ctx, bx, by, Math.max(6, fw), 6, 3, Draw.accent() | 0xFF000000);
            String line = state == State.BUILDING ? "Building the blocks around it  " + Math.round(p * 100) + "%"
                    : state == State.ARRIVING ? "Almost there..." : "Making the clip world...";
            Draw.centered(ctx, tr, line, cxs, cys + 4, 0xFFB9BECC);
            boolean hv = Draw.hit(mx, my, cancelX(), cancelY(), 80, 18);
            Draw.panel(ctx, cancelX(), cancelY(), 80, 18, 6, hv ? 0xFFB84452 : 0xC0582630, 0x40FFFFFF);
            Draw.centered(ctx, tr, "Cancel", cxs, cancelY() + 5, 0xFFFFFFFF);
            super.render(ctx, mx, my, delta);
        }

        @Override
        public boolean mouseClicked(Click click, boolean doubled) {
            if (Draw.hit(click.x(), click.y(), cancelX(), cancelY(), 80, 18) && client != null) { leave(client); return true; }
            return super.mouseClicked(click, doubled);
        }
    }
}
