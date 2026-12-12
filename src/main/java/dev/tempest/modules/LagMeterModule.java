package dev.tempest.modules;

import dev.tempest.gui.Draw;
import dev.tempest.module.BoolSetting;
import dev.tempest.module.Category;
import dev.tempest.module.HudModule;
import dev.tempest.util.TpsTracker;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.PlayerListEntry;

/**
 * Lag Meter: a small live graph of the server's TPS and your ping over the last 30 seconds, and a clear warning the
 * moment the server stops answering ("Server not responding 3.2s") - so you know whether it's you or the server.
 * (Ping & TPS shows the numbers; this shows how they've been moving.)
 */
public final class LagMeterModule extends HudModule {
    private final BoolSetting graph = add(new BoolSetting("graph", "Graph", true));
    private final BoolSetting pingLine = add(new BoolSetting("ping_line", "Ping In Graph", true));
    private final BoolSetting onlyBad = add(new BoolSetting("only_bad", "Only Show When Lagging", false));

    private static final int N = 60;                  // samples, one every half second
    private static final float[] TPS = new float[N], PING = new float[N];
    private static int head, count;
    private static long nextSample;
    private static Object lastNet;

    public LagMeterModule() {
        super("lag_meter", "Lag Meter", "A live graph of server TPS and your ping, with a warning when the server freezes.",
                Category.HUD, false, 6, 360);
        keyHint = "Green line: server TPS (top = 20). Blue line: your ping. The bar turns red when the server stops answering.";
    }

    @Override
    public void onTick(MinecraftClient c) {
        if (c.getNetworkHandler() != lastNet) {               // new server: start the graph over
            lastNet = c.getNetworkHandler();
            head = 0; count = 0;
        }
        long now = System.currentTimeMillis();
        if (now < nextSample || c.player == null) return;
        nextSample = now + 500;
        double t = TpsTracker.tps();
        TPS[head] = t < 0 ? -1 : (float) t;
        PING[head] = ping(c);
        head = (head + 1) % N;
        count = Math.min(N, count + 1);
    }

    private static float ping(MinecraftClient c) {
        if (c.isInSingleplayer()) return 0;
        int live = dev.tempest.util.PingTracker.ping();
        if (live > 0) return live;
        if (c.getNetworkHandler() == null || c.player == null) return -1;
        PlayerListEntry e = c.getNetworkHandler().getPlayerListEntry(c.player.getUuid());
        return e != null && e.getLatency() > 0 ? e.getLatency() : -1;
    }

    @Override
    protected void renderHud(DrawContext ctx, boolean preview) {
        MinecraftClient c = MinecraftClient.getInstance();
        TextRenderer tr = c.textRenderer;
        long silent = preview ? 0 : TpsTracker.sinceLastMs();
        boolean frozen = !preview && silent > 1600 && !c.isInSingleplayer();
        double tps = preview ? 19.6 : TpsTracker.tps();
        float p = preview ? 48 : ping(c);
        boolean bad = frozen || (tps >= 0 && tps < 17) || p > 250;
        if (onlyBad.get() && !bad && !preview) { w = 0; h = 0; return; }

        int gw = 104, gh = graph.get() ? 30 : 0;
        w = gw + 12;
        h = 18 + (gh > 0 ? gh + 6 : 0);
        box(ctx);

        // status line
        int status = frozen ? 0xFF5C6C : bad ? 0xFFC14D : 0x5CE08A;
        String head1 = frozen ? String.format("Server not responding %.1fs", silent / 1000f)
                : (tps < 0 ? "TPS ?" : String.format("TPS %.1f", tps)) + "   " + (p < 0 ? "Ping ?" : p == 0 ? "Local" : Math.round(p) + "ms");
        Draw.circle(ctx, x + 9, y + 9, 3, 0xFF000000 | status);
        Draw.text(ctx, tr, Draw.trim(tr, head1, gw - 8), x + 16, y + 5, frozen ? 0xFFFF8A95 : color.get(), true);
        if (gh <= 0) return;

        // graph
        int gx = x + 6, gy = y + 18;
        ctx.fill(gx, gy, gx + gw, gy + gh, 0x40000000);
        for (int k = 1; k < 4; k++) ctx.fill(gx, gy + gh * k / 4, gx + gw, gy + gh * k / 4 + 1, 0x14FFFFFF);
        int n = preview ? N : count;
        if (n < 2) { Draw.centered(ctx, tr, "measuring...", gx + gw / 2, gy + gh / 2 - 4, 0x80FFFFFF); return; }
        float maxPing = 150;
        for (int i = 0; i < n; i++) {
            float pp = preview ? previewPing(i) : PING[(head - n + i + N) % N];
            if (pp > maxPing) maxPing = pp;
        }
        maxPing = (float) Math.ceil(maxPing / 50f) * 50f;
        for (int i = 0; i < n; i++) {
            int idx = (head - n + i + N) % N;
            float t = preview ? previewTps(i) : TPS[idx];
            float pp = preview ? previewPing(i) : PING[idx];
            int px = gx + Math.round(i * (gw - 2) / (float) (N - 1)) + (N - n) * (gw - 2) / (N - 1);
            if (t >= 0) {
                int ty = gy + gh - 1 - Math.round(Math.min(20f, t) / 20f * (gh - 2));
                int tc = t >= 18 ? 0x5CE08A : t >= 15 ? 0xFFC14D : 0xFF5C6C;
                ctx.fill(px, ty, px + 2, gy + gh, Draw.withAlpha(tc, 0x30));       // soft area under the line
                ctx.fill(px, ty, px + 2, ty + 2, 0xFF000000 | tc);
            }
            if (pingLine.get() && pp > 0) {
                int py = gy + gh - 1 - Math.round(Math.min(1f, pp / maxPing) * (gh - 2));
                ctx.fill(px, py, px + 2, py + 1, 0xFF4DA8FF);
            }
        }
        Draw.text(ctx, tr, Math.round(maxPing) + "ms", gx + gw - Draw.textW(tr, Math.round(maxPing) + "ms") - 1, gy + 1, 0x704DA8FF, false);
    }

    private static float previewTps(int i) { return 19.5f + (float) Math.sin(i * 0.4) * 0.4f - (i > 38 && i < 44 ? 6f : 0f); }
    private static float previewPing(int i) { return 45 + (float) Math.sin(i * 0.25) * 12 + (i > 40 && i < 43 ? 90 : 0); }
}
