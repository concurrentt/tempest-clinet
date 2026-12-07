package dev.tempest.modules;

import dev.tempest.gui.Draw;
import dev.tempest.module.BoolSetting;
import dev.tempest.module.Category;
import dev.tempest.module.HudModule;
import dev.tempest.module.ModeSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * Item Counter: how many of your PvP supplies you're carrying (whole inventory plus offhand) - totems, pearls,
 * gapples, crystals, XP bottles and more. Each one can be switched on or off; low counts turn red.
 */
public class ItemCounterModule extends HudModule {
    private record Entry(String id, String name, Item[] items, int low, boolean on) { }

    private static final Entry[] ENTRIES = {
            new Entry("totems", "Totems", new Item[]{Items.TOTEM_OF_UNDYING}, 1, true),
            new Entry("pearls", "Ender Pearls", new Item[]{Items.ENDER_PEARL}, 2, true),
            new Entry("gapples", "Golden Apples", new Item[]{Items.GOLDEN_APPLE}, 3, true),
            new Entry("egapples", "Enchanted Apples", new Item[]{Items.ENCHANTED_GOLDEN_APPLE}, 0, false),
            new Entry("crystals", "End Crystals", new Item[]{Items.END_CRYSTAL}, 8, true),
            new Entry("obsidian", "Obsidian", new Item[]{Items.OBSIDIAN}, 8, true),
            new Entry("anchors", "Respawn Anchors", new Item[]{Items.RESPAWN_ANCHOR}, 1, false),
            new Entry("glowstone", "Glowstone", new Item[]{Items.GLOWSTONE}, 4, false),
            new Entry("xp", "XP Bottles", new Item[]{Items.EXPERIENCE_BOTTLE}, 16, true),
            new Entry("pots", "Splash Potions", new Item[]{Items.SPLASH_POTION}, 2, false),
            new Entry("wind", "Wind Charges", new Item[]{Items.WIND_CHARGE}, 4, false),
            new Entry("arrows", "Arrows", new Item[]{Items.ARROW, Items.SPECTRAL_ARROW, Items.TIPPED_ARROW}, 8, false),
            new Entry("webs", "Cobwebs", new Item[]{Items.COBWEB}, 2, false),
    };

    private final ModeSetting layout = add(new ModeSetting("layout", "Layout", "Vertical", "Vertical", "Horizontal"));
    private final BoolSetting hideZero = add(new BoolSetting("hide_zero", "Hide Items You Have None Of", true));
    private final BoolSetting[] show = new BoolSetting[ENTRIES.length];

    public ItemCounterModule() {
        super("item_counter", "Item Counter", "How many totems, pearls, gapples, crystals and more you're carrying.", Category.HUD, false, 6, 120);
        for (int i = 0; i < ENTRIES.length; i++) show[i] = add(new BoolSetting("show_" + ENTRIES[i].id(), ENTRIES[i].name(), ENTRIES[i].on()));
    }

    /** How many of these items are in the inventory (offhand and armor slots included). */
    public static int count(PlayerInventory inv, Item... items) {
        int n = 0;
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.getStack(i);
            if (s.isEmpty()) continue;
            for (Item it : items) if (s.isOf(it)) { n += s.getCount(); break; }
        }
        return n;
    }

    @Override
    protected void renderHud(DrawContext ctx, boolean preview) {
        MinecraftClient c = MinecraftClient.getInstance();
        TextRenderer tr = c.textRenderer;
        List<ItemStack> icons = new ArrayList<>();
        List<Integer> counts = new ArrayList<>(), lows = new ArrayList<>();
        int[] sample = {3, 14, 12, 1, 46, 64, 4, 32, 128, 6, 20, 64, 8};
        for (int i = 0; i < ENTRIES.length; i++) {
            if (!show[i].get()) continue;
            Entry e = ENTRIES[i];
            int n = preview || c.player == null ? sample[i] : count(c.player.getInventory(), e.items());
            if (n == 0 && hideZero.get() && !preview) continue;
            icons.add(new ItemStack(e.items()[0]));
            counts.add(n);
            lows.add(e.low());
        }
        if (icons.isEmpty()) { w = 40; h = 20; if (preview) box(ctx); return; }

        boolean horiz = layout.is("Horizontal");
        if (horiz) {
            w = icons.size() * 30 + 4;
            h = 30;
        } else {
            int tw = 0;
            for (int n : counts) tw = Math.max(tw, Draw.textW(tr, Integer.toString(n)));
            w = 4 + 16 + 6 + tw + 6;
            h = icons.size() * 18 + 4;
        }
        box(ctx);
        for (int i = 0; i < icons.size(); i++) {
            int n = counts.get(i);
            int col = n == 0 ? 0xFF8A8F9C : n <= lows.get(i) ? 0xFFFF6B6B : color.get();
            String t = Integer.toString(n);
            if (horiz) {
                int ix = x + 2 + i * 30 + 7, iy = y + 2;
                ctx.drawItem(icons.get(i), ix, iy);
                Draw.text(ctx, tr, t, ix + 8 - Draw.textW(tr, t) / 2, iy + 18, col, true);
            } else {
                int iy = y + 2 + i * 18;
                ctx.drawItem(icons.get(i), x + 3, iy + 1);
                Draw.text(ctx, tr, t, x + 3 + 16 + 6, iy + 5, col, true);
            }
        }
    }
}
