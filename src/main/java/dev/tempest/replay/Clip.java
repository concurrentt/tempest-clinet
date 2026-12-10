package dev.tempest.replay;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.item.Item;
import net.minecraft.world.chunk.PalettedContainer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A clip: a recorded stretch of play: one Frame per game tick (20 a second), each holding a Snap of every recorded entity.
 * Where it happened (server or world, dimension) is kept so a saved clip is only played back in the right place.
 */
public final class Clip {
    /** One entity at one tick. Items are kept as Item references (cheap); the save file stores their ids. */
    public static final class Snap {
        public int id;
        public boolean player;
        public String type;           // entity type id, e.g. minecraft:zombie
        public UUID uuid;
        public String name;
        public float x, y, z, yaw, pitch, headYaw, bodyYaw, swing;
        public byte pose, flags, hurt;
        public final Item[] equip = new Item[6];   // main hand, off hand, feet, legs, chest, head
        public byte glint;                          // bit per equip slot

        public static final byte SNEAK = 1, ON_GROUND = 2, SPRINT = 4;
    }

    public static final class Frame {
        public final List<Snap> snaps = new ArrayList<>();
        /** Entity ids that popped a totem this tick. */
        public final List<Integer> pops = new ArrayList<>(0);
        /** Voice chat heard this tick, one chunk per speaker. */
        public final List<Voice> voice = new ArrayList<>(0);
        /** Blocks that changed this tick (placed, broken, blown up). */
        public final List<BlockChange> blocks = new ArrayList<>(0);
    }

    /** A block that changed: where (BlockPos.asLong) and its state before / after (raw state ids). */
    public record BlockChange(long pos, int from, int to) { }

    /** A player's skin: the texture URL (null = a default skin) and whether it's the slim model. */
    public record Skin(String url, boolean slim) { }

    /** Raw state id of air. */
    public static final int AIR = Block.getRawIdFromState(Blocks.AIR.getDefaultState());

    /**
     * The blocks around where it happened, as they were when the clip starts: a box of chunk sections. Each section is
     * 4096 raw block state ids (y, z, x order), or null when it's all air. Lets a clip play back anywhere.
     */
    public static final class Terrain {
        public final int sx0, sy0, sz0, nx, ny, nz;
        public final char[][] sections;

        public Terrain(int sx0, int sy0, int sz0, int nx, int ny, int nz) {
            this.sx0 = sx0; this.sy0 = sy0; this.sz0 = sz0;
            this.nx = nx; this.ny = ny; this.nz = nz;
            this.sections = new char[nx * ny * nz][];
        }

        /** Index of a section in {@link #sections}, or -1 outside the box. */
        public int index(int sx, int sy, int sz) {
            int a = sx - sx0, b = sy - sy0, c = sz - sz0;
            if (a < 0 || b < 0 || c < 0 || a >= nx || b >= ny || c >= nz) return -1;
            return (a * ny + b) * nz + c;
        }

        public static int inner(int x, int y, int z) { return ((y & 15) << 8) | ((z & 15) << 4) | (x & 15); }

        public boolean inside(int x, int y, int z) { return index(x >> 4, y >> 4, z >> 4) >= 0; }

        public int get(int x, int y, int z) {
            int i = index(x >> 4, y >> 4, z >> 4);
            if (i < 0) return AIR;
            char[] s = sections[i];
            return s == null ? AIR : s[inner(x, y, z)];
        }

        public void set(int x, int y, int z, int id) {
            int i = index(x >> 4, y >> 4, z >> 4);
            if (i < 0) return;
            char[] s = sections[i];
            if (s == null) {
                if (id == AIR) return;
                s = sections[i] = new char[4096];
                if (AIR != 0) Arrays.fill(s, (char) AIR);
            }
            s[inner(x, y, z)] = (char) id;
        }
    }

    /** The world's block sections copied the moment you clip (turned into a Terrain off the game thread). */
    public static final class Capture {
        record Part(int sx, int sy, int sz, PalettedContainer<BlockState> blocks) { }
        final int sx0, sy0, sz0, nx, ny, nz;
        final List<Part> parts = new ArrayList<>();

        Capture(int sx0, int sy0, int sz0, int nx, int ny, int nz) {
            this.sx0 = sx0; this.sy0 = sy0; this.sz0 = sz0; this.nx = nx; this.ny = ny; this.nz = nz;
        }

        void add(int sx, int sy, int sz, PalettedContainer<BlockState> copy) { parts.add(new Part(sx, sy, sz, copy)); }

        Terrain build() {
            Terrain t = new Terrain(sx0, sy0, sz0, nx, ny, nz);
            for (Part p : parts) {
                int i = t.index(p.sx(), p.sy(), p.sz());
                if (i < 0) continue;
                char[] s = new char[4096];
                boolean any = false;
                for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    int id = Block.getRawIdFromState(p.blocks().get(x, y, z));
                    s[(y << 8) | (z << 4) | x] = (char) id;
                    if (id != AIR) any = true;
                }
                if (any) t.sections[i] = s;
            }
            return t;
        }
    }

    /** A bit of someone talking (Simple Voice Chat): who ({@link VoiceClips#ME} = you), how far it carries (0 = no
     *  falloff, e.g. group chat) and the sound itself (16 kHz, 8-bit mu-law). */
    public record Voice(UUID who, float range, byte[] ulaw) { }

    public final List<Frame> frames;
    /** Server address, or "sp:" + the world's folder name in singleplayer. */
    public final String where;
    public final String dimension;
    public final long recordedAt;
    /** Entity id of whoever recorded it (that's you), so the camera can start on them. */
    public final int selfId;

    public Clip(List<Frame> frames, String where, String dimension, long recordedAt, int selfId) {
        this.frames = frames;
        this.where = where;
        this.dimension = dimension;
        this.recordedAt = recordedAt;
        this.selfId = selfId;
    }

    /** The file it was saved to (null until saved). */
    public java.nio.file.Path file;
    /** The blocks around it (null for clips from before blocks were saved). */
    public Terrain terrain;
    /** Set when clipping, turned into {@link #terrain} when saving. */
    public Capture capture;
    /** Time of day when it was recorded (so the sky matches). */
    public long timeOfDay = 6000;
    /** Skins of the players in it (so they look right anywhere). */
    public final Map<UUID, Skin> skins = new HashMap<>();

    public int length() { return frames.size(); }

    /** "play.server.net" or the world folder, for showing. */
    public String whereLabel() { return where.startsWith("sp:") ? where.substring(3) + " (singleplayer)" : where; }
    public float seconds() { return frames.size() / 20f; }

    public boolean hasVoice() {
        for (Frame f : frames) if (!f.voice.isEmpty()) return true;
        return false;
    }
}
