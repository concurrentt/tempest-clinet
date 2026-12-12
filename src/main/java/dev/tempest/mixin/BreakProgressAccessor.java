package dev.tempest.mixin;

import net.minecraft.client.network.ClientPlayerInteractionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Break Ring: how far along mining the current block is (0..1). */
@Mixin(ClientPlayerInteractionManager.class)
public interface BreakProgressAccessor {
    @Accessor("currentBreakingProgress")
    float tempest$breakProgress();
}
