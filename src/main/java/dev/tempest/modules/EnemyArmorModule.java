package dev.tempest.modules;

import dev.tempest.gui.Draw;
import dev.tempest.module.BoolSetting;
import dev.tempest.module.Category;
import dev.tempest.module.ModeSetting;
import dev.tempest.module.Module;
import dev.tempest.module.ModuleManager;
import dev.tempest.module.NumberSetting;
import dev.tempest.util.Projection;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;

/**
 * Enemy Armor: other players' armor (and what they're holding) floating just above their nametag, with how much
 * durability each piece has left - so you can see who's about to break. Drawn as a HUD overlay.
 */
public final class EnemyArmorModule extends Module {
    private final NumberSetting range = add(new NumberSetting("range", "Range (blocks)", 24, 6, 64, 1));
    private final NumberSetting size = add(new NumberSetting("size", "Size", 1.0, 0.5, 1.5, 0.05));
    private final ModeSetting durability = add(new ModeSetting("durability", "Durability", "Bar", "Bar", "Percent", "Both", "Off"));
    private final BoolSetting held = add(new BoolSetting("held", "Show Held Item", true));
    private final BoolSetting friends = add(new BoolSetting("friends", "Show On Friends", true));

    private static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    public EnemyArmorModule() {
        super("enemy_armor", "Enemy Armor", "Other players' armor and durability above their nametags.", Category.PVP, false);
    }

    /** Called from the HUD pass. */
    public static void render(DrawContext ctx, float tickDelta) {
        EnemyArmorModule m = ModuleManager.get(EnemyArmorModule.class);
        MinecraftClient c = MinecraftClient.getInstance();
        if (m == null || !m.isEnabled() || c.player == null || c.world == null || c.currentScreen != null) return;
        Projection proj = Projection.of(c, ctx, tickDelta);
        double max = m.range.get();
        for (PlayerEntity p : c.world.getPlayers()) {
            if (p == c.player || p.isInvisibleTo(c.player) || p.isSpectator() || !p.isAlive()) continue;
            if (!m.friends.get() && dev.tempest.util.Social.isFriend(p.getUuid())) continue;
            double dist = p.distanceTo(c.player);
            if (dist > max) continue;
            Vec3d at = p.getLerpedPos(tickDelta).add(0, p.getHeight() + (p.isSneaky() ? 0.75 : 0.95), 0);
            int[] s = proj.project(at);
            if (s == null) continue;
            m.draw(ctx, c.textRenderer, p, s[0], s[1], (float) dist);
        }
    }

    private void draw(DrawContext ctx, TextRenderer tr, PlayerEntity p, int sx, int sy, float dist) {
        List<ItemStack> items = new ArrayList<>();
        for (EquipmentSlot slot : ARMOR) {
            ItemStack st = p.getEquippedStack(slot);
            if (!st.isEmpty()) items.add(st);
        }
        if (held.get() && !p.getMainHandStack().isEmpty()) items.add(p.getMainHandStack());
        if (items.isEmpty()) return;

        // shrink a little with distance so far-away players don't get a wall of icons
        float k = (float) size.get() * Math.max(0.55f, Math.min(1f, 1.15f - dist / 40f));
        boolean bar = durability.is("Bar") || durability.is("Both"), pct = durability.is("Percent") || durability.is("Both");
        int slot = 18, rowW = items.size() * slot;
        int rowH = 16 + (bar ? 4 : 0) + (pct ? 8 : 0);
        var m = ctx.getMatrices();
        m.pushMatrix();
        m.translate(sx, sy);
        m.scale(k, k);
        int x0 = -rowW / 2, y0 = -rowH;
        Draw.roundRect(ctx, x0 - 2, y0 - 2, rowW + 4, rowH + 4, 4, 0x70000000);
        for (int i = 0; i < items.size(); i++) {
            ItemStack st = items.get(i);
            int ix = x0 + i * slot + 1;
            ctx.drawItem(st, ix, y0);
            if (!st.isDamageable()) continue;
            int maxD = Math.max(1, st.getMaxDamage());
            float f = Math.max(0f, Math.min(1f, (maxD - st.getDamage()) / (float) maxD));
            int col = f > 0.6f ? 0xFF55FF55 : f > 0.3f ? 0xFFFFD83A : 0xFFFF5555;
            if (bar) {
                ctx.fill(ix, y0 + 17, ix + 16, y0 + 19, 0xA0000000);
                ctx.fill(ix, y0 + 17, ix + Math.max(1, Math.round(16 * f)), y0 + 19, col);
            }
            if (pct) {
                String t = Math.round(f * 100) + "";
                m.pushMatrix();
                m.translate(ix + 8, y0 + (bar ? 20 : 17));
                m.scale(0.6f, 0.6f);
                ctx.drawText(tr, t, -tr.getWidth(t) / 2, 0, col, true);
                m.popMatrix();
            }
        }
        m.popMatrix();
    }
}
