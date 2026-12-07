package dev.tempest.replay;

import dev.tempest.gui.Draw;
import dev.tempest.gui.Icons;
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
    private int timeW() { return Draw.textW(textRenderer, "0:00 / 0:00") + 8; }
    private int tlX() { return speedX() + 40; }
    private int tlW() { return exitX() - 10 - timeW() - tlX(); }

    @Override
    public void render(DrawContext ctx, int mx, int my, float delta) {
        TextRenderer tr = textRenderer;
        Clip clip = ReplayPlayer.clip();
        if (clip == null) { close(); return; }
        String hint = "WASD fly  ·  Space / Shift up, down  ·  Right-drag to look  ·  Scroll: fly speed  ·  P pause  ·  ← → skip 5s  ·  Esc exit"
                + (clip.hasVoice() && ReplayPlayer.speed() != 1f ? "  ·  Voices play at 1x" : "");
        Draw.text(ctx, tr, hint, width / 2 - Draw.textW(tr, hint) / 2, 8, 0xB0FFFFFF, true);

        // ---- bottom bar
        int bx = barX(), by = barY(), bw = barW(), cy = by + BAR_H / 2;
        Draw.panel(ctx, bx, by, bw, BAR_H, 8, 0xD8141219, 0x30FFFFFF);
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
        String time = fmt(ReplayPlayer.cursor() / 20f) + " / " + fmt(clip.seconds());
        Draw.text(ctx, tr, time, tx + tw + 8, cy - 4, 0xFFE6E8EE, false);
        // exit
        int ex = exitX();
        boolean eh = Draw.hit(mx, my, ex, cy - 9, 44, 18);
        Draw.panel(ctx, ex, cy - 9, 44, 18, 6, eh ? 0xFFB84452 : 0xC0582630, 0x40FFFFFF);
        Draw.text(ctx, tr, "Exit", ex + 22 - Draw.textW(tr, "Exit") / 2, cy - 4, 0xFFFFFFFF, false);

        // ---- players (click to teleport the camera to them)
        List<Clip.Snap> ps = ReplayPlayer.players();
        int lx = 10, ly = 26, lh = 16 + Math.max(1, ps.size()) * ROW + 4;
        Draw.panel(ctx, lx, ly, LIST_W, lh, 8, 0xD0141219, 0x30FFFFFF);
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
        int cy = barY() + BAR_H / 2;
        if (click.button() == 1) { lookDrag = true; return true; }
        if (Draw.hit(mx, my, barX(), barY(), barW(), BAR_H)) {
            if (Draw.hit(mx, my, backX(), cy - 9, 28, 18)) ReplayPlayer.skip(-5);
            else if (Draw.hit(mx, my, playX(), cy - 11, 24, 22)) ReplayPlayer.togglePause();
            else if (Draw.hit(mx, my, fwdX(), cy - 9, 28, 18)) ReplayPlayer.skip(5);
            else if (Draw.hit(mx, my, speedX(), cy - 9, 32, 18)) ReplayPlayer.cycleSpeed();
            else if (Draw.hit(mx, my, exitX(), cy - 9, 44, 18)) close();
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

    private void seekTo(double mx) {
        Clip clip = ReplayPlayer.clip();
        if (clip == null) return;
        float f = (float) Math.max(0, Math.min(1, (mx - tlX()) / (double) Math.max(40, tlW())));
        ReplayPlayer.seek(f * (clip.length() - 1));
    }

    @Override
    public boolean mouseDragged(Click click, double dx, double dy) {
        if (seekDrag) { seekTo(click.x()); return true; }
        if (lookDrag) { ReplayPlayer.look(dx * 0.35, dy * 0.35); return true; }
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
        switch (input.key()) {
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
