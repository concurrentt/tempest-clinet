package dev.tempest.replay;

import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.events.ClientReceiveSoundEvent;
import de.maxhenkel.voicechat.api.events.ClientSoundEvent;
import de.maxhenkel.voicechat.api.events.EventRegistration;

/**
 * Simple Voice Chat plugin (the "voicechat" entrypoint in fabric.mod.json - only loaded when that mod is installed).
 * It only listens: every voice you hear, and your own mic, gets copied into the clip recorder. Nothing is changed or
 * sent anywhere.
 */
public class TempestVoicePlugin implements VoicechatPlugin {
    @Override
    public String getPluginId() { return "tempest"; }

    @Override
    public void registerEvents(EventRegistration r) {
        VoiceClips.svcPresent = true;
        r.registerEvent(ClientReceiveSoundEvent.EntitySound.class, e -> {
            try { VoiceClips.offer(e.getId(), e.getDistance(), e.getRawAudio()); } catch (Throwable ignored) { }
        }, 0);
        r.registerEvent(ClientReceiveSoundEvent.LocationalSound.class, e -> {
            try { VoiceClips.offer(e.getId(), e.getDistance(), e.getRawAudio()); } catch (Throwable ignored) { }
        }, 0);
        r.registerEvent(ClientReceiveSoundEvent.StaticSound.class, e -> {     // group chat: no distance
            try { VoiceClips.offer(e.getId(), 0f, e.getRawAudio()); } catch (Throwable ignored) { }
        }, 0);
        r.registerEvent(ClientSoundEvent.class, e -> {                       // your own mic
            try { VoiceClips.offer(VoiceClips.ME, 0f, e.getRawAudio()); } catch (Throwable ignored) { }
        }, 0);
    }
}
