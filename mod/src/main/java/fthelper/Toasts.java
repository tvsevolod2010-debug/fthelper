package fthelper;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.MathHelper;

import java.util.ArrayList;
import java.util.List;

/** Короткие сообщения над хотбаром: сломалась броня, сработал тотем, выгодный лот. */
final class Toasts {
    private static final int MAX = 3;
    private static final long LIFE_MS = 2_600;
    private static final long FADE_MS = 180;

    private static final class Toast {
        final ItemStack icon;
        final String text;
        final int color;
        final long start = System.currentTimeMillis();
        float y = Float.NaN;

        Toast(ItemStack icon, String text, int color) {
            this.icon = icon;
            this.text = text;
            this.color = color;
        }
    }

    private static final List<Toast> LIST = new ArrayList<>();

    static void show(ItemStack icon, String text, int color) {
        if (!Config.TOASTS.on) return;
        LIST.removeIf(t -> t.text.equals(text));
        LIST.add(new Toast(icon.copy(), text, color));
        if (LIST.size() > MAX) LIST.remove(0);
    }

    static void clear() {
        LIST.clear();
    }

    static void render(DrawContext ctx, float delta) {
        long now = System.currentTimeMillis();
        LIST.removeIf(t -> now - t.start > LIFE_MS);
        MinecraftClient mc = MinecraftClient.getInstance();
        if (LIST.isEmpty() || mc.player == null || mc.options.hudHidden) return;

        ctx.getMatrices().push();
        ctx.getMatrices().translate(0f, 0f, 500f); // выше предметов и подсказок
        int bottom = ctx.getScaledWindowHeight() - 86;
        for (int i = LIST.size() - 1; i >= 0; i--) {
            Toast t = LIST.get(i);
            float goal = bottom - (LIST.size() - 1 - i) * 24;
            t.y = Float.isNaN(t.y) ? goal + 8 : MathHelper.lerp(Math.min(1, delta * 0.5f), t.y, goal);
            long age = now - t.start;
            float show = Math.min(1, Math.min(age, LIFE_MS - age) / (float) FADE_MS);
            if (show <= 0) continue;

            boolean item = !t.icon.isEmpty();
            int w = Theme.width(t.text) + (item ? 32 : 16);
            int x = (ctx.getScaledWindowWidth() - w) / 2;
            int y = Math.round(t.y);
            Theme.glass(ctx, x, y, w, 20, show);
            Theme.round(ctx, x + 3, y + 5, 2, 10, 1, Theme.alpha(t.color, show));
            if (item && show > 0.5f) ctx.drawItem(t.icon, x + 8, y + 2);
            Theme.text(ctx, t.text, x + (item ? 27 : 10), y + 6, Theme.alpha(Theme.main(), show));
        }
        ctx.getMatrices().pop();
    }

    private Toasts() {}
}
