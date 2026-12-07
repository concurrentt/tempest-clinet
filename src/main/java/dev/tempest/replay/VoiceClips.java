package dev.tempest.replay;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import java.io.ByteArrayOutputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.ToDoubleFunction;

/**
 * Voices in clips. With Simple Voice Chat installed, TempestVoicePlugin hands every voice packet you hear (and your
 * own mic, if you want) to {@link #offer}; each tick the recorder moves them into the frame, one chunk per speaker.
 * Kept small: 16 kHz, 8-bit mu-law (about 16 KB a second per person talking, nothing when nobody talks).
 * Playing a clip mixes the voices of each frame and plays them, quieter the further the camera is from the speaker.
 * This class never touches Simple Voice Chat itself, so it's safe when that mod isn't installed.
 */
public final class VoiceClips {
    /** Speaker id used for your own voice. */
    public static final UUID ME = new UUID(0L, 0L);
    public static final int RATE = 16000;

    /** True once Simple Voice Chat has loaded our plugin. */
    public static volatile boolean svcPresent;
    public static volatile boolean recordVoices = true, recordMine = true;

    private record Pending(UUID who, float range, byte[] ulaw) { }
    private static final ConcurrentLinkedQueue<Pending> IN = new ConcurrentLinkedQueue<>();
    private static final AtomicInteger QUEUED = new AtomicInteger();

    private static SourceDataLine line;

    private VoiceClips() { }

    // ---------------------------------------------------------------- recording
    /** Called from Simple Voice Chat's threads. {@code pcm} is 48 kHz mono 16-bit; {@code range} 0 = no falloff. */
    public static void offer(UUID who, float range, short[] pcm) {
        if (who == null || pcm == null || pcm.length < 3) return;
        if (!recordVoices || (who.equals(ME) && !recordMine)) return;
        if (QUEUED.get() > 1500) return;                       // nobody is draining (not in a world): don't pile up
        int n = pcm.length / 3;
        byte[] out = new byte[n];
        for (int i = 0; i < n; i++) out[i] = encode((pcm[3 * i] + pcm[3 * i + 1] + pcm[3 * i + 2]) / 3);
        IN.add(new Pending(who, range, out));
        QUEUED.incrementAndGet();
    }

    /** Moves everything heard since last tick into {@code f} (one chunk per speaker); null just throws it away. */
    static void drainInto(Clip.Frame f) {
        Map<UUID, ByteArrayOutputStream> by = null;
        Map<UUID, Float> ranges = null;
        Pending p;
        while ((p = IN.poll()) != null) {
            QUEUED.decrementAndGet();
            if (f == null) continue;
            if (by == null) { by = new LinkedHashMap<>(); ranges = new LinkedHashMap<>(); }
            by.computeIfAbsent(p.who(), k -> new ByteArrayOutputStream(1024)).writeBytes(p.ulaw());
            ranges.put(p.who(), p.range());
        }
        if (by != null) for (var e : by.entrySet()) f.voice.add(new Clip.Voice(e.getKey(), ranges.get(e.getKey()), e.getValue().toByteArray()));
    }

    // ---------------------------------------------------------------- playing
    static void open() {
        close();
        try {
            AudioFormat fmt = new AudioFormat(RATE, 16, 1, true, false);
            line = AudioSystem.getSourceDataLine(fmt);
            line.open(fmt, RATE);                              // half a second of room
            line.start();
        } catch (Throwable t) {
            line = null;
        }
    }

    static void close() {
        if (line == null) return;
        try { line.stop(); line.flush(); line.close(); } catch (Throwable ignored) { }
        line = null;
    }

    /** Drops what's queued (after a skip or pause) so the voices don't lag behind. */
    static void flush() {
        if (line != null) try { line.flush(); } catch (Throwable ignored) { }
    }

    /** Mixes and plays one frame's voices; {@code volume} gives 0..1 for each. */
    static void play(List<Clip.Voice> voices, ToDoubleFunction<Clip.Voice> volume, float master) {
        if (line == null || voices.isEmpty() || master <= 0f) return;
        int len = 0;
        for (Clip.Voice v : voices) len = Math.max(len, v.ulaw().length);
        if (len == 0) return;
        float[] mix = new float[len];
        for (Clip.Voice v : voices) {
            float g = (float) volume.applyAsDouble(v) * master;
            if (g <= 0f) continue;
            byte[] u = v.ulaw();
            for (int i = 0; i < u.length; i++) mix[i] += decode(u[i]) * g;
        }
        byte[] out = new byte[len * 2];
        for (int i = 0; i < len; i++) {
            int s = Math.max(-32768, Math.min(32767, Math.round(mix[i])));
            out[2 * i] = (byte) s;
            out[2 * i + 1] = (byte) (s >> 8);
        }
        try {
            int room = line.available() & ~1;
            if (room > 0) line.write(out, 0, Math.min(room, out.length));
        } catch (Throwable ignored) { }
    }

    // ---------------------------------------------------------------- mu-law (G.711)
    static byte encode(int pcm) {
        int sign = pcm < 0 ? 0x80 : 0;
        if (sign != 0) pcm = -pcm;
        if (pcm > 32635) pcm = 32635;
        pcm += 0x84;
        int exponent = 7;
        for (int mask = 0x4000; (pcm & mask) == 0 && exponent > 0; mask >>= 1) exponent--;
        int mantissa = (pcm >> (exponent + 3)) & 0x0F;
        return (byte) ~(sign | (exponent << 4) | mantissa);
    }

    static short decode(byte b) {
        int u = ~b & 0xFF;
        int sign = u & 0x80, exponent = (u >> 4) & 7, mantissa = u & 0x0F;
        int s = (((mantissa << 3) + 0x84) << exponent) - 0x84;
        return (short) (sign != 0 ? -s : s);
    }
}
