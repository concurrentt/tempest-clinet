package dev.tempest.util;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.OggAudioStream;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.Identifier;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.LineEvent;
import java.io.BufferedInputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Your own sounds for the Tempest Editor's Sounds group. You pick an .ogg file; it's kept in config/tempest/sounds
 * (so it survives pack resets) and copied into the Tempest Custom pack as minecraft:sounds/tempest/custom/&lt;id&gt;.ogg,
 * which sounds.json points the replaced sound events at. Minecraft can only play .ogg (Ogg Vorbis).
 */
public final class CustomSounds {
    private static final ExecutorService AUDIO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Tempest sound preview");
        t.setDaemon(true);
        return t;
    });

    private CustomSounds() { }

    private static Path dir() { return FabricLoader.getInstance().getConfigDir().resolve("tempest").resolve("sounds"); }

    /** The stored file for a sound category, or null. */
    public static Path file(String catId) {
        Path p = dir().resolve(catId + ".ogg");
        return Files.isRegularFile(p) ? p : null;
    }

    /** The name of the file you picked (shown on the card), or null. */
    public static String name(String catId) {
        try {
            Path n = dir().resolve(catId + ".name");
            if (file(catId) != null && Files.isRegularFile(n)) {
                String s = Files.readString(n).trim();
                return s.isEmpty() ? "Your sound" : s;
            }
        } catch (Exception ignored) { }
        return null;
    }

    /** The sound path sounds.json uses for it. */
    public static String soundPath(String catId) { return "tempest/custom/" + catId; }

    /** Copies your file into the Tempest Custom pack (called when the editor writes sounds.json). */
    public static boolean copyToPack(String catId) {
        Path src = file(catId);
        if (src == null) return false;
        try {
            Path dst = CustomPack.fileFor(Identifier.ofVanilla("sounds/" + soundPath(catId) + ".ogg"));
            CustomPack.ensureMeta();
            Files.createDirectories(dst.getParent());
            Files.copy(src, dst, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Opens a file picker. {@code done} gets null when it worked, or a message saying what was wrong
     * (on the game thread). Nothing happens if you cancel.
     */
    public static void choose(String catId, Consumer<String> done) {
        Thread t = new Thread(() -> {
            String f = org.lwjgl.util.tinyfd.TinyFileDialogs.tinyfd_openFileDialog("Pick a sound (.ogg)", null, null, null, false);
            if (f == null) return;
            Path src = Path.of(f);
            String lower = src.getFileName().toString().toLowerCase(Locale.ROOT);
            String err = null;
            if (!lower.endsWith(".ogg")) {
                err = "Minecraft can only play .ogg sounds - convert it to .ogg first (any free audio converter works).";
            } else if (decode(src) == null) {
                err = "Couldn't read that .ogg - try exporting it again (Ogg Vorbis).";
            } else {
                try {
                    Files.createDirectories(dir());
                    Files.copy(src, dir().resolve(catId + ".ogg"), StandardCopyOption.REPLACE_EXISTING);
                    Files.writeString(dir().resolve(catId + ".name"), src.getFileName().toString());
                } catch (Exception e) {
                    err = "Couldn't save that file: " + e.getMessage();
                }
            }
            String result = err;
            MinecraftClient.getInstance().execute(() -> done.accept(result));
        }, "Tempest sound picker");
        t.setDaemon(true);
        t.start();
    }

    /** Plays your file once (for the editor's preview, before it's applied). */
    public static void preview(String catId) {
        Path f = file(catId);
        if (f == null) return;
        MinecraftClient c = MinecraftClient.getInstance();
        float gain = c.options.getSoundVolume(SoundCategory.MASTER) * c.options.getSoundVolume(SoundCategory.PLAYERS);
        if (gain <= 0.001f) return;
        AUDIO.execute(() -> {
            Pcm p = decode(f);
            if (p == null) return;
            try {
                byte[] d = p.data;
                for (int i = 0; i + 1 < d.length; i += 2) {
                    int s = (short) ((d[i] & 0xFF) | (d[i + 1] << 8));
                    s = Math.round(s * gain);
                    d[i] = (byte) s;
                    d[i + 1] = (byte) (s >> 8);
                }
                Clip clip = AudioSystem.getClip();
                clip.addLineListener(e -> { if (e.getType() == LineEvent.Type.STOP) clip.close(); });
                clip.open(p.format, d, 0, d.length);
                clip.start();
            } catch (Throwable ignored) { }
        });
    }

    private record Pcm(AudioFormat format, byte[] data) { }

    /** Decodes an .ogg with Minecraft's own decoder (first ~6 seconds), as 16-bit little-endian PCM. */
    private static Pcm decode(Path file) {
        try (InputStream in = new BufferedInputStream(Files.newInputStream(file)); OggAudioStream ogg = new OggAudioStream(in)) {
            AudioFormat f = ogg.getFormat();
            ByteBuffer b = ogg.readAll();
            int max = (int) (f.getSampleRate() * f.getChannels() * 2 * 6);
            byte[] d = new byte[Math.min(b.remaining(), max)];
            b.get(d);
            return d.length == 0 ? null : new Pcm(new AudioFormat(f.getSampleRate(), 16, f.getChannels(), true, false), d);
        } catch (Throwable t) {
            return null;
        }
    }
}
