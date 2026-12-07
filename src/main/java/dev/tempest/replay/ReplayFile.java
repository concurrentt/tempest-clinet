package dev.tempest.replay;

import net.minecraft.client.MinecraftClient;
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
    private static final int VERSION = 2;           // 2: voice chat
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
            }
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
                frames.add(fr);
            }
            Clip c = new Clip(frames, where, dim, at, self);
            c.file = f;
            return c;
        }
    }

    private static DataInputStream open(Path f) throws IOException {
        return new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(f))));
    }
}
