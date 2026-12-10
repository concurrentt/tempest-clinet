package dev.tempest.replay;

import net.minecraft.block.Block;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.BlockPos;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.List;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Saved clips: .minecraft/tempest-clips/*.tclip (gzip). A short header (where, dimension, when, length) comes
 * first so the list can be shown without reading whole files. A minute of a busy fight is usually well under 1 MB.
 */
public final class ReplayFile {
    private static final int MAGIC = 0x54434C50;   // "TCLP"
    private static final int VERSION = 3;           // 2: voice chat, 3: blocks, skins, time
    public static final String EXT = ".tclip";

    private ReplayFile() { }

    public static Path dir() {
        return MinecraftClient.getInstance().runDirectory.toPath().resolve("tempest-clips");
    }

    /** What the library shows without loading the frames. */
    public record Info(Path file, String where, String dimension, long recordedAt, float seconds, boolean voice) {
        public String whereLabel() { return where.startsWith("sp:") ? where.substring(3) + " (singleplayer)" : where; }
    }

    /** Saves a clip; returns the file. */
    public static Path save(Clip clip) throws IOException {
        Files.createDirectories(dir());
        if (clip.terrain == null && clip.capture != null) {          // blocks as they were when the clip starts
            Clip.Terrain t = clip.capture.build();
            for (int i = clip.frames.size() - 1; i >= 0; i--) {
                List<Clip.BlockChange> bc = clip.frames.get(i).blocks;
                for (int k = bc.size() - 1; k >= 0; k--) {
                    BlockPos p = BlockPos.fromLong(bc.get(k).pos());
                    t.set(p.getX(), p.getY(), p.getZ(), bc.get(k).from());
                }
            }
            clip.terrain = t;
            clip.capture = null;
        }
        String stamp = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss").format(new Date(clip.recordedAt));
        String place = clip.where.replaceFirst("^sp:", "").replaceAll("[^A-Za-z0-9._-]", "_");
        if (place.length() > 40) place = place.substring(0, 40);
        Path f = dir().resolve(stamp + "_" + place + EXT);
        for (int n = 2; Files.exists(f); n++) f = dir().resolve(stamp + "_" + place + "_" + n + EXT);
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(Files.newOutputStream(f))))) {
            out.writeInt(MAGIC);
            out.writeInt(VERSION);
            out.writeUTF(clip.where);
            out.writeUTF(clip.dimension);
            out.writeLong(clip.recordedAt);
            out.writeInt(clip.length());
            out.writeInt(clip.selfId);
            out.writeBoolean(clip.hasVoice());
            out.writeLong(clip.timeOfDay);
            for (Clip.Frame fr : clip.frames) {
                out.writeShort(fr.snaps.size());
                for (Clip.Snap s : fr.snaps) {
                    out.writeInt(s.id);
                    out.writeBoolean(s.player);
                    out.writeUTF(s.type);
                    out.writeLong(s.uuid.getMostSignificantBits());
                    out.writeLong(s.uuid.getLeastSignificantBits());
                    out.writeUTF(s.name == null ? "" : s.name);
                    out.writeFloat(s.x); out.writeFloat(s.y); out.writeFloat(s.z);
                    out.writeFloat(s.yaw); out.writeFloat(s.pitch); out.writeFloat(s.headYaw); out.writeFloat(s.bodyYaw);
                    out.writeFloat(s.swing);
                    out.writeByte(s.pose); out.writeByte(s.flags); out.writeByte(s.hurt); out.writeByte(s.glint);
                    for (Item it : s.equip) out.writeUTF(it == null ? "" : Registries.ITEM.getId(it).toString());
                }
                out.writeShort(fr.pops.size());
                for (int id : fr.pops) out.writeInt(id);
                out.writeShort(fr.voice.size());
                for (Clip.Voice v : fr.voice) {
                    out.writeLong(v.who().getMostSignificantBits());
                    out.writeLong(v.who().getLeastSignificantBits());
                    out.writeFloat(v.range());
                    out.writeInt(v.ulaw().length);
                    out.write(v.ulaw());
                }
                out.writeShort(Math.min(fr.blocks.size(), 65535));
                for (int k = 0; k < Math.min(fr.blocks.size(), 65535); k++) {
                    Clip.BlockChange b = fr.blocks.get(k);
                    out.writeLong(b.pos()); out.writeInt(b.from()); out.writeInt(b.to());
                }
            }
            out.writeInt(clip.skins.size());
            for (var e : clip.skins.entrySet()) {
                out.writeLong(e.getKey().getMostSignificantBits());
                out.writeLong(e.getKey().getLeastSignificantBits());
                out.writeUTF(e.getValue().url() == null ? "" : e.getValue().url());
                out.writeBoolean(e.getValue().slim());
            }
            writeTerrain(out, clip);
        }
        clip.file = f;
        return f;
    }

    /** Just the header, for the list (null if it isn't a clip). */
    public static Info info(Path f) {
        try (DataInputStream in = open(f)) {
            if (in.readInt() != MAGIC) return null;
            int version = in.readInt();
            String where = in.readUTF(), dim = in.readUTF();
            long at = in.readLong();
            int frames = in.readInt();
            in.readInt();
            boolean voice = version >= 2 && in.readBoolean();
            return new Info(f, where, dim, at, frames / 20f, voice);
        } catch (Exception e) {
            return null;
        }
    }

    /** Every saved clip, newest first. */
    public static List<Info> list() {
        List<Info> out = new ArrayList<>();
        try (var s = Files.list(dir())) {
            s.filter(p -> p.getFileName().toString().endsWith(EXT)).forEach(p -> { Info i = info(p); if (i != null) out.add(i); });
        } catch (Exception ignored) { }
        out.sort((a, b) -> Long.compare(b.recordedAt(), a.recordedAt()));
        return out;
    }

    public static Clip load(Path f) throws IOException {
        try (DataInputStream in = open(f)) {
            if (in.readInt() != MAGIC) throw new IOException("not a Tempest clip");
            int version = in.readInt();
            if (version > VERSION) throw new IOException("made by a newer Tempest");
            String where = in.readUTF(), dim = in.readUTF();
            long at = in.readLong();
            int n = in.readInt();
            int self = in.readInt();
            if (version >= 2) in.readBoolean();
            long time = version >= 3 ? in.readLong() : 6000;
            List<Clip.Frame> frames = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                Clip.Frame fr = new Clip.Frame();
                int count = in.readUnsignedShort();
                for (int k = 0; k < count; k++) {
                    Clip.Snap s = new Clip.Snap();
                    s.id = in.readInt();
                    s.player = in.readBoolean();
                    s.type = in.readUTF();
                    s.uuid = new UUID(in.readLong(), in.readLong());
                    String name = in.readUTF();
                    s.name = name.isEmpty() ? null : name;
                    s.x = in.readFloat(); s.y = in.readFloat(); s.z = in.readFloat();
                    s.yaw = in.readFloat(); s.pitch = in.readFloat(); s.headYaw = in.readFloat(); s.bodyYaw = in.readFloat();
                    s.swing = in.readFloat();
                    s.pose = in.readByte(); s.flags = in.readByte(); s.hurt = in.readByte(); s.glint = in.readByte();
                    for (int e = 0; e < s.equip.length; e++) {
                        String id = in.readUTF();
                        Identifier ident = id.isEmpty() ? null : Identifier.tryParse(id);
                        s.equip[e] = ident == null || !Registries.ITEM.containsId(ident) ? null : Registries.ITEM.get(ident);
                    }
                    fr.snaps.add(s);
                }
                int pops = in.readUnsignedShort();
                for (int k = 0; k < pops; k++) fr.pops.add(in.readInt());
                if (version >= 2) {
                    int voices = in.readUnsignedShort();
                    for (int k = 0; k < voices; k++) {
                        UUID who = new UUID(in.readLong(), in.readLong());
                        float range = in.readFloat();
                        byte[] u = new byte[in.readInt()];
                        in.readFully(u);
                        fr.voice.add(new Clip.Voice(who, range, u));
                    }
                }
                if (version >= 3) {
                    int nb = in.readUnsignedShort();
                    for (int k = 0; k < nb; k++) fr.blocks.add(new Clip.BlockChange(in.readLong(), in.readInt(), in.readInt()));
                }
                frames.add(fr);
            }
            Clip c = new Clip(frames, where, dim, at, self);
            c.file = f;
            c.timeOfDay = time;
            if (version >= 3) {
                int ns = in.readInt();
                for (int k = 0; k < ns; k++) {
                    UUID id = new UUID(in.readLong(), in.readLong());
                    String url = in.readUTF();
                    c.skins.put(id, new Clip.Skin(url.isEmpty() ? null : url, in.readBoolean()));
                }
                c.terrain = readTerrain(in);
            }
            return c;
        }
    }

    // ---------------------------------------------------------------- blocks
    /**
     * Writes the blocks, palette-packed per section. Blocks buried on all six sides by solid blocks can never be seen,
     * so they're left out (unless something next to them changes during the clip) - that's most of the ground.
     */
    private static void writeTerrain(DataOutputStream out, Clip clip) throws IOException {
        Clip.Terrain t = clip.terrain;
        out.writeBoolean(t != null);
        if (t == null) return;
        out.writeInt(t.sx0); out.writeInt(t.sy0); out.writeInt(t.sz0);
        out.writeInt(t.nx); out.writeInt(t.ny); out.writeInt(t.nz);
        Set<Long> changed = new HashSet<>();
        for (Clip.Frame f : clip.frames) for (Clip.BlockChange b : f.blocks) changed.add(b.pos());
        Map<Integer, Boolean> solid = new HashMap<>();
        char[] w = new char[4096];
        for (int a = 0; a < t.nx; a++) for (int b = 0; b < t.ny; b++) for (int cc = 0; cc < t.nz; cc++) {
            int i = (a * t.ny + b) * t.nz + cc;
            char[] s = t.sections[i];
            if (s == null) { out.writeBoolean(false); continue; }
            int bx = (t.sx0 + a) << 4, by = (t.sy0 + b) << 4, bz = (t.sz0 + cc) << 4;
            boolean any = false;
            for (int idx = 0; idx < 4096; idx++) {
                int id = s[idx];
                w[idx] = (char) id;
                if (id == Clip.AIR) continue;
                int x = bx + (idx & 15), y = by + (idx >> 8), z = bz + ((idx >> 4) & 15);
                if (buried(t, x, y, z, solid) && !nearChange(changed, x, y, z)) w[idx] = (char) Clip.AIR;
                else any = true;
            }
            out.writeBoolean(any);
            if (!any) continue;
            Map<Integer, Integer> pal = new HashMap<>();
            List<Integer> ids = new ArrayList<>();
            for (char v : w) if (!pal.containsKey((int) v)) { pal.put((int) v, ids.size()); ids.add((int) v); }
            out.writeShort(ids.size());
            for (int v : ids) out.writeInt(v);
            boolean small = ids.size() <= 256;
            for (char v : w) { int p = pal.get((int) v); if (small) out.writeByte(p); else out.writeShort(p); }
        }
    }

    private static boolean isSolid(int id, Map<Integer, Boolean> cache) {
        return cache.computeIfAbsent(id, k -> {
            try { return Block.getStateFromRawId(k).isOpaqueFullCube(); } catch (Throwable e) { return false; }
        });
    }

    private static boolean buried(Clip.Terrain t, int x, int y, int z, Map<Integer, Boolean> cache) {
        int[][] d = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        for (int[] o : d) {
            int nx = x + o[0], ny = y + o[1], nz = z + o[2];
            if (!t.inside(nx, ny, nz) || !isSolid(t.get(nx, ny, nz), cache)) return false;
        }
        return true;
    }

    private static boolean nearChange(Set<Long> changed, int x, int y, int z) {
        if (changed.isEmpty()) return false;
        if (changed.contains(BlockPos.asLong(x, y, z))) return true;
        return changed.contains(BlockPos.asLong(x + 1, y, z)) || changed.contains(BlockPos.asLong(x - 1, y, z))
                || changed.contains(BlockPos.asLong(x, y + 1, z)) || changed.contains(BlockPos.asLong(x, y - 1, z))
                || changed.contains(BlockPos.asLong(x, y, z + 1)) || changed.contains(BlockPos.asLong(x, y, z - 1));
    }

    private static Clip.Terrain readTerrain(DataInputStream in) throws IOException {
        if (!in.readBoolean()) return null;
        Clip.Terrain t = new Clip.Terrain(in.readInt(), in.readInt(), in.readInt(), in.readInt(), in.readInt(), in.readInt());
        for (int i = 0; i < t.sections.length; i++) {
            if (!in.readBoolean()) continue;
            int n = in.readUnsignedShort();
            int[] pal = new int[n];
            for (int k = 0; k < n; k++) pal[k] = in.readInt();
            char[] s = new char[4096];
            boolean small = n <= 256;
            for (int idx = 0; idx < 4096; idx++) s[idx] = (char) pal[small ? in.readUnsignedByte() : in.readUnsignedShort()];
            t.sections[i] = s;
        }
        return t;
    }

    private static DataInputStream open(Path f) throws IOException {
        return new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(f))));
    }
}
