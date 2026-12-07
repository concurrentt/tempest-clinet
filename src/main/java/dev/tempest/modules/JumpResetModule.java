package dev.tempest.modules;

import dev.tempest.gui.Draw;
import dev.tempest.module.BoolSetting;
import dev.tempest.module.Category;
import dev.tempest.module.HudModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ClientPlayerEntity;

/**
 * Jump Reset Indicator: a jump reset is jumping the moment you get hit, so you take less knockback. Each time you
 * get hit while on the ground this shows how your jump lined up with the hit - Perfect (same tick or the next one),
 * Late, Early, or Missed - plus your Perfect rate this session. Purely an indicator: it never jumps for you.
 */
public class JumpResetModule extends HudModule {
    private final BoolSetting rate = add(new BoolSetting("rate", "Show Perfect Rate", true));
    private final BoolSetting onlyOnHit = add(new BoolSetting("only_on_hit", "Hide Between Hits", true));

    private long tick;                 // our own tick counter
    private int lastHurt;
    private long lastJump = -100;      // tick you last left the ground going up
    private boolean wasOnGround = true;
    private long hitAt = -1;           // a hit waiting to be judged
    private boolean groundedAtHit;
    private String result;
    private int resultColor;
    private long resultAt;
    private int perfect, total;

    public JumpResetModule() {
        super("jump_reset", "Jump Reset Indicator", "Shows if your jump lined up with the hit (Perfect / Early / Late).", Category.PVP, false, 220, 160);
        keyHint = "Jump right as you get hit. Perfect = same tick or the one after; it only judges hits you take while standing on the ground.";
    }

    @Override
    public void onTick(MinecraftClient client) {
        ClientPlayerEntity p = client.player;
        if (p == null) { hitAt = -1; return; }
        tick++;
        boolean onGround = p.isOnGround();
        // a jump: you were on the ground and now you're going up at jump speed
        if (wasOnGround && !onGround && p.getVelocity().y > 0.2) lastJump = tick;
        // a new hit: hurtTime jumps back up
        int hurt = p.hurtTime;
        if (hurt > lastHurt && hurt >= p.maxHurtTime - 1 && p.maxHurtTime > 0) {
            hitAt = tick;
            groundedAtHit = wasOnGround || onGround;
        }
        lastHurt = hurt;
        wasOnGround = onGround;

        if (hitAt < 0) return;
        long d = lastJump - hitAt;                       // ticks from the hit to your jump (negative = before)
        if (!groundedAtHit && !(d >= -3 && d < 0)) { hitAt = -1; return; }   // hit in the air: nothing to judge
        if (d >= 0 && d <= 1) judge("Perfect", 0xFF5BE38A, d == 0 ? "same tick" : "+1 tick", true);
        else if (d >= 2 && d <= 4) judge("Late", 0xFFFFD34D, "+" + d + " ticks", false);
        else if (d >= -3 && d < 0) judge("Early", 0xFF6FB6FF, d + " tick" + (d == -1 ? "" : "s"), false);
        else if (tick - hitAt > 4) judge("Missed", 0xFFFF6B6B, "no jump", false);
    }

    private void judge(String what, int col, String detail, boolean good) {
        result = what + "  " + detail;
        resultColor = col;
        resultAt = System.currentTimeMillis();
        total++;
        if (good) perfect++;
        hitAt = -1;
    }

    @Override
    protected void renderHud(DrawContext ctx, boolean preview) {
        TextRenderer tr = MinecraftClient.getInstance().textRenderer;
        String line = preview ? "Perfect  same tick" : result;
        int col = preview ? 0xFF5BE38A : resultColor;
        long age = System.currentTimeMillis() - resultAt;
        if (!preview && (line == null || (onlyOnHit.get() && age > 2500))) { w = 90; h = 14; return; }
        float a = preview || !onlyOnHit.get() ? 1f : Math.max(0f, Math.min(1f, (2500 - age) / 500f));
        String sub = rate.get() ? (preview ? "Perfect 7 / 10 (70%)" : "Perfect " + perfect + " / " + total
                + " (" + (total == 0 ? 0 : Math.round(perfect * 100f / total)) + "%)") : null;
        int tw = Math.max(Draw.textW(tr, line), sub == null ? 0 : Draw.textW(tr, sub));
        w = tw + 12;
        h = sub == null ? 16 : 27;
        box(ctx);
        int alpha = Math.round(255 * a) << 24;
        Draw.text(ctx, tr, Draw.bold(line), x + 6, y + 4, alpha | (col & 0xFFFFFF), true);
        if (sub != null) Draw.text(ctx, tr, sub, x + 6, y + 16, Math.round(0xB0 * a) << 24 | 0xD6D9E2, true);
    }
}
