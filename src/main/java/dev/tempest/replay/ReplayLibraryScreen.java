package dev.tempest.replay;

import dev.tempest.gui.Draw;
import dev.tempest.gui.Icons;
import dev.tempest.gui.MenuKit;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.minecraft.util.Util;

import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;

/**
 * Clips: every clip you saved (newest first) with where it happened, when and how long it is.
 * A clip plays back in the world it was recorded in, so Watch takes you there first if you're somewhere else:
 * it joins the server (or opens the singleplayer world) and starts the clip once you've loaded in.
 */
public class ReplayLibraryScreen extends Screen {
    private static final int ROW = 38, W = 420;
    private final Screen parent;
    private List<ReplayFile.Info> clips;
    private double scroll;
    private String status = "";
    private long statusAt;
    private java.nio.file.Path armedDelete;

    private java.nio.file.Path armedWatch;

    public ReplayLibraryScreen(Screen parent) {
        super(Text.literal("Clips"));
        this.parent = parent;
        this.clips = ReplayFile.list();
    }

    @Override protected void init() { clips = ReplayFile.list(); }

    private int x0() { return width / 2 - Math.min(W, width - 20) / 2; }
    private int w() { return Math.min(W, width - 20); }
    private int listTop() { return 58; }
    private int listH() { return height - listTop() - 34; }

    private void flash(String s) { status = s; statusAt = System.currentTimeMillis(); }

    @Override
    public void render(DrawContext ctx, int mx, int my, float delta) {
        TextRenderer tr = textRenderer;
        if (client != null && client.world == null) MenuKit.page(ctx, width, height);
        else ctx.fill(0, 0, width, height, 0x90000000);
        int x = x0(), w = w();
        String sub = clips.isEmpty() ? "Nothing saved yet" : clips.size() + " clip" + (clips.size() == 1 ? "" : "s");
        MenuKit.titleBar(ctx, tr, x, 14, "Clips", sub, Draw.hit(mx, my, x, 14, 24, 24), 1f);
        // open folder
        int fx = x + w - 92;
        MenuKit.flatButton(ctx, tr, "clips_folder", fx, 16, 92, 20, "box", "Open Folder", MenuKit.DARK, Draw.hit(mx, my, fx, 16, 92, 20), true, 1f);

        int lt = listTop(), lh = listH();
        if (!clips.isEmpty()) MenuKit.section(ctx, tr, x + 2, lt - 12, w - 2, "Your clips", 1f);
        if (clips.isEmpty()) {
            int cy = lt + 40;
            Draw.circle(ctx, width / 2, cy - 18, 20, 0x18FFFFFF);
            Icons.draw(ctx, "film_camera", width / 2 - 10, cy - 28, 20, 0x90FFFFFF);
            Draw.centered(ctx, tr, "No clips yet", width / 2, cy + 10, 0xFFE0E3EC);
            Draw.centered(ctx, tr, "In a world press M to clip the last 30-60 seconds (voice chat included)", width / 2, cy + 24, 0xFF8B90A0);
        }
        ctx.enableScissor(x - 4, lt - 2, x + w + 4, lt + lh);
        SimpleDateFormat df = new SimpleDateFormat("MMM d, HH:mm");
        for (int i = 0; i < clips.size(); i++) {
            int ry = lt + i * (ROW + 4) - (int) Math.round(scroll);
            if (ry + ROW < lt || ry > lt + lh) continue;
            ReplayFile.Info c = clips.get(i);
            boolean hv = Draw.hit(mx, my, x, ry, w, ROW) && my >= lt && my < lt + lh;
            MenuKit.card(ctx, "clip" + c.file(), x, ry, w, ROW, hv, false, 1f);
            MenuKit.iconTile(ctx, x + 8, ry + 6, 26, c.voice() ? "broadcast" : "film_camera", Draw.accent() & 0xFFFFFF, 1f);
            net.minecraft.text.Text title = Draw.bold(df.format(new Date(c.recordedAt())));
            Draw.text(ctx, tr, title, x + 40, ry + 8, 0xFFFFFFFF, false);
            MenuKit.pill(ctx, tr, x + 40 + Draw.textW(tr, title) + 6, ry + 6, fmt(c.seconds()), Draw.accent() & 0xFFFFFF, 1f);
            String line = c.whereLabel() + "  ·  " + dimName(c.dimension()) + (c.voice() ? "  ·  Voice chat" : "");
            Draw.text(ctx, tr, Draw.ellipsize(tr, line, w - 40 - 120), x + 40, ry + 21, 0xFF8B90A0, false);
            // [Watch] [trash]
            int wx = x + w - 96, by = ry + 10;
            boolean wh = hv && Draw.hit(mx, my, wx, by, 62, 18);
            MenuKit.flatButton(ctx, tr, "clip_watch" + i, wx, by, 62, 18, "play", "Watch", MenuKit.GREEN, wh, true, 1f);
            int tx = x + w - 26;
            boolean armed = c.file().equals(armedDelete);
            boolean th = hv && Draw.hit(mx, my, tx, by, 18, 18);
            MenuKit.iconButton(ctx, "clip_trash" + i, tx, by, 18, "trash", th, armed ? 0xFFFF5C6C : 0xFFC9CCD6, 1f);
        }
        MenuKit.listFades(ctx, x - 4, lt - 2, w + 8, lh + 2, scroll, Math.max(0, clips.size() * (ROW + 4) - lh));
        ctx.disableScissor();
        Draw.scrollbar(ctx, x + w + 6, lt + 2, lh - 4, Math.max(0, clips.size() * (ROW + 4) - lh), scroll);

        String hint = System.currentTimeMillis() - statusAt < 5000 && !status.isEmpty() ? status
                : "Watch opens a clip on its own - no joining anything.  Esc to go back.";
        Draw.centered(ctx, tr, hint, width / 2, height - 22, 0xFFB9BECC);
        super.render(ctx, mx, my, delta);
    }

    @Override public void renderBackground(DrawContext ctx, int mx, int my, float delta) { }

    private static String dimName(String d) {
        return switch (d) {
            case "minecraft:overworld" -> "Overworld";
            case "minecraft:the_nether" -> "Nether";
            case "minecraft:the_end" -> "The End";
            default -> d;
        };
    }

    private static String fmt(float sec) { int s = Math.round(sec); return (s / 60) + ":" + String.format("%02d", s % 60); }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        double mx = click.x(), my = click.y();
        int x = x0(), w = w();
        if (click.button() == 0 && Draw.hit(mx, my, x, 14, 24, 24)) { close(); return true; }
        if (Draw.hit(mx, my, x + w - 92, 16, 92, 20)) {
            try { Files.createDirectories(ReplayFile.dir()); } catch (Exception ignored) { }
            Util.getOperatingSystem().open(ReplayFile.dir());
            return true;
        }
        int lt = listTop(), lh = listH();
        if (my < lt || my >= lt + lh) return super.mouseClicked(click, doubled);
        for (int i = 0; i < clips.size(); i++) {
            int ry = lt + i * (ROW + 4) - (int) Math.round(scroll);
            if (!Draw.hit(mx, my, x, ry, w, ROW)) continue;
            ReplayFile.Info c = clips.get(i);
            int by = ry + 10;
            if (Draw.hit(mx, my, x + w - 26, by, 18, 18)) {
                if (c.file().equals(armedDelete)) {
                    try {
                        Files.deleteIfExists(c.file());
                        Files.deleteIfExists(c.file().resolveSibling(c.file().getFileName() + ".path.json"));   // its camera path
                    } catch (Exception ignored) { }
                    armedDelete = null;
                    clips = ReplayFile.list();
                    flash("Clip deleted");
                } else {
                    armedDelete = c.file();
                    flash("Click the bin again to delete that clip");
                }
                return true;
            }
            watch(c);
            return true;
        }
        return super.mouseClicked(click, doubled);
    }

    /**
     * Opens a clip on its own (its own little world with the blocks it saved - no joining anything). If you're in a
     * world right now: a clip from right here plays on the spot; anything else asks once, then leaves to watch it.
     */
    private void watch(ReplayFile.Info info) {
        MinecraftClient c = MinecraftClient.getInstance();
        Clip clip;
        try { clip = ReplayFile.load(info.file()); }
        catch (Exception e) { flash("Couldn't open that clip: " + e.getMessage()); return; }
        if (c.world != null && c.player != null && !ClipViewer.active()) {
            boolean here = clip.where.equals(ReplayRecorder.where(c))
                    && clip.dimension.equals(c.world.getRegistryKey().getValue().toString());
            if (here) {
                if (ReplayPlayer.start(c, clip)) c.setScreen(new ReplayScreen());
                return;
            }
            if (!info.file().equals(armedWatch)) {
                armedWatch = info.file();
                flash("Click Watch again to leave this world and watch it");
                return;
            }
        }
        armedWatch = null;
        ClipViewer.open(c, clip);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        double max = Math.max(0, clips.size() * (ROW + 4) - listH());
        scroll = Math.max(0, Math.min(max, scroll - vertical * 30));
        return true;
    }

    @Override
    public void close() { if (client != null) client.setScreen(parent); }
}
