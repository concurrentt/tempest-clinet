package dev.tempest.gui;

import dev.tempest.util.ServerIcons;
import dev.tempest.util.ServerPinger;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ServerAddress;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.util.List;

/**
 * A live preview of the server you're typing: its icon, address, message of the day, players and ping, like a row
 * in the server list. It waits until you stop typing for a moment before pinging, so it doesn't ping every letter.
 * Used on Direct Connection and on Tempest's multiplayer address bar.
 */
public final class ServerPreview {
    public static final int H = 44;
    private static final long SETTLE_MS = 450;
    private String typed = "";
    private long typedAt;
    private String shown;            // the address we pinged (what you typed, once you paused)

    /** Draws the card for {@code address} at (x, y, w). Nothing when the box is empty. */
    public void draw(DrawContext ctx, TextRenderer tr, String address, int x, int y, int w, float a) {
        String addr = address == null ? "" : address.trim();
        long now = System.currentTimeMillis();
        if (!addr.equals(typed)) { typed = addr; typedAt = now; }
        if (addr.isEmpty()) { shown = null; return; }
        boolean valid = ServerAddress.isValid(addr);
        if (valid && now - typedAt >= SETTLE_MS && !addr.equals(shown)) shown = addr;
        if (shown != null && shown.equals(addr)) ServerPinger.ping(shown, 15_000);
        ServerPinger.Result r = shown != null && shown.equals(addr) ? ServerPinger.get(shown) : null;

        Draw.shadow(ctx, x, y, w, H, 8, 6);
        Draw.panel(ctx, x, y, w, H, 8, MenuKit.fa(0xE6141219, a), MenuKit.fa(0x30FFFFFF, a));
        // icon
        Identifier icon = r != null && r.favicon != null ? ServerIcons.get("preview:" + addr, r.favicon) : null;
        if (icon != null) MenuKit.serverIcon(ctx, icon, x + 6, y + 6, 32, a);
        else MenuKit.iconTile(ctx, x + 6, y + 6, 32, "globe", 0x8B90A0, a);

        // right: ping and players
        int right = x + w - 8;
        int pc = pingColor(r, valid);
        String ping = !valid ? "" : r == null || (!r.done && r.pingMs < 0) ? dots() : (r.failed || r.pingMs < 0) ? "offline" : r.pingMs + " ms";
        int pw = ping.isEmpty() ? 0 : Draw.textW(tr, ping);
        if (pw > 0) {
            Draw.text(ctx, tr, ping, right - pw, y + 7, MenuKit.fa(pc, a), false);
            Icons.draw(ctx, "signal", right - pw - 13, y + 6, 10, MenuKit.fa(pc, a));
        }
        String pl = r != null && r.online >= 0 && !r.failed ? r.online + " / " + r.max : "";
        if (!pl.isEmpty()) Draw.text(ctx, tr, pl, right - Draw.textW(tr, pl), y + 19, MenuKit.fa(0xFF8B90A0, a), false);
        int infoW = Math.max(pw + 16, pl.isEmpty() ? 0 : Draw.textW(tr, pl)) + 8;

        // left: address, then the message of the day (two lines, like the server list) or what's going on
        int tx = x + 46, tw = w - 46 - 8 - infoW;
        Draw.text(ctx, tr, Draw.bold(Draw.ellipsize(tr, addr, tw)), tx, y + 7, MenuKit.fa(0xFFFFFFFF, a), false);
        if (!valid) {
            Draw.text(ctx, tr, "That doesn't look like a server address", tx, y + 20, MenuKit.fa(0xFFFF8A8A, a), false);
        } else if (r == null || (!r.done && r.motd == null && r.pingMs < 0)) {
            Draw.text(ctx, tr, "Pinging" + dots(), tx, y + 20, MenuKit.fa(0xFF8B90A0, a), false);
        } else if (r.failed) {
            Draw.text(ctx, tr, "Can't connect to server", tx, y + 20, MenuKit.fa(0xFFFF5C6C, a), false);
        } else if (r.motd != null) {
            List<OrderedText> lines = tr.wrapLines(r.motd, Math.max(40, w - 46 - 8));
            for (int i = 0; i < Math.min(2, lines.size()); i++) {
                ctx.drawText(tr, lines.get(i), tx, y + 19 + i * 10, MenuKit.fa(0xFFFFFFFF, a), false);
            }
        } else {
            Draw.text(ctx, tr, "Online", tx, y + 20, MenuKit.fa(0xFF5BE38A, a), false);
        }
    }

    private static String dots() { return ".".repeat((int) (System.currentTimeMillis() / 350 % 3) + 1); }

    private static int pingColor(ServerPinger.Result r, boolean valid) {
        if (!valid || r == null || (!r.done && r.pingMs < 0)) return 0xFF8B90A0;
        if (r.failed || r.pingMs < 0) return 0xFFFF5C6C;
        return r.pingMs < 80 ? 0xFF5BE38A : r.pingMs < 200 ? 0xFFFFD34D : 0xFFFF7A5C;
    }
}
