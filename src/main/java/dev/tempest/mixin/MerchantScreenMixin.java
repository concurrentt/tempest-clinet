package dev.tempest.mixin;

import dev.tempest.modules.AutoTradeModule;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.screen.ingame.MerchantScreen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.screen.MerchantScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.village.TradeOffer;
import net.minecraft.village.TradeOfferList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Auto Trade: an "Auto Trade" button above the villager trading window. It locks onto the trade you picked and
 * repeats only that one: fill the input slots from your inventory (the same as clicking the trade), shift-click
 * the result, again and again. It stops when the trade is out of stock, you run out of items, your inventory is
 * full, you pick a different trade, press the button again, or close the window.
 */
@Mixin(MerchantScreen.class)
public abstract class MerchantScreenMixin extends HandledScreen<MerchantScreenHandler> {
    @Shadow private int selectedIndex;
    @Shadow private void syncRecipeIndex() { }

    @Unique private ButtonWidget tempest$button;
    @Unique private boolean tempest$picked;      // the player has clicked a trade
    @Unique private boolean tempest$running;
    @Unique private boolean tempest$self;        // we're the ones calling syncRecipeIndex
    @Unique private int tempest$locked = -1;     // the only trade we will do
    @Unique private int tempest$wait;
    @Unique private int tempest$refills;         // refills in a row that gave no result = out of items
    @Unique private int tempest$stuck;           // result still sitting there after taking it = inventory full
    @Unique private int tempest$startUses;
    @Unique private int tempest$done;

    protected MerchantScreenMixin(MerchantScreenHandler handler, PlayerInventory inventory, Text title) {
        super(handler, inventory, title);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void tempest$addButton(CallbackInfo ci) {
        if (!AutoTradeModule.active()) return;
        tempest$button = ButtonWidget.builder(Text.literal("Auto Trade"), b -> tempest$press())
                .dimensions(this.x + 4, this.y - 22, 110, 18).build();
        tempest$refreshButton();
        this.addDrawableChild(tempest$button);
    }

    /** Clicking a trade: remember that one was picked; picking a different one while running stops. */
    @Inject(method = "syncRecipeIndex", at = @At("HEAD"))
    private void tempest$picked(CallbackInfo ci) {
        if (tempest$self) return;
        tempest$picked = true;
        if (tempest$running && selectedIndex != tempest$locked) tempest$stop("you picked a different trade");
        tempest$refreshButton();
    }

    @Unique
    private void tempest$press() {
        if (tempest$running) { tempest$stop(null); return; }
        if (!tempest$picked) return;
        TradeOfferList offers = this.handler.getRecipes();
        if (selectedIndex < 0 || selectedIndex >= offers.size()) return;
        TradeOffer offer = offers.get(selectedIndex);
        if (offer.isDisabled()) { tempest$say("that trade is out of stock"); return; }
        tempest$locked = selectedIndex;
        tempest$running = true;
        tempest$wait = 0;
        tempest$refills = 0;
        tempest$stuck = 0;
        tempest$startUses = offer.getUses();
        tempest$done = 0;
        tempest$refreshButton();
    }

    @Override
    protected void handledScreenTick() {
        super.handledScreenTick();
        if (!tempest$running || this.client == null || this.client.player == null || this.client.interactionManager == null) return;
        TradeOfferList offers = this.handler.getRecipes();
        if (tempest$locked >= offers.size()) { tempest$stop("the trade is gone"); return; }
        TradeOffer offer = offers.get(tempest$locked);
        tempest$done = Math.max(tempest$done, offer.getUses() - tempest$startUses);
        if (offer.isDisabled()) { tempest$stop("out of stock"); return; }
        if (tempest$wait-- > 0) return;
        tempest$wait = AutoTradeModule.delay();

        Slot result = this.handler.getSlot(2);
        if (!result.getStack().isEmpty()) {
            if (++tempest$stuck > 3) { tempest$stop("your inventory is full"); return; }
            // shift-click the result: does the trade as many times as the items in the input slots allow
            this.client.interactionManager.clickSlot(this.handler.syncId, 2, 0, SlotActionType.QUICK_MOVE, this.client.player);
            tempest$refills = 0;
        } else {
            tempest$stuck = 0;
            if (++tempest$refills > 2) { tempest$stop("you ran out of items for it"); return; }
            // the same thing clicking the trade does: move the needed items from your inventory into the slots
            selectedIndex = tempest$locked;
            tempest$self = true;
            try { syncRecipeIndex(); } finally { tempest$self = false; }
        }
        tempest$refreshButton();
    }

    @Unique
    private void tempest$stop(String why) {
        if (!tempest$running) return;
        tempest$running = false;
        if (why != null) tempest$say("stopped - " + why + " (" + tempest$done + " trade" + (tempest$done == 1 ? "" : "s") + ")");
        tempest$refreshButton();
    }

    @Unique
    private void tempest$say(String msg) {
        if (this.client != null && this.client.player != null) this.client.player.sendMessage(Text.literal("Auto Trade: " + msg), true);
    }

    @Unique
    private void tempest$refreshButton() {
        if (tempest$button == null) return;
        if (tempest$running) {
            tempest$button.setMessage(Text.literal("Stop Auto Trade (" + tempest$done + ")"));
            tempest$button.active = true;
            tempest$button.setTooltip(Tooltip.of(Text.literal("Only doing trade #" + (tempest$locked + 1) + ". Click to stop.")));
        } else {
            tempest$button.setMessage(Text.literal("Auto Trade"));
            tempest$button.active = tempest$picked;
            tempest$button.setTooltip(Tooltip.of(Text.literal(tempest$picked
                    ? "Keeps doing the trade you picked (and only that one) until it's out of stock or you run out of items."
                    : "Click a trade on the left first.")));
        }
    }
}
