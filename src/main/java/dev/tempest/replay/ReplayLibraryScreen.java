package dev.tempest.replay;

import dev.tempest.gui.Draw;
import dev.tempest.gui.Icons;
import dev.tempest.gui.MenuKit;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.multiplayer.ConnectScreen;
import net.minecraft.client.network.ServerAddress;
import net.minecraft.client.network.ServerInfo;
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

    /** A clip waiting for you to finish joining its world. */
    private static Clip pending;
    private static int pendingTicks;

    public ReplayLibraryScreen(Screen parent) {
        super(Text.literal("Clips"));
        this.parent = parent;
        this.clips = ReplayFile.list();
    }

    @Override protected void init() { clips = ReplayFile.list(); }

    private int x0() { return width / 2 - Math.min(W, width - 20) / 2; }
    private int w() { return Math.min(W, width - 20); }
    private int listTop() { return 52; }
    private int listH() { return height - listTop() - 34; }

    private void flash(String s) { status = s; statusAt = System.currentTimeMillis(); }

    @Override
    public void render(DrawContext ctx, int mx, int my, float delta) {
        TextRenderer tr = textRenderer;
        if (client != null && client.world == null) Draw.menuBackground(ctx, width, height);
        ctx.fill(0, 0, width, height, 0x90000000);
        int x = x0(), w = w();
        Draw.text(ctx, tr, Draw.bold("Clips"), x, 20, 0xFFFFFFFF, true);
        String sub = clips.isEmpty() ? "" : clips.size() + " clip" + (clips.size() == 1 ? "" : "s");
        Draw.text(ctx, tr, sub, x, 33, 0xFF9DA2B3, false);
        // open folder
        int fx = x + w - 92;
        boolean fh = Draw.hit(mx, my, fx, 18, 92, 18);
        Draw.panel(ctx, fx, 18, 92, 18, 6, fh ? 0xE02A2C38 : 0xC01A1B22, 0x30FFFFFF);
        Icons.draw(ctx, "box", fx + 6, 22, 10, 0xFFFFFFFF);
        Draw.text(ctx, tr, "Open Folder", fx + 20, 23, 0xFFFFFFFF, false);

        int lt = listTop(), lh = listH();
        if (clips.isEmpty()) {
            Draw.centered(ctx, tr, "No clips yet", width / 2, lt + 30, 0xFFD0D3DC);
            Draw.centered(ctx, tr, "In a world press M to clip the last 30-60 seconds (voice chat included)", width / 2, lt + 44, 0xFF8B90A0);
        }
        ctx.enableScissor(x - 2, lt, x + w + 2, lt + lh);
        SimpleDateFormat df = new SimpleDateFormat("MMM d, HH:mm");
        for (int i = 0; i < clips.size(); i++) {
            int ry = lt + i * (ROW + 4) - (int) Math.round(scroll);
            if (ry + ROW < lt || ry > lt + lh) continue;
            ReplayFile.Info c = clips.get(i);
            boolean hv = Draw.hit(mx, my, x, ry, w, ROW) && my >= lt && my < lt + lh;
            Draw.panel(ctx, x, ry, w, ROW, 8, hv ? 0xE0222430 : 0xC0181A22, hv ? Draw.withAlpha(Draw.accent(), 0x90) : 0x26FFFFFF);
            MenuKit.iconTile(ctx, x + 6, ry + 6, 26, "play", Draw.accent() & 0xFFFFFF, 1f);
            Draw.text(ctx, tr, Draw.bold(df.format(new Date(c.recordedAt()))), x + 40, ry + 8, 0xFFFFFFFF, false);
            String line = c.whereLabel() + "  ·  " + dimName(c.dimension()) + "  ·  " + fmt(c.seconds()) + (c.voice() ? "  ·  Voice chat" : "");
            Draw.text(ctx, tr, Draw.ellipsize(tr, line, w - 40 - 120), x + 40, ry + 21, 0xFF8B90A0, false);
            // [Watch] [trash]
            int wx = x + w - 96, by = ry + 10;
            boolean wh = hv && Draw.hit(mx, my, wx, by, 62, 18);
            Draw.panel(ctx, wx, by, 62, 18, 6, wh ? 0xFF3FAE6A : 0xC02E7D4E, 0x40FFFFFF);
            Draw.text(ctx, tr, "Watch", wx + 31 - Draw.textW(tr, "Watch") / 2, by + 5, 0xFFFFFFFF, false);
            int tx = x + w - 26;
            boolean armed = c.file().equals(armedDelete);
            boolean th = hv && Draw.hit(mx, my, tx, by, 18, 18);
            Icons.draw(ctx, "trash", tx + 2, by + 2, 14, armed ? 0xFFFF5C6C : th ? 0xFFFFFFFF : 0xFF8B90A0);
        }
        ctx.disableScissor();

        String hint = System.currentTimeMillis() - statusAt < 5000 && !status.isEmpty() ? status
                : "Clips play back where they were recorded - Watch takes you there.  Esc to go back.";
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
        if (Draw.hit(mx, my, x + w - 92, 18, 92, 18)) {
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
                    try { Files.deleteIfExists(c.file()); } catch (Exception ignored) { }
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

    /** Plays it here if you're already in its world; otherwise goes there first. */
    private void watch(ReplayFile.Info info) {
        MinecraftClient c = MinecraftClient.getInstance();
        Clip clip;
        try { clip = ReplayFile.load(info.file()); }
        catch (Exception e) { flash("Couldn't open that clip: " + e.getMessage()); return; }
        if (c.world != null && c.player != null) {
            boolean here = clip.where.equals(ReplayRecorder.where(c));
            if (!here) { flash("That clip is from " + clip.whereLabel() + " - leave this world and press Watch from the main menu"); return; }
            if (ReplayPlayer.start(c, clip)) c.setScreen(new ReplayScreen());
            return;
        }
        // not in a world: go to where it was recorded, then play it once you've loaded in
        pending = clip;
        pendingTicks = 0;
        if (clip.where.startsWith("sp:")) {
            String folder = clip.where.substring(3);
            c.createIntegratedServerLoader().start(folder, () -> { pending = null; c.setScreen(this); });
        } else {
            ServerInfo si = new ServerInfo(clip.where, clip.where, ServerInfo.ServerType.OTHER);
            ConnectScreen.connect(this, c, ServerAddress.parse(clip.where), si, false, null);
        }
    }

    /** From the client tick: starts a clip that was waiting for you to join its world. */
    public static void tickPending(MinecraftClient c) {
        if (pending == null) return;
        if (c.world == null || c.player == null) { pendingTicks = 0; return; }
        if (c.currentScreen != null && !(c.currentScreen instanceof net.minecraft.client.gui.screen.ChatScreen)) return;
        if (++pendingTicks < 40) return;                       // let the chunks around you load first
        Clip clip = pending;
        pending = null;
        if (ReplayPlayer.start(c, clip)) c.setScreen(new ReplayScreen());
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
