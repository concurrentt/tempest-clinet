package dev.tempest.modules;

import dev.tempest.gui.Draw;
import dev.tempest.module.BoolSetting;
import dev.tempest.module.Category;
import dev.tempest.module.HudModule;
import dev.tempest.module.ModuleManager;
import dev.tempest.module.NumberSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.ExperienceOrbEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * Pickup Feed: little "+3 Ender Pearl" pop-ups at the side of the screen whenever you pick something up. The same item
 * picked up again within a few seconds adds onto its line ("+5" then "+8") instead of making a new one.
 */
public final class PickupFeedModule extends HudModule {
    private final NumberSetting lines = add(new NumberSetting("lines", "Max Lines", 6, 2, 10, 1));
    private final NumberSetting stay = add(new NumberSetting("stay", "Stay For (seconds)", 3.0, 1.0, 8.0, 0.5));
    private final BoolSetting xp = add(new BoolSetting("xp", "Show XP Orbs", false));
    private final BoolSetting total = add(new BoolSetting("total", "Show Total In Inventory", true));

    private static final class Entry {
        final ItemStack stack;
        int amount;
        long at, born;
        float shown;            // slide-in (0..1)
        Entry(ItemStack s, int n, long now) { stack = s; amount = n; at = now; born = now; }
    }

    private static final List<Entry> FEED = new ArrayList<>();
    private static long lastFrame;

    public PickupFeedModule() {
        super("pickup_feed", "Pickup Feed", "Little \"+3 Ender Pearl\" pop-ups when you pick things up.", Category.HUD, false, -1, -1);
        keyHint = "The same item picked up again within a moment adds onto its line. Move it in the HUD editor.";
    }

    /** From the pickup packet (only for your own pickups). */
    public static void onPickup(Entity item, int amount) {
        PickupFeedModule m = ModuleManager.get(PickupFeedModule.class);
        if (m == null || !m.isEnabled() || amount <= 0) return;
        ItemStack s;
        if (item instanceof ItemEntity ie) s = ie.getStack().copyWithCount(1);
        else if (item instanceof ExperienceOrbEntity && m.xp.get()) s = new ItemStack(Items.EXPERIENCE_BOTTLE);
        else return;
        if (s.isEmpty()) return;
        long now = System.currentTimeMillis();
        for (Entry e : FEED) {
            if (ItemStack.areItemsAndComponentsEqual(e.stack, s) && now - e.at < m.stay.get() * 1000) {
                e.amount += amount;
                e.at = now;
                return;
            }
        }
        FEED.add(0, new Entry(s, amount, now));
        while (FEED.size() > 12) FEED.remove(FEED.size() - 1);
    }

    @Override
    protected void place(DrawContext ctx) {
        if (placedByUser()) return;
        // default: right side, a bit above the middle
        x = ctx.getScaledWindowWidth() - w - 6;
        y = ctx.getScaledWindowHeight() / 2 - 40;
    }

    @Override
    protected void renderHud(DrawContext ctx, boolean preview) {
        MinecraftClient c = MinecraftClient.getInstance();
        TextRenderer tr = c.textRenderer;
        long now = System.currentTimeMillis();
        float dt = lastFrame == 0 ? 0.016f : Math.min(0.1f, (now - lastFrame) / 1000f);
        lastFrame = now;
        List<Entry> show = new ArrayList<>();
        if (preview) {
            show.add(new Entry(new ItemStack(Items.ENDER_PEARL), 3, now));
            show.add(new Entry(new ItemStack(Items.TOTEM_OF_UNDYING), 1, now));
            show.add(new Entry(new ItemStack(Items.END_CRYSTAL), 16, now));
            for (Entry e : show) e.shown = 1f;
        } else {
            long life = (long) (stay.get() * 1000);
            FEED.removeIf(e -> now - e.at > life + 400);
            for (int i = 0; i < FEED.size() && i < lines.getInt(); i++) show.add(FEED.get(i));
        }
        int rowH = 18, width = 0;
        for (Entry e : show) width = Math.max(width, 22 + Draw.textW(tr, label(c, e)) + 8);
        w = Math.max(90, width);
        h = Math.max(rowH, show.size() * rowH);
        if (show.isEmpty()) return;
        long life = (long) (stay.get() * 1000);
        for (int i = 0; i < show.size(); i++) {
            Entry e = show.get(i);
            e.shown = Math.min(1f, e.shown + dt * 6f);
            float out = preview ? 1f : 1f - Math.max(0f, Math.min(1f, (now - e.at - life) / 400f));
            float a = Math.min(e.shown, out);
            if (a <= 0.01f) continue;
            float ease = 1f - (1f - e.shown) * (1f - e.shown);
            int slide = Math.round((1f - ease) * 24);
            int ry = y + i * rowH;
            String text = label(c, e);
            int rw = 22 + Draw.textW(tr, text) + 8;
            int rx = x + w - rw + slide;                                   // right-aligned, slides in from the right
            int alpha = Math.round(a * 255);
            if (background.get()) Draw.roundRect(ctx, rx, ry, rw, rowH - 2, 5, Draw.withAlpha(0x0C1020, Math.round(a * alpha() )));
            ctx.fill(rx, ry + 3, rx + 2, ry + rowH - 5, Draw.withAlpha(Draw.accent(), alpha));
            ctx.drawItem(e.stack, rx + 4, ry);
            Draw.text(ctx, tr, text, rx + 22, ry + 5, Draw.withAlpha(color.get(), alpha), true);
        }
    }

    private String label(MinecraftClient c, Entry e) {
        String s = "+" + e.amount + " " + e.stack.getName().getString();
        if (total.get() && c.player != null && e.stack.getItem() != Items.EXPERIENCE_BOTTLE) {
            int have = c.player.getInventory().count(e.stack.getItem());
            if (have > e.amount) s += "  (" + have + ")";
        }
        return s;
    }
}
