package dev.tempest.modules;

import dev.tempest.module.BoolSetting;
import dev.tempest.module.Category;
import dev.tempest.module.ColorSetting;
import dev.tempest.module.ModeSetting;
import dev.tempest.module.Module;
import dev.tempest.module.ModuleManager;
import dev.tempest.module.NumberSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleType;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.util.math.MathHelper;

import java.util.Random;

/**
 * Hit Particles: pick what bursts out of someone when you hit them - crits, hearts, flames, totem sparkles,
 * coloured dust (any colour, or rainbow)... and optionally hide the normal hit particles. Only you see it.
 */
public final class HitParticlesModule extends Module {
    private static final String[] TYPES = {"Coloured Dust", "Crit", "Magic Crit", "Hearts", "Flame", "Soul Flame",
            "Totem", "End Rod", "Snowflake", "Sparks", "Notes", "Cherry Petals", "Smoke", "Lava"};
    private final ModeSetting type = add(new ModeSetting("type", "Particle", "Coloured Dust", TYPES));
    private final ColorSetting color = add(new ColorSetting("color", "Dust Colour", 0xFFFF4D6D));
    private final BoolSetting rainbow = add(new BoolSetting("rainbow", "Rainbow Dust", false));
    private final NumberSetting size = add(new NumberSetting("size", "Dust Size", 1.2, 0.4, 3.0, 0.1));
    private final NumberSetting count = add(new NumberSetting("count", "Amount", 12, 1, 50, 1));
    private final NumberSetting spread = add(new NumberSetting("spread", "Spread", 1.0, 0.2, 3.0, 0.1));
    private final BoolSetting playersOnly = add(new BoolSetting("players_only", "Only On Players", false));
    private final BoolSetting hideVanilla = add(new BoolSetting("hide_vanilla", "Hide Normal Hit Particles", false));

    private static final Random RNG = new Random();
    private static boolean spawning;
    private static long lastAt;

    public HitParticlesModule() {
        super("hit_particles", "Hit Particles", "Choose the particles (and colour) that burst out when you hit someone.", Category.VISUALS, false);
        keyHint = "Coloured Dust uses Dust Colour (or Rainbow). Hide Normal Hit Particles removes the usual crits and damage hearts.";
    }

    /** Every hit you land (before it's sent). */
    public static void onAttack(PlayerEntity player, Entity target) {
        HitParticlesModule m = ModuleManager.get(HitParticlesModule.class);
        if (m == null || !m.isEnabled() || player == null || target == null) return;
        if (!(target instanceof LivingEntity) || !target.isAlive()) return;
        if (m.playersOnly.get() && !(target instanceof PlayerEntity)) return;
        long now = System.currentTimeMillis();
        if (now - lastAt < 60) return;
        lastAt = now;
        MinecraftClient c = MinecraftClient.getInstance();
        if (c.world == null) return;
        int n = m.count.getInt();
        double sp = m.spread.get();
        double cx = target.getX(), cy = target.getY() + target.getHeight() * 0.55, cz = target.getZ();
        double w = target.getWidth() * 0.5 * sp, h = target.getHeight() * 0.35 * sp;
        spawning = true;
        try {
            for (int i = 0; i < n; i++) {
                ParticleEffect fx = m.effect(i, n);
                double x = cx + (RNG.nextDouble() * 2 - 1) * w, y = cy + (RNG.nextDouble() * 2 - 1) * h, z = cz + (RNG.nextDouble() * 2 - 1) * w;
                double vx = (x - cx) * 0.25 + (RNG.nextDouble() - 0.5) * 0.1 * sp;
                double vy = 0.05 + RNG.nextDouble() * 0.15 * sp;
                double vz = (z - cz) * 0.25 + (RNG.nextDouble() - 0.5) * 0.1 * sp;
                c.particleManager.addParticle(fx, x, y, z, vx, vy, vz);
            }
        } catch (Throwable ignored) {
        } finally {
            spawning = false;
        }
    }

    private ParticleEffect effect(int i, int n) {
        return switch (type.get()) {
            case "Crit" -> ParticleTypes.CRIT;
            case "Magic Crit" -> ParticleTypes.ENCHANTED_HIT;
            case "Hearts" -> ParticleTypes.HEART;
            case "Flame" -> ParticleTypes.FLAME;
            case "Soul Flame" -> ParticleTypes.SOUL_FIRE_FLAME;
            case "Totem" -> ParticleTypes.TOTEM_OF_UNDYING;
            case "End Rod" -> ParticleTypes.END_ROD;
            case "Snowflake" -> ParticleTypes.SNOWFLAKE;
            case "Sparks" -> ParticleTypes.ELECTRIC_SPARK;
            case "Notes" -> ParticleTypes.NOTE;
            case "Cherry Petals" -> ParticleTypes.CHERRY_LEAVES;
            case "Smoke" -> ParticleTypes.LARGE_SMOKE;
            case "Lava" -> ParticleTypes.LAVA;
            default -> {
                int rgb = color.get() & 0xFFFFFF;
                if (rainbow.get()) {
                    float hue = ((System.currentTimeMillis() % 3000) / 3000f + i / (float) Math.max(1, n)) % 1f;
                    rgb = MathHelper.hsvToRgb(hue, 0.85f, 1f) & 0xFFFFFF;
                }
                yield new DustParticleEffect(rgb, size.getFloat());
            }
        };
    }

    /** Hide the normal hit particles? (checked by the particle filter; never hides our own) */
    public static boolean hidesVanilla(ParticleEffect effect) {
        if (spawning || effect == null) return false;
        HitParticlesModule m = ModuleManager.get(HitParticlesModule.class);
        if (m == null || !m.isEnabled() || !m.hideVanilla.get()) return false;
        ParticleType<?> t = effect.getType();
        return t == ParticleTypes.CRIT || t == ParticleTypes.ENCHANTED_HIT || t == ParticleTypes.DAMAGE_INDICATOR
                || t == ParticleTypes.SWEEP_ATTACK;
    }
}
