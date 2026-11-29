package dev.tempest.modules;

import dev.tempest.module.BoolSetting;
import dev.tempest.module.Category;
import dev.tempest.module.ModeSetting;
import dev.tempest.module.Module;
import dev.tempest.module.ModuleManager;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;

import java.util.Random;

/**
 * Mace Effects: when you hit someone with a mace, a glowing effect in your theme colour bursts where it lands.
 * The further you fell (a smash attack), the bigger it gets. Only you see it. Drawn by the Kill Effects engine.
 */
public final class MaceEffectsModule extends Module {
    private static final String[] STYLES = {"Ground Slam", "Thunder Hammer", "Shatter", "Random"};
    private final ModeSetting style = add(new ModeSetting("style", "Effect", "Ground Slam", STYLES));
    private final BoolSetting smashOnly = add(new BoolSetting("smash_only", "Only Smash Attacks", false));
    private final BoolSetting sound = add(new BoolSetting("sound", "Sound", true));
    private static final Random RNG = new Random();
    private static long lastAt;

    public MaceEffectsModule() {
        super("mace_effects", "Mace Effects", "A glowing impact where your mace hits - bigger the further you fall.", Category.VISUALS, false);
        keyHint = "Ground Slam: cracks and shockwaves. Thunder Hammer: a lightning bolt. Shatter: a burst of crystal shards.";
    }

    /** Called for every hit you make (before it is sent). */
    public static void onAttack(PlayerEntity player, Entity target) {
        MaceEffectsModule m = ModuleManager.get(MaceEffectsModule.class);
        if (m == null || !m.isEnabled() || player == null || target == null) return;
        if (!player.getMainHandStack().isOf(Items.MACE)) return;
        if (!(target instanceof LivingEntity) || !target.isAlive()) return;
        long now = System.currentTimeMillis();
        if (now - lastAt < 120) return;                       // one per swing
        lastAt = now;
        double fell = player.fallDistance;
        boolean smash = fell > 1.5 && !player.isOnGround();   // the same rule the game uses for a smash attack
        if (m.smashOnly.get() && !smash) return;
        float power = smash ? (float) Math.min(3.0, 1.4 + fell / 8.0) : 1f;
        int kind = m.style.index();
        if (kind >= STYLES.length - 1) kind = RNG.nextInt(STYLES.length - 1);
        KillEffectsModule.startMace(target.getEntityPos(), target.getHeight(), kind, power);
        if (m.sound.get()) playSound(kind, power);
    }

    private static void playSound(int kind, float power) {
        MinecraftClient c = MinecraftClient.getInstance();
        if (c.world == null || c.player == null) return;
        SoundEvent s = switch (kind) {
            case 1 -> SoundEvents.ENTITY_LIGHTNING_BOLT_IMPACT;
            case 2 -> SoundEvents.BLOCK_AMETHYST_CLUSTER_BREAK;
            default -> SoundEvents.ITEM_MACE_SMASH_GROUND_HEAVY;
        };
        float vol = 0.35f + 0.15f * power, pitch = kind == 2 ? 0.8f : 1.1f - 0.1f * power;
        try {
            c.world.playSound(c.player, c.player.getX(), c.player.getY(), c.player.getZ(), s, SoundCategory.PLAYERS, vol, pitch);
        } catch (Throwable ignored) { }
    }
}
