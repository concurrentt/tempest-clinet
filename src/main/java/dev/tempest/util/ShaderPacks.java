package dev.tempest.util;

import net.fabricmc.loader.api.FabricLoader;

import java.lang.reflect.Method;

/**
 * Is an Iris / Oculus shader pack switched on right now? Shader packs draw their own water and fog, so Tempest's
 * water and mist step aside while one is on (they'd be drawn twice, or look wrong on top). Asked through Iris's public
 * API by reflection, so nothing breaks when Iris isn't installed. Checked at most twice a second.
 */
public final class ShaderPacks {
    private static Method isInUse;
    private static Object api;
    private static boolean looked;
    private static boolean last;
    private static long lastCheck;

    private ShaderPacks() { }

    public static boolean inUse() {
        long now = System.currentTimeMillis();
        if (now - lastCheck < 500) return last;
        lastCheck = now;
        try {
            if (!looked) {
                looked = true;
                if (!FabricLoader.getInstance().isModLoaded("iris")) return last = false;
                Class<?> c = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                api = c.getMethod("getInstance").invoke(null);
                isInUse = c.getMethod("isShaderPackInUse");
            }
            last = isInUse != null && (boolean) isInUse.invoke(api);
        } catch (Throwable t) {
            isInUse = null;
            last = false;
        }
        return last;
    }
}
