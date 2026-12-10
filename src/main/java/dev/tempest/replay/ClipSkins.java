package dev.tempest.replay;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.PlayerSkinTextureDownloader;
import net.minecraft.client.util.DefaultSkinHelper;
import net.minecraft.entity.player.PlayerSkinType;
import net.minecraft.entity.player.SkinTextures;
import net.minecraft.util.Identifier;

import java.net.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Skins for players in a clip when they aren't in your tab list (e.g. watching from the main menu): the skin's URL
 * is saved with the clip, downloaded once (kept in tempest-clips/.skins) and used for their replay copy.
 */
final class ClipSkins {
    private static final Map<String, SkinTextures> READY = new ConcurrentHashMap<>();
    private static final Set<String> LOADING = ConcurrentHashMap.newKeySet();
    private static PlayerSkinTextureDownloader downloader;

    private ClipSkins() { }

    static SkinTextures get(Clip.Skin skin, UUID real) {
        SkinTextures fallback = real == null ? DefaultSkinHelper.getSteve() : DefaultSkinHelper.getSkinTextures(real);
        if (skin == null || skin.url() == null) return fallback;
        SkinTextures t = READY.get(skin.url());
        if (t != null) return t;
        if (LOADING.add(skin.url())) load(skin);
        return fallback;
    }

    private static void load(Clip.Skin skin) {
        try {
            MinecraftClient c = MinecraftClient.getInstance();
            if (downloader == null) downloader = new PlayerSkinTextureDownloader(Proxy.NO_PROXY, c.getTextureManager(), c);
            String url = skin.url();
            String hash = url.substring(url.lastIndexOf('/') + 1).toLowerCase().replaceAll("[^a-z0-9]", "");
            if (hash.isEmpty()) hash = Integer.toHexString(url.hashCode());
            Path file = ReplayFile.dir().resolve(".skins").resolve(hash + ".png");
            Files.createDirectories(file.getParent());
            Identifier id = Identifier.of("tempest", "clip_skins/" + hash);
            PlayerSkinType model = skin.slim() ? PlayerSkinType.SLIM : PlayerSkinType.WIDE;
            downloader.downloadAndRegisterTexture(id, file, url, true)
                    .thenAccept(asset -> READY.put(url, SkinTextures.create(asset, null, null, model)))
                    .exceptionally(e -> null);
        } catch (Throwable ignored) { }
    }
}
