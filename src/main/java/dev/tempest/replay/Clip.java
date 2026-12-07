package dev.tempest.replay;

import net.minecraft.item.Item;

import java.util.ArrayList;
import java.util.List;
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

    public int length() { return frames.size(); }

    /** "play.server.net" or the world folder, for showing. */
    public String whereLabel() { return where.startsWith("sp:") ? where.substring(3) + " (singleplayer)" : where; }
    public float seconds() { return frames.size() / 20f; }

    public boolean hasVoice() {
        for (Frame f : frames) if (!f.voice.isEmpty()) return true;
        return false;
    }
}
