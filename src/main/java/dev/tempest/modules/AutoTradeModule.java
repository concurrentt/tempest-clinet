package dev.tempest.modules;

import dev.tempest.module.Category;
import dev.tempest.module.Module;
import dev.tempest.module.ModuleManager;
import dev.tempest.module.NumberSetting;

/**
 * Auto Trade: adds an "Auto Trade" button to villager trading. Pick a trade, press it, and Tempest keeps doing
 * that one trade (and only that one) until the villager is out of stock, you run out of items or your inventory is
 * full. The work is done in MerchantScreenMixin.
 */
public class AutoTradeModule extends Module {
    private final NumberSetting delay = add(new NumberSetting("delay", "Delay (ticks)", 2, 1, 10, 1));

    public AutoTradeModule() {
        super("auto_trade", "Auto Trade", "A button on villagers that repeats the trade you picked, and only that one.", Category.QOL, true);
        keyHint = "Click a trade, then press Auto Trade above the trading window. Press it again (or pick another trade) to stop.";
    }

    public static boolean active() { return ModuleManager.enabled(AutoTradeModule.class); }

    /** Ticks to wait between steps. */
    public static int delay() {
        AutoTradeModule m = ModuleManager.get(AutoTradeModule.class);
        return m == null ? 2 : Math.max(1, (int) Math.round(m.delay.get()));
    }
}
