package trepstudio;

import net.minecraft.client.MinecraftClient;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.item.ItemStack;

/** Цвет неба, облаков, воды и контура подсвеченных игроков. */
public final class World {
    private static int water = -1;
    private static boolean waterDirty;

    // -1: цвет не выбран
    private static int color(String key) {
        if (!Config.enabled) return -1;
        Look look = Config.LOOKS.get(key);
        return look == null ? -1 : color(look);
    }

    static int color(Look look) {
        float time = Engine.time() * look.speed / 5f;
        if (look.pattern == Look.Pattern.RAINBOW) return Color.hsv(time * 0.08f, 0.7f, 1f) & 0xFFFFFF;
        Palette p = look.colors();
        if (p == null) return -1;
        int c = look.moving() ? p.loop(time * 0.12f) : p.at(0.58f);
        float[] v = Color.toHsv(c);
        return Color.hsv(v[0] + look.hue / 360f, v[1] * look.saturation / 100f, v[2] * look.light / 100f) & 0xFFFFFF;
    }

    /** Небо сохраняет время суток: ночью выбранный цвет такой же тёмный, как обычное небо. */
    public static int sky(int original) {
        int day = shaded(color(Catalog.SKY), original);
        int night = color(Catalog.NIGHT);
        if (night < 0) return day;
        float dark = 1 - Math.max(original >> 16 & 255, Math.max(original >> 8 & 255, original & 255)) / 255f;
        int color = Color.mix(0xFF000000, 0xFF000000 | night, 0.35f); // ночь остаётся ночью
        return Color.withAlpha(Color.mix(0xFF000000 | day, color, dark), original >>> 24);
    }

    public static int clouds(int original) {
        return shaded(color(Catalog.CLOUDS), original);
    }

    private static int shaded(int chosen, int original) {
        if (chosen < 0) return original;
        float day = Math.max(original >> 16 & 255, Math.max(original >> 8 & 255, original & 255)) / 255f;
        return Color.withAlpha(Color.mix(0xFF000000, 0xFF000000 | chosen, day), original >>> 24);
    }

    /** -1: оставить цвет биома. */
    public static int water() {
        return water;
    }

    /** Меняет только цвет контура, который и так показывает игра. */
    public static int glow(int original) {
        int chosen = color(Catalog.GLOW);
        return chosen < 0 ? original : chosen;
    }

    /** Броня без узоров отделки, если их спрятали. */
    public static ItemStack withoutTrim(ItemStack stack) {
        if (!Config.enabled || Config.trims || stack.get(DataComponentTypes.TRIM) == null) return stack;
        ItemStack plain = stack.copy();
        plain.remove(DataComponentTypes.TRIM);
        return plain;
    }

    static void changed() {
        Look look = Config.enabled ? Config.LOOKS.get(Catalog.WATER) : null;
        Palette p = look == null ? null : look.colors();
        int now = -1;
        if (p != null) {
            Look still = look.copy(); // вода вшита в чанки и двигаться не может
            still.pattern = Look.Pattern.PLAIN;
            now = color(still);
        }
        if (now != water) {
            water = now;
            waterDirty = true;
        }
    }

    // Перестраивать все чанки дорого, поэтому один раз при закрытии меню
    static void flush() {
        if (!waterDirty) return;
        waterDirty = false;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world != null) mc.worldRenderer.reload();
    }

    private World() {}
}
