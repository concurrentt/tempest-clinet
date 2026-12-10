package dev.tempest.replay;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.util.math.MathHelper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * A cinematic camera path for a clip: camera points (a moment in the clip + where the camera is and where it looks).
 * With Path on, the camera glides smoothly through them (Catmull-Rom curve - no sharp corners) as the clip plays,
 * and holds still before the first point / after the last. Saved next to the clip (name.tclip.path.json).
 */
public final class CameraPath {
    public record Point(float tick, double x, double y, double z, float yaw, float pitch) { }

    public final List<Point> points = new ArrayList<>();

    /** Adds a point at this moment (replacing one that's within a few ticks). */
    public void add(float tick, double x, double y, double z, float yaw, float pitch) {
        points.removeIf(p -> Math.abs(p.tick() - tick) < 3f);
        // keep yaw continuous with the previous point so the camera turns the short way round
        Point before = null;
        for (Point p : points) if (p.tick() < tick && (before == null || p.tick() > before.tick())) before = p;
        if (before != null) yaw = before.yaw() + MathHelper.wrapDegrees(yaw - before.yaw());
        points.add(new Point(tick, x, y, z, yaw, pitch));
        points.sort(Comparator.comparingDouble(Point::tick));
        unwrap();
    }

    /** Removes the point nearest to {@code tick} (if one is within {@code range} ticks). */
    public boolean removeNear(float tick, float range) {
        Point best = null;
        for (Point p : points) if (Math.abs(p.tick() - tick) <= range && (best == null || Math.abs(p.tick() - tick) < Math.abs(best.tick() - tick))) best = p;
        if (best == null) return false;
        points.remove(best);
        unwrap();
        return true;
    }

    private void unwrap() {
        for (int i = 1; i < points.size(); i++) {
            Point a = points.get(i - 1), b = points.get(i);
            float y = a.yaw() + MathHelper.wrapDegrees(b.yaw() - a.yaw());
            if (y != b.yaw()) points.set(i, new Point(b.tick(), b.x(), b.y(), b.z(), y, b.pitch()));
        }
    }

    public boolean usable() { return points.size() >= 2; }

    /** Camera at a moment: {x, y, z, yaw, pitch}. */
    public double[] sample(float tick) {
        int n = points.size();
        if (n == 0) return null;
        if (n == 1 || tick <= points.get(0).tick()) return arr(points.get(0));
        if (tick >= points.get(n - 1).tick()) return arr(points.get(n - 1));
        int i = 0;
        while (i < n - 2 && points.get(i + 1).tick() <= tick) i++;
        Point p1 = points.get(i), p2 = points.get(i + 1);
        Point p0 = i > 0 ? points.get(i - 1) : p1, p3 = i + 2 < n ? points.get(i + 2) : p2;
        float span = Math.max(0.0001f, p2.tick() - p1.tick());
        double t = (tick - p1.tick()) / span;
        t = t * t * (3 - 2 * t) * 0.35 + t * 0.65;          // ease in/out a little at every point
        return new double[]{
                cr(p0.x(), p1.x(), p2.x(), p3.x(), t),
                cr(p0.y(), p1.y(), p2.y(), p3.y(), t),
                cr(p0.z(), p1.z(), p2.z(), p3.z(), t),
                cr(p0.yaw(), p1.yaw(), p2.yaw(), p3.yaw(), t),
                MathHelper.clamp(cr(p0.pitch(), p1.pitch(), p2.pitch(), p3.pitch(), t), -90, 90)};
    }

    private static double[] arr(Point p) { return new double[]{p.x(), p.y(), p.z(), p.yaw(), p.pitch()}; }

    /** Catmull-Rom between p1 and p2. */
    private static double cr(double p0, double p1, double p2, double p3, double t) {
        double t2 = t * t, t3 = t2 * t;
        return 0.5 * (2 * p1 + (-p0 + p2) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t2 + (-p0 + 3 * p1 - 3 * p2 + p3) * t3);
    }

    // ---------------------------------------------------------------- saving
    public static Path fileFor(Clip clip) {
        return clip.file == null ? null : clip.file.resolveSibling(clip.file.getFileName() + ".path.json");
    }

    public static CameraPath load(Clip clip) {
        CameraPath p = new CameraPath();
        Path f = fileFor(clip);
        if (f == null || !Files.exists(f)) return p;
        try {
            JsonArray a = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).getAsJsonArray();
            for (var e : a) {
                JsonObject o = e.getAsJsonObject();
                p.points.add(new Point(o.get("t").getAsFloat(), o.get("x").getAsDouble(), o.get("y").getAsDouble(),
                        o.get("z").getAsDouble(), o.get("yaw").getAsFloat(), o.get("pitch").getAsFloat()));
            }
            p.points.sort(Comparator.comparingDouble(Point::tick));
        } catch (Exception ignored) { }
        return p;
    }

    public void save(Clip clip) {
        Path f = fileFor(clip);
        if (f == null) return;
        try {
            if (points.isEmpty()) { Files.deleteIfExists(f); return; }
            JsonArray a = new JsonArray();
            for (Point p : points) {
                JsonObject o = new JsonObject();
                o.addProperty("t", p.tick()); o.addProperty("x", p.x()); o.addProperty("y", p.y()); o.addProperty("z", p.z());
                o.addProperty("yaw", p.yaw()); o.addProperty("pitch", p.pitch());
                a.add(o);
            }
            Files.writeString(f, a.toString(), StandardCharsets.UTF_8);
        } catch (Exception ignored) { }
    }
}
