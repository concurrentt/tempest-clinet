package dev.tempest.gui;

import dev.tempest.modules.QuickServersModule;
import dev.tempest.util.ServerIcons;
import dev.tempest.util.ServerPinger;
import net.minecraft.util.Identifier;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.multiplayer.ConnectScreen;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.input.KeyInput;
import net.minecraft.client.network.ServerAddress;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.option.ServerList;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * Tempest multiplayer screen: saved servers with live ping and players. Hover a row for Join, favourite and
 * remove (remove asks for a second click). The bar at the bottom adds a server or connects straight to it.
 */
public class TempestMultiplayerScreen extends Screen {
    private static final int ROW = 44, PITCH = 50, BAR_H = 28, BTN = 24;

    private final Screen parent;
    private final long openedAt = System.nanoTime();
    private final List<ServerInfo> servers = new ArrayList<>();
    private ServerList saved;
    private int selected = -1;
    private long lastClickMs;
    private double scroll, scrollTarget;
    private long lastFrame = System.nanoTime();
    private TextFieldWidget address;
    private String armedDelete;          // address whose remove button was clicked once
    private long armedAt;

    public TempestMultiplayerScreen(Screen parent) {
        super(Text.literal("Multiplayer"));
        this.parent = parent;
    }

    // ---------------------------------------------------------------- layout
    private int colW() { return Math.min(580, width - 40); }
    private int colX() { return (width - colW()) / 2; }
    private int headY() { return Math.max(12, Math.round(height * 0.06f)); }
    private int listTop() { return headY() + 50; }
    private final ServerPreview preview = new ServerPreview();

    private int barY() { return height - 16 - BAR_H; }
    private int listH() { return barY() - 10 - listTop(); }
    private int addW() { return 64; }
    private int connectW() { return 88; }
    private int fieldW() { return colW() - addW() - connectW() - 16; }
    /** header buttons, right to left: favourites, refresh, classic list */
    private int hbX(int i) { return colX() + colW() - BTN - i * (BTN + 6); }

    @Override
    protected void init() {
        reload();
        String old = address != null ? address.getText() : "";
        address = new TextFieldWidget(textRenderer, colX() + 28, barY() + 10, fieldW() - 36, 12, Text.literal("Server address"));
        address.setDrawsBackground(false);
        address.setPlaceholder(Text.literal("Server address, e.g. play.example.net"));
        address.setMaxLength(128);
        address.setText(old);
        addDrawableChild(address);
    }

    private void reload() {
        servers.clear();
        try {
            saved = new ServerList(client);
            saved.loadFile();
            for (int i = 0; i < saved.size(); i++) servers.add(saved.get(i));
        } catch (Exception ignored) { }
        for (ServerInfo s : servers) ServerPinger.ping(s.address);
        if (selected >= servers.size()) selected = -1;
    }

    private double maxScroll() { return Math.max(0, servers.size() * PITCH - 6 - listH()); }

    private static int pingColor(ServerPinger.Result r) {
        if (r == null || (!r.done && r.pingMs < 0)) return 0xFF8B90A0;
        if (r.failed || r.pingMs < 0) return 0xFFFF5C6C;
        return r.pingMs < 80 ? 0xFF5BE38A : r.pingMs < 200 ? 0xFFFFD34D : 0xFFFF7A5C;
    }

    private static int nameColor(String name) {
        int h = name == null ? 0 : name.hashCode();
        return Draw.hsvToRgb(((h >>> 3) % 360) / 360f, 0.45f, 0.95f) & 0xFFFFFF;
    }

    // ---------------------------------------------------------------- render
    @Override
    public void render(DrawContext ctx, int mx, int my, float delta) {
        TextRenderer tr = textRenderer;
        long now = System.nanoTime();
        float dt = Math.min(0.05f, (now - lastFrame) / 1_000_000_000f);
        lastFrame = now;
        float e = MenuKit.ease(((now - openedAt) / 1_000_000_000f) / 0.4f);
        if (armedDelete != null && System.currentTimeMillis() - armedAt > 2500) armedDelete = null;
        MenuKit.page(ctx, width, height);

        scrollTarget = Math.max(0, Math.min(maxScroll(), scrollTarget));
        scroll += (scrollTarget - scroll) * (1.0 - Math.exp(-dt * 13.0));
        if (Math.abs(scrollTarget - scroll) < 0.08) scroll = scrollTarget;

        int x = colX(), w = colW(), hy = headY();
        MenuKit.titleBar(ctx, tr, x, hy, "Multiplayer", servers.size() + (servers.size() == 1 ? " server" : " servers"),
                Draw.hit(mx, my, x, hy, 24, 24), e);
        String tip = null;
        String[][] hb = {{"star_filled", "Favorites"}, {"refresh", "Refresh"}, {"list", "Classic server list"}};
        for (int i = 0; i < hb.length; i++) {
            boolean hv = Draw.hit(mx, my, hbX(i), hy, BTN, BTN);
            MenuKit.iconButton(ctx, "mp_h" + i, hbX(i), hy, BTN, hb[i][0], hv, i == 0 ? 0xFFFFD34D : 0xFFE4E6EC, e);
            if (hv) tip = hb[i][1];
        }

        // rows
        int lt = listTop(), lh = listH();
        boolean inList = my >= lt && my < lt + lh;
        int online = 0;
        for (ServerInfo s : servers) { ServerPinger.Result r = ServerPinger.get(s.address); if (r != null && !r.failed && r.pingMs >= 0) online++; }
        MenuKit.section(ctx, tr, x + 2, lt - 13, w - 2, servers.isEmpty() ? "Servers" : "Servers  \u00b7  " + online + " online", e);
        ctx.enableScissor(x - 4, lt - 2, x + w + 4, lt + lh);
        if (servers.isEmpty()) {
            int cx = width / 2, cy = lt + Math.min(70, lh / 3);
            Draw.circle(ctx, cx, cy - 18, 20, MenuKit.fa(0x18FFFFFF, e));
            Icons.draw(ctx, "servers", cx - 10, cy - 28, 20, MenuKit.fa(0x90FFFFFF, e));
            Draw.centered(ctx, tr, "No saved servers", cx, cy + 10, MenuKit.fa(0xFFE0E3EC, e));
            Draw.centered(ctx, tr, "Type an address below and press Add", cx, cy + 24, MenuKit.fa(0xFF8B90A0, e));
        }
        long nowMs = System.nanoTime();
        for (int i = 0; i < servers.size(); i++) {
            float ei = MenuKit.ease(((nowMs - openedAt) / 1e9f - 0.05f - Math.min(8, i) * 0.035f) / 0.4f);
            int ry = lt + i * PITCH - (int) Math.round(scroll) + Math.round((1f - ei) * 10);
            if (ry + ROW < lt - 2 || ry > lt + lh) continue;
            ServerInfo s = servers.get(i);
            ServerPinger.ping(s.address); // refreshes at most every 20s
            ServerPinger.Result r = ServerPinger.get(s.address);
            boolean hv = inList && Draw.hit(mx, my, x, ry, w, ROW);
            boolean sel = i == selected;
            String key = "mp" + s.address;
            MenuKit.card(ctx, key, x, ry, w, ROW, hv, sel, ei);
            byte[] png = r != null && r.favicon != null ? r.favicon : s.getFavicon();
            if (r != null && r.favicon != null && !java.util.Arrays.equals(r.favicon, s.getFavicon())) s.setFavicon(r.favicon);   // remembered in servers.dat
            Identifier icon = ServerIcons.get(s.address, png);
            if (icon != null) MenuKit.serverIcon(ctx, icon, x + 9, ry + 6, 32, ei);
            else MenuKit.iconTile(ctx, x + 9, ry + 6, 32, "globe", nameColor(s.name), ei);

            boolean pending = r == null || (!r.done && r.pingMs < 0);
            boolean offline = !pending && (r.failed || r.pingMs < 0);
            boolean fav = QuickServersModule.isFavorite(s.address);
            int right = x + w - 10;
            int infoW;
            if (hv || sel) {
                // [star] [trash] [Join]
                int jw = 60, jx = right - jw, by = ry + (ROW - 22) / 2;
                MenuKit.flatButton(ctx, tr, key + "join", jx, by, jw, 22, "play", "Join", MenuKit.GREEN, hv && Draw.hit(mx, my, jx, by, jw, 22), true, ei);
                int tx = jx - 26, sx = tx - 26;
                boolean overStar = hv && Draw.hit(mx, my, sx, by, 22, 22);
                MenuKit.iconButton(ctx, key + "star", sx, by, 22, fav ? "star_filled" : "star_outline", overStar, fav ? 0xFFFFD34D : 0xFFC9CCD6, ei);
                boolean overTrash = hv && Draw.hit(mx, my, tx, by, 22, 22);
                boolean armed = s.address.equals(armedDelete);
                MenuKit.iconButton(ctx, key + "trash", tx, by, 22, "trash", overTrash, armed ? 0xFFFF5C6C : 0xFFC9CCD6, ei);
                int ex = sx - 26;
                boolean overEdit = hv && Draw.hit(mx, my, ex, by, 22, 22);
                MenuKit.iconButton(ctx, key + "edit", ex, by, 22, "pencil", overEdit, 0xFFC9CCD6, ei);
                if (overStar) tip = fav ? "Remove from favorites" : "Add to favorites";
                if (overTrash) tip = armed ? "Click again to remove" : "Remove server";
                if (overEdit) tip = "Edit name / address";
                infoW = right - ex + 8;
            } else {
                int col = pingColor(r);
                String ping = pending ? "..." : offline ? "offline" : r.pingMs + " ms";
                int pw = Draw.textW(tr, ping);
                Draw.text(ctx, tr, ping, right - pw, ry + 9, MenuKit.fa(col, ei), false);
                MenuKit.signalBars(ctx, right - pw - 16, ry + 8, r == null ? -1 : r.pingMs, pending, offline, ei);
                int plW = 0;
                if (r != null && r.online >= 0 && !r.failed) {
                    String pl = r.online + " / " + r.max;
                    plW = Draw.textW(tr, pl) + 12;
                    MenuKit.pill(ctx, tr, right - plW, ry + 23, pl, r.online > 0 ? 0x5BE38A : 0x8B90A0, ei);
                }
                infoW = Math.max(pw + 22, plW) + 12;
            }
            int textX = x + 50, textMax = w - 50 - infoW;
            String nm = Draw.ellipsize(tr, s.name, textMax - (fav ? 14 : 0));
            Draw.text(ctx, tr, Draw.bold(nm), textX, ry + 9, MenuKit.fa(0xFFFFFFFF, ei), false);
            int nmW = Draw.textW(tr, Draw.bold(nm));
            if (fav) Icons.draw(ctx, "star_filled", textX + nmW + 5, ry + 9, 8, MenuKit.fa(0xFFFFD34D, ei));
            // second line: the server's message of the day (with its colours), or its address
            if (r != null && r.motd != null && !offline) {
                java.util.List<net.minecraft.text.OrderedText> lines = tr.wrapLines(r.motd, Math.max(40, textMax));
                if (!lines.isEmpty()) ctx.drawText(tr, lines.get(0), textX, ry + 24, MenuKit.fa(0xFFFFFFFF, ei), false);
            } else {
                Draw.text(ctx, tr, Draw.ellipsize(tr, offline ? s.address + "  \u00b7  can't connect" : s.address, textMax), textX, ry + 24,
                        MenuKit.fa(offline ? 0xFFFF8A95 : 0xFF8B90A0, ei), false);
            }
        }
        MenuKit.listFades(ctx, x - 4, lt - 2, w + 8, lh + 2, scroll, maxScroll());
        ctx.disableScissor();
        Draw.scrollbar(ctx, x + w + 6, lt + 2, lh - 4, maxScroll(), scroll);

        // bottom bar: [ address ............ ] [+ Add] [> Connect]
        int by = barY();
        boolean focus = address.isFocused();
        boolean hasText = !address.getText().trim().isEmpty();
        float ff = Draw.hoverProgress("mp_field_focus", focus);
        Draw.panel(ctx, x, by, fieldW(), BAR_H, 8, MenuKit.fa(Draw.lerpColor(0xD81A1B20, 0xE8202230, ff), e),
                MenuKit.fa(Draw.lerpColor(0x26FFFFFF, Draw.withAlpha(Draw.accent(), 0xC0), ff), e));
        Icons.draw(ctx, "globe", x + 10, by + 9, 10, MenuKit.fa(focus ? 0xFFFFFFFF : 0xFF8B90A0, e));
        address.setX(x + 28);
        address.setY(by + 10);
        int ax = x + fieldW() + 8, cx = ax + addW() + 8;
        MenuKit.flatButton(ctx, tr, "mp_add", ax, by, addW(), BAR_H, "plus", "Add", MenuKit.DARK, Draw.hit(mx, my, ax, by, addW(), BAR_H), hasText, e);
        MenuKit.flatButton(ctx, tr, "mp_connect", cx, by, connectW(), BAR_H, "play", "Connect", MenuKit.GREEN, Draw.hit(mx, my, cx, by, connectW(), BAR_H), hasText, e);

        address.render(ctx, mx, my, delta);
        // live preview of the server being typed, just above the address bar
        if (hasText) preview.draw(ctx, tr, address.getText(), x, by - ServerPreview.H - 6, w, e);

        if (tip != null) {
            int tw = Draw.textW(tr, tip) + 12;
            int tx = Math.min(mx + 8, width - tw - 4), ty = my - 20;
            Draw.panel(ctx, tx, ty, tw, 16, 4, 0xF0101116, 0x40FFFFFF);
            Draw.text(ctx, tr, tip, tx + 6, ty + 4, 0xFFFFFFFF, false);
        }
    }

    // ---------------------------------------------------------------- actions
    private void join(ServerInfo info) {
        if (client == null) return;
        dev.tempest.util.ServerJoin.join(client, info, this);
    }

    private void addTyped() {
        String a = address.getText().trim();
        if (a.isEmpty()) return;
        for (int i = 0; i < servers.size(); i++) {
            if (servers.get(i).address.equalsIgnoreCase(a)) { address.setText(""); selected = i; return; }
        }
        try {
            saved.add(new ServerInfo(a, a, ServerInfo.ServerType.OTHER), false);
            saved.saveFile();
        } catch (Exception ignored) { }
        address.setText("");
        reload();
        selected = servers.size() - 1;
        scrollTarget = maxScroll();
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        double mx = click.x(), my = click.y();
        int x = colX(), w = colW(), hy = headY();
        if (click.button() == 0) {
            if (Draw.hit(mx, my, x, hy, 24, 24)) { close(); return true; }
            if (Draw.hit(mx, my, hbX(0), hy, BTN, BTN)) { client.setScreen(new FavoritesScreen(this)); return true; }
            if (Draw.hit(mx, my, hbX(1), hy, BTN, BTN)) { for (ServerInfo s : servers) ServerPinger.refresh(s.address); return true; }
            if (Draw.hit(mx, my, hbX(2), hy, BTN, BTN)) { TempestScreens.openVanilla(client, new MultiplayerScreen(this)); return true; }
        }
        if (super.mouseClicked(click, doubled)) return true;
        if (click.button() != 0) return false;

        int by = barY(), ax = x + fieldW() + 8, cx = ax + addW() + 8;
        if (Draw.hit(mx, my, ax, by, addW(), BAR_H)) { addTyped(); return true; }
        if (Draw.hit(mx, my, cx, by, connectW(), BAR_H)) {
            String a = address.getText().trim();
            if (!a.isEmpty()) join(new ServerInfo(a, a, ServerInfo.ServerType.OTHER));
            return true;
        }
        if (Draw.hit(mx, my, x, by, fieldW(), BAR_H)) { setFocused(address); address.setFocused(true); return true; }

        int lt = listTop();
        if (my >= lt && my < lt + listH()) {
            for (int i = 0; i < servers.size(); i++) {
                int ry = lt + i * PITCH - (int) Math.round(scroll);
                if (!Draw.hit(mx, my, x, ry, w, ROW)) continue;
                ServerInfo s = servers.get(i);
                int right = x + w - 10, jw = 60, jx = right - jw, tx = jx - 26, sx = tx - 26, byy = ry + (ROW - 22) / 2;
                if (Draw.hit(mx, my, tx, byy, 22, 22)) {
                    if (s.address.equals(armedDelete)) {
                        try { saved.remove(s); saved.saveFile(); } catch (Exception ignored) { }
                        armedDelete = null;
                        reload();
                    } else {
                        armedDelete = s.address;
                        armedAt = System.currentTimeMillis();
                    }
                    return true;
                }
                if (Draw.hit(mx, my, sx, byy, 22, 22)) { QuickServersModule.toggle(s.name, s.address); return true; }
                if (Draw.hit(mx, my, sx - 26, byy, 22, 22)) { edit(s); return true; }
                if (Draw.hit(mx, my, jx, byy, jw, 22)) { join(s); return true; }
                long now = System.currentTimeMillis();
                if (selected == i && now - lastClickMs < 400) join(s);
                selected = i;
                lastClickMs = now;
                return true;
            }
        }
        address.setFocused(false);
        return false;
    }

    /** Minecraft's own edit box for a saved server; saved when you press Done. */
    private void edit(ServerInfo s) {
        client.setScreen(new net.minecraft.client.gui.screen.multiplayer.AddServerScreen(this, Text.translatable("manageServer.edit.title"), ok -> {
            if (ok) try { saved.saveFile(); } catch (Exception ignored) { }
            client.setScreen(this);
        }, s));
    }

    /** Keep the server picked with the arrow keys on screen. */
    private void reveal() {
        double top = selected * PITCH, bottom = top + ROW;
        if (top < scrollTarget) scrollTarget = top;
        else if (bottom > scrollTarget + listH()) scrollTarget = Math.min(maxScroll(), bottom - listH());
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        scrollTarget = Math.max(0, Math.min(maxScroll(), scrollTarget - vertical * 34));
        return true;
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        int k = input.key();
        if ((k == GLFW.GLFW_KEY_ENTER || k == GLFW.GLFW_KEY_KP_ENTER)) {
            if (address.isFocused() && !address.getText().trim().isEmpty()) { addTyped(); return true; }
            if (selected >= 0 && selected < servers.size()) { join(servers.get(selected)); return true; }
        }
        if (super.keyPressed(input)) return true;
        if (k == GLFW.GLFW_KEY_DOWN && !servers.isEmpty()) { selected = Math.min(servers.size() - 1, selected + 1); reveal(); return true; }
        if (k == GLFW.GLFW_KEY_UP && !servers.isEmpty()) { selected = Math.max(0, selected - 1); reveal(); return true; }
        return false;
    }

    @Override public boolean shouldPause() { return false; }

    @Override
    public void close() {
        if (client != null) client.setScreen(parent);
    }
}
