package dev.tempest.modules;

import dev.tempest.module.Category;
import dev.tempest.module.ModeSetting;
import dev.tempest.module.Module;
import dev.tempest.module.ModuleManager;

import java.util.Locale;

/**
 * Wear a Tempest cape. Shared with other Tempest players through the Tempest service (see RemoteCosmetics).
 * The texture files are assets/tempest/textures/cape/&lt;name&gt;.png (lower-case option name, spaces -> _).
 * The "FX" capes are drawn by a shader (render/CosmeticFx): galaxy, aurora, lava or holographic, moving.
 */
public final class CapesModule extends Module {
    public static final String[] CAPES = {"None", "Tempest", "Stormcloud", "Voltage", "Ember", "Frostbite",
            "Aurora", "Galaxy", "Sakura", "Inferno", "Ocean", "Void", "Royal", "Synthwave",
            "Galaxy FX", "Aurora FX", "Lava FX", "Holographic FX"};
    public final ModeSetting cape = add(new ModeSetting("cape", "Cape", "Tempest", CAPES));

    public CapesModule() {
        super("capes", "Capes", "Wear a Tempest cape. Other Tempest players see it too (Cosmetics -> Show Mine To Others).",
                Category.CLIENT, true);
    }

    /** Try-on from the cosmetics carousel (Right Shift menu). */
    public static String previewCape;

    /** Lower-case file name of the cape to wear, or null when capes are off. */
    public static String selected() {
        if (previewCape != null) return previewCape.equals("None") ? null : previewCape.toLowerCase(Locale.ROOT).replace(' ', '_');
        CapesModule m = ModuleManager.get(CapesModule.class);
        if (m == null || !m.isEnabled() || m.cape.is("None")) return null;
        return m.cape.get().toLowerCase(Locale.ROOT).replace(' ', '_');
    }
}
