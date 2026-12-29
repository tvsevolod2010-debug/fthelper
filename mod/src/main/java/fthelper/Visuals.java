package fthelper;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.SimpleOption;

import java.lang.reflect.Field;

/** Зум и яркость. */
public final class Visuals {
    private static final double BRIGHT = 15;

    static boolean zoomHeld;
    private static double zoom = 1;
    private static long lastFrame;

    private static Field gammaField;
    private static boolean gammaFailed;

    public static float fov(float fov) {
        long now = System.nanoTime();
        double seconds = Math.min(0.1, (now - lastFrame) / 1e9);
        lastFrame = now;
        double goal = zoomHeld && Config.ZOOM.on ? Config.ZOOM_POWER.value : 1;
        zoom += (goal - zoom) * (1 - Math.exp(-seconds * 16));
        if (Math.abs(zoom - goal) < 0.005) zoom = goal;
        return zoom == 1 ? fov : (float) (fov / zoom);
    }

    static void setBright(boolean on) {
        SimpleOption<Double> gamma = MinecraftClient.getInstance().options.getGamma();
        if (on) {
            // Твою обычную яркость запоминаем только при включении
            double old = gamma.getValue();
            if (old <= 1) Config.OLD_GAMMA.set((int) Math.round(old * 100));
        } else {
            gamma.setValue(Config.OLD_GAMMA.value / 100.0);
        }
        Config.BRIGHT.on = on;
    }

    static void tick(MinecraftClient mc) {
        if (!Config.BRIGHT.on || gammaFailed) return;
        SimpleOption<Double> gamma = mc.options.getGamma();
        if (gamma.getValue() == BRIGHT) return;
        // Обычный setValue не пускает выше 100%, поэтому пишем прямо в поле
        try {
            if (gammaField == null) {
                String name = FabricLoader.getInstance().getMappingResolver().mapFieldName(
                        "intermediary", "net.minecraft.class_7172", "field_37868", "Ljava/lang/Object;");
                gammaField = SimpleOption.class.getDeclaredField(name);
                gammaField.setAccessible(true);
            }
            gammaField.set(gamma, BRIGHT);
        } catch (ReflectiveOperationException e) {
            gammaFailed = true;
            System.err.println("[FT Helper] Яркость недоступна: " + e);
        }
    }

    private Visuals() {}
}
