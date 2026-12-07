package dev.tempest.mixin;

import dev.tempest.modules.TotemTweaksModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.item.HeldItemRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HeldItemRenderer.class)
public class HeldItemRendererMixin {
    @Shadow private ItemStack mainHand;
    @Shadow private ItemStack offHand;
    @Shadow private float equipProgressMainHand;
    @Shadow private float equipProgressOffHand;
    @Shadow private float lastEquipProgressMainHand;
    @Shadow private float lastEquipProgressOffHand;

    @Unique private int tempest$heldPushes;

    /** Held totem size: scale around the item itself while it is drawn in first person. */
    @Inject(method = "renderItem(Lnet/minecraft/entity/LivingEntity;Lnet/minecraft/item/ItemStack;Lnet/minecraft/item/ItemDisplayContext;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;I)V",
            at = @At("HEAD"), require = 0)
    private void tempest$heldSizeStart(LivingEntity entity, ItemStack stack, @Coerce Object displayContext, MatrixStack matrices,
                                      @Coerce Object queue, int light, CallbackInfo ci) {
        float f = TotemTweaksModule.heldScale(entity, stack, displayContext);
        if (f == 1f) return;
        matrices.push();
        matrices.scale(f, f, f);
        tempest$heldPushes++;
    }

    @Inject(method = "renderItem(Lnet/minecraft/entity/LivingEntity;Lnet/minecraft/item/ItemStack;Lnet/minecraft/item/ItemDisplayContext;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;I)V",
            at = @At("RETURN"), require = 0)
    private void tempest$heldSizeEnd(LivingEntity entity, ItemStack stack, @Coerce Object displayContext, MatrixStack matrices,
                                    @Coerce Object queue, int light, CallbackInfo ci) {
        if (tempest$heldPushes > 0 && TotemTweaksModule.heldScale(entity, stack, displayContext) != 1f) {
            matrices.pop();
            tempest$heldPushes--;
        }
    }

    // ---------------------------------------------------------------- Held Item Editor (view model)
    @Unique private int tempest$movePushes, tempest$shapePushes;

    private static final String FIRST_PERSON =
            "renderFirstPersonItem(Lnet/minecraft/client/network/AbstractClientPlayerEntity;FFLnet/minecraft/util/Hand;FLnet/minecraft/item/ItemStack;FLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;I)V";
    private static final String RENDER_ITEM =
            "renderItem(Lnet/minecraft/entity/LivingEntity;Lnet/minecraft/item/ItemStack;Lnet/minecraft/item/ItemDisplayContext;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/command/OrderedRenderCommandQueue;I)V";

    @Unique
    private static boolean tempest$rightArm(net.minecraft.client.network.AbstractClientPlayerEntity player, net.minecraft.util.Hand hand) {
        net.minecraft.util.Arm main = player.getMainArm();
        net.minecraft.util.Arm arm = hand == net.minecraft.util.Hand.MAIN_HAND ? main : main.getOpposite();
        return arm == net.minecraft.util.Arm.RIGHT;
    }

    /** Moves the whole first-person hand (position sliders). */
    @Inject(method = FIRST_PERSON, at = @At("HEAD"), require = 0)
    private void tempest$viewModelMove(net.minecraft.client.network.AbstractClientPlayerEntity player, float tickDelta, float pitch,
                                        net.minecraft.util.Hand hand, float swing, ItemStack item, float equip, MatrixStack matrices,
                                        @Coerce Object queue, int light, CallbackInfo ci) {
        if (dev.tempest.modules.ViewModelModule.move(matrices, tempest$rightArm(player, hand), hand == net.minecraft.util.Hand.MAIN_HAND)) tempest$movePushes++;
    }

    @Inject(method = FIRST_PERSON, at = @At("RETURN"), require = 0)
    private void tempest$viewModelMoveEnd(net.minecraft.client.network.AbstractClientPlayerEntity player, float tickDelta, float pitch,
                                           net.minecraft.util.Hand hand, float swing, ItemStack item, float equip, MatrixStack matrices,
                                           @Coerce Object queue, int light, CallbackInfo ci) {
        if (tempest$movePushes > 0) { matrices.pop(); tempest$movePushes--; }
    }

    /** Turns and resizes the held item in place (size and angle sliders), first person only. */
    @Inject(method = RENDER_ITEM, at = @At("HEAD"), require = 0)
    private void tempest$viewModelShape(LivingEntity entity, ItemStack stack, @Coerce Object displayContext, MatrixStack matrices,
                                         @Coerce Object queue, int light, CallbackInfo ci) {
        if (!(displayContext instanceof Enum<?> ctx)) return;
        String n = ctx.name();
        boolean right = n.equals("FIRST_PERSON_RIGHT_HAND");
        if (!right && !n.equals("FIRST_PERSON_LEFT_HAND")) return;
        if (!(entity instanceof net.minecraft.client.network.AbstractClientPlayerEntity p)) return;
        boolean mainArmRight = p.getMainArm() == net.minecraft.util.Arm.RIGHT;
        if (dev.tempest.modules.ViewModelModule.shape(matrices, right, right == mainArmRight)) tempest$shapePushes++;
    }

    @Inject(method = RENDER_ITEM, at = @At("RETURN"), require = 0)
    private void tempest$viewModelShapeEnd(LivingEntity entity, ItemStack stack, @Coerce Object displayContext, MatrixStack matrices,
                                            @Coerce Object queue, int light, CallbackInfo ci) {
        if (tempest$shapePushes > 0) { matrices.pop(); tempest$shapePushes--; }
    }

    /** Keeps a held totem fully raised so it never plays the equip animation. */
    @Inject(method = "updateHeldItems", at = @At("TAIL"))
    private void tempest$noTotemEquip(CallbackInfo ci) {
        if (!TotemTweaksModule.noEquip()) return;
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null) return;

        ItemStack actualMain = client.player.getMainHandStack();
        ItemStack actualOff = client.player.getOffHandStack();

        // The renderer keeps its own copies of both held stacks. When a totem is
        // consumed or swapped, synchronize those copies immediately so the old
        // totem model cannot remain visible until the next equip interpolation.
        if (mainHand.isOf(Items.TOTEM_OF_UNDYING) || actualMain.isOf(Items.TOTEM_OF_UNDYING)) {
            if (!ItemStack.areEqual(mainHand, actualMain)) {
                mainHand = actualMain.copy();
                equipProgressMainHand = 1f;
                lastEquipProgressMainHand = 1f;
            } else if (actualMain.isOf(Items.TOTEM_OF_UNDYING)) {
                equipProgressMainHand = 1f;
                lastEquipProgressMainHand = 1f;
            }
        }

        if (offHand.isOf(Items.TOTEM_OF_UNDYING) || actualOff.isOf(Items.TOTEM_OF_UNDYING)) {
            if (!ItemStack.areEqual(offHand, actualOff)) {
                offHand = actualOff.copy();
                equipProgressOffHand = 1f;
                lastEquipProgressOffHand = 1f;
            } else if (actualOff.isOf(Items.TOTEM_OF_UNDYING)) {
                equipProgressOffHand = 1f;
                lastEquipProgressOffHand = 1f;
            }
        }
    }
}
