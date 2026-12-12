package dev.tempest.modules;

import dev.tempest.module.BoolSetting;
import dev.tempest.module.Category;
import dev.tempest.module.ModeSetting;
import dev.tempest.module.Module;
import dev.tempest.module.ModuleManager;
import dev.tempest.module.NumberSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Arm;
import net.minecraft.util.math.MathHelper;

/**
 * Durability Numbers: a tiny number on every damaged tool, weapon and armour piece in your hotbar (and offhand) -
 * how many uses are left, or the percentage - coloured green to red. Small enough not to cover the item.
 */
public final class DurabilityModule extends Module {
    private final ModeSetting mode = add(new ModeSetting("mode", "Show", "Percent", "Percent", "Uses Left"));
    private final BoolSetting onlyDamaged = add(new BoolSetting("only_damaged", "Only Damaged Items", true));
    private final NumberSetting warnAt = add(new NumberSetting("warn_at", "Warn Below %", 15, 0, 50, 5));
    private final NumberSetting size = add(new NumberSetting("size", "Text Size", 0.5, 0.4, 0.8, 0.05));

    public DurabilityModule() {
        super("durability", "Durability Numbers", "Tiny durability numbers on the items in your hotbar.", Category.HUD, false);
        keyHint = "Green to red as items wear out. Below the warning level the number blinks.";
    }

    /** Every frame, after the hotbar is drawn. */
    public static void render(DrawContext ctx) {
        DurabilityModule m = ModuleManager.get(DurabilityModule.class);
        if (m == null || !m.isEnabled()) return;
        MinecraftClient c = MinecraftClient.getInstance();
        PlayerEntity p = c.player;
        if (p == null || c.options.hudHidden || c.interactionManager == null || p.isSpectator()) return;
        int cx = ctx.getScaledWindowWidth() / 2, bottom = ctx.getScaledWindowHeight();
        for (int i = 0; i < 9; i++) {
            m.number(ctx, c.textRenderer, p.getInventory().getStack(i), cx - 90 + i * 20 + 2, bottom - 16 - 3);
        }
        ItemStack off = p.getOffHandStack();
        if (!off.isEmpty()) {
            boolean leftSide = p.getMainArm() == Arm.RIGHT;
            m.number(ctx, c.textRenderer, off, leftSide ? cx - 91 - 26 : cx + 91 + 10, bottom - 16 - 3);
        }
    }

    private void number(DrawContext ctx, TextRenderer tr, ItemStack s, int ix, int iy) {
        if (s.isEmpty() || !s.isDamageable()) return;
        int max = s.getMaxDamage(), left = max - s.getDamage();
        if (max <= 0 || (onlyDamaged.get() && s.getDamage() <= 0)) return;
        float f = MathHelper.clamp(left / (float) max, 0f, 1f);
        String t = mode.is("Uses Left") ? Integer.toString(left) : Math.round(f * 100) + "%";
        int rgb = MathHelper.hsvToRgb(f / 3f, 0.75f, 1f) & 0xFFFFFF;
        if (f * 100 < warnAt.get() && (System.currentTimeMillis() / 300) % 2 == 0) rgb = 0xFFFFFF;
        float sc = size.getFloat();
        ctx.getMatrices().pushMatrix();
        // top-left corner of the slot, above the item (stack counts sit bottom-right)
        ctx.getMatrices().translate(ix + 1, iy);
        ctx.getMatrices().scale(sc, sc);
        ctx.drawText(tr, t, 0, 0, 0xFF000000 | rgb, true);
        ctx.getMatrices().popMatrix();
    }
}
