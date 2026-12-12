package dev.tempest.replay;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.util.ScreenshotRecorder;
import org.jcodec.api.SequenceEncoder;
import org.jcodec.common.model.ColorSpace;
import org.jcodec.common.model.Picture;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Turns a clip into an MP4 (tempest-clips/videos). The clip is played back with the game's clock taken over: every
 * frame drawn is exactly one video frame later (1/30 or 1/60 s), so it comes out perfectly smooth however fast or
 * slow your PC draws it. Each frame is copied off the screen (world only - no HUD, no clip controls) and encoded on
 * another thread: with ffmpeg if you have it (fast, best quality - on PATH or tempest-clips/ffmpeg.exe), otherwise
 * with the built-in encoder (no download, slower). The camera follows your camera path if you made one.
 */
public final class ClipExporter {
    private static final int MAX_PENDING = 6;

    private static volatile boolean active;
    private static int fps = 30, outW, outH;
    private static float step;                    // ticks per video frame
    private static float clock;                   // ticks still to run (fraction)
    private static boolean frameIsNew;
    private static float lastStep;
    private static int framesTotal, framesCaptured;
    private static final AtomicInteger IN_FLIGHT = new AtomicInteger();
    private static final AtomicInteger ENCODED = new AtomicInteger();
    private static BlockingQueue<int[]> queue;
    private static Thread worker;
    private static volatile String error;
    private static volatile boolean cancelled;
    /** Capturing is over (the encoder finishes what's queued, then stops) - doesn't depend on the end marker fitting. */
    private static volatile boolean ended;
    private static Path out;
    private static boolean finishing;
    private static String encoderName = "";

    private ClipExporter() { }

    public static boolean active() { return active; }
    public static boolean finishing() { return finishing; }
    public static float progress() { return framesTotal == 0 ? 0f : Math.min(1f, ENCODED.get() / (float) framesTotal); }
    public static String encoderName() { return encoderName; }

    // ---------------------------------------------------------------- start / stop
    /** Starts exporting the clip being watched, from the beginning. */
    public static String start(MinecraftClient c, int videoFps, int maxHeight) {
        Clip clip = ReplayPlayer.clip();
        if (clip == null || active) return "Nothing to export";
        fps = videoFps;
        step = 20f / fps;
        int fw = c.getFramebuffer().textureWidth, fh = c.getFramebuffer().textureHeight;
        float scale = Math.min(1f, maxHeight / (float) fh);
        outW = Math.max(2, Math.round(fw * scale) & ~1);
        outH = Math.max(2, Math.round(fh * scale) & ~1);
        framesTotal = Math.max(1, (int) Math.floor((clip.length() - 1) / step) + 1);
        framesCaptured = 0;
        ENCODED.set(0);
        IN_FLIGHT.set(0);
        error = null;
        cancelled = false;
        ended = false;
        finishing = false;
        clock = 0f;
        frameIsNew = true;
        try {
            Path dir = ReplayFile.dir().resolve("videos");
            Files.createDirectories(dir);
            String base = clip.file != null ? clip.file.getFileName().toString().replace(".tclip", "")
                    : new SimpleDateFormat("yyyy-MM-dd_HH.mm.ss").format(new Date());
            out = dir.resolve(base + ".mp4");
            for (int i = 2; Files.exists(out); i++) out = dir.resolve(base + " (" + i + ").mp4");
            Sink sink = openSink(out.toFile());
            queue = new ArrayBlockingQueue<>(MAX_PENDING + 2);
            worker = new Thread(() -> encodeLoop(sink), "Tempest clip export");
            worker.setDaemon(true);
            worker.start();
        } catch (Throwable t) {
            return "Couldn't start the video: " + t.getMessage();
        }
        ReplayPlayer.beginExport();
        active = true;
        return null;
    }

    /** Stops early and throws the half-made video away. */
    public static void cancel() {
        if (!active) return;
        cancelled = true;
        endCapture();
    }

    private static void endCapture() {
        active = false;
        finishing = true;
        ReplayPlayer.endExport();
        ended = true;
        if (queue != null) queue.offer(new int[0]);          // end marker (never blocks the game)
    }

    // ---------------------------------------------------------------- the game's clock (RenderTickCounter mixin)
    /** How many ticks to run this frame (and where between ticks to draw), while exporting. */
    public static int ticksThisFrame() {
        // the encoder stopped on an error (it already said so): stop exporting instead of waiting for it forever
        if (active && worker != null && !worker.isAlive()) { cancel(); return 0; }
        if (IN_FLIGHT.get() + (queue == null ? 0 : queue.size()) >= MAX_PENDING) {   // encoder is behind: wait
            frameIsNew = false;
            lastStep = 0f;
            return 0;
        }
        if (framesCaptured == 0 && frameIsNew) { lastStep = 0f; return 0; }          // first frame: right at the start
        lastStep = step;
        clock += step;
        int n = (int) Math.floor(clock);
        clock -= n;
        frameIsNew = true;
        return n;
    }

    public static float tickProgress() { return clock; }

    /** Game ticks this frame moved forward (0 while waiting for the encoder). */
    public static float frameDelta() { return lastStep; }

    // ---------------------------------------------------------------- grabbing frames (GameRenderer mixin)
    /** Called right after the world is drawn (before HUD / screens). */
    public static void afterWorld(MinecraftClient c) {
        if (!active || !frameIsNew) return;
        frameIsNew = false;
        Clip clip = ReplayPlayer.clip();
        if (clip == null) { cancel(); return; }
        if (framesCaptured >= framesTotal || ReplayPlayer.cursor() >= clip.length() - 1 && framesCaptured > 0) {
            endCapture();
            return;
        }
        framesCaptured++;
        IN_FLIGHT.incrementAndGet();
        int w = outW, h = outH;
        try {
            ScreenshotRecorder.takeScreenshot(c.getFramebuffer(), img -> {
                try {
                    int[] px = scale(img, w, h);
                    if (!cancelled && !queue.offer(px)) error = "the video encoder fell behind";
                } catch (Throwable t) {
                    error = String.valueOf(t.getMessage());
                } finally {
                    img.close();
                    IN_FLIGHT.decrementAndGet();
                }
            });
        } catch (Throwable t) {
            IN_FLIGHT.decrementAndGet();
            error = String.valueOf(t.getMessage());
            cancel();
        }
    }

    /** Copies the screen image down to the video size (box filter when shrinking). */
    private static int[] scale(NativeImage img, int w, int h) {
        int sw = img.getWidth(), sh = img.getHeight();
        int[] src = img.copyPixelsArgb();
        int[] dst = new int[w * h];
        if (sw == w && sh == h) { System.arraycopy(src, 0, dst, 0, Math.min(src.length, dst.length)); return dst; }
        float fx = sw / (float) w, fy = sh / (float) h;
        for (int y = 0; y < h; y++) {
            int y0 = (int) (y * fy), y1 = Math.max(y0 + 1, Math.min(sh, (int) ((y + 1) * fy)));
            for (int x = 0; x < w; x++) {
                int x0 = (int) (x * fx), x1 = Math.max(x0 + 1, Math.min(sw, (int) ((x + 1) * fx)));
                int r = 0, g = 0, b = 0, n = 0;
                for (int yy = y0; yy < y1; yy += 1) for (int xx = x0; xx < x1; xx += 1) {
                    int p = src[yy * sw + xx];
                    r += (p >> 16) & 255; g += (p >> 8) & 255; b += p & 255; n++;
                }
                dst[y * w + x] = 0xFF000000 | ((r / n) << 16) | ((g / n) << 8) | (b / n);
            }
        }
        return dst;
    }

    // ---------------------------------------------------------------- encoding thread
    private static void encodeLoop(Sink sink) {
        try {
            while (true) {
                int[] px = queue.poll(250, TimeUnit.MILLISECONDS);
                if (px == null) { if (ended || (cancelled && !active)) break; continue; }
                if (px.length == 0) break;                                  // end marker
                if (cancelled) continue;
                sink.frame(px, outW, outH);
                ENCODED.incrementAndGet();
            }
            // wait for any frames still being copied off the GPU
            for (int i = 0; i < 200 && IN_FLIGHT.get() > 0; i++) Thread.sleep(10);
            int[] px;
            while (!cancelled && (px = queue.poll()) != null) if (px.length > 0) { sink.frame(px, outW, outH); ENCODED.incrementAndGet(); }
            sink.finish();
        } catch (Throwable t) {
            error = String.valueOf(t.getMessage());
            try { sink.abort(); } catch (Throwable ignored) { }
        }
        finishing = false;
        Path f = out;
        if (cancelled || error != null) {
            try { Files.deleteIfExists(f); } catch (Exception ignored) { }
            if (!cancelled) dev.tempest.gui.TempestToast.showIcon("film_camera", "Video export failed", error, 0xFF5C6C, 5000);
        } else {
            dev.tempest.gui.TempestToast.showIcon("film_camera", "Video saved", f.getFileName().toString(), dev.tempest.gui.Draw.accent(), 5000);
            lastVideo = f;
        }
    }

    /** The last video made (for "Open folder"). */
    public static volatile Path lastVideo;

    // ---------------------------------------------------------------- encoders
    private interface Sink {
        void frame(int[] argb, int w, int h) throws IOException;
        void finish() throws IOException;
        default void abort() { }
    }

    private static Sink openSink(File file) throws IOException {
        String ff = findFfmpeg();
        if (ff != null) {
            encoderName = "ffmpeg";
            return new Ffmpeg(ff, file);
        }
        encoderName = "built-in";
        return new Builtin(file);
    }

    /** ffmpeg next to the clips, or on PATH. */
    private static String findFfmpeg() {
        List<String> tries = new ArrayList<>();
        tries.add(ReplayFile.dir().resolve("ffmpeg.exe").toString());
        tries.add(ReplayFile.dir().resolve("ffmpeg").toString());
        tries.add("ffmpeg");
        for (String t : tries) {
            if (!t.equals("ffmpeg") && !Files.isRegularFile(Path.of(t))) continue;
            try {
                Process p = new ProcessBuilder(t, "-version").redirectErrorStream(true).start();
                p.getInputStream().readAllBytes();
                if (p.waitFor(5, TimeUnit.SECONDS) && p.exitValue() == 0) return t;
            } catch (Exception ignored) { }
        }
        return null;
    }

    private static final class Ffmpeg implements Sink {
        private final Process proc;
        private final OutputStream in;
        private byte[] buf;

        Ffmpeg(String exe, File file) throws IOException {
            proc = new ProcessBuilder(exe, "-y", "-loglevel", "error",
                    "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", outW + "x" + outH, "-r", Integer.toString(fps), "-i", "-",
                    "-c:v", "libx264", "-preset", "medium", "-crf", "18", "-pix_fmt", "yuv420p", "-movflags", "+faststart",
                    file.getAbsolutePath()).redirectErrorStream(true).start();
            in = proc.getOutputStream();
            Thread drain = new Thread(() -> {
                try (InputStream o = proc.getInputStream()) { o.transferTo(OutputStream.nullOutputStream()); } catch (IOException ignored) { }
            }, "Tempest ffmpeg log");
            drain.setDaemon(true);
            drain.start();
        }

        @Override
        public void frame(int[] argb, int w, int h) throws IOException {
            if (buf == null || buf.length != w * h * 3) buf = new byte[w * h * 3];
            for (int i = 0, j = 0; i < w * h; i++) {
                int p = argb[i];
                buf[j++] = (byte) (p >> 16); buf[j++] = (byte) (p >> 8); buf[j++] = (byte) p;
            }
            in.write(buf);
        }

        @Override
        public void finish() throws IOException {
            in.close();
            try {
                if (!proc.waitFor(120, TimeUnit.SECONDS)) { proc.destroyForcibly(); throw new IOException("ffmpeg took too long"); }
                if (proc.exitValue() != 0) throw new IOException("ffmpeg failed (" + proc.exitValue() + ")");
            } catch (InterruptedException e) {
                throw new IOException(e);
            }
        }

        @Override public void abort() { proc.destroyForcibly(); }
    }

    /** Pure-Java H.264 (JCodec): works everywhere, no download, just slower. */
    private static final class Builtin implements Sink {
        private final SequenceEncoder enc;
        private Picture pic;

        Builtin(File file) throws IOException { enc = SequenceEncoder.createSequenceEncoder(file, fps); }

        @Override
        public void frame(int[] argb, int w, int h) throws IOException {
            if (pic == null) pic = Picture.create(w, h, ColorSpace.RGB);
            byte[] d = pic.getPlaneData(0);
            for (int i = 0, j = 0; i < w * h; i++) {
                int p = argb[i];
                d[j++] = (byte) (((p >> 16) & 255) - 128);
                d[j++] = (byte) (((p >> 8) & 255) - 128);
                d[j++] = (byte) ((p & 255) - 128);
            }
            enc.encodeNativeFrame(pic);
        }

        @Override public void finish() throws IOException { enc.finish(); }
    }
}
