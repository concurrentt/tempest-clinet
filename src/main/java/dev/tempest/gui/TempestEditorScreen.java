package dev.tempest.gui;

import dev.tempest.TempestConfig;
import dev.tempest.modules.ParticleFilterModule;
import dev.tempest.util.CustomPack;
import dev.tempest.util.PackLooks;
import dev.tempest.util.PackLooks.Category;
import dev.tempest.util.PackLooks.Img;
import dev.tempest.util.PackLooks.Look;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.input.KeyInput;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.resource.ResourcePackProfile;
import net.minecraft.sound.SoundEvent;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Tempest Editor: a pack editor. The hub shows the groups (PvP, Blocks, Gear, HUD, Misc, Effects, Sounds) and
 * shortcuts; a group page has its categories down the side and a grid of looks for the chosen one: Vanilla, Custom
 * (pick a colour, or drop a screenshot to copy its colour), twelve colour styles, and the same textures from any pack
 * in your resourcepacks folder. Pick looks, then Apply writes them into the "Tempest Custom" pack and reloads.
 */
public class TempestEditorScreen extends Screen {
    private static final int CARD_W = 62, CARD_H = 72, GAP = 6, SIDE_W = 150;

    private final Screen parent;
    private final long openedAt = System.nanoTime();
    private int group = -1;                 // -1 = hub
    private Category cat;
    private final Map<String, Look> pending = new LinkedHashMap<>();
    private double scroll, scrollTarget;
    private String status = "";
    private long statusAt, deleteArmedAt;

    // previews for the open category
    private final Map<String, Identifier> previews = new HashMap<>();
    private final Map<String, int[]> previewSize = new HashMap<>();
    private List<ResourcePackProfile> packs = new ArrayList<>();
    private static int texCounter;

    // custom colour picker
    private boolean picker;
    private float ph, ps = 0.8f, pv = 0.9f;
    private int pickDrag;

    public TempestEditorScreen(Screen parent) {
        super(Text.literal("Tempest Editor"));
        this.parent = parent;
        for (var e : PackLooks.applied().entrySet()) pending.put(e.getKey(), e.getValue());
        if (PackLooks.repairGuiOnce()) flash("Fixed your inventory look: it's solid now (reloading textures\u2026)");
    }

    private Look pendingLook(Category c) { return pending.getOrDefault(c.id(), Look.VANILLA); }

    private boolean dirty() {
        if (PackLooks.soundsDirty) return true;
        for (Category c : PackLooks.CATEGORIES) if (!PackLooks.same(pendingLook(c), PackLooks.appliedLook(c.id()))) return true;
        return false;
    }

    private boolean groupChanged(int g) {
        for (Category c : PackLooks.inGroup(PackLooks.GROUPS[g])) {
            Look l = PackLooks.appliedLook(c.id());
            if (l.changed()) return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- layout
    private int winW() { return Math.min(width - 16, 720); }
    private int winH() { return Math.min(height - 16, 400); }
    private int x0() { return (width - winW()) / 2; }
    private int y0() { return (height - winH()) / 2; }
    private int mainX() { return x0() + 10 + SIDE_W + 10; }
    private int mainW() { return x0() + winW() - 10 - mainX(); }
    private int gridY() { return y0() + 36 + (cat != null && cat.isSound() ? 22 : 42); }
    private int gridH() { return y0() + winH() - 40 - gridY(); }
    private int cols() { return Math.max(1, (mainW() + GAP) / (CARD_W + GAP)); }

    // ---------------------------------------------------------------- the looks offered for a category
    private record Option(String key, String name, String tag, int tagColor) { }

    private List<Option> options() {
        List<Option> out = new ArrayList<>();
        out.add(new Option("Vanilla", "Vanilla", "VANILLA", 0xFF9DA2B3));
        if (cat.isSound()) {
            String up = dev.tempest.util.CustomSounds.name(cat.id());
            out.add(new Option(PackLooks.UPLOAD, up == null ? "Upload…" : up, up == null ? "UPLOAD .OGG" : "YOURS", 0xFFB48CFF));
            for (PackLooks.SoundOption s : PackLooks.SOUNDS) out.add(new Option(s.name(), s.name(), "SOUND", 0xFF6FD3FF));
            return out;
        }
        out.add(new Option("Custom", "Custom", "PICK", 0xFFB48CFF));
        for (PackLooks.Style s : PackLooks.STYLES) out.add(new Option(s.name(), s.name(), "STYLE", 0xFFFFC94A));
        for (ResourcePackProfile p : packs) out.add(new Option("pack:" + p.getId(), p.getDisplayName().getString(), "PACK", 0xFF5EE0E0));
        return out;
    }

    private void openCategory(Category c) {
        clearPreviews();
        cat = c;
        picker = false;
        scroll = scrollTarget = 0;
        packs = c.isSound() ? new ArrayList<>() : PackLooks.packsWith(c);
        if (!c.isSound()) {
            Img base = PackLooks.base(c.previewId());
            if (base != null) buildPreviews(base.crop(c.region(), regionRef(c)));
        }
    }

    /** Width of the vanilla texture a category's preview region is measured on (HD packs get it scaled up). */
    private static int regionRef(Category c) { return c.region() == null ? 0 : c.id().equals("gui") ? 256 : 64; }

    private void buildPreviews(Img base) {
        register("Vanilla", base);
        for (PackLooks.Style s : PackLooks.STYLES) register(s.name(), recolored(base, s));
        register("Custom", recolored(base, PackLooks.custom(pendingLook(cat).color())));
        for (ResourcePackProfile p : packs) {
            Img img = PackLooks.solidify(cat, cat.previewId(), PackLooks.fromPack(p.getId(), cat.previewId()));
            if (img != null) register("pack:" + p.getId(), img.crop(cat.region(), regionRef(cat)));
        }
    }

    private static Img recolored(Img base, PackLooks.Style s) {
        int[] px = base.px().clone();
        for (int i = 0; i < px.length; i++) px[i] = PackLooks.recolor(px[i], s);
        return new Img(base.w(), base.h(), px);
    }

    private void register(String key, Img img) {
        MinecraftClient c = MinecraftClient.getInstance();
        Identifier old = previews.remove(key);
        if (old != null) c.getTextureManager().destroyTexture(old);
        if (img == null || img.w() <= 0) return;
        NativeImage n = new NativeImage(img.w(), img.h(), true);
        for (int y = 0; y < img.h(); y++) for (int x = 0; x < img.w(); x++) n.setColorArgb(x, y, img.px()[y * img.w() + x]);
        Identifier id = Identifier.of("tempest", "dynamic/editor_" + (texCounter++));
        c.getTextureManager().registerTexture(id, new NativeImageBackedTexture(() -> "Tempest editor preview", n));
        previews.put(key, id);
        previewSize.put(key, new int[]{img.w(), img.h()});
    }

    private void refreshCustomPreview() {
        if (cat == null || cat.isSound()) return;
        Img base = PackLooks.base(cat.previewId());
        if (base != null) register("Custom", recolored(base.crop(cat.region(), regionRef(cat)), PackLooks.custom(pendingLook(cat).color())));
    }

    private void clearPreviews() {
        MinecraftClient c = MinecraftClient.getInstance();
        for (Identifier id : previews.values()) c.getTextureManager().destroyTexture(id);
        previews.clear();
        previewSize.clear();
    }

    private void flash(String s) { status = s; statusAt = System.currentTimeMillis(); }

    @Override
    protected void init() {
        // coming back from the painter or a reload: the preview textures were freed
        if (cat != null && previews.isEmpty()) {
            Category c = cat;
            openCategory(c);
        }
    }

    // ---------------------------------------------------------------- render
    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) { }

    @Override
    public boolean shouldPause() { return false; }

    @Override
    public void render(DrawContext ctx, int mx, int my, float delta) {
        scroll += (scrollTarget - scroll) * 0.35;
        float e = MenuKit.ease((System.nanoTime() - openedAt) / 1e9f / 0.25f);
        if (client != null && client.world == null) Draw.menuBackground(ctx, width, height);
        else ctx.fill(0, 0, width, height, MenuKit.fa(0xA8000000, e));
        if (group < 0) renderHub(ctx, textRenderer, mx, my, e);
        else renderGroup(ctx, textRenderer, mx, my);
        super.render(ctx, mx, my, delta);
    }

    // ----- hub
    private static final String[][] SHORTCUTS = {{"gear", "Configs"}, {"layers", "My Packs"}, {"wings", "Cosmetics"}, {"brush", "Painter"}};
    /** One simple line icon per group (Icons atlas, tinted), same order as PackLooks.GROUPS. */
    private static final String[] GROUP_ICONS = {"crosshair", "cube", "chestplate", "layout", "board", "grid", "sparkles", "note"};
    /** Each group's colour (group page header wash). */
    private static final int[] GROUP_GLOW = {0xFF5C6C, 0x7BD651, 0x5EE6FF, 0xFFD34D, 0x4DE0B8, 0xB06CFF, 0xFFB347, 0x5AB4FF};

    private static String groupIcon(int g) { return GROUP_ICONS[Math.max(0, Math.min(g, GROUP_ICONS.length - 1))]; }

    // hub layout: one glass panel - header, a grid of group cards (4 per row), a divider, a row of quick links
    private static final int HUB_PAD = 16, CARD_GAP = 10, GCARD_H = 66, LINK_H = 24, HUB_HEAD = 44;
    private int hubCols() { return hubW() >= 460 ? 4 : 3; }
    private int hubRows() { return (PackLooks.GROUPS.length + hubCols() - 1) / hubCols(); }
    private int hubW() { return Math.min(width - 32, 560); }
    private int hubH() { return HUB_HEAD + hubRows() * (GCARD_H + CARD_GAP) - CARD_GAP + 34 + LINK_H + 30; }
    private int hubX() { return (width - hubW()) / 2; }
    private int hubY() { return Math.max(8, (height - hubH()) / 2); }
    private int cardW() { return (hubW() - 2 * HUB_PAD - (hubCols() - 1) * CARD_GAP) / hubCols(); }

    /** {x, y, w, h} of group card i; a short last row is centred. */
    private int[] cardRect(int i) {
        int cols = hubCols(), cw = cardW(), row = i / cols, col = i % cols;
        int inRow = Math.min(cols, PackLooks.GROUPS.length - row * cols);
        int rowW = inRow * cw + (inRow - 1) * CARD_GAP;
        int x = hubX() + (hubW() - rowW) / 2 + col * (cw + CARD_GAP);
        int y = hubY() + HUB_HEAD + row * (GCARD_H + CARD_GAP);
        return new int[]{x, y, cw, GCARD_H};
    }

    private int linksY() { return hubY() + HUB_HEAD + hubRows() * (GCARD_H + CARD_GAP) - CARD_GAP + 30; }

    /** {x, y, w, h} of quick link i: the four share the panel width evenly. */
    private int[] linkRect(int i) {
        int n = SHORTCUTS.length, inner = hubW() - 2 * HUB_PAD;
        int lw = (inner - (n - 1) * 8) / n;
        return new int[]{hubX() + HUB_PAD + i * (lw + 8), linksY(), lw, LINK_H};
    }

    /** The hub: a glass panel with the groups as roomy cards and the shortcuts underneath. */
    private void renderHub(DrawContext ctx, TextRenderer tr, int mx, int my, float e) {
        int x = hubX(), y = hubY(), w = hubW(), h = hubH();
        Draw.shadow(ctx, x, y, w, h, 12, 12);
        Draw.glass(ctx, x, y, w, h, 12, MenuKit.fa(0xE40F1117, e), MenuKit.fa(0x40FFFFFF, e));
        Draw.roundRectV(ctx, x + 1, y + 1, w - 2, 38, 11, MenuKit.fa(Draw.withAlpha(Draw.accent(), 0x24), e), Draw.withAlpha(Draw.accent(), 0x00));
        Draw.text(ctx, tr, Draw.bold("Tempest Editor"), x + HUB_PAD, y + 12, MenuKit.fa(0xFFFFFFFF, e), false);
        Draw.text(ctx, tr, "Pick what you want to restyle", x + HUB_PAD, y + 24, MenuKit.fa(0xFF8B90A0, e), false);
        boolean dirty = dirty();
        if (dirty) {
            String st = "● Not applied yet";
            Draw.text(ctx, tr, st, x + w - HUB_PAD - Draw.textW(tr, st), y + 18, MenuKit.fa(0xFFFFD27A, e), false);
        }

        int accent = Draw.withAlpha(Draw.accent(), 0xFF);
        for (int i = 0; i < PackLooks.GROUPS.length; i++) {
            int[] r = cardRect(i);
            boolean hv = Draw.hit(mx, my, r[0], r[1], r[2], r[3]);
            float p = Draw.hoverProgress("ed_card" + i, hv);
            Draw.panel(ctx, r[0], r[1] - Math.round(p * 2), r[2], r[3], 8,
                    MenuKit.fa(Draw.lerpColor(0xB0171920, 0xE0222531, p), e),
                    MenuKit.fa(Draw.lerpColor(0x24FFFFFF, Draw.withAlpha(Draw.accent(), 0xC0), p), e));
            int cy = r[1] - Math.round(p * 2);
            Icons.draw(ctx, groupIcon(i), r[0] + r[2] / 2 - 10, cy + 14, 20, MenuKit.fa(Draw.lerpColor(0xFFB8BDCC, accent, p), e));
            Draw.centered(ctx, tr, Draw.trim(tr, PackLooks.GROUPS[i], r[2] - 12), r[0] + r[2] / 2, cy + 42,
                    MenuKit.fa(Draw.lerpColor(0xFFD6D9E2, 0xFFFFFFFF, p), e));
            if (groupChanged(i)) Draw.roundRect(ctx, r[0] + r[2] - 10, cy + 6, 4, 4, 2, MenuKit.fa(accent, e));
        }

        int ly = linksY();
        Draw.hairline(ctx, x + HUB_PAD, ly - 16, w - 2 * HUB_PAD, 0xFFFFFF, 0x30);
        for (int i = 0; i < SHORTCUTS.length; i++) {
            int[] r = linkRect(i);
            boolean hv = Draw.hit(mx, my, r[0], r[1], r[2], r[3]);
            float p = Draw.hoverProgress("ed_link" + i, hv);
            Draw.panel(ctx, r[0], r[1], r[2], r[3], 6,
                    MenuKit.fa(Draw.lerpColor(0x80181A22, 0xD0262935, p), e),
                    MenuKit.fa(Draw.lerpColor(0x26FFFFFF, 0x60FFFFFF, p), e));
            String label = SHORTCUTS[i][1];
            int cw = 12 + 6 + Draw.textW(tr, label), cx = r[0] + (r[2] - cw) / 2;
            Icons.draw(ctx, SHORTCUTS[i][0], cx, r[1] + (r[3] - 12) / 2, 12, MenuKit.fa(Draw.lerpColor(0xFF9AA0B2, 0xFFFFFFFF, p), e));
            Draw.text(ctx, tr, label, cx + 18, r[1] + (r[3] - 8) / 2, MenuKit.fa(Draw.lerpColor(0xFFC8CCD8, 0xFFFFFFFF, p), e), false);
        }

        boolean recent = System.currentTimeMillis() - statusAt < 8000 && !status.isEmpty();
        if (recent) Draw.centered(ctx, tr, Draw.trim(tr, status, w - 24), x + w / 2, y + h - 16, MenuKit.fa(0xCCFFFFFF, e));
        Draw.text(ctx, tr, "Esc to close", 8, height - 14, 0x80FFFFFF, false);
    }

    /** Draws an item centred on (cx, cy) at a scale. */
    private static void item(DrawContext ctx, Item it, int cx, int cy, float scale) {
        ctx.getMatrices().pushMatrix();
        ctx.getMatrices().translate(cx, cy);
        ctx.getMatrices().scale(scale, scale);
        ctx.drawItem(new ItemStack(it), -8, -8);
        ctx.getMatrices().popMatrix();
    }

    // ----- group page
    private void renderGroup(DrawContext ctx, TextRenderer tr, int mx, int my) {
        int x = x0(), y = y0(), w = winW(), h = winH();
        Draw.shadow(ctx, x, y, w, h, 10, 12);
        Draw.glass(ctx, x, y, w, h, 10, 0xE40F1117, 0x40FFFFFF);
        int gc = 0xFF000000 | GROUP_GLOW[Math.min(group, GROUP_GLOW.length - 1)];
        // header: a soft wash of the group's colour fading down from the top edge
        Draw.roundRectV(ctx, x + 1, y + 1, w - 2, 34, 9, Draw.withAlpha(gc, 0x2C), Draw.withAlpha(gc, 0x00));
        TempestLoading.drawGlow(ctx, x + 72, y + 16, 46, GROUP_GLOW[Math.min(group, GROUP_GLOW.length - 1)], 0.28f);
        boolean backHv = Draw.hit(mx, my, x + 10, y + 7, 46, 18);
        Draw.panel(ctx, x + 10, y + 7, 46, 18, 5, backHv ? 0xEC2A2C33 : 0xD81A1B20, 0x40FFFFFF);
        Draw.centered(ctx, tr, "< Back", x + 33, y + 12, 0xFFE4E6EC);
        Icons.draw(ctx, groupIcon(group), x + 64, y + 8, 16, 0xFFFFFFFF);
        Draw.text(ctx, tr, Draw.bold(PackLooks.GROUPS[group]), x + 84, y + 7, 0xFFFFFFFF, false);
        Draw.text(ctx, tr, "Pick a look, then press Apply", x + 84, y + 17, 0xFF8B90A0, false);
        boolean dirty = dirty();
        String st = dirty ? "● Not applied yet" : "✔ Everything applied";
        int stW = Draw.textW(tr, st) + 14, stC = dirty ? 0xFFFFD27A : 0xFF6AF09A;
        Draw.panel(ctx, x + w - 10 - stW, y + 8, stW, 16, 8, Draw.withAlpha(stC, 0x1E), Draw.withAlpha(stC, 0x60));
        Draw.text(ctx, tr, st, x + w - 10 - stW + 7, y + 12, stC, false);
        Draw.hairline(ctx, x + 10, y + 30, w - 20, gc & 0xFFFFFF, 0x50);

        // sidebar
        List<Category> cats = PackLooks.inGroup(PackLooks.GROUPS[group]);
        Draw.panel(ctx, x + 7, y + 33, SIDE_W + 6, h - 33 - 42, 7, 0x50090A0F, 0x18FFFFFF);
        for (int i = 0; i < cats.size(); i++) {
            Category c = cats.get(i);
            int ry = y + 36 + i * 22;
            boolean sel = c == cat, hv = Draw.hit(mx, my, x + 10, ry, SIDE_W, 20);
            float sp = Draw.hoverProgress("ed_side" + group + "_" + i, sel || hv);
            if (sp > 0.01f) Draw.panel(ctx, x + 10, ry, SIDE_W, 20, 5,
                    sel ? Draw.withAlpha(Draw.lerpColor(0xFF262A38, gc, 0.18f), 0xD0) : Draw.withAlpha(0xFF262A38, Math.round(0x60 * sp)),
                    sel ? Draw.withAlpha(gc, 0x70) : Draw.withAlpha(0xFFFFFFFF, Math.round(0x30 * sp)));
            if (sel) Draw.roundRect(ctx, x + 10, ry + 4, 2, 12, 1, gc);
            item(ctx, c.icon(), x + 21, ry + 10, 0.75f);
            Draw.text(ctx, tr, Draw.ellipsize(tr, c.name(), SIDE_W - 34), x + 32, ry + 6, sel ? 0xFFFFFFFF : 0xFFC9CCD6, false);
            Look l = PackLooks.appliedLook(c.id());
            if (l.changed()) Draw.circle(ctx, x + SIDE_W + 3, ry + 10, 2, Draw.accent());
        }
        if (cat == null) return;

        // title row
        int mx0 = mainX(), mw = mainW(), ty = y + 37;
        Look look = pendingLook(cat);
        Draw.text(ctx, tr, Draw.bold(cat.name()), mx0, ty + 4, 0xFFFFFFFF, false);
        String sel = "selected: " + displayName(look.look());
        Draw.text(ctx, tr, sel, mx0 + Draw.textW(tr, Draw.bold(cat.name())) + 10, ty + 4, Draw.withAlpha(Draw.accent(), 0xFF), false);
        int rx = mx0 + mw;
        if (!cat.isSound()) {
            rx -= 18;
            boolean hv = Draw.hit(mx, my, rx, ty, 18, 16);
            Draw.panel(ctx, rx, ty, 18, 16, 4, hv ? 0xEC2A2C33 : 0xD81A1B20, 0x40FFFFFF);
            Icons.draw(ctx, "pencil", rx + 4, ty + 3, 10, 0xFFFFD27A);
        }
        String tg = toggleLabel();
        if (tg != null) {
            boolean on = toggleOn();
            rx -= 34;
            Draw.toggle(ctx, rx, ty + 1, Draw.hoverProgress("ed_tg_" + cat.id(), on));
            Draw.text(ctx, tr, tg, rx - 6 - Draw.textW(tr, tg), ty + 4, 0xFFE4E6EC, false);
        }
        // drop zone
        if (!cat.isSound()) {
            int dy = ty + 20;
            int dw = dropW();
            Draw.panel(ctx, mx0, dy, dw, 16, 4, 0x60181A22, Draw.withAlpha(Draw.accent(), 0x60));
            Draw.text(ctx, tr, Draw.ellipsize(tr, "↓ Drop a screenshot here to copy its colour onto " + cat.name(), dw - 70), mx0 + 6, dy + 4, 0xFFC9CCD6, false);
            boolean hv = Draw.hit(mx, my, mx0 + dw - 58, dy + 1, 56, 14);
            Draw.panel(ctx, mx0 + dw - 58, dy + 1, 56, 14, 4, hv ? 0xEC2A2C33 : 0xD81A1B20, 0x40FFFFFF);
            Draw.centered(ctx, tr, "Choose…", mx0 + dw - 30, dy + 4, 0xFFE4E6EC);
            if (hasOpacity()) drawOpacity(ctx, tr, dy, mx, my);
        }

        // grid
        List<Option> opts = options();
        int gy = gridY(), gh = gridH(), gx = mx0;
        ctx.enableScissor(mx0 - 2, gy - 2, mx0 + mw + 2, gy + gh + 2);
        for (int i = 0; i < opts.size(); i++) {
            Option o = opts.get(i);
            int cx = gx + (i % cols()) * (CARD_W + GAP), cy = gy + (i / cols()) * (CARD_H + GAP) - (int) Math.round(scroll);
            if (cy + CARD_H < gy - 4 || cy > gy + gh + 4) continue;
            boolean selected = look.look().equals(o.key), hv = Draw.hit(mx, my, cx, cy, CARD_W, CARD_H) && my >= gy && my < gy + gh;
            float p = Draw.hoverProgress("ed_card" + cat.id() + i, hv);
            cy -= Math.round(p * 1.5f);   // hovered cards lift a little
            if (selected) Draw.ring(ctx, cx - 2, cy - 2, CARD_W + 4, CARD_H + 4, 8, Draw.withAlpha(gc, 0x55));
            Draw.roundRectV(ctx, cx, cy, CARD_W, CARD_H, 6, Draw.lerpColor(0xB02A2D38, 0xE03A3E4D, p), Draw.lerpColor(0xB01A1C24, 0xE0262935, p));
            Draw.ring(ctx, cx, cy, CARD_W, CARD_H, 6,
                    selected ? Draw.withAlpha(gc, 0xF0) : Draw.lerpColor(0x30FFFFFF, 0x80FFFFFF, p));
            Draw.roundRect(ctx, cx + (CARD_W - 46) / 2, cy + 2, 46, 46, 5, 0x50000000);
            drawThumb(ctx, o, cx + (CARD_W - 40) / 2, cy + 5, 40);
            Draw.centered(ctx, tr, Draw.ellipsize(tr, o.name, CARD_W - 4), cx + CARD_W / 2, cy + 48, 0xFFFFFFFF);
            ctx.getMatrices().pushMatrix();
            ctx.getMatrices().translate(cx + CARD_W / 2f, cy + 60);
            ctx.getMatrices().scale(0.8f, 0.8f);
            Draw.spaced(ctx, tr, o.tag, 0, 0, o.tagColor, true, 1);
            ctx.getMatrices().popMatrix();
            if (selected) {
                Draw.circle(ctx, cx + CARD_W - 7, cy + 7, 6, 0x60000000);
                Draw.circle(ctx, cx + CARD_W - 7, cy + 7, 5, 0xFF2FA866);
                Draw.centered(ctx, tr, "✔", cx + CARD_W - 7, cy + 3, 0xFFFFFFFF);
            }
        }
        ctx.disableScissor();
        MenuKit.listFades(ctx, mx0, gy, mw, gh, scroll, maxScroll());

        // bottom bar
        int by = y + h - 30;
        Draw.hairline(ctx, x + 10, by - 6, w - 20, 0xFFFFFF, 0x28);
        String[] labels = {"Packs Folder", "Delete", "Reset", "Close"};
        int bx = x + w - 10 - 86;
        boolean canApply = dirty;
        MenuKit.flatButton(ctx, tr, "ed_apply", bx, by, 86, 22, null, "✔ Apply", MenuKit.GREEN, Draw.hit(mx, my, bx, by, 86, 22), canApply, 1f);
        for (int i = labels.length - 1; i >= 0; i--) {
            String lb = i == 1 && System.currentTimeMillis() - deleteArmedAt < 4000 ? "Sure? Click again" : labels[i];
            int bw2 = Draw.textW(tr, lb) + 16;
            bx -= bw2 + 6;
            MenuKit.flatButton(ctx, tr, "ed_btn" + i, bx, by, bw2, 22, null, lb, MenuKit.OUTLINE, Draw.hit(mx, my, bx, by, bw2, 22), true, 1f);
        }
        if (System.currentTimeMillis() - statusAt < 6000 && !status.isEmpty()) {
            Draw.text(ctx, tr, Draw.ellipsize(tr, status, bx - x - 24), x + 14, by + 7, 0xFFB8F5C8, false);
        }

        if (picker) drawPicker(ctx, tr, mx, my);
    }

    private String displayName(String key) {
        if (key.startsWith("pack:")) {
            for (ResourcePackProfile p : packs) if (("pack:" + p.getId()).equals(key)) return p.getDisplayName().getString();
            return key.substring(10);
        }
        return key;
    }

    private void drawThumb(DrawContext ctx, Option o, int x, int y, int s) {
        if (cat.isSound()) {
            boolean up = o.key.equals(PackLooks.UPLOAD);
            String ic = o.key.equals("Muted") ? "power" : up && dev.tempest.util.CustomSounds.file(cat.id()) == null ? "plus" : "note";
            Icons.draw(ctx, ic, x + s / 2 - 12, y + s / 2 - 12, 24, o.key.equals("Vanilla") ? 0xB0FFFFFF : up ? 0xFFD9C8FF : 0xFFFFFFFF);
            return;
        }
        Identifier id = previews.get(o.key);
        int[] d = previewSize.get(o.key);
        if (id == null || d == null) { Icons.draw(ctx, "layers", x + s / 2 - 10, y + s / 2 - 10, 20, 0x70FFFFFF); return; }
        float k = Math.min(s / (float) d[0], s / (float) d[1]);
        int w = Math.max(1, Math.round(d[0] * k)), h = Math.max(1, Math.round(d[1] * k));
        int cs = 4;
        for (int yy = 0; yy * cs < h; yy++) for (int xx = 0; xx * cs < w; xx++)
            ctx.fill(x + (s - w) / 2 + xx * cs, y + (s - h) / 2 + yy * cs, x + (s - w) / 2 + Math.min(w, (xx + 1) * cs),
                    y + (s - h) / 2 + Math.min(h, (yy + 1) * cs), ((xx + yy) & 1) == 0 ? 0x30FFFFFF : 0x18FFFFFF);
        ctx.drawTexture(RenderPipelines.GUI_TEXTURED, id, x + (s - w) / 2, y + (s - h) / 2, 0f, 0f, w, h, d[0], d[1], d[0], d[1], 0xFFFFFFFF);
        if (o.key.equals("Custom")) Draw.roundRect(ctx, x + s - 9, y + s - 9, 9, 9, 3, 0xFF000000 | pendingLook(cat).color());
    }

    private double maxScroll() {
        int rows = (options().size() + cols() - 1) / cols();
        return Math.max(0, rows * (CARD_H + GAP) - GAP - gridH());
    }

    // ----- see-through GUIs: opacity slider next to the screenshot drop zone
    private static final int OP_W = 146;
    private boolean opDrag;

    private boolean hasOpacity() { return cat != null && "clear".equals(cat.toggle()); }
    private int dropW() { return mainW() - (hasOpacity() ? OP_W + 6 : 0); }
    private int opX() { return mainX() + mainW() - OP_W; }
    private int opTrackX() { return opX() + 50; }
    private static final int OP_TRACK = 60;

    private void drawOpacity(DrawContext ctx, TextRenderer tr, int y, int mx, int my) {
        Look l = pendingLook(cat);
        boolean on = l.clear();
        int x = opX();
        Draw.panel(ctx, x, y, OP_W, 16, 4, on ? 0x80181A22 : 0x50181A22, on ? Draw.withAlpha(Draw.accent(), 0x80) : 0x30FFFFFF);
        Draw.text(ctx, tr, "Opacity", x + 6, y + 4, on ? 0xFFE4E6EC : 0x80E4E6EC, false);
        int tx = opTrackX(), ty = y + 6;
        Draw.roundRect(ctx, tx, ty, OP_TRACK, 4, 2, on ? 0xFF3A4254 : 0x803A4254);
        int fw = Math.round(OP_TRACK * (l.opacity() - 5) / 95f);
        if (fw > 0) Draw.roundRect(ctx, tx, ty, Math.max(4, fw), 4, 2, on ? Draw.accent() : Draw.withAlpha(Draw.accent(), 0x60));
        boolean hv = Draw.hit(mx, my, tx - 4, y, OP_TRACK + 8, 16);
        if (on && (hv || opDrag)) Draw.circle(ctx, tx + fw, ty + 2, 7, Draw.withAlpha(Draw.accent(), 0x40));
        Draw.circle(ctx, tx + fw, ty + 2, 5, on ? 0xFFFFFFFF : 0x90FFFFFF);
        String v = l.opacity() + "%";
        Draw.text(ctx, tr, v, x + OP_W - 6 - Draw.textW(tr, v), y + 4, on ? Draw.accent() | 0xFF000000 : 0x80FFFFFF, false);
    }

    /** Sets the opacity from the mouse (and switches Transparent on, since that's what you're adjusting). */
    private void dragOpacity(double mx) {
        int pct = 5 + (int) Math.round(Math.max(0, Math.min(1, (mx - opTrackX()) / (double) OP_TRACK)) * 95);
        pct = Math.round(pct / 5f) * 5;
        pending.put(cat.id(), pendingLook(cat).withClear(true).withOpacity(pct));
    }

    // ----- toggles
    private String toggleLabel() {
        if (cat == null || cat.toggle() == null) return null;
        return switch (cat.toggle()) {
            case "explosions" -> "Explosion Particles";
            case "glint" -> "Enchant Glint";
            case "invert" -> "Invert colours";
            case "clear" -> "Transparent";
            default -> null;
        };
    }

    private boolean toggleOn() {
        return switch (cat.toggle()) {
            case "explosions" -> ParticleFilterModule.explosionsShown();
            case "glint" -> !pendingLook(cat).glintOff();
            case "invert" -> PackLooks.invertCrosshair();
            case "clear" -> pendingLook(cat).clear();
            default -> false;
        };
    }

    private void flipToggle() {
        switch (cat.toggle()) {
            case "explosions" -> { ParticleFilterModule.setExplosionsShown(!ParticleFilterModule.explosionsShown()); TempestConfig.save(); }
            case "glint" -> pending.put(cat.id(), pendingLook(cat).withGlintOff(!pendingLook(cat).glintOff()));
            case "invert" -> PackLooks.setInvertCrosshair(!PackLooks.invertCrosshair());
            case "clear" -> pending.put(cat.id(), pendingLook(cat).withClear(!pendingLook(cat).clear()));
            default -> { }
        }
    }

    // ----- custom colour picker
    private int pkX() { return mainX() + mainW() / 2 - 80; }
    private int pkY() { return gridY() + 10; }

    private void drawPicker(DrawContext ctx, TextRenderer tr, int mx, int my) {
        int x = pkX(), y = pkY(), w = 160, h = 128;
        Draw.shadow(ctx, x, y, w, h, 8, 10);
        Draw.panel(ctx, x, y, w, h, 8, 0xF8121419, 0x60FFFFFF);
        Draw.text(ctx, tr, "Custom colour", x + 8, y + 7, 0xFFFFFFFF, false);
        int sx = x + 8, sy = y + 20, sw = w - 16, sh = 60;
        int hueRgb = Draw.hsvToRgb(ph, 1f, 1f) & 0xFFFFFF;
        for (int i = 0; i < sw; i++) {
            int top = 0xFF000000 | Draw.lerpColor(0xFFFFFFFF, 0xFF000000 | hueRgb, i / (float) (sw - 1));
            ctx.fillGradient(sx + i, sy, sx + i + 1, sy + sh, top, 0xFF000000);
        }
        Draw.ring(ctx, sx + Math.round(ps * (sw - 1)) - 3, sy + Math.round((1 - pv) * (sh - 1)) - 3, 7, 7, 3, 0xFFFFFFFF);
        int hy = sy + sh + 5;
        for (int i = 0; i < sw; i++) ctx.fill(sx + i, hy, sx + i + 1, hy + 8, 0xFF000000 | Draw.hsvToRgb(i / (float) sw, 1f, 1f));
        int hx = sx + Math.round(ph * (sw - 1));
        ctx.fill(hx - 1, hy - 2, hx + 2, hy + 10, 0xFFFFFFFF);
        int col = 0xFF000000 | Draw.hsvToRgb(ph, ps, pv);
        Draw.roundRect(ctx, x + 8, y + h - 22, 16, 14, 3, col);
        Draw.text(ctx, tr, String.format(Locale.ROOT, "#%06X", col & 0xFFFFFF), x + 28, y + h - 19, 0xFFE4E6EC, false);
        MenuKit.flatButton(ctx, tr, "ed_pk_ok", x + w - 50, y + h - 24, 42, 18, null, "Done", MenuKit.GREEN, Draw.hit(mx, my, x + w - 50, y + h - 24, 42, 18), true, 1f);
    }

    private boolean pickerClick(double mx, double my) {
        int x = pkX(), y = pkY(), w = 160, h = 128;
        if (!Draw.hit(mx, my, x, y, w, h)) { picker = false; return true; }
        if (Draw.hit(mx, my, x + w - 50, y + h - 24, 42, 18)) { picker = false; return true; }
        if (Draw.hit(mx, my, x + 8, y + 20, w - 16, 60)) { pickDrag = 1; pickerDrag(mx, my); return true; }
        if (Draw.hit(mx, my, x + 8, y + 83, w - 16, 12)) { pickDrag = 2; pickerDrag(mx, my); return true; }
        return true;
    }

    private void pickerDrag(double mx, double my) {
        int x = pkX() + 8, y = pkY() + 20, sw = 144;
        float fx = (float) Math.max(0, Math.min(1, (mx - x) / (sw - 1)));
        if (pickDrag == 1) { ps = fx; pv = 1f - (float) Math.max(0, Math.min(1, (my - y) / 59.0)); }
        else if (pickDrag == 2) ph = Math.min(0.999f, fx);
        else return;
        setCustom(Draw.hsvToRgb(ph, ps, pv) & 0xFFFFFF);
    }

    private void setCustom(int rgb) {
        pending.put(cat.id(), pendingLook(cat).withColor(rgb));
        refreshCustomPreview();
    }

    private void openPicker() {
        float[] hsv = Draw.rgbToHsv(pendingLook(cat).color());
        ph = hsv[0]; ps = hsv[1]; pv = hsv[2];
        picker = true;
    }

    // ---------------------------------------------------------------- input
    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        double mx = click.x(), my = click.y();
        if (group < 0) return clickHub(mx, my) || super.mouseClicked(click, doubled);
        if (picker && cat != null) return pickerClick(mx, my);
        int x = x0(), y = y0(), w = winW(), h = winH();
        if (Draw.hit(mx, my, x + 10, y + 7, 46, 18)) { clearPreviews(); cat = null; group = -1; return true; }
        List<Category> cats = PackLooks.inGroup(PackLooks.GROUPS[group]);
        for (int i = 0; i < cats.size(); i++) {
            if (Draw.hit(mx, my, x + 10, y + 36 + i * 22, SIDE_W, 20)) { openCategory(cats.get(i)); return true; }
        }
        // bottom bar
        int by = y + h - 30, bx = x + w - 10 - 86;
        if (Draw.hit(mx, my, bx, by, 86, 22)) { if (dirty()) flash(PackLooks.apply(pending)); return true; }
        String[] labels = {"Packs Folder", "Delete", "Reset", "Close"};
        for (int i = labels.length - 1; i >= 0; i--) {
            String lb = i == 1 && System.currentTimeMillis() - deleteArmedAt < 4000 ? "Sure? Click again" : labels[i];
            int bw2 = Draw.textW(textRenderer, lb) + 16;
            bx -= bw2 + 6;
            if (!Draw.hit(mx, my, bx, by, bw2, 22)) continue;
            switch (i) {
                case 0 -> net.minecraft.util.Util.getOperatingSystem().open(CustomPack.dir().getParent().toFile());
                case 1 -> {
                    if (System.currentTimeMillis() - deleteArmedAt < 4000) {
                        deleteArmedAt = 0;
                        try { PackLooks.deleteAll(); pending.clear(); flash("Deleted everything Tempest added - reloading…"); }
                        catch (Exception ex) { flash("Couldn't delete: " + ex.getMessage()); }
                    } else { deleteArmedAt = System.currentTimeMillis(); flash("Deletes every look and painting in \"" + CustomPack.NAME + "\""); }
                }
                case 2 -> { for (Category c : cats) pending.put(c.id(), Look.VANILLA); flash("Everything in " + PackLooks.GROUPS[group] + " set to Vanilla - press Apply"); }
                default -> close();
            }
            return true;
        }
        if (cat == null) return super.mouseClicked(click, doubled);
        int mx0 = mainX(), mw = mainW(), ty = y + 37;
        int rx = mx0 + mw;
        if (!cat.isSound()) {
            rx -= 18;
            if (Draw.hit(mx, my, rx, ty, 18, 16)) {
                if (client != null) client.setScreen(new TexturePainterScreen(this, cat.previewId()));
                return true;
            }
        }
        if (toggleLabel() != null) {
            rx -= 34;
            if (Draw.hit(mx, my, rx - 6 - Draw.textW(textRenderer, toggleLabel()), ty, Draw.textW(textRenderer, toggleLabel()) + 40, 16)) { flipToggle(); return true; }
        }
        if (!cat.isSound() && Draw.hit(mx, my, mx0 + dropW() - 58, ty + 21, 56, 14)) { chooseFile(); return true; }
        if (hasOpacity() && Draw.hit(mx, my, opTrackX() - 6, ty + 20, OP_TRACK + 12, 16)) { opDrag = true; dragOpacity(mx); return true; }
        // cards
        if (Draw.hit(mx, my, mx0, gridY(), mw, gridH())) {
            List<Option> opts = options();
            for (int i = 0; i < opts.size(); i++) {
                int cx = mx0 + (i % cols()) * (CARD_W + GAP), cy = gridY() + (i / cols()) * (CARD_H + GAP) - (int) Math.round(scroll);
                if (!Draw.hit(mx, my, cx, cy, CARD_W, CARD_H)) continue;
                Option o = opts.get(i);
                if (o.key.equals("Custom")) { pending.put(cat.id(), pendingLook(cat).withLook("Custom")); openPicker(); }
                else if (o.key.equals(PackLooks.UPLOAD)) {
                    // no file yet, or clicking your own sound again: pick a (new) .ogg file
                    boolean picked = PackLooks.UPLOAD.equals(pendingLook(cat).look());
                    if (dev.tempest.util.CustomSounds.file(cat.id()) == null || picked) { uploadSound(); return true; }
                    pending.put(cat.id(), pendingLook(cat).withLook(o.key));
                }
                else pending.put(cat.id(), pendingLook(cat).withLook(o.key));
                if (cat.isSound()) previewSound(o.key);
                return true;
            }
        }
        return super.mouseClicked(click, doubled);
    }

    private boolean clickHub(double mx, double my) {
        for (int i = 0; i < PackLooks.GROUPS.length; i++) {
            int[] r = cardRect(i);
            if (Draw.hit(mx, my, r[0], r[1], r[2], r[3])) {
                group = i;
                openCategory(PackLooks.inGroup(PackLooks.GROUPS[i]).get(0));
                return true;
            }
        }
        for (int i = 0; i < SHORTCUTS.length; i++) {
            int[] r = linkRect(i);
            if (!Draw.hit(mx, my, r[0], r[1], r[2], r[3]) || client == null) continue;
            switch (i) {
                case 0 -> client.setScreen(new ConfigsScreen(this));
                case 1 -> {
                    var mgr = client.getResourcePackManager();
                    List<String> before = new ArrayList<>(mgr.getEnabledIds());
                    client.setScreen(new net.minecraft.client.gui.screen.pack.PackScreen(mgr, m -> {
                        client.options.refreshResourcePacks(m);
                        client.setScreen(this);
                        if (!before.equals(new ArrayList<>(m.getEnabledIds()))) client.reloadResources();
                    }, client.getResourcePackDir(), Text.translatable("resourcePack.title")));
                }
                case 2 -> client.setScreen(new CosmeticsScreen(this, CosmeticsScreen.CAPES));
                default -> client.setScreen(new TexturePainterScreen(this));
            }
            return true;
        }
        return false;
    }

    /** Opens the file picker for your own .ogg; once it's in, it's selected and played. */
    private void uploadSound() {
        Category target = cat;
        flash("Pick an .ogg file…");
        dev.tempest.util.CustomSounds.choose(target.id(), err -> {
            if (err != null) { flash(err); return; }
            pending.put(target.id(), pendingLook(target).withLook(PackLooks.UPLOAD));
            PackLooks.soundsDirty = true;
            flash("Got it - press Apply to use " + dev.tempest.util.CustomSounds.name(target.id()));
            dev.tempest.util.CustomSounds.preview(target.id());
        });
    }

    private void previewSound(String key) {
        if (client == null) return;
        if (key.equals(PackLooks.UPLOAD)) { dev.tempest.util.CustomSounds.preview(cat.id()); return; }
        try {
            if (key.equals("Vanilla")) {
                dev.tempest.util.Keys.sound(SoundEvent.of(Identifier.ofVanilla(cat.events()[0])), 1f, 1f);
                return;
            }
            PackLooks.SoundOption o = PackLooks.soundOption(key);
            if (o == null || o.file() == null) return;
            SoundEvent ev = switch (key) {
                case "Orb" -> net.minecraft.sound.SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP;
                case "Ding" -> net.minecraft.sound.SoundEvents.ENTITY_ARROW_HIT_PLAYER;
                case "Pling" -> net.minecraft.sound.SoundEvents.BLOCK_NOTE_BLOCK_PLING.value();
                case "Bell" -> net.minecraft.sound.SoundEvents.BLOCK_NOTE_BLOCK_BELL.value();
                case "Hat" -> net.minecraft.sound.SoundEvents.BLOCK_NOTE_BLOCK_HAT.value();
                case "Pop" -> net.minecraft.sound.SoundEvents.ENTITY_ITEM_PICKUP;
                case "Click" -> net.minecraft.sound.SoundEvents.UI_BUTTON_CLICK.value();
                case "Bass" -> net.minecraft.sound.SoundEvents.BLOCK_NOTE_BLOCK_BASS.value();
                case "Snare" -> net.minecraft.sound.SoundEvents.BLOCK_NOTE_BLOCK_SNARE.value();
                case "Chime" -> net.minecraft.sound.SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME;
                default -> net.minecraft.sound.SoundEvents.ENTITY_PLAYER_LEVELUP;
            };
            dev.tempest.util.Keys.sound(ev, 1f, 1f);   // plays on your player (only in a world)
        } catch (Exception ignored) { }
    }

    // ----- screenshots
    @Override
    public void onFilesDropped(List<Path> paths) {
        if (cat == null || cat.isSound() || paths.isEmpty()) return;
        useImage(paths.get(0));
    }

    private void useImage(Path p) {
        try {
            int rgb = PackLooks.dominantColor(p);
            setCustom(rgb);
            flash(String.format(Locale.ROOT, "Copied #%06X from %s - press Apply", rgb, p.getFileName()));
        } catch (Exception e) {
            flash("Couldn't read that picture");
        }
    }

    private void chooseFile() {
        Category target = cat;
        Thread t = new Thread(() -> {
            String f = org.lwjgl.util.tinyfd.TinyFileDialogs.tinyfd_openFileDialog("Pick a screenshot", null, null, "Images", false);
            if (f == null) return;
            MinecraftClient.getInstance().execute(() -> { if (cat == target) useImage(Path.of(f)); });
        }, "Tempest file picker");
        t.setDaemon(true);
        t.start();
    }

    @Override
    public boolean mouseDragged(Click click, double dx, double dy) {
        if (picker && pickDrag != 0) { pickerDrag(click.x(), click.y()); return true; }
        if (opDrag && hasOpacity()) { dragOpacity(click.x()); return true; }
        return super.mouseDragged(click, dx, dy);
    }

    @Override
    public boolean mouseReleased(Click click) {
        pickDrag = 0;
        opDrag = false;
        return super.mouseReleased(click);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
        if (group >= 0 && cat != null && Draw.hit(mx, my, mainX(), gridY(), mainW(), gridH())) {
            scrollTarget = Math.max(0, Math.min(maxScroll(), scrollTarget - vertical * 40));
            return true;
        }
        return false;
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        if (input.key() == GLFW.GLFW_KEY_ESCAPE) {
            if (picker) { picker = false; return true; }
            if (group >= 0) { clearPreviews(); cat = null; group = -1; return true; }
        }
        return super.keyPressed(input);
    }

    @Override
    public void removed() {
        clearPreviews();
        super.removed();
    }

    @Override
    public void close() {
        clearPreviews();
        if (client != null) client.setScreen(parent);
    }
}
