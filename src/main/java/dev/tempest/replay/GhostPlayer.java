package dev.tempest.replay;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.network.OtherClientPlayerEntity;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.player.SkinTextures;

import java.util.UUID;

/**
 * A clip copy of a player. It gets its own random UUID (two entities can't share one in a world). Its skin comes
 * from the tab list when that player is around, otherwise from the skin saved with the clip.
 */
final class GhostPlayer extends OtherClientPlayerEntity {
    private final UUID real;
    private final Clip.Skin skin;

    GhostPlayer(ClientWorld world, UUID real, String name, Clip.Skin skin) {
        super(world, new GameProfile(UUID.randomUUID(), name == null ? "Player" : name));
        this.real = real;
        this.skin = skin;
    }

    @Override
    public SkinTextures getSkin() {
        if (!ClipViewer.active()) {
            ClientPlayNetworkHandler h = MinecraftClient.getInstance().getNetworkHandler();
            PlayerListEntry e = h == null || real == null ? null : h.getPlayerListEntry(real);
            if (e != null) return e.getSkinTextures();
        }
        return ClipSkins.get(skin, real);
    }
}
