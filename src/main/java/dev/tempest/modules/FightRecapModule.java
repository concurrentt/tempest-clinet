package dev.tempest.modules;

import dev.tempest.gui.Draw;
import dev.tempest.module.BoolSetting;
import dev.tempest.module.Category;
import dev.tempest.module.HudModule;
import dev.tempest.module.ModuleManager;
import dev.tempest.module.NumberSetting;
import dev.tempest.util.Chat;
import dev.tempest.util.CombatTracker;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;

/**
 * Fight Recap: when a fight with another player ends (one of you dies, or nobody lands a hit for a while) a card
 * shows how it went - who won, how long it took, damage dealt and taken, hits landed, best combo, totems popped on
 * both sides and what you used (pearls, gapples, XP bottles, potions, crystals). Everything is worked out on your
 * side from what your game can see, so numbers are close but can be a little off on some servers.
 */
public class FightRecapModule extends HudModule {
    private final NumberSetting seconds = add(new NumberSetting("seconds", "Show For (seconds)", 10, 3, 30, 1));
    private final NumberSetting idle = add(new NumberSetting("idle", "Fight Ends After (seconds idle)", 12, 5, 40, 1));
    private final BoolSetting chat = add(new BoolSetting("chat", "Also Post In Chat (only you see it)", false));

    /** What we count as "used": compared at the start and end of the fight. */
    private static final Item[][] USED = {
            {Items.ENDER_PEARL}, {Items.GOLDEN_APPLE, Items.ENCHANTED_GOLDEN_APPLE}, {Items.EXPERIENCE_BOTTLE},
            {Items.SPLASH_POTION, Items.LINGERING_POTION}, {Items.END_CRYSTAL}, {Items.WIND_CHARGE},
    };

    private record Recap(String result, int color, String opponent, long durationMs, float dealt, float taken, int landed,
                         int swings, int bestCombo, int theirPops, int yourPops, int[] used) { }

    // the fight in progress
    private PlayerEntity opp;
    private String oppName;
    private World world;
    private long start, lastAction, lastSwing;
    private float oppHp, myHp, dealt, taken;
    private int swings, landed, bestCombo, oppHurt, oppPops0, myPops0;
    private int[] inv0;
    // the last finished one
    private Recap recap;
    private long recapAt;

    public FightRecapModule() {
        super("fight_recap", "Fight Recap", "A card with how the fight went when it ends: damage, hits, combo, pops, items used.", Category.PVP, false, 0, 40);
    }

    @Override
    protected void place(DrawContext ctx) {
        if (placedByUser()) return;
        x = ctx.getScaledWindowWidth() / 2 - sw / 2;
        y = 40;
    }

    // ---------------------------------------------------------------- tracking
    /** Every hit you make (from ClientPlayerInteractionManagerMixin). */
    public static void onAttack(PlayerEntity me, Entity target) {
        FightRecapModule m = ModuleManager.get(FightRecapModule.class);
        if (m == null || !m.isEnabled() || !(target instanceof PlayerEntity p) || p == me) return;
        if (m.opp != null && m.opp != p) m.end("Fight Over", 0xFFB9BECC);   // you switched to someone else
        if (m.opp == null) m.begin(me, p);
        m.swings++;
        m.lastSwing = m.lastAction = System.currentTimeMillis();
    }

    private void begin(PlayerEntity me, PlayerEntity p) {
        opp = p;
        oppName = p.getName().getString();
        world = me.getEntityWorld();
        start = lastAction = System.currentTimeMillis();
        oppHp = hp(p);
        myHp = hp(me);
        dealt = taken = 0;
        swings = landed = bestCombo = 0;
        oppHurt = p.hurtTime;
        oppPops0 = TotemPopModule.getPops(p.getUuid());
        myPops0 = TotemPopModule.getPops(me.getUuid());
        inv0 = counts(me);
    }

    private static float hp(PlayerEntity p) { return p.getHealth() + p.getAbsorptionAmount(); }

    private static int[] counts(PlayerEntity me) {
        int[] out = new int[USED.length];
        for (int i = 0; i < USED.length; i++) out[i] = ItemCounterModule.count(me.getInventory(), USED[i]);
        return out;
    }

    @Override
    public void onTick(MinecraftClient client) {
        ClientPlayerEntity me = client.player;
        if (opp == null) return;
        if (me == null || client.world == null || me.getEntityWorld() != world) { opp = null; return; }   // left the world
        long now = System.currentTimeMillis();

        float o = hp(opp), y0 = hp(me);
        if (o < oppHp) dealt += oppHp - o;
        if (y0 < myHp) { taken += myHp - y0; lastAction = now; }
        oppHp = o;
        myHp = y0;
        if (opp.hurtTime > oppHurt && now - lastSwing < 700) landed++;
        oppHurt = opp.hurtTime;
        bestCombo = Math.max(bestCombo, CombatTracker.combo);

        if (me.isDead() || me.getHealth() <= 0) end("Defeat", 0xFFFF5C6C);
        else if (opp.isDead() || opp.getHealth() <= 0) end("Victory", 0xFF5BE38A);
        else if (opp.isRemoved()) end(opp.getRemovalReason() == Entity.RemovalReason.KILLED ? "Victory" : "They Left", 0xFFFFD34D);
        else if (now - lastAction > idle.get() * 1000) end("Fight Over", 0xFFB9BECC);
    }

    private void end(String result, int color) {
        MinecraftClient c = MinecraftClient.getInstance();
        if (opp == null) return;
        int[] used = new int[USED.length];
        if (c.player != null && inv0 != null) {
            int[] now = counts(c.player);
            for (int i = 0; i < used.length; i++) used[i] = Math.max(0, inv0[i] - now[i]);
        }
        int theirPops = Math.max(0, TotemPopModule.getPops(opp.getUuid()) - oppPops0);
        int yourPops = c.player == null ? 0 : Math.max(0, TotemPopModule.getPops(c.player.getUuid()) - myPops0);
        if (result.equals("Victory") && dealt < 0.5f && landed == 0) result = "Fight Over";   // someone else got them
        recap = new Recap(result, color, oppName, System.currentTimeMillis() - start, dealt, taken, landed, swings,
                bestCombo, theirPops, yourPops, used);
        recapAt = System.currentTimeMillis();
        opp = null;
        if (chat.get()) Chat.info(summary(recap));
    }

    private static String summary(Recap r) {
        return r.result() + " vs " + r.opponent() + " (" + time(r.durationMs()) + "): dealt " + hearts(r.dealt()) + ", took "
                + hearts(r.taken()) + ", hits " + r.landed() + "/" + r.swings() + ", best combo " + r.bestCombo()
                + ", pops " + r.theirPops() + "-" + r.yourPops();
    }

    private static String hearts(float hp) { return String.format(java.util.Locale.ROOT, "%.1f❤", hp / 2f); }
    private static String time(long ms) { long s = ms / 1000; return (s / 60) + ":" + String.format("%02d", s % 60); }

    // ---------------------------------------------------------------- the card
    @Override
    protected void renderHud(DrawContext ctx, boolean preview) {
        MinecraftClient c = MinecraftClient.getInstance();
        TextRenderer tr = c.textRenderer;
        Recap r = preview ? new Recap("Victory", 0xFF5BE38A, "Steve", 42_000, 31f, 18.5f, 14, 22, 5, 2, 1,
                new int[]{2, 1, 32, 0, 12, 0}) : recap;
        long age = System.currentTimeMillis() - recapAt;
        long show = (long) (seconds.get() * 1000);
        if (r == null || (!preview && age > show)) { w = 180; h = 20; return; }
        float a = preview ? 1f : Math.min(1f, Math.min(age / 250f, (show - age) / 400f));
        if (a <= 0f) return;

        w = 200;
        List<ItemStack> usedIcons = new ArrayList<>();
        List<Integer> usedN = new ArrayList<>();
        for (int i = 0; i < r.used().length; i++) if (r.used()[i] > 0) { usedIcons.add(new ItemStack(USED[i][0])); usedN.add(r.used()[i]); }
        h = 72 + (usedIcons.isEmpty() ? 0 : 22);
        int al = Math.round(a * 255);
        box(ctx);
        // header: result, opponent, how long
        int col = r.color();
        Draw.roundRect(ctx, x, y, 3, h, 1, (al << 24) | (col & 0xFFFFFF));
        Draw.text(ctx, tr, Draw.bold(r.result().toUpperCase()), x + 9, y + 6, (al << 24) | (col & 0xFFFFFF), true);
        String vs = "vs " + r.opponent();
        Draw.text(ctx, tr, Draw.ellipsize(tr, vs, 100), x + 9 + Draw.textW(tr, Draw.bold(r.result().toUpperCase())) + 6, y + 6,
                (al << 24) | 0xE6E8EE, true);
        String t = time(r.durationMs());
        Draw.text(ctx, tr, t, x + w - 7 - Draw.textW(tr, t), y + 6, (Math.round(a * 0xA0) << 24) | 0xD6D9E2, true);
        ctx.fill(x + 8, y + 18, x + w - 8, y + 19, (Math.round(a * 0x30) << 24) | 0xFFFFFF);

        // two columns of stats
        int lx = x + 9, rx = x + w / 2 + 4, yy = y + 24;
        stat(ctx, tr, lx, yy, "Dealt", hearts(r.dealt()), 0xFF7BE3A0, a);
        stat(ctx, tr, rx, yy, "Taken", hearts(r.taken()), 0xFFFF8A8A, a);
        yy += 12;
        int acc = r.swings() == 0 ? 0 : Math.round(r.landed() * 100f / r.swings());
        stat(ctx, tr, lx, yy, "Hits", r.landed() + "/" + r.swings() + " (" + acc + "%)", 0xFFFFFFFF, a);
        stat(ctx, tr, rx, yy, "Best combo", Integer.toString(r.bestCombo()), 0xFFFFD34D, a);
        yy += 12;
        stat(ctx, tr, lx, yy, "Their pops", Integer.toString(r.theirPops()), 0xFFFFD34D, a);
        stat(ctx, tr, rx, yy, "Your pops", Integer.toString(r.yourPops()), 0xFFFFD34D, a);
        yy += 14;

        if (!usedIcons.isEmpty()) {
            Draw.text(ctx, tr, "Used", lx, yy + 5, (Math.round(a * 0xA0) << 24) | 0xD6D9E2, true);
            int ix = lx + Draw.textW(tr, "Used") + 6;
            for (int i = 0; i < usedIcons.size(); i++) {
                ctx.drawItem(usedIcons.get(i), ix, yy);
                String n = Integer.toString(usedN.get(i));
                Draw.text(ctx, tr, n, ix + 17, yy + 5, (al << 24) | 0xFFFFFF, true);
                ix += 17 + Draw.textW(tr, n) + 6;
            }
        }
    }

    private static void stat(DrawContext ctx, TextRenderer tr, int x, int y, String label, String value, int col, float a) {
        Draw.text(ctx, tr, label, x, y, (Math.round(a * 0xA0) << 24) | 0xD6D9E2, true);
        Draw.text(ctx, tr, value, x + Draw.textW(tr, label) + 5, y, (Math.round(a * 255) << 24) | (col & 0xFFFFFF), true);
    }
}
