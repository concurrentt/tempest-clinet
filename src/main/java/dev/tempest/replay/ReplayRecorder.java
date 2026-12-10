package dev.tempest.replay;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.entity.player.PlayerSkinType;
import net.minecraft.entity.player.SkinTextures;
import net.minecraft.util.AssetInfo;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Always-on rolling recording (while Clips is on): every tick it notes where every player (and end
 * crystal) near you is, which way they face, how they stand, what they hold and wear, swings, hurts, totem pops and
 * voice chat, and keeps the last N seconds in memory. Nothing is saved until you clip it - very light.
 */
public final class ReplayRecorder {
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND, EquipmentSlot.FEET,
            EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD};
    private static final ArrayDeque<Clip.Frame> BUFFER = new ArrayDeque<>();
    private static final List<Integer> PENDING_POPS = new ArrayList<>();
    private static final List<Clip.BlockChange> PENDING_BLOCKS = new ArrayList<>();
    private static Object lastWorld;
    private static volatile boolean recording;
    private static double lastRange = 48;
    private static long lastTickAt;

    private ReplayRecorder() { }

    /** A totem pop (from the entity status hook). */
    public static void onStatus(Entity e, byte status) {
        if (e != null && status == 35) synchronized (PENDING_POPS) { PENDING_POPS.add(e.getId()); }
    }

    /** A block changing in the world you're in (from the World.setBlockState hook). */
    public static void onBlock(World w, BlockPos pos, BlockState state) {
        if (!recording || ReplayPlayer.active() || ClipViewer.active()) return;
        MinecraftClient c = MinecraftClient.getInstance();
        if (w != c.world || c.player == null || System.currentTimeMillis() - lastTickAt > 1000) return;
        double r = lastRange + 16;
        if (c.player.squaredDistanceTo(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > r * r) return;
        BlockState old = w.getBlockState(pos);
        if (old == state) return;
        synchronized (PENDING_BLOCKS) {
            PENDING_BLOCKS.add(new Clip.BlockChange(pos.asLong(), Block.getRawIdFromState(old), Block.getRawIdFromState(state)));
        }
    }

    public static void stopRecording() { recording = false; }

    /** One tick of recording. {@code seconds} = how much to keep, {@code range} in blocks. */
    public static void tick(MinecraftClient c, int seconds, double range) {
        recording = true;
        lastRange = range;
        lastTickAt = System.currentTimeMillis();
        if (c.world == null || c.player == null || ClipViewer.active()) {
            BUFFER.clear(); lastWorld = null; VoiceClips.drainInto(null);
            synchronized (PENDING_BLOCKS) { PENDING_BLOCKS.clear(); }
            return;
        }
        if (lastWorld != c.world) { BUFFER.clear(); lastWorld = c.world; }    // new world / dimension: start over
        if (ReplayPlayer.active()) {                                            // don't record the replay itself
            VoiceClips.drainInto(null);
            synchronized (PENDING_BLOCKS) { PENDING_BLOCKS.clear(); }
            return;
        }
        Clip.Frame f = new Clip.Frame();
        double r2 = range * range;
        for (Entity e : c.world.getEntities()) {
            boolean isPlayer = e instanceof PlayerEntity;
            boolean wanted = isPlayer || e instanceof EndCrystalEntity;
            if (!wanted || e.isRemoved() || e.squaredDistanceTo(c.player) > r2) continue;
            if (isPlayer && ((PlayerEntity) e).isSpectator()) continue;
            f.snaps.add(snap(e, isPlayer));
        }
        synchronized (PENDING_POPS) { f.pops.addAll(PENDING_POPS); PENDING_POPS.clear(); }
        VoiceClips.drainInto(f);
        synchronized (PENDING_BLOCKS) { f.blocks.addAll(PENDING_BLOCKS); PENDING_BLOCKS.clear(); }
        BUFFER.addLast(f);
        int max = Math.max(20, seconds * 20);
        while (BUFFER.size() > max) BUFFER.removeFirst();
    }

    private static Clip.Snap snap(Entity e, boolean isPlayer) {
        Clip.Snap s = new Clip.Snap();
        s.id = e.getId();
        s.player = isPlayer;
        s.type = Registries.ENTITY_TYPE.getId(e.getType()).toString();
        s.uuid = e.getUuid();
        s.name = isPlayer ? e.getName().getString() : null;
        s.x = (float) e.getX();
        s.y = (float) e.getY();
        s.z = (float) e.getZ();
        s.yaw = e.getYaw();
        s.pitch = e.getPitch();
        s.pose = (byte) e.getPose().ordinal();
        byte fl = 0;
        if (e.isSneaking()) fl |= Clip.Snap.SNEAK;
        if (e.isOnGround()) fl |= Clip.Snap.ON_GROUND;
        if (e.isSprinting()) fl |= Clip.Snap.SPRINT;
        s.flags = fl;
        if (e instanceof LivingEntity le) {
            s.headYaw = le.headYaw;
            s.bodyYaw = le.bodyYaw;
            s.swing = le.handSwingProgress;
            s.hurt = (byte) le.hurtTime;
            for (int i = 0; i < SLOTS.length; i++) {
                ItemStack st = le.getEquippedStack(SLOTS[i]);
                if (st.isEmpty()) continue;
                s.equip[i] = st.getItem();
                if (st.hasGlint()) s.glint |= (byte) (1 << i);
            }
        } else {
            s.headYaw = s.bodyYaw = e.getYaw();
        }
        return s;
    }

    /** How many seconds are recorded right now. */
    public static float buffered() { return BUFFER.size() / 20f; }

    /** A copy of the last {@code seconds} (or everything recorded so far). */
    public static Clip grab(MinecraftClient c, int seconds) {
        List<Clip.Frame> all = new ArrayList<>(BUFFER);
        int from = Math.max(0, all.size() - Math.max(20, seconds * 20));
        List<Clip.Frame> frames = new ArrayList<>(all.subList(from, all.size()));
        Clip k = new Clip(frames, where(c), c.world == null ? "" : c.world.getRegistryKey().getValue().toString(),
                System.currentTimeMillis(), c.player == null ? -1 : c.player.getId());
        if (c.world == null || c.player == null) return k;
        k.timeOfDay = c.world.getTimeOfDay();
        // skins, from the tab list
        var net = c.getNetworkHandler();
        if (net != null) {
            for (Clip.Frame f : frames) for (Clip.Snap s : f.snaps) {
                if (!s.player || k.skins.containsKey(s.uuid)) continue;
                PlayerListEntry e = net.getPlayerListEntry(s.uuid);
                if (e == null) continue;
                SkinTextures st = e.getSkinTextures();
                String url = st.body() instanceof AssetInfo.SkinAssetInfo sa ? sa.url() : null;
                k.skins.put(s.uuid, new Clip.Skin(url, st.model() == PlayerSkinType.SLIM));
            }
        }
        // the blocks around you (copied now, turned into a Terrain when it's saved)
        try { k.capture = capture(c, frames); } catch (Throwable ignored) { }
        return k;
    }

    /** Copies the chunk sections around you: wide enough for everyone recorded, from a bit below to a bit above. */
    private static Clip.Capture capture(MinecraftClient c, List<Clip.Frame> frames) {
        int r = Math.max(2, Math.min(6, (int) Math.ceil(lastRange / 16.0) + 1));
        int pcx = c.player.getBlockX() >> 4, pcz = c.player.getBlockZ() >> 4;
        double minY = c.player.getY(), maxY = c.player.getY();
        for (Clip.Frame f : frames) for (Clip.Snap s : f.snaps) { minY = Math.min(minY, s.y); maxY = Math.max(maxY, s.y); }
        int bottom = c.world.getBottomSectionCoord(), top = c.world.getTopSectionCoord() - 1;
        int sy0 = Math.max(bottom, ((int) Math.floor(minY) - 24) >> 4);
        int sy1 = Math.min(top, ((int) Math.floor(maxY) + 32) >> 4);
        if (sy1 < sy0) sy1 = sy0;
        Clip.Capture cap = new Clip.Capture(pcx - r, sy0, pcz - r, 2 * r + 1, sy1 - sy0 + 1, 2 * r + 1);
        for (int cx = pcx - r; cx <= pcx + r; cx++) for (int cz = pcz - r; cz <= pcz + r; cz++) {
            if (!c.world.getChunkManager().isChunkLoaded(cx, cz)) continue;
            WorldChunk ch = c.world.getChunk(cx, cz);
            for (int sy = sy0; sy <= sy1; sy++) {
                ChunkSection sec = ch.getSection(c.world.sectionCoordToIndex(sy));
                if (sec == null || sec.isEmpty()) continue;
                cap.add(cx, sy, cz, sec.getBlockStateContainer().copy());
            }
        }
        return cap;
    }

    /** The server address, or "sp:" + the world's folder name in singleplayer (so it can be opened again). */
    public static String where(MinecraftClient c) {
        if (c.getCurrentServerEntry() != null) return c.getCurrentServerEntry().address;
        if (c.getServer() != null) {
            try {
                java.nio.file.Path root = c.getServer().getSavePath(net.minecraft.util.WorldSavePath.ROOT).toAbsolutePath().normalize();
                return "sp:" + root.getFileName();
            } catch (Throwable ignored) { }
            return "sp:" + c.getServer().getSaveProperties().getLevelName();
        }
        return "unknown";
    }

    /** Equipment slot order used in Snap.equip. */
    static EquipmentSlot slot(int i) { return SLOTS[i]; }
}
