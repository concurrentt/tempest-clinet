package dev.tempest.modules;

import dev.tempest.gui.Draw;
import dev.tempest.gui.TempestToast;
import dev.tempest.module.ActionSetting;
import dev.tempest.module.BoolSetting;
import dev.tempest.module.Category;
import dev.tempest.module.Module;
import dev.tempest.module.NumberSetting;
import dev.tempest.replay.ReplayFile;
import dev.tempest.replay.ReplayLibraryScreen;
import dev.tempest.replay.ReplayPlayer;
import dev.tempest.replay.ReplayRecorder;
import dev.tempest.replay.ReplayScreen;
import dev.tempest.replay.VoiceClips;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import org.lwjgl.glfw.GLFW;

/**
 * Clips: while it's on it quietly keeps the last 30-60 seconds around you in memory (players, crystals, swings,
 * hits, gear, totem pops - and voice chat if Simple Voice Chat is installed). Press M and that's saved as a clip
 * (it can also clip on its own when you die). Your clips: N, or main menu -> Clips. Watch takes you back to the
 * server or world it happened in and plays it there: free camera, pause, skip, speed, teleport to players, voices.
 */
public class ReplayModModule extends Module {
    private final NumberSetting seconds = add(new NumberSetting("seconds", "Clip Length (seconds)", 30, 30, 60, 5));
    private final NumberSetting range = add(new NumberSetting("range", "Range (blocks)", 48, 16, 96, 4));
    private final BoolSetting voices = add(new BoolSetting("voices", "Record Voice Chat", true));
    private final BoolSetting myVoice = add(new BoolSetting("my_voice", "Include My Voice", true));
    private final BoolSetting clipOnDeath = add(new BoolSetting("save_on_death", "Clip When You Die", true));
    private final KeyBinding clipKey = bindKey("clip", "Clip It", GLFW.GLFW_KEY_M);
    private final KeyBinding openKey = bindKey("open_clips", "Open Clips", GLFW.GLFW_KEY_N);
    private boolean wasDead;

    public ReplayModModule() {
        super("replay_mod", "Clips", "Press a key to clip the last 30-60 seconds - voice chat included - and watch it back.", Category.UTILITY, true);
        keyHint = "M clips the last seconds (with Simple Voice Chat voices). N or main menu -> Clips to watch them. "
                + "Watching: WASD + Space/Shift fly, right-drag to look, P pause, arrows skip, click a name to teleport.";
        add(new ActionSetting("save", "Clip Now", "Clip", () -> clip(MinecraftClient.getInstance(), "Clipped!")));
        add(new ActionSetting("library", "My Clips", "Open", () -> open(MinecraftClient.getInstance())));
    }

    @Override
    public void onTick(MinecraftClient client) {
        VoiceClips.recordVoices = voices.get();
        VoiceClips.recordMine = voices.get() && myVoice.get();
        ReplayLibraryScreen.tickPending(client);
        ReplayPlayer.tick(client);
        ReplayRecorder.tick(client, (int) Math.round(seconds.get()), range.get());
        while (clipKey.wasPressed()) {
            if (!ReplayPlayer.active()) clip(client, "Clipped!");
        }
        while (openKey.wasPressed()) {
            if (client.currentScreen == null && !ReplayPlayer.active()) open(client);
        }
        // clip on death: the moment you die, keep what led up to it
        boolean dead = client.player != null && (client.player.isDead() || client.player.getHealth() <= 0);
        if (dead && !wasDead && clipOnDeath.get() && !ReplayPlayer.active()) clip(client, "Death clipped");
        wasDead = dead;
    }

    @Override
    public void onDisable() {
        VoiceClips.recordVoices = false;
        MinecraftClient c = MinecraftClient.getInstance();
        if (ReplayPlayer.active()) {
            ReplayPlayer.stop(c);
            if (c.currentScreen instanceof ReplayScreen) c.setScreen(null);
        }
    }

    private void open(MinecraftClient c) { c.setScreen(new ReplayLibraryScreen(c.currentScreen)); }

    private void clip(MinecraftClient c, String title) {
        if (c.world == null || c.player == null || ReplayRecorder.buffered() < 1f) return;
        var clip = ReplayRecorder.grab(c, (int) Math.round(seconds.get()));
        new Thread(() -> {                                    // write the file off the game thread
            try {
                ReplayFile.save(clip);
                String line = Math.round(clip.seconds()) + "s" + (clip.hasVoice() ? " with voice chat" : "")
                        + "  ·  N to watch";
                TempestToast.showIcon("film_camera", title, line, Draw.accent(), 3500);
            } catch (Exception e) {
                TempestToast.showIcon("film_camera", "Couldn't save the clip", String.valueOf(e.getMessage()), 0xFF5C6C, 4000);
            }
        }, "Tempest clip saver").start();
    }
}
