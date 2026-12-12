package dev.tempest.mixin;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.entity.Entity;
import net.minecraft.network.packet.s2c.play.ItemPickupAnimationS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Pickup Feed: the server tells the client "this item flew into that player" - when that player is you. */
@Mixin(ClientPlayNetworkHandler.class)
public abstract class PickupFeedMixin {
    @Inject(method = "onItemPickupAnimation", require = 0, at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/network/NetworkThreadUtils;forceMainThread(Lnet/minecraft/network/packet/Packet;Lnet/minecraft/network/listener/PacketListener;Lnet/minecraft/network/PacketApplyBatcher;)V"))
    private void tempest$pickup(ItemPickupAnimationS2CPacket packet, CallbackInfo ci) {
        try {
            MinecraftClient c = MinecraftClient.getInstance();
            if (c.world == null || c.player == null || packet.getCollectorEntityId() != c.player.getId()) return;
            Entity e = c.world.getEntityById(packet.getEntityId());
            if (e != null) dev.tempest.modules.PickupFeedModule.onPickup(e, packet.getStackAmount());
        } catch (Throwable ignored) { }
    }
}
