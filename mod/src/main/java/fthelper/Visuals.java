package fthelper;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.SimpleOption;

import java.lang.reflect.Field;

/** Полная яркость. */
final class Visuals {
    private static final double BRIGHT = 15;

    private static Field gammaField;
    private static boolean gammaFailed;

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
            System.err.println("[TrepHelper] Яркость недоступна: " + e);
        }
    }

    private Visuals() {}
}
