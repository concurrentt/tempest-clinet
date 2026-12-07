package dev.tempest.replay;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Always-on rolling recording (while Clips is on): every tick it notes where every player (and end
 * crystal) near you is, which way they face, how they stand, what they hold and wear, swings, hurts, totem pops and
 * voice chat, and keeps the last N seconds in memory. Nothing is saved until you clip it - very light.
 */
public final class ReplayRecorder {
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND, EquipmentSlot.FEET,
            EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD};
    private static final ArrayDeque<Clip.Frame> BUFFER = new ArrayDeque<>();
    private static final List<Integer> PENDING_POPS = new ArrayList<>();
    private static Object lastWorld;

    private ReplayRecorder() { }

    /** A totem pop (from the entity status hook). */
    public static void onStatus(Entity e, byte status) {
        if (e != null && status == 35) synchronized (PENDING_POPS) { PENDING_POPS.add(e.getId()); }
    }

    /** One tick of recording. {@code seconds} = how much to keep, {@code range} in blocks. */
    public static void tick(MinecraftClient c, int seconds, double range) {
        if (c.world == null || c.player == null) { BUFFER.clear(); lastWorld = null; VoiceClips.drainInto(null); return; }
        if (lastWorld != c.world) { BUFFER.clear(); lastWorld = c.world; }    // new world / dimension: start over
        if (ReplayPlayer.active()) { VoiceClips.drainInto(null); return; }      // don't record the replay itself
        Clip.Frame f = new Clip.Frame();
        double r2 = range * range;
        for (Entity e : c.world.getEntities()) {
            boolean isPlayer = e instanceof PlayerEntity;
            boolean wanted = isPlayer || e instanceof EndCrystalEntity;
            if (!wanted || e.isRemoved() || e.squaredDistanceTo(c.player) > r2) continue;
            if (isPlayer && ((PlayerEntity) e).isSpectator()) continue;
            f.snaps.add(snap(e, isPlayer));
        }
        synchronized (PENDING_POPS) { f.pops.addAll(PENDING_POPS); PENDING_POPS.clear(); }
        VoiceClips.drainInto(f);
        BUFFER.addLast(f);
        int max = Math.max(20, seconds * 20);
        while (BUFFER.size() > max) BUFFER.removeFirst();
    }

    private static Clip.Snap snap(Entity e, boolean isPlayer) {
        Clip.Snap s = new Clip.Snap();
        s.id = e.getId();
        s.player = isPlayer;
        s.type = Registries.ENTITY_TYPE.getId(e.getType()).toString();
        s.uuid = e.getUuid();
        s.name = isPlayer ? e.getName().getString() : null;
        s.x = (float) e.getX();
        s.y = (float) e.getY();
        s.z = (float) e.getZ();
        s.yaw = e.getYaw();
        s.pitch = e.getPitch();
        s.pose = (byte) e.getPose().ordinal();
        byte fl = 0;
        if (e.isSneaking()) fl |= Clip.Snap.SNEAK;
        if (e.isOnGround()) fl |= Clip.Snap.ON_GROUND;
        if (e.isSprinting()) fl |= Clip.Snap.SPRINT;
        s.flags = fl;
        if (e instanceof LivingEntity le) {
            s.headYaw = le.headYaw;
            s.bodyYaw = le.bodyYaw;
            s.swing = le.handSwingProgress;
            s.hurt = (byte) le.hurtTime;
            for (int i = 0; i < SLOTS.length; i++) {
                ItemStack st = le.getEquippedStack(SLOTS[i]);
                if (st.isEmpty()) continue;
                s.equip[i] = st.getItem();
                if (st.hasGlint()) s.glint |= (byte) (1 << i);
            }
        } else {
            s.headYaw = s.bodyYaw = e.getYaw();
        }
        return s;
    }

    /** How many seconds are recorded right now. */
    public static float buffered() { return BUFFER.size() / 20f; }

    /** A copy of the last {@code seconds} (or everything recorded so far). */
    public static Clip grab(MinecraftClient c, int seconds) {
        List<Clip.Frame> all = new ArrayList<>(BUFFER);
        int from = Math.max(0, all.size() - Math.max(20, seconds * 20));
        List<Clip.Frame> frames = new ArrayList<>(all.subList(from, all.size()));
        return new Clip(frames, where(c), c.world == null ? "" : c.world.getRegistryKey().getValue().toString(),
                System.currentTimeMillis(), c.player == null ? -1 : c.player.getId());
    }

    /** The server address, or "sp:" + the world's folder name in singleplayer (so it can be opened again). */
    public static String where(MinecraftClient c) {
        if (c.getCurrentServerEntry() != null) return c.getCurrentServerEntry().address;
        if (c.getServer() != null) {
            try {
                java.nio.file.Path root = c.getServer().getSavePath(net.minecraft.util.WorldSavePath.ROOT).toAbsolutePath().normalize();
                return "sp:" + root.getFileName();
            } catch (Throwable ignored) { }
            return "sp:" + c.getServer().getSaveProperties().getLevelName();
        }
        return "unknown";
    }

    /** Equipment slot order used in Snap.equip. */
    static EquipmentSlot slot(int i) { return SLOTS[i]; }
}
