package fthelper;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** Короткие сообщения над хотбаром: сработал тотем, ломается броня, что-то включилось. */
final class Toasts {
    private static final int MAX = 3;
    private static final long LIFE_MS = 2_600;
    private static final long URGENT_MS = 3_800; // красные висят дольше
    private static final float FADE_MS = 190;
    private static final int H = 26;

    private static final class Toast {
        final String kind;
        ItemStack icon;
        String title;
        String note;
        int color;
        long start;
        long bump; // когда сообщение обновилось: короткая вспышка
        final Theme.Smooth y = new Theme.Smooth(0);
        final Theme.Smooth width = new Theme.Smooth(0);
        boolean placed;

        Toast(String kind) {
            this.kind = kind;
        }

        long life() {
            return color == Theme.RED ? URGENT_MS : LIFE_MS;
        }
    }

    private static final List<Toast> LIST = new ArrayList<>();

    /** Сообщение того же вида не добавляется вторым, а обновляется на месте. */
    static void show(String kind, ItemStack icon, String title, String note, int color) {
        if (!Config.TOASTS.on) return;
        long now = System.currentTimeMillis();
        Toast toast = null;
        for (Toast t : LIST) if (t.kind.equals(kind)) toast = t;
        if (toast == null) {
            toast = new Toast(kind);
            toast.start = now;
            LIST.add(toast);
            if (LIST.size() > MAX) LIST.remove(0);
        } else {
            // Уже видно: ещё раз не появляется, только продлевается
            toast.start = Math.min(now, Math.max(toast.start, now - (long) FADE_MS));
            toast.bump = now;
        }
        toast.icon = icon.copy();
        toast.title = title;
        toast.note = note;
        toast.color = color;
    }

    static void clear() {
        LIST.clear();
    }

    static void render(DrawContext ctx) {
        long now = System.currentTimeMillis();
        LIST.removeIf(t -> now - t.start > t.life());
        MinecraftClient mc = MinecraftClient.getInstance();
        if (LIST.isEmpty() || mc.player == null || mc.options.hudHidden) return;

        MatrixStack matrices = ctx.getMatrices();
        matrices.push();
        matrices.translate(0f, 0f, 800f); // выше предметов, подсказок и меню
        int bottom = ctx.getScaledWindowHeight() - 76 - H; // не закрываем надпись над хотбаром
        for (int i = LIST.size() - 1; i >= 0; i--) {
            Toast t = LIST.get(i);
            float goal = bottom - (LIST.size() - 1 - i) * (H + 4);
            int need = 32 + Math.max(Theme.width(t.title), Theme.smallWidth(t.note)) + 9;
            if (!t.placed) {
                t.y.set(goal + 10);
                t.width.set(need);
                t.placed = true;
            }
            int y = Math.round(t.y.to(goal, 14));
            int w = Math.max(need, Math.round(t.width.to(need, 16)));
            long age = now - t.start;
            float show = Math.min(1, Math.min(age, t.life() - age) / FADE_MS);
            if (show > 0) draw(ctx, t, (ctx.getScaledWindowWidth() - w) / 2, y, w, age, show, now);
        }
        matrices.pop();
    }

    private static void draw(DrawContext ctx, Toast t, int x, int y, int w, long age, float show, long now) {
        int radius = Config.RADIUS.value;
        Theme.glass(ctx, x, y, w, H, show);
        float flash = Math.max(0, 1 - (now - t.bump) / 350f);
        Theme.round(ctx, x, y, w, H, radius, Theme.alpha(t.color, show * (0.18f + 0.3f * flash)), 0);

        // Значок на цветной плитке
        Theme.round(ctx, x + 4, y + 4, 18, 18, 4,
                Theme.alpha(t.color, show * 0.5f), Theme.alpha(t.color, show * 0.22f));
        if (!t.icon.isEmpty()) {
            if (show > 0.5f) ctx.drawItem(t.icon, x + 5, y + 5);
        } else {
            Theme.textCenter(ctx, t.color == Theme.GREEN ? "✔" : "!", x + 13, y + 9,
                    Theme.alpha(Theme.main(), show));
        }

        boolean single = t.note.isEmpty();
        Theme.text(ctx, t.title, x + 28, y + (single ? 9 : 5), Theme.alpha(Theme.main(), show));
        if (!single && show > 0.1f) {
            Theme.small(ctx, t.note, x + 28, y + 15.5f, Theme.alpha(Theme.muted(), show));
        }
        // Сколько сообщение ещё провисит
        float left = 1 - age / (float) t.life();
        int line = Math.round((w - 2 * radius) * left);
        if (line > 0) Theme.round(ctx, x + radius, y + H - 1, line, 1, 0, Theme.alpha(t.color, show * 0.8f));
    }

    private Toasts() {}
}
