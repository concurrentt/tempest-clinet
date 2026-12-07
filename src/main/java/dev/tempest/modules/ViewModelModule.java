package dev.tempest.modules;

import dev.tempest.module.ActionSetting;
import dev.tempest.module.BoolSetting;
import dev.tempest.module.Category;
import dev.tempest.module.Module;
import dev.tempest.module.ModuleManager;
import dev.tempest.module.NumberSetting;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.RotationAxis;

/**
 * Held Item Editor (view model): the size, position and angle of the items in your hands in first person - a
 * smaller sword, a totem tucked lower, and so on. The off hand can copy the main hand (mirrored) or have its own.
 * Only changes what you see. Applied in HeldItemRendererMixin.
 */
public final class ViewModelModule extends Module {
    private final Hand main = new Hand("main", "");
    private final BoolSetting sameOff = add(new BoolSetting("same_off", "Off Hand Same As Main (mirrored)", true));
    private final Hand off = new Hand("off", "Off Hand ");

    /** One hand's numbers. */
    private final class Hand {
        final NumberSetting size, x, y, z, rx, ry, rz;
        Hand(String id, String label) {
            size = add(new NumberSetting(id + "_size", label + "Size", 1.0, 0.3, 1.5, 0.05));
            x = add(new NumberSetting(id + "_x", label + "Left / Right", 0.0, -1.0, 1.0, 0.02));
            y = add(new NumberSetting(id + "_y", label + "Down / Up", 0.0, -1.0, 1.0, 0.02));
            z = add(new NumberSetting(id + "_z", label + "Closer / Further", 0.0, -1.0, 1.0, 0.02));
            rx = add(new NumberSetting(id + "_rx", label + "Tilt", 0.0, -180, 180, 5));
            ry = add(new NumberSetting(id + "_ry", label + "Turn", 0.0, -180, 180, 5));
            rz = add(new NumberSetting(id + "_rz", label + "Roll", 0.0, -180, 180, 5));
        }
        void reset() { size.set(1.0); x.set(0); y.set(0); z.set(0); rx.set(0); ry.set(0); rz.set(0); }
    }

    public ViewModelModule() {
        super("view_model", "Held Item Editor", "Change the size, position and angle of the items in your hands.", Category.RENDER, false);
        keyHint = "Only you see this. Size shrinks or grows the item where it is; the position sliders move it on screen.";
        add(new ActionSetting("reset", "Reset Everything", "Reset", () -> { main.reset(); off.reset(); }));
    }

    private static ViewModelModule on() {
        ViewModelModule m = ModuleManager.get(ViewModelModule.class);
        return m != null && m.isEnabled() ? m : null;
    }

    private Hand hand(boolean rightArm, boolean isMainHand) {
        return isMainHand || sameOff.get() ? main : off;
    }

    /** Moves the whole hand (called at the start of drawing a first-person hand). Returns true if it pushed. */
    public static boolean move(MatrixStack m, boolean rightArm, boolean isMainHand) {
        ViewModelModule v = on();
        if (v == null) return false;
        Hand h = v.hand(rightArm, isMainHand);
        float side = rightArm ? 1f : -1f;            // mirror left / right for the left arm
        float x = (float) h.x.get() * side, y = (float) h.y.get(), z = (float) -h.z.get();
        if (x == 0f && y == 0f && z == 0f) return false;
        m.push();
        m.translate(x * 0.5f, y * 0.5f, z * 0.6f);
        return true;
    }

    /** Turns and resizes the item in place (called just before the held item itself is drawn). Returns true if it pushed. */
    public static boolean shape(MatrixStack m, boolean rightArm, boolean isMainHand) {
        ViewModelModule v = on();
        if (v == null) return false;
        Hand h = v.hand(rightArm, isMainHand);
        float s = (float) h.size.get();
        float rx = (float) h.rx.get(), ry = (float) h.ry.get(), rz = (float) h.rz.get();
        if (s == 1f && rx == 0f && ry == 0f && rz == 0f) return false;
        float side = rightArm ? 1f : -1f;
        m.push();
        if (rx != 0f) m.multiply(RotationAxis.POSITIVE_X.rotationDegrees(rx));
        if (ry != 0f) m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(ry * side));
        if (rz != 0f) m.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(rz * side));
        if (s != 1f) m.scale(s, s, s);
        return true;
    }
}
