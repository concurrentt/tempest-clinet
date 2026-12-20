package dev.tempest.replay;

import dev.tempest.gui.Draw;
import dev.tempest.gui.Icons;
import dev.tempest.gui.MenuKit;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.input.KeyInput;
import net.minecraft.text.Text;

import java.util.List;

/**
 * The clip controls, over the world: a bar along the bottom (skip back 5 s, play / pause, skip forward 5 s, speed,
 * timeline, exit) and a list of players on the left - click one to teleport the camera to them (green dot = talking).
 * Fly with WASD + Space / Shift (Ctrl = faster), hold right-click (or drag on empty space) to look around.
 */
public class ReplayScreen extends Screen {
    private static final int BAR_H = 30, ROW = 14, LIST_W = 120;
    private boolean lookDrag, seekDrag;
    private String flash;
    private long flashAt;

    public ReplayScreen() { super(Text.literal("Tempest Clips")); }

    @Override public boolean shouldPause() { return false; }
    @Override public void renderBackground(DrawContext ctx, int mx, int my, float delta) { }

    private int barX() { return 10; }
    private int barY() { return height - BAR_H - 10; }
    private int barW() { return width - 20; }
    // pieces of the bar, left to right
    private int backX() { return barX() + 8; }
    private int playX() { return backX() + 34; }
    private int fwdX() { return playX() + 30; }
    private int speedX() { return fwdX() + 38; }
    private int exitX() { return barX() + barW() - 8 - 44; }
    private int videoX() { return exitX() - 6 - 50; }
    private int pathX() { return videoX() - 6 - 42; }
    private int timeW() { return Draw.textW(textRenderer, "0:00 / 0:00") + 8; }
    private int tlX() { return speedX() + 40; }
    private int tlW() { return pathX() - 10 - timeW() - tlX(); }

    private void flash(String msg) { flash = msg; flashAt = System.currentTimeMillis(); }

    @Override
    public void render(DrawContext ctx, int mx, int my, float delta) {
        TextRenderer tr = textRenderer;
        Clip clip = ReplayPlayer.clip();
        if (clip == null) { close(); return; }
        if (ClipExporter.active() || ClipExporter.finishing()) { renderExport(ctx, tr, mx, my); return; }
        String hint = ReplayPlayer.pathOn()
                ? "Camera is on the path  ·  P pause  ·  ← → skip 5s  ·  Path button to fly freely again  ·  Esc exit"
                : "WASD fly  ·  Right-drag look  ·  Scroll: fly speed  ·  P pause  ·  ← → skip  ·  C camera point  ·  Del remove point  ·  Esc exit";
        if (clip.hasVoice() && ReplayPlayer.speed() != 1f) hint += "  ·  Voices play at 1x";
        Draw.text(ctx, tr, hint, width / 2 - Draw.textW(tr, hint) / 2, 8, 0xB0FFFFFF, true);
        if (flash != null && System.currentTimeMillis() - flashAt < 2500) {
            Draw.text(ctx, tr, flash, width / 2 - Draw.textW(tr, flash) / 2, 22, 0xFFFFD34D, true);
        }

        // ---- bottom bar
        int bx = barX(), by = barY(), bw = barW(), cy = by + BAR_H / 2;
        Draw.shadow(ctx, bx, by, bw, BAR_H, 10, 6);
        Draw.glass(ctx, bx, by, bw, BAR_H, 10, 0xE0121319, 0x34FFFFFF);
        button(ctx, tr, backX(), cy, 28, "-5s", mx, my);
        // play / pause
        int px = playX();
        boolean ph = Draw.hit(mx, my, px, cy - 11, 24, 22);
        Draw.circle(ctx, px + 12, cy, 11, ph ? Draw.accent() | 0xFF000000 : Draw.withAlpha(Draw.accent(), 0xC0));
        if (ReplayPlayer.playing()) {
            ctx.fill(px + 8, cy - 5, px + 11, cy + 5, 0xFFFFFFFF);
            ctx.fill(px + 13, cy - 5, px + 16, cy + 5, 0xFFFFFFFF);
        } else {
            Icons.draw(ctx, "play", px + 7, cy - 5, 10, 0xFFFFFFFF);
        }
        button(ctx, tr, fwdX(), cy, 28, "+5s", mx, my);
        String sp = fmtSpeed(ReplayPlayer.speed());
        button(ctx, tr, speedX(), cy, 32, sp, mx, my);

        // timeline
        int tx = tlX(), tw = Math.max(40, tlW());
        float frac = clip.length() <= 1 ? 0f : ReplayPlayer.cursor() / (clip.length() - 1);
        boolean th = Draw.hit(mx, my, tx - 4, cy - 8, tw + 8, 16) || seekDrag;
        Draw.roundRect(ctx, tx, cy - 2, tw, 4, 2, 0xFF2E2848);
        int fw = Math.round(tw * frac);
        if (fw > 0) Draw.roundRect(ctx, tx, cy - 2, Math.max(4, fw), 4, 2, Draw.accent() | 0xFF000000);
        if (th) Draw.circle(ctx, tx + fw, cy, 7, Draw.withAlpha(Draw.accent(), 0x50));
        Draw.circle(ctx, tx + fw, cy, 5, 0xFFFFFFFF);
        // where the totem pops happened, as little gold ticks on the timeline
        for (int i = 0; i < clip.length(); i += 1) {
            if (clip.frames.get(i).pops.isEmpty()) continue;
            int mxk = tx + Math.round(tw * (i / (float) Math.max(1, clip.length() - 1)));
            ctx.fill(mxk, cy - 6, mxk + 1, cy - 3, 0xFFFFD34D);
        }
        // camera points, as little diamonds above the line (right-click one to take it out)
        for (CameraPath.Point pt : ReplayPlayer.path().points) {
            int px2 = tx + Math.round(tw * (pt.tick() / Math.max(1f, clip.length() - 1)));
            int col = ReplayPlayer.pathOn() ? 0xFF7DD3FC : 0xFFB9BECC;
            ctx.fill(px2 - 1, cy - 11, px2 + 2, cy - 8, col);
            ctx.fill(px2, cy - 12, px2 + 1, cy - 7, col);
            ctx.fill(px2 - 2, cy - 10, px2 + 3, cy - 9, col);
        }
        String time = fmt(ReplayPlayer.cursor() / 20f) + " / " + fmt(clip.seconds());
        Draw.text(ctx, tr, time, tx + tw + 8, cy - 4, 0xFFE6E8EE, false);
        // camera path on / off
        int pbx = pathX();
        boolean pOn = ReplayPlayer.pathOn();
        boolean pHv = Draw.hit(mx, my, pbx, cy - 9, 42, 18);
        if (pOn) Draw.roundRect(ctx, pbx - 1, cy - 10, 44, 20, 7, Draw.withAlpha(0x7DD3FC, 0x40));
        MenuKit.flatButton(ctx, tr, "rp_path", pbx, cy - 9, 42, 18, null, "Path", pOn ? MenuKit.DARK : MenuKit.OUTLINE, pHv, ReplayPlayer.path().usable() || pOn, 1f);
        // make a video
        int vx = videoX();
        boolean vHv = Draw.hit(mx, my, vx, cy - 9, 50, 18);
        MenuKit.flatButton(ctx, tr, "rp_video", vx, cy - 9, 50, 18, null, "Video", MenuKit.GREEN, vHv, true, 1f);
        // exit
        int ex = exitX();
        boolean eh = Draw.hit(mx, my, ex, cy - 9, 44, 18);
        float ep = Draw.hoverProgress("rp_exit", eh);
        Draw.panel(ctx, ex, cy - 9, 44, 18, 6, Draw.lerpColor(0xC0582630, 0xFFB84452, ep), Draw.lerpColor(0x40FFFFFF, 0xA0FF8A95, ep));
        Draw.text(ctx, tr, "Exit", ex + 22 - Draw.textW(tr, "Exit") / 2, cy - 4, 0xFFFFFFFF, false);

        // ---- players (click to teleport the camera to them)
        List<Clip.Snap> ps = ReplayPlayer.players();
        int lx = 10, ly = 26, lh = 16 + Math.max(1, ps.size()) * ROW + 4;
        Draw.shadow(ctx, lx, ly, LIST_W, lh, 8, 5);
        Draw.glass(ctx, lx, ly, LIST_W, lh, 8, 0xD8121319, 0x34FFFFFF);
        Draw.text(ctx, tr, Draw.bold("Teleport to"), lx + 7, ly + 5, 0xFFFFFFFF, false);
        if (ps.isEmpty()) Draw.text(ctx, tr, "No players", lx + 7, ly + 18, 0x80FFFFFF, false);
        for (int i = 0; i < ps.size(); i++) {
            int ry = ly + 16 + i * ROW;
            boolean hv = Draw.hit(mx, my, lx + 3, ry, LIST_W - 6, ROW);
            if (hv) Draw.roundRect(ctx, lx + 3, ry, LIST_W - 6, ROW, 4, Draw.withAlpha(Draw.accent(), 0x60));
            Clip.Snap s = ps.get(i);
            String n = Draw.ellipsize(tr, s.name == null ? "Player" : s.name, LIST_W - 26);
            boolean talk = ReplayPlayer.talking(s);
            if (talk) Draw.circle(ctx, lx + 9, ry + 7, 3, 0xFF4ADE80);              // talking (voice chat)
            Draw.text(ctx, tr, n, lx + (talk ? 15 : 8), ry + 3, s.id == clip.selfId ? 0xFFFFD34D : 0xFFE6E8EE, false);
            if (s.hurt > 0) Draw.circle(ctx, lx + LIST_W - 12, ry + 7, 2, 0xFFFF5C6C);
        }
        super.render(ctx, mx, my, delta);
    }

    /** While a video is being made: just the progress (the world behind is what's being recorded). */
    private void renderExport(DrawContext ctx, TextRenderer tr, int mx, int my) {
        int w = 260, h = 58, x = width / 2 - w / 2, y = height - h - 14;
        Draw.panel(ctx, x, y, w, h, 10, 0xE0141219, 0x40FFFFFF);
        float p = ClipExporter.progress();
        String title = ClipExporter.finishing() && !ClipExporter.active() ? "Finishing the video..." : "Making video  " + Math.round(p * 100) + "%";
        Draw.text(ctx, tr, Draw.bold(title), x + 12, y + 9, 0xFFFFFFFF, false);
        Draw.roundRect(ctx, x + 12, y + 25, w - 24, 5, 2, 0xFF2E2848);
        int fw = Math.round((w - 24) * p);
        if (fw > 0) Draw.roundRect(ctx, x + 12, y + 25, Math.max(5, fw), 5, 2, Draw.accent() | 0xFF000000);
        String sub = "Encoder: " + ClipExporter.encoderName() + "   ·   Esc to cancel";
        Draw.text(ctx, tr, sub, x + 12, y + 38, 0xFFB9BECC, false);
    }

    private void button(DrawContext ctx, TextRenderer tr, int x, int cy, int w, String label, int mx, int my) {
        boolean hv = Draw.hit(mx, my, x, cy - 9, w, 18);
        Draw.panel(ctx, x, cy - 9, w, 18, 6, hv ? 0xE02A2C38 : 0xC01A1B22, 0x30FFFFFF);
        Draw.text(ctx, tr, label, x + w / 2 - Draw.textW(tr, label) / 2, cy - 4, 0xFFFFFFFF, false);
    }

    private static String fmt(float sec) { int s = (int) sec; return (s / 60) + ":" + String.format("%02d", s % 60); }
    private static String fmtSpeed(float s) { return (s == (int) s ? Integer.toString((int) s) : Float.toString(s)) + "x"; }

    // ---------------------------------------------------------------- input
    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        double mx = click.x(), my = click.y();
        Clip clip = ReplayPlayer.clip();
        if (clip == null) return true;
        if (ClipExporter.active() || ClipExporter.finishing()) return true;
        int cy = barY() + BAR_H / 2;
        if (click.button() == 1) {
            // right-click a camera point's diamond: take it out
            int tx = tlX(), tw = Math.max(40, tlW());
            if (Draw.hit(mx, my, tx - 4, cy - 14, tw + 8, 10)) {
                float tick = (float) ((mx - tx) / tw * Math.max(1, clip.length() - 1));
                if (ReplayPlayer.removeCameraPointAt(tick, 4f / tw * clip.length() + 2f)) flash("Camera point removed");
                return true;
            }
            lookDrag = true;
            return true;
        }
        if (Draw.hit(mx, my, barX(), barY(), barW(), BAR_H)) {
            if (Draw.hit(mx, my, backX(), cy - 9, 28, 18)) ReplayPlayer.skip(-5);
            else if (Draw.hit(mx, my, playX(), cy - 11, 24, 22)) ReplayPlayer.togglePause();
            else if (Draw.hit(mx, my, fwdX(), cy - 9, 28, 18)) ReplayPlayer.skip(5);
            else if (Draw.hit(mx, my, speedX(), cy - 9, 32, 18)) ReplayPlayer.cycleSpeed();
            else if (Draw.hit(mx, my, exitX(), cy - 9, 44, 18)) close();
            else if (Draw.hit(mx, my, pathX(), cy - 9, 42, 18)) {
                if (!ReplayPlayer.togglePath()) flash("Add at least 2 camera points first (press C at different moments)");
            }
            else if (Draw.hit(mx, my, videoX(), cy - 9, 50, 18)) startVideo();
            else if (Draw.hit(mx, my, tlX() - 4, cy - 8, Math.max(40, tlW()) + 8, 16)) { seekDrag = true; seekTo(mx); }
            return true;
        }
        List<Clip.Snap> ps = ReplayPlayer.players();
        int lh = 16 + Math.max(1, ps.size()) * ROW + 4;
        if (Draw.hit(mx, my, 10, 26, LIST_W, lh)) {
            int i = (int) Math.floor((my - 26 - 16) / ROW);
            if (i >= 0 && i < ps.size()) ReplayPlayer.teleportTo(ps.get(i).id);
            return true;
        }
        lookDrag = true;      // dragging on empty space looks around
        return true;
    }

    private void startVideo() {
        if (client == null) return;
        String err = ClipExporter.start(client, dev.tempest.modules.ReplayModModule.videoFps(), dev.tempest.modules.ReplayModModule.videoHeight());
        if (err != null) flash(err);
    }

    private void seekTo(double mx) {
        Clip clip = ReplayPlayer.clip();
        if (clip == null) return;
        float f = (float) Math.max(0, Math.min(1, (mx - tlX()) / (double) Math.max(40, tlW())));
        ReplayPlayer.seek(f * (clip.length() - 1));
    }

    @Override
    public boolean mouseDragged(Click click, double dx, double dy) {
        if (ClipExporter.active()) return true;
        if (seekDrag) { seekTo(click.x()); return true; }
        if (lookDrag) { ReplayPlayer.look(-dx * 0.35, -dy * 0.35); return true; }   // drag the view like grabbing it
        return super.mouseDragged(click, dx, dy);
    }

    @Override
    public boolean mouseReleased(Click click) {
        lookDrag = false;
        seekDrag = false;
        return super.mouseReleased(click);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        ReplayPlayer.changeFlySpeed(vertical);
        return true;
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        if (ClipExporter.active() || ClipExporter.finishing()) {
            if (input.key() == 256 && ClipExporter.active()) { ClipExporter.cancel(); flash("Video cancelled"); }
            return true;
        }
        switch (input.key()) {
            case 67 -> {                                                         // C: camera point
                if (ReplayPlayer.pathOn()) { flash("Turn Path off to place the camera, then press C"); return true; }
                ReplayPlayer.addCameraPoint();
                int n = ReplayPlayer.path().points.size();
                flash("Camera point " + n + (n < 2 ? " - add one more at another moment, then press Path" : " added"));
                return true;
            }
            case 261, 259 -> {                                                   // Delete / Backspace
                flash(ReplayPlayer.removeCameraPoint() ? "Camera point removed" : "No camera point near here");
                return true;
            }
            case 80, 75 -> { ReplayPlayer.togglePause(); return true; }          // P, K
            case 263 -> { ReplayPlayer.skip(-5); return true; }                  // left arrow
            case 262 -> { ReplayPlayer.skip(5); return true; }                   // right arrow
            case 265 -> { ReplayPlayer.faster(1); return true; }                 // up arrow
            case 264 -> { ReplayPlayer.faster(-1); return true; }                // down arrow
            case 87, 65, 83, 68, 32, 340, 341 -> { return true; }                // W A S D Space Shift Ctrl: flying
            default -> { return super.keyPressed(input); }
        }
    }

    @Override
    public void close() {
        if (client != null) {
            ReplayPlayer.stop(client);
            client.setScreen(null);
        }
    }

    @Override
    public void removed() {
        // something else replaced this screen (e.g. you died): stop the replay so the camera comes back
        if (client != null && ReplayPlayer.active()) ReplayPlayer.stop(client);
    }
}
