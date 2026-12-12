package dev.tempest.gui;

import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.world.CreateWorldScreen;
import net.minecraft.client.gui.screen.world.EditWorldScreen;
import net.minecraft.client.gui.screen.world.SelectWorldScreen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.input.KeyInput;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.world.level.storage.LevelStorage;
import net.minecraft.world.level.storage.LevelSummary;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Tempest singleplayer screen. At the top a big "Continue" card for the world you played last (its own picture as a
 * soft banner), then every world as a card with its picture, name, game mode and when you last played. Hover a card
 * for Play / Edit; double-click or Enter also plays. Search filters the list. New World opens world creation, More
 * opens the vanilla screen (backups, delete, re-create...).
 */
public class TempestSinglePlayerScreen extends Screen {
    private static final int ROW = 40, PITCH = 46, BAR_H = 26, HERO_H = 72;

    private final Screen parent;
    private final long openedAt = System.nanoTime();
    private final List<LevelSummary> worlds = new ArrayList<>();
    private final Map<String, Identifier> icons = new HashMap<>();
    private final Map<String, Boolean> iconTried = new HashMap<>();
    private boolean loading = true;
    private String error;
    private int selected = -1;
    private long lastClickMs;
    private double scroll, scrollTarget;
    private long lastFrame = System.nanoTime();
    private TextFieldWidget search;

    public TempestSinglePlayerScreen(Screen parent) {
        super(Text.literal("Singleplayer"));
        this.parent = parent;
    }

    // ---------------------------------------------------------------- layout
    private int colW() { return Math.min(560, width - 40); }
    private int colX() { return (width - colW()) / 2; }
    private int headY() { return Math.max(12, Math.round(height * 0.06f)); }
    private boolean hero() { return !worlds.isEmpty() && !loading && error == null && height >= 300 && query().isEmpty(); }
    private int heroY() { return headY() + 36; }
    private int listTop() { return hero() ? heroY() + HERO_H + 24 : headY() + 50; }
    private int barY() { return height - 14 - BAR_H; }
    private int listH() { return barY() - 10 - listTop(); }
    private int searchW() { return Math.min(180, colW() / 2 - 30); }
    private int searchX() { return colX() + colW() - searchW(); }
    private int newW() { return 128; }
    private int moreW() { return 96; }

    @Override
    protected void init() {
        String old = search != null ? search.getText() : "";
        search = new TextFieldWidget(textRenderer, searchX() + 24, headY() + 8, searchW() - 32, 12, Text.literal("Search"));
        search.setDrawsBackground(false);
        search.setPlaceholder(Text.literal("Search worlds"));
        search.setMaxLength(32);
        search.setText(old);
        search.setChangedListener(s -> { scrollTarget = 0; selected = -1; });
        addDrawableChild(search);
        loadWorlds();                                   // every time: worlds may have been made / deleted meanwhile
    }

    /** Reads the saves folder off-thread, the same way the vanilla list does. */
    private boolean reading;

    private void loadWorlds() {
        if (reading) return;
        reading = true;
        loading = worlds.isEmpty();
        error = null;
        try {
            var storage = client.getLevelStorage();
            storage.loadSummaries(storage.getLevelList()).whenComplete((list, err) -> client.execute(() -> {
                worlds.clear();
                if (err != null || list == null) error = "Could not read your worlds folder.";
                else {
                    worlds.addAll(list);
                    worlds.sort(Comparator.comparingLong(LevelSummary::getLastPlayed).reversed());
                }
                loading = false;
                reading = false;
                if (selected >= visible().size()) selected = -1;
            }));
        } catch (Exception e) {
            error = "Could not read your worlds folder.";
            loading = false;
            reading = false;
        }
    }

    private String query() { return search == null ? "" : search.getText().trim().toLowerCase(Locale.ROOT); }

    /** The worlds in the list: everything matching the search; with the Continue card showing, minus that world. */
    private List<LevelSummary> visible() {
        String q = query();
        List<LevelSummary> out = new ArrayList<>();
        boolean skipFirst = hero();
        for (int i = 0; i < worlds.size(); i++) {
            LevelSummary w = worlds.get(i);
            if (skipFirst && i == 0) continue;
            if (q.isEmpty() || w.getDisplayName().toLowerCase(Locale.ROOT).contains(q) || w.getName().toLowerCase(Locale.ROOT).contains(q)) out.add(w);
        }
        return out;
    }

    private double maxScroll() { return Math.max(0, visible().size() * PITCH - 6 - listH()); }

    /** {label, icon, rgb} for a world's game mode. */
    private static Object[] mode(LevelSummary w) {
        if (w.isHardcore()) return new Object[]{"Hardcore", "flame", 0xFF5470};
        String n = w.getGameMode().name().toLowerCase(Locale.ROOT);
        return switch (n) {
            case "creative" -> new Object[]{"Creative", "sparkles", 0x6CB4FF};
            case "adventure" -> new Object[]{"Adventure", "compass", 0xFFB347};
            case "spectator" -> new Object[]{"Spectator", "eye", 0xB085FF};
            default -> new Object[]{"Survival", "heart", 0x5BE38A};
        };
    }

    /** The world's own picture (icon.png, taken by the game), loaded once; null if it hasn't got one. */
    private Identifier icon(LevelSummary w) {
        String key = w.getName() + "@" + w.getLastPlayed();
        if (iconTried.containsKey(key)) return icons.get(key);
        iconTried.put(key, true);
        try {
            var path = w.getIconPath();
            if (path != null && Files.isRegularFile(path) && Files.size(path) < 2_000_000) {
                Identifier id = dev.tempest.util.ServerIcons.get("world:" + w.getName(), Files.readAllBytes(path));
                if (id != null) icons.put(key, id);
                return id;
            }
        } catch (Exception ignored) { }
        return null;
    }

    // ---------------------------------------------------------------- render
    @Override
    public void render(DrawContext ctx, int mx, int my, float delta) {
        TextRenderer tr = textRenderer;
        long now = System.nanoTime();
        float dt = Math.min(0.05f, (now - lastFrame) / 1_000_000_000f);
        lastFrame = now;
        float e = MenuKit.ease(((now - openedAt) / 1_000_000_000f) / 0.45f);
        MenuKit.page(ctx, width, height);

        List<LevelSummary> list = visible();
        scrollTarget = Math.max(0, Math.min(maxScroll(), scrollTarget));
        scroll += (scrollTarget - scroll) * (1.0 - Math.exp(-dt * 13.0));
        if (Math.abs(scrollTarget - scroll) < 0.08) scroll = scrollTarget;

        int x = colX(), w = colW(), hy = headY();
        String sub = loading ? "Loading..." : worlds.size() + (worlds.size() == 1 ? " world" : " worlds");
        MenuKit.titleBar(ctx, tr, x, hy, "Singleplayer", sub, Draw.hit(mx, my, x, hy, 24, 24), e);

        // search pill
        int sx = searchX(), sw = searchW();
        boolean focus = search.isFocused();
        float sf = Draw.hoverProgress("sp_search_focus", focus);
        Draw.panel(ctx, sx, hy, sw, 24, 12, MenuKit.fa(Draw.lerpColor(0xC81A1B20, 0xE0202230, sf), e),
                MenuKit.fa(Draw.lerpColor(0x26FFFFFF, Draw.withAlpha(Draw.accent(), 0xC0), sf), e));
        Icons.draw(ctx, "search", sx + 9, hy + 7, 10, MenuKit.fa(focus ? 0xFFFFFFFF : 0xFF8B90A0, e));
        search.setX(sx + 24);
        search.setY(hy + 8);

        // the world you played last
        String tip = null;
        if (hero()) tip = renderHero(ctx, tr, worlds.get(0), x, heroY(), w, mx, my, MenuKit.ease(((now - openedAt) / 1e9f - 0.05f) / 0.45f));

        // the list
        int lt = listTop(), lh = listH();
        if (hero()) MenuKit.section(ctx, tr, x + 2, lt - 13, w - 2, "All worlds", e);
        ctx.enableScissor(x - 4, lt - 2, x + w + 4, lt + lh);
        if (loading) emptyState(ctx, tr, "clock", "Reading your worlds...", null, e);
        else if (error != null) emptyState(ctx, tr, "info", error, null, e);
        else if (list.isEmpty()) {
            if (worlds.isEmpty()) emptyState(ctx, tr, "cube", "No worlds yet", "Press New World below to make your first one", e);
            else if (!query().isEmpty()) emptyState(ctx, tr, "search", "No worlds match", "Try a different search", e);
            else emptyState(ctx, tr, "cube", "Just this one world so far", "Press New World below to make another", e);
        }
        boolean inList = my >= lt && my < lt + lh;
        for (int i = 0; i < list.size(); i++) {
            float ei = MenuKit.ease(((now - openedAt) / 1e9f - 0.08f - Math.min(8, i) * 0.035f) / 0.4f);
            int ry = lt + i * PITCH - (int) Math.round(scroll) + Math.round((1f - ei) * 10);
            if (ry + ROW < lt - 2 || ry > lt + lh) continue;
            LevelSummary wd = list.get(i);
            boolean hv = inList && Draw.hit(mx, my, x, ry, w, ROW);
            boolean sel = i == selected;
            String key = "sp" + wd.getName();
            MenuKit.card(ctx, key, x, ry, w, ROW, hv, sel, ei);
            Object[] md = mode(wd);
            Identifier ic = icon(wd);
            if (ic != null) MenuKit.serverIcon(ctx, ic, x + 9, ry + 6, 28, ei);
            else MenuKit.iconTile(ctx, x + 9, ry + 6, 28, (String) md[1], (int) md[2], ei);

            int right = x + w - 10;
            boolean actions = hv || sel;
            int rightW;
            if (actions) {
                int pw = 58, px = right - pw, py = ry + (ROW - 22) / 2;
                MenuKit.flatButton(ctx, tr, key + "play", px, py, pw, 22, "play", "Play", MenuKit.GREEN, hv && Draw.hit(mx, my, px, py, pw, 22), true, ei);
                int ex = px - 26;
                boolean overEdit = hv && Draw.hit(mx, my, ex, py, 22, 22);
                MenuKit.iconButton(ctx, key + "edit", ex, py, 22, "pencil", overEdit, 0xFFC9CCD6, ei);
                if (overEdit) tip = "Edit world (name, backups, optimise...)";
                rightW = right - ex + 8;
            } else {
                String ago = MenuKit.ago(wd.getLastPlayed());
                int aw = Draw.textW(tr, ago);
                Draw.text(ctx, tr, ago, right - aw, ry + 9, MenuKit.fa(0xFF8B90A0, ei), false);
                String ver = wd.getVersion().getString();
                if (!ver.isEmpty()) Draw.text(ctx, tr, Draw.ellipsize(tr, ver, 70), right - Math.min(70, Draw.textW(tr, ver)), ry + 23, MenuKit.fa(0xFF5E6478, ei), false);
                rightW = Math.max(aw, 70) + 12;
            }
            int textX = x + 46, textMax = w - 46 - rightW - 8;
            Draw.text(ctx, tr, Draw.bold(Draw.ellipsize(tr, wd.getDisplayName(), textMax)), textX, ry + 8, MenuKit.fa(0xFFFFFFFF, ei), false);
            int pw = MenuKit.pill(ctx, tr, textX, ry + 21, (String) md[0], (int) md[2], ei);
            if (wd.hasCheats()) MenuKit.pill(ctx, tr, textX + pw + 4, ry + 21, "Cheats", 0x8B90A0, ei);
        }
        MenuKit.listFades(ctx, x - 4, lt - 2, w + 8, lh + 2, scroll, maxScroll());
        ctx.disableScissor();
        Draw.scrollbar(ctx, x + w + 6, lt + 2, lh - 4, maxScroll(), scroll);

        // bottom bar: [+ New World] [More...]                      [> Play Selected]
        int by = barY();
        boolean can = selected >= 0 && selected < list.size();
        MenuKit.flatButton(ctx, tr, "sp_new", x, by, newW(), BAR_H, "plus", "New World", MenuKit.DARK, Draw.hit(mx, my, x, by, newW(), BAR_H), true, e);
        MenuKit.flatButton(ctx, tr, "sp_more", x + newW() + 8, by, moreW(), BAR_H, "list", "More...", MenuKit.OUTLINE,
                Draw.hit(mx, my, x + newW() + 8, by, moreW(), BAR_H), true, e);
        int pw = Math.min(150, w - newW() - moreW() - 24), px = x + w - pw;
        MenuKit.flatButton(ctx, tr, "sp_play", px, by, pw, BAR_H, "play", "Play Selected", MenuKit.GREEN, Draw.hit(mx, my, px, by, pw, BAR_H), can, e);

        search.render(ctx, mx, my, delta);
        if (tip != null) tooltip(ctx, tr, tip, mx, my);
    }

    /** The "Continue" card: the world's picture as a soft banner, its name big, and a Play button. */
    private String renderHero(DrawContext ctx, TextRenderer tr, LevelSummary wd, int x, int y, int w, int mx, int my, float e) {
        if (e <= 0.01f) return null;
        y += Math.round((1f - e) * 8);
        boolean hv = Draw.hit(mx, my, x, y, w, HERO_H);
        float p = Draw.hoverProgress("sp_hero", hv);
        Object[] md = mode(wd);
        int rgb = (int) md[2];
        Identifier ic = icon(wd);
        if (p > 0.01f) Draw.shadow(ctx, x, y, w, HERO_H, 12, Math.round(7 * p));
        Draw.roundRect(ctx, x, y, w, HERO_H, 12, MenuKit.fa(0xFF0B0C12, e));
        if (ic != null) {
            MenuKit.banner(ctx, ic, x, y, w, HERO_H, 12, MenuKit.fa(Draw.lerpColor(0x70FFFFFF, 0x90FFFFFF, p), e));
        } else {
            Draw.roundRectV(ctx, x, y, w, HERO_H, 12, MenuKit.fa(Draw.withAlpha(rgb, 0x46), e), MenuKit.fa(0x30101218, e));
        }
        // darken the left so the text reads, and tint with the mode colour
        Draw.roundRectV(ctx, x, y, w, HERO_H, 12, MenuKit.fa(0x40000000, e), MenuKit.fa(0xB0000000, e));
        ctx.fillGradient(x + 12, y + HERO_H - 2, x + w - 12, y + HERO_H - 1, MenuKit.fa(Draw.withAlpha(rgb, 0x90), e), MenuKit.fa(Draw.withAlpha(rgb, 0x90), e));
        Draw.ring(ctx, x, y, w, HERO_H, 12, MenuKit.fa(Draw.lerpColor(0x30FFFFFF, 0x70FFFFFF, p), e));

        int ix = x + 14, iy = y + (HERO_H - 44) / 2;
        if (ic != null) MenuKit.serverIcon(ctx, ic, ix, iy, 44, e);
        else MenuKit.iconTile(ctx, ix, iy, 44, (String) md[1], rgb, e);
        int tx = ix + 56;
        Draw.spaced(ctx, tr, "CONTINUE", tx + Draw.spacedW(tr, "CONTINUE", true, 1) / 2, y + 14, MenuKit.fa(Draw.lerpColor(0xFFFFFFFF, Draw.accent(), 0.5f), e), true, 1);
        int pbw = 92;
        int maxName = w - (tx - x) - pbw - 28;
        MenuKit.scaledLeft(ctx, tr, Draw.bold(Draw.ellipsize(tr, wd.getDisplayName(), Math.round(maxName / 1.35f))), tx, y + 27, 1.35f, MenuKit.fa(0xFFFFFFFF, e), true);
        String meta = md[0] + "  ·  " + MenuKit.ago(wd.getLastPlayed()) + "  ·  " + wd.getVersion().getString();
        Draw.text(ctx, tr, Draw.ellipsize(tr, meta, maxName), tx, y + 46, MenuKit.fa(0xFFC9CCD6, e), true);

        int bx = x + w - pbw - 14, by = y + (HERO_H - 28) / 2;
        boolean overPlay = Draw.hit(mx, my, bx, by, pbw, 28);
        MenuKit.flatButton(ctx, tr, "sp_hero_play", bx, by, pbw, 28, "play", "Play", MenuKit.GREEN, overPlay, true, e);
        return null;
    }

    private void emptyState(DrawContext ctx, TextRenderer tr, String icon, String line1, String line2, float e) {
        int cx = width / 2, cy = listTop() + Math.min(70, listH() / 3);
        Draw.circle(ctx, cx, cy - 18, 20, MenuKit.fa(0x18FFFFFF, e));
        Icons.draw(ctx, icon, cx - 10, cy - 28, 20, MenuKit.fa(0x90FFFFFF, e));
        Draw.centered(ctx, tr, line1, cx, cy + 10, MenuKit.fa(0xFFE0E3EC, e));
        if (line2 != null) Draw.centered(ctx, tr, line2, cx, cy + 24, MenuKit.fa(0xFF8B90A0, e));
    }

    private void tooltip(DrawContext ctx, TextRenderer tr, String tip, int mx, int my) {
        int tw = Draw.textW(tr, tip) + 12;
        int tx = Math.min(mx + 8, width - tw - 4), ty = my - 20;
        Draw.panel(ctx, tx, ty, tw, 16, 4, 0xF0101116, 0x40FFFFFF);
        Draw.text(ctx, tr, tip, tx + 6, ty + 4, 0xFFFFFFFF, false);
    }

    // ---------------------------------------------------------------- actions
    private void play(LevelSummary w) {
        if (client == null) return;
        // worlds that need a warning first (locked, made in a newer / much older version...) go through
        // Minecraft's own list, which asks the right question before opening them
        if (w.isLocked() || w.requiresConversion() || !w.isVersionAvailable() || w.wouldBeDowngraded() || w.isUnavailable()) {
            TempestToast.showIcon(w.isLocked() ? "lock" : "info", w.getDisplayName(), w.isLocked() ? "Open in another game - close it first."
                    : "Needs a check first - opening Minecraft's world list.", 0xFFB020, 4000);
            if (!w.isLocked()) TempestScreens.openVanilla(client, new SelectWorldScreen(this));
            return;
        }
        client.createIntegratedServerLoader().start(w.getName(), () -> client.setScreen(this));
    }

    private void edit(LevelSummary w) {
        LevelStorage.Session opened = null;
        try {
            LevelStorage.Session session = client.getLevelStorage().createSession(w.getName());
            opened = session;
            client.setScreen(EditWorldScreen.create(client, session, changed -> {
                try { session.close(); } catch (Exception ignored) { }
                if (changed) { icons.clear(); iconTried.clear(); }
                client.setScreen(this);
            }));
        } catch (Exception ex) {
            if (opened != null) try { opened.close(); } catch (Exception ignored) { }   // don't leave the world locked
            TempestScreens.openVanilla(client, new SelectWorldScreen(this));     // locked / busy: the vanilla screen explains
        }
    }

    private void newWorld() {
        try {
            CreateWorldScreen.show(client, () -> client.setScreen(this));
        } catch (Throwable t) {
            TempestScreens.openVanilla(client, new SelectWorldScreen(this));
        }
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        double mx = click.x(), my = click.y();
        if (click.button() == 0 && Draw.hit(mx, my, colX(), headY(), 24, 24)) { close(); return true; }
        if (super.mouseClicked(click, doubled)) return true;
        if (click.button() != 0) return false;
        List<LevelSummary> list = visible();
        int x = colX(), w = colW(), by = barY();
        if (Draw.hit(mx, my, x, by, newW(), BAR_H)) { newWorld(); return true; }
        if (Draw.hit(mx, my, x + newW() + 8, by, moreW(), BAR_H)) { TempestScreens.openVanilla(client, new SelectWorldScreen(this)); return true; }
        int pw = Math.min(150, w - newW() - moreW() - 24), px = x + w - pw;
        if (Draw.hit(mx, my, px, by, pw, BAR_H)) {
            if (selected >= 0 && selected < list.size()) play(list.get(selected));
            return true;
        }
        if (hero() && Draw.hit(mx, my, x, heroY(), w, HERO_H)) { play(worlds.get(0)); return true; }
        int lt = listTop();
        if (my >= lt && my < lt + listH()) {
            for (int i = 0; i < list.size(); i++) {
                int ry = lt + i * PITCH - (int) Math.round(scroll);
                if (!Draw.hit(mx, my, x, ry, w, ROW)) continue;
                int bw = 58, bx = x + w - 10 - bw, byy = ry + (ROW - 22) / 2;
                if (Draw.hit(mx, my, bx, byy, bw, 22)) { play(list.get(i)); return true; }
                if (Draw.hit(mx, my, bx - 26, byy, 22, 22)) { edit(list.get(i)); return true; }
                long now = System.currentTimeMillis();
                if (selected == i && now - lastClickMs < 400) play(list.get(i));
                selected = i;
                lastClickMs = now;
                return true;
            }
        }
        boolean onSearch = Draw.hit(mx, my, searchX(), headY(), searchW(), 24);
        search.setFocused(onSearch);
        if (onSearch) setFocused(search);
        return onSearch;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        scrollTarget = Math.max(0, Math.min(maxScroll(), scrollTarget - vertical * 34));
        return true;
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        if (super.keyPressed(input)) return true;
        List<LevelSummary> list = visible();
        int k = input.key();
        if (k == GLFW.GLFW_KEY_ENTER || k == GLFW.GLFW_KEY_KP_ENTER) {
            if (selected >= 0 && selected < list.size()) { play(list.get(selected)); return true; }
            if (hero()) { play(worlds.get(0)); return true; }
        }
        if (k == GLFW.GLFW_KEY_DOWN && !list.isEmpty()) { selected = Math.min(list.size() - 1, selected + 1); reveal(); return true; }
        if (k == GLFW.GLFW_KEY_UP && !list.isEmpty()) { selected = Math.max(0, selected - 1); reveal(); return true; }
        return false;
    }

    private void reveal() {
        double top = selected * PITCH, bottom = top + ROW;
        if (top < scrollTarget) scrollTarget = top;
        else if (bottom > scrollTarget + listH()) scrollTarget = bottom - listH();
    }

    @Override public boolean shouldPause() { return false; }

    @Override
    public void close() {
        if (client != null) client.setScreen(parent);
    }
}
