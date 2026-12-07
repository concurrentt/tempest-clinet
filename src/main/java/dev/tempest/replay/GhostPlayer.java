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
 * A replay copy of a player. It gets its own random UUID (two entities can't share one in a world) but borrows the
 * real player's skin from the tab list.
 */
final class GhostPlayer extends OtherClientPlayerEntity {
    private final UUID real;

    GhostPlayer(ClientWorld world, UUID real, String name) {
        super(world, new GameProfile(UUID.randomUUID(), name == null ? "Player" : name));
        this.real = real;
    }

    @Override
    public SkinTextures getSkin() {
        ClientPlayNetworkHandler h = MinecraftClient.getInstance().getNetworkHandler();
        PlayerListEntry e = h == null || real == null ? null : h.getPlayerListEntry(real);
        return e != null ? e.getSkinTextures() : super.getSkin();
    }
}
