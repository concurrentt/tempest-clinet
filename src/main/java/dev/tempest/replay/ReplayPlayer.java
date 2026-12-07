package dev.tempest.replay;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.Perspective;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityPose;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.SpawnReason;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Plays a clip back right where you are: the real players are hidden and replay copies ("ghosts") act out what was
 * recorded, while you watch through a free camera. Pause, skip back/forward, change speed, scrub the timeline, and
 * teleport the camera to any player. Your own player stays where it is (in multiplayer you're still in the game!).
 */
public final class ReplayPlayer {
    private static final float[] SPEEDS = {0.25f, 0.5f, 1f, 2f, 4f};

    private static Clip clip;
    private static float cursor;
    private static int lastIndex = -1;
    private static boolean playing;
    private static int speedIx = 2;
    private static final Map<Integer, Entity> GHOSTS = new HashMap<>();
    private static final Set<Entity> MINE = Collections.newSetFromMap(new IdentityHashMap<>());
    private static int nextId = -1_500_000;
    private static Entity cam;
    // free camera
    private static double cx, cy, cz;
    private static float yaw, pitch, flySpeed = 0.6f;
    // what we change and put back
    private static boolean savedHud;
    private static Perspective savedPerspective;

    private ReplayPlayer() { }

    public static boolean active() { return clip != null; }

    /** Real entities are hidden while a replay plays (only the ghosts and the camera show). */
    public static boolean hides(Entity e) { return clip != null && !MINE.contains(e); }

    public static Clip clip() { return clip; }
    public static float cursor() { return cursor; }
    public static boolean playing() { return playing; }
    public static float speed() { return SPEEDS[speedIx]; }

    /** Starts watching a clip. */
    public static boolean start(MinecraftClient c, Clip k) {
        if (clip != null || c.world == null || c.player == null || k == null || k.length() < 2) return false;
        ClientWorld w = c.world;
        cam = EntityType.MARKER.create(w, SpawnReason.LOAD);
        if (cam == null) return false;
        cam.setId(nextId--);
        clip = k;
        MINE.add(cam);
        w.addEntity(cam);
        // start the camera a little behind and above where you were
        Clip.Snap me = find(k.frames.get(0).snaps, k.selfId);
        Entity anchor = me != null ? null : c.player;
        double sx = me != null ? me.x : anchor.getX(), sy = me != null ? me.y : anchor.getY(), sz = me != null ? me.z : anchor.getZ();
        float syaw = me != null ? me.yaw : c.player.getYaw();
        double r = Math.toRadians(syaw);
        cx = sx + Math.sin(r) * 3.5;
        cy = sy + 2.4;
        cz = sz - Math.cos(r) * 3.5;
        yaw = syaw;
        pitch = 20f;
        placeCamera(true);
        savedHud = c.options.hudHidden;
        savedPerspective = c.options.getPerspective();
        c.options.hudHidden = true;
        c.options.setPerspective(Perspective.FIRST_PERSON);
        c.setCameraEntity(cam);
        cursor = 0;
        lastIndex = -1;
        playing = true;
        if (k.hasVoice()) VoiceClips.open();
        apply(c, true);
        return true;
    }

    /** Stops and puts everything back. */
    public static void stop(MinecraftClient c) {
        if (clip == null) return;
        if (c.world != null) {
            for (Entity g : GHOSTS.values()) c.world.removeEntity(g.getId(), Entity.RemovalReason.DISCARDED);
            if (cam != null) c.world.removeEntity(cam.getId(), Entity.RemovalReason.DISCARDED);
        }
        GHOSTS.clear();
        MINE.clear();
        cam = null;
        clip = null;
        VoiceClips.close();
        c.options.hudHidden = savedHud;
        if (savedPerspective != null) c.options.setPerspective(savedPerspective);
        if (c.player != null) c.setCameraEntity(c.player);
    }

    // ---------------------------------------------------------------- controls
    public static void togglePause() {
        if (clip == null) return;
        if (!playing && cursor >= clip.length() - 1) cursor = 0;      // at the end: play from the start again
        playing = !playing;
        if (!playing) VoiceClips.flush();
    }

    public static void skip(float seconds) { seek(cursor + seconds * 20f); }

    public static void seek(float tick) {
        if (clip == null) return;
        cursor = MathHelper.clamp(tick, 0, clip.length() - 1);
        lastIndex = (int) cursor;               // no totem pops (or voices) for frames jumped over
        VoiceClips.flush();
        apply(MinecraftClient.getInstance(), true);
    }

    public static void faster(int dir) { speedIx = MathHelper.clamp(speedIx + dir, 0, SPEEDS.length - 1); VoiceClips.flush(); }

    public static void cycleSpeed() { speedIx = (speedIx + 1) % SPEEDS.length; VoiceClips.flush(); }

    /** Is this player talking (voice chat) right about now in the clip? */
    public static boolean talking(Clip.Snap s) {
        if (clip == null) return false;
        int i = (int) cursor;
        for (int k = Math.max(0, i - 3); k <= i; k++) {
            for (Clip.Voice v : clip.frames.get(k).voice) if (isFrom(v, s)) return true;
        }
        return false;
    }

    private static boolean isFrom(Clip.Voice v, Clip.Snap s) {
        return v.who().equals(VoiceClips.ME) ? s.id == clip.selfId : v.who().equals(s.uuid);
    }

    /** Voices get quieter the further the camera is from whoever is talking (never fully silent). */
    private static double voiceVolume(Clip.Frame f, Clip.Voice v) {
        if (v.range() <= 0f) return 1.0;
        for (Clip.Snap s : f.snaps) {
            if (!isFrom(v, s)) continue;
            double dx = s.x - cx, dy = s.y + 1.6 - cy, dz = s.z - cz;
            return Math.max(0.25, 1.0 - Math.sqrt(dx * dx + dy * dy + dz * dz) / v.range());
        }
        return 0.5;                              // talking from somewhere we didn't record
    }

    public static void look(double dYaw, double dPitch) {
        yaw += (float) dYaw;
        pitch = MathHelper.clamp(pitch + (float) dPitch, -90f, 90f);
        if (cam != null) {
            cam.setYaw(yaw); cam.lastYaw = yaw;
            cam.setPitch(pitch); cam.lastPitch = pitch;
        }
    }

    public static void changeFlySpeed(double dir) { flySpeed = MathHelper.clamp(flySpeed * (dir > 0 ? 1.25f : 0.8f), 0.1f, 4f); }

    /** Players in the frame being shown: {recorded id, name}. */
    public static List<Clip.Snap> players() {
        List<Clip.Snap> out = new ArrayList<>();
        if (clip == null) return out;
        for (Clip.Snap s : clip.frames.get((int) cursor).snaps) if (s.player) out.add(s);
        return out;
    }

    /** Moves the camera just behind a player, looking where they look. */
    public static void teleportTo(int recordedId) {
        if (clip == null) return;
        Clip.Snap s = find(clip.frames.get((int) cursor).snaps, recordedId);
        if (s == null) return;
        double r = Math.toRadians(s.yaw);
        cx = s.x + Math.sin(r) * 2.6;
        cy = s.y + 2.1;
        cz = s.z - Math.cos(r) * 2.6;
        yaw = s.yaw;
        pitch = 18f;
        placeCamera(true);
    }

    // ---------------------------------------------------------------- every tick
    public static void tick(MinecraftClient c) {
        if (clip == null) return;
        if (c.world == null || c.player == null || cam == null || cam.getEntityWorld() != c.world) {
            // left the world (or changed dimension) mid-replay: just drop everything
            clip = null; GHOSTS.clear(); MINE.clear(); cam = null;
            VoiceClips.close();
            c.options.hudHidden = savedHud;
            if (savedPerspective != null) c.options.setPerspective(savedPerspective);
            if (c.currentScreen instanceof ReplayScreen) c.setScreen(null);
            return;
        }
        if (playing) {
            cursor += speed();
            if (cursor >= clip.length() - 1) { cursor = clip.length() - 1; playing = false; }
        }
        apply(c, false);
        fly(c);
    }

    private static void fly(MinecraftClient c) {
        var win = c.getWindow();
        double f = 0, s = 0, u = 0;
        if (InputUtil.isKeyPressed(win, GLFW.GLFW_KEY_W)) f += 1;
        if (InputUtil.isKeyPressed(win, GLFW.GLFW_KEY_S)) f -= 1;
        if (InputUtil.isKeyPressed(win, GLFW.GLFW_KEY_D)) s += 1;
        if (InputUtil.isKeyPressed(win, GLFW.GLFW_KEY_A)) s -= 1;
        if (InputUtil.isKeyPressed(win, GLFW.GLFW_KEY_SPACE)) u += 1;
        if (InputUtil.isKeyPressed(win, GLFW.GLFW_KEY_LEFT_SHIFT)) u -= 1;
        double r = Math.toRadians(yaw);
        double fx = -Math.sin(r), fz = Math.cos(r);           // forward on the ground
        double sx = -fz, sz = fx;                              // right
        double sp = flySpeed * (InputUtil.isKeyPressed(win, GLFW.GLFW_KEY_LEFT_CONTROL) ? 2.5 : 1);
        cx += (fx * f - sx * s) * sp;
        cz += (fz * f - sz * s) * sp;
        cy += u * sp;
        placeCamera(false);
    }

    private static void placeCamera(boolean jump) {
        if (cam == null) return;
        cam.lastX = jump ? cx : cam.getX();
        cam.lastY = jump ? cy : cam.getY();
        cam.lastZ = jump ? cz : cam.getZ();
        cam.lastRenderX = cam.lastX; cam.lastRenderY = cam.lastY; cam.lastRenderZ = cam.lastZ;
        cam.setPosition(cx, cy, cz);
        cam.setYaw(yaw); cam.lastYaw = yaw;
        cam.setPitch(pitch); cam.lastPitch = pitch;
    }

    // ---------------------------------------------------------------- acting out a frame
    private static Clip.Snap find(List<Clip.Snap> snaps, int id) {
        for (Clip.Snap s : snaps) if (s.id == id) return s;
        return null;
    }

    private static void apply(MinecraftClient c, boolean jump) {
        ClientWorld w = c.world;
        int i = (int) cursor;
        float t = cursor - i;
        Clip.Frame a = clip.frames.get(i), b = clip.frames.get(Math.min(i + 1, clip.length() - 1));
        Map<Integer, Clip.Snap> next = new HashMap<>();
        for (Clip.Snap s : b.snaps) next.put(s.id, s);

        java.util.HashSet<Integer> seen = new java.util.HashSet<>();
        for (Clip.Snap s : a.snaps) {
            seen.add(s.id);
            Entity g = GHOSTS.get(s.id);
            boolean fresh = false;
            if (g == null) {
                g = create(w, s);
                if (g == null) continue;
                GHOSTS.put(s.id, g);
                fresh = true;
            }
            Clip.Snap n = next.getOrDefault(s.id, s);
            pose(g, s, n, t, jump || fresh);
        }
        // anyone not in this frame has left (or died): take their ghost away
        GHOSTS.entrySet().removeIf(e -> {
            if (seen.contains(e.getKey())) return false;
            w.removeEntity(e.getValue().getId(), Entity.RemovalReason.DISCARDED);
            MINE.remove(e.getValue());
            return true;
        });
        // totem pops (and voices, at 1x) in the frames we just passed (not when skipping)
        if (!jump && i > lastIndex) {
            boolean voices = playing && speed() == 1f;
            float master = c.options.getSoundVolume(SoundCategory.MASTER);
            for (int k = Math.max(0, lastIndex + 1); k <= i; k++) {
                Clip.Frame fk = clip.frames.get(k);
                if (voices) VoiceClips.play(fk.voice, v -> voiceVolume(fk, v), master);
                for (int id : clip.frames.get(k).pops) {
                    Entity g = GHOSTS.get(id);
                    if (g == null) continue;
                    c.particleManager.addEmitter(g, ParticleTypes.TOTEM_OF_UNDYING, 30);
                    w.playSoundClient(g.getX(), g.getY(), g.getZ(), SoundEvents.ITEM_TOTEM_USE, SoundCategory.PLAYERS, 0.8f, 1f, false);
                }
            }
        }
        lastIndex = i;
    }

    private static Entity create(ClientWorld w, Clip.Snap s) {
        Entity g;
        if (s.player) g = new GhostPlayer(w, s.uuid, s.name);
        else {
            EntityType<?> type = Registries.ENTITY_TYPE.get(Identifier.tryParse(s.type));
            g = type == null ? null : type.create(w, SpawnReason.LOAD);
        }
        if (g == null) return null;
        g.setId(nextId--);
        g.setPosition(s.x, s.y, s.z);
        MINE.add(g);
        w.addEntity(g);
        return g;
    }

    private static float angle(float a, float b, float t) { return a + MathHelper.wrapDegrees(b - a) * t; }

    private static void pose(Entity g, Clip.Snap a, Clip.Snap b, float t, boolean jump) {
        double x = MathHelper.lerp(t, a.x, b.x), y = MathHelper.lerp(t, a.y, b.y), z = MathHelper.lerp(t, a.z, b.z);
        g.lastX = jump ? x : g.getX();
        g.lastY = jump ? y : g.getY();
        g.lastZ = jump ? z : g.getZ();
        g.lastRenderX = g.lastX; g.lastRenderY = g.lastY; g.lastRenderZ = g.lastZ;
        g.setPosition(x, y, z);
        float yw = angle(a.yaw, b.yaw, t), pt = MathHelper.lerp(t, a.pitch, b.pitch);
        g.lastYaw = jump ? yw : g.getYaw();
        g.lastPitch = jump ? pt : g.getPitch();
        g.setYaw(yw);
        g.setPitch(pt);
        EntityPose[] poses = EntityPose.values();
        if (a.pose >= 0 && a.pose < poses.length) g.setPose(poses[a.pose]);
        g.setSneaking((a.flags & Clip.Snap.SNEAK) != 0);
        g.setSprinting((a.flags & Clip.Snap.SPRINT) != 0);
        g.setOnGround((a.flags & Clip.Snap.ON_GROUND) != 0);
        if (g instanceof LivingEntity le) {
            float hy = angle(a.headYaw, b.headYaw, t), by = angle(a.bodyYaw, b.bodyYaw, t);
            le.lastHeadYaw = jump ? hy : le.headYaw;
            le.lastBodyYaw = jump ? by : le.bodyYaw;
            le.setHeadYaw(hy);
            le.setBodyYaw(by);
            le.hurtTime = a.hurt;
            le.maxHurtTime = 10;
            float sw = MathHelper.lerp(t, a.swing, b.swing < a.swing ? a.swing : b.swing);
            le.lastHandSwingProgress = jump ? sw : le.handSwingProgress;
            le.handSwingProgress = sw;
            for (int k = 0; k < a.equip.length; k++) {
                var slot = ReplayRecorder.slot(k);
                ItemStack cur = le.getEquippedStack(slot);
                if (a.equip[k] == null) { if (!cur.isEmpty()) le.equipStack(slot, ItemStack.EMPTY); }
                else if (!cur.isOf(a.equip[k])) le.equipStack(slot, new ItemStack(a.equip[k]));
            }
            le.updateLimbs(false);
        }
    }
}
