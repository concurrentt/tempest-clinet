package dev.tempest.gui;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.network.ServerInfo;

/** A small card in the pause menu's corner: where you are, and how the game is running. */
public final class PauseCard {
    private PauseCard() { }

    private static long openedAt;
    private static Object lastScreen;

    public static void render(DrawContext ctx, Object screen) {
        try {
            MinecraftClient c = MinecraftClient.getInstance();
            if (c.player == null || c.world == null) return;
            if (screen != lastScreen) { lastScreen = screen; openedAt = System.nanoTime(); }
            float e = MenuKit.ease((System.nanoTime() - openedAt) / 1e9f / 0.3f);
            TextRenderer tr = c.textRenderer;

            String title, icon;
            if (c.isInSingleplayer() && c.getServer() != null) {
                String level = c.getServer().getSaveProperties().getLevelName();
                if (dev.tempest.replay.ClipViewer.WORLD_NAME.equals(level)) return;     // the clip viewer has its own bar
                title = level;
                icon = "cube";
            } else {
                ServerInfo s = c.getCurrentServerEntry();
                title = s == null ? "Multiplayer" : (s.name == null || s.name.isBlank() ? s.address : s.name);
                icon = "signal";
            }
            StringBuilder sub = new StringBuilder();
            sub.append("Day ").append(c.world.getTimeOfDay() / 24000L + 1);
            sub.append("  ·  ").append(c.getCurrentFps()).append(" FPS");
            if (!c.isInSingleplayer() && c.getNetworkHandler() != null) {
                PlayerListEntry me = c.getNetworkHandler().getPlayerListEntry(c.player.getUuid());
                if (me != null && me.getLatency() > 0) sub.append("  ·  ").append(me.getLatency()).append(" ms");
            }
            String line2 = sub.toString();

            int w = Math.min(220, Math.max(Draw.textW(tr, title), Draw.textW(tr, line2)) + 46), h = 34;
            int x = 8 + Math.round((1f - e) * -10), y = 8;
            Draw.shadow(ctx, x, y, w, h, 9, 6);
            Draw.glass(ctx, x, y, w, h, 9, MenuKit.fa(0xD8121319, e), MenuKit.fa(0x30FFFFFF, e));
            Draw.roundRect(ctx, x + 6, y + 6, 22, 22, 6, MenuKit.fa(Draw.withAlpha(Draw.accent(), 0x40), e));
            Icons.draw(ctx, icon, x + 10, y + 10, 14, MenuKit.fa(0xFFFFFFFF, e));
            Draw.text(ctx, tr, Draw.ellipsize(tr, title, w - 44), x + 36, y + 7, MenuKit.fa(0xFFFFFFFF, e), false);
            Draw.text(ctx, tr, Draw.ellipsize(tr, line2, w - 44), x + 36, y + 19, MenuKit.fa(0xFF9AA0B4, e), false);
        } catch (Throwable ignored) { }
    }
}
