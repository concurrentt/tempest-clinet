package dev.tempest.modules;

import dev.tempest.gui.Draw;
import dev.tempest.module.Category;
import dev.tempest.module.HudModule;
import dev.tempest.module.ModuleManager;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.registry.Registries;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Potion Timers: each effect's icon with its time left beside it (and its level). While it's on, it replaces the
 * vanilla effect icons in the top-right, so nothing is shown twice. It sits in the top-right corner until you
 * move it in the HUD editor, then it stays where you put it. The time always comes straight from the effect the
 * server sent last, so re-splashing shows the new time, never two times added together.
 */
public class PotionModule extends HudModule {
    private record EffectRow(RegistryEntry<StatusEffect> type, String duration, String level, int ticks, String name) { }

    public PotionModule() {
        super("potions", "Potion Timers", "Effect icons with their remaining duration in the top-right HUD.", Category.HUD, false, 6, 6);
    }

    /** True while the Potion Timers HUD is on (then the vanilla icons are hidden). */
    public static boolean replacesVanilla() { return ModuleManager.enabled(PotionModule.class); }

    @Override
    protected void place(DrawContext ctx) {
        if (placedByUser()) return;
        x = ctx.getScaledWindowWidth() - sw - 6;
        y = 6;
    }

    @Override
    public void renderHud(DrawContext ctx, boolean preview) {
        MinecraftClient client = MinecraftClient.getInstance();
        List<EffectRow> rows = new ArrayList<>();
        if (preview) {
            rows.add(new EffectRow(null, "0:34", "II", 680, "Speed"));
            rows.add(new EffectRow(null, "3:12", "", 3840, "Strength"));
        } else if (client.player != null) {
            for (StatusEffectInstance effect : client.player.getStatusEffects()) {
                if (!effect.shouldShowIcon()) continue;
                String name = effect.getEffectType().value().getName().getString();
                String level = effect.getAmplifier() > 0 ? roman(effect.getAmplifier() + 1) : "";
                int ticks = effect.getDuration();
                rows.add(new EffectRow(effect.getEffectType(), effect.isInfinite() ? "∞" : fmt(ticks), level,
                        effect.isInfinite() ? Integer.MAX_VALUE : ticks, name));
            }
            rows.sort(Comparator.comparing(EffectRow::name, String.CASE_INSENSITIVE_ORDER));
        }

        if (rows.isEmpty()) { w = 42; h = 18; return; }
        int textWidth = 0;
        for (EffectRow row : rows) {
            int tw = Draw.textW(client.textRenderer, row.duration());
            if (!row.level().isEmpty()) tw += 4 + Draw.textW(client.textRenderer, row.level());
            textWidth = Math.max(textWidth, tw);
        }
        w = 5 + 18 + 6 + textWidth + 7;
        h = rows.size() * 22 + 6;
        box(ctx);

        for (int i = 0; i < rows.size(); i++) {
            EffectRow row = rows.get(i);
            int rowY = y + 4 + i * 22;
            int iconX = x + 5;
            if (row.type() != null) {
                Identifier effectId = Registries.STATUS_EFFECT.getId(row.type().value());
                Identifier spriteId = Identifier.of(effectId.getNamespace(), "mob_effect/" + effectId.getPath());
                ctx.drawGuiTexture(RenderPipelines.GUI_TEXTURED, spriteId, iconX, rowY, 18, 18);
            } else {
                Draw.text(ctx, client.textRenderer, "✦", iconX + 4, rowY + 5, 0xFFFFFFFF, true);
            }
            // the last 10 seconds turn red and blink, like a warning
            int col = color.get();
            if (row.ticks() < 200) col = (System.currentTimeMillis() / 400) % 2 == 0 ? 0xFFFF6B6B : 0xFFFFB0B0;
            int tx = iconX + 18 + 6;
            Draw.text(ctx, client.textRenderer, row.duration(), tx, rowY + 5, col, true);
            if (!row.level().isEmpty()) {
                Draw.text(ctx, client.textRenderer, row.level(), tx + Draw.textW(client.textRenderer, row.duration()) + 4, rowY + 5,
                        Draw.withAlpha(color.get(), 0xA0), true);
            }
        }
    }

    private static String fmt(int ticks) {
        int seconds = (ticks + 19) / 20;              // round up, like the vanilla inventory does
        if (seconds >= 3600) return (seconds / 3600) + ":" + String.format("%02d:%02d", (seconds / 60) % 60, seconds % 60);
        return (seconds / 60) + ":" + String.format("%02d", seconds % 60);
    }

    private static String roman(int number) {
        String[] values = {"", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
        return number >= 1 && number <= 10 ? values[number] : Integer.toString(number);
    }
}
