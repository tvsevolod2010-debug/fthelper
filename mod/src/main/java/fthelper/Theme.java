package fthelper;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;

/** Цвета и рисование: сглаженные скругления, стекло, полоски, плавные значения. */
final class Theme {
    static final int RED = 0xFFFF6B6B;
    static final int YELLOW = 0xFFFFC857;
    static final int GREEN = 0xFF5CE08A;
    static final int ORANGE = 0xFFFF9A3D;

    /** Число, которое плавно догоняет цель. Скорость не зависит от FPS. */
    static final class Smooth {
        private float value;
        private long time;

        Smooth(float value) {
            this.value = value;
        }

        float to(float goal, float speed) {
            long now = System.nanoTime();
            float seconds = time == 0 ? 0 : Math.min(0.1f, (now - time) / 1e9f);
            time = now;
            value += (goal - value) * (1 - (float) Math.exp(-seconds * speed));
            if (Math.abs(goal - value) < 0.002f) value = goal;
            return value;
        }

        void set(float now) {
            value = now;
        }

        float get() {
            return value;
        }
    }

    // Готовые цвета: оттенок, насыщенность
    private static final float SMALL = 0.75f;
    private static final int FAINT = 0x50;
    private static final float LIGHT_CHIP = 0.24f;

    static final int[][] PRESETS = {
            {195, 45}, {150, 55}, {95, 60}, {45, 65}, {22, 75},
            {355, 65}, {325, 55}, {265, 55}, {220, 70}, {0, 0}};

    static int color(int hue, int saturation) {
        return MathHelper.hsvToRgb(hue / 360f, saturation / 100f, 1f) | 0xFF000000;
    }

    static int accent() {
        int hue = Config.HUE.value;
        if (Config.RAINBOW.on) hue = (int) ((hue + System.currentTimeMillis() / 28) % 360);
        int color = color(hue, Config.SATURATION.value);
        // На светлом стекле бледный цвет теряется, делаем его гуще
        return Config.LIGHT.on ? dark(color, 0.16f) : color;
    }

    static int accentText() {
        return Config.LIGHT.on ? 0xFF000000 | mix(accent(), 0x101828, 0.55f) : accent();
    }

    static int main() {
        return Config.LIGHT.on ? 0xFF18202C : 0xFFFFFFFF;
    }

    static int muted() {
        return Config.LIGHT.on ? 0xFF4A5566 : 0xFFB4BECB;
    }

    static int track() {
        return Config.LIGHT.on ? 0x30000000 : 0x30FFFFFF;
    }

    static int field(boolean active) {
        if (Config.LIGHT.on) return active ? alpha(accent(), 0.42f) : 0x12000000;
        return active ? 0x3CFFFFFF : 0x1AFFFFFF;
    }

    /** Цвет предупреждений, читаемый и на светлом стекле. */
    static int strong(int color) {
        return Config.LIGHT.on ? 0xFF000000 | mix(color, 0x101010, 0.58f) : color;
    }

    static int alpha(int color, float part) {
        int a = Math.round((color >>> 24) * MathHelper.clamp(part, 0f, 1f));
        return a << 24 | color & 0xFFFFFF;
    }

    static int dark(int color, float part) {
        return 0xFF000000 | mix(color, 0x000000, part);
    }

    private static int mix(int a, int b, float part) {
        int red = Math.round((a >> 16 & 255) * (1 - part) + (b >> 16 & 255) * part);
        int green = Math.round((a >> 8 & 255) * (1 - part) + (b >> 8 & 255) * part);
        int blue = Math.round((a & 255) * (1 - part) + (b & 255) * part);
        return red << 16 | green << 8 | blue;
    }

    private static int blend(int top, int bottom, float part) {
        int a = Math.round((top >>> 24) * (1 - part) + (bottom >>> 24) * part);
        return a << 24 | mix(top, bottom, part);
    }

    // ---------- Текст ----------

    static void text(DrawContext ctx, String text, int x, int y, int color) {
        // Почти прозрачный текст игра рисует непрозрачным, поэтому пропускаем его
        if ((color >>> 24) < 8) return;
        ctx.drawText(font(), text, x, y, color, !Config.LIGHT.on);
    }

    static void textRight(DrawContext ctx, String text, int right, int y, int color) {
        text(ctx, text, right - width(text), y, color);
    }

    static void textCenter(DrawContext ctx, String text, int center, int y, int color) {
        text(ctx, text, center - width(text) / 2, y, color);
    }

    /** Мелкий текст для подписей. */
    static void small(DrawContext ctx, String text, float x, float y, int color) {
        MatrixStack matrices = ctx.getMatrices();
        matrices.push();
        matrices.translate(x, y, 0f);
        matrices.scale(SMALL, SMALL, 1f);
        text(ctx, text, 0, 0, color);
        matrices.pop();
    }

    static int smallWidth(String text) {
        return MathHelper.ceil(width(text) * SMALL);
    }

    static String smallCut(String text, int width) {
        return cut(text, (int) (width / SMALL));
    }

    /** Цветная плашка с текстом, x это её правый край. Возвращает ширину. */
    static int chipRight(DrawContext ctx, String text, int right, int y, int color) {
        int w = width(text) + 8;
        round(ctx, right - w, y, w, 12, 4, alpha(color, LIGHT_CHIP));
        text(ctx, text, right - w + 4, y + 2, strong(color));
        return w;
    }

    static int width(String text) {
        return font().getWidth(text);
    }

    static String cut(String text, int width) {
        if (width(text) <= width) return text;
        return font().trimToWidth(text, Math.max(0, width - width("…"))) + "…";
    }

    static TextRenderer font() {
        return MinecraftClient.getInstance().textRenderer;
    }

    // ---------- Формы ----------

    // На сколько частей делим пиксель интерфейса, чтобы углы были гладкими
    static int detail() {
        return MathHelper.clamp((int) Math.round(MinecraftClient.getInstance().getWindow().getScaleFactor()), 1, 4);
    }

    static void round(DrawContext ctx, int x, int y, int w, int h, int radius, int color) {
        round(ctx, x, y, w, h, radius, color, color);
    }

    static void round(DrawContext ctx, int x, int y, int w, int h, int radius, int top, int bottom) {
        round(ctx, x, y, w, h, radius, top, bottom, detail());
    }

    // Соседние строки одинаковой длины рисуются одним куском: так в несколько раз быстрее
    static void round(DrawContext ctx, int x, int y, int w, int h, int radius, int top, int bottom, int k) {
        if (w <= 0 || h <= 0 || (top >>> 24) + (bottom >>> 24) == 0) return;
        int wide = w * k;
        int high = h * k;
        int r = Math.min(radius, Math.min(w, h) / 2) * k;
        // На почти прозрачном сглаживание не видно
        boolean smooth = k > 1 && Math.max(top >>> 24, bottom >>> 24) >= FAINT;
        MatrixStack matrices = begin(ctx, x, y, k);
        for (int i = 0; i < r; ) {
            int full = smooth ? MathHelper.ceil(inset(r, i)) : Math.round(inset(r, i));
            int end = i + 1;
            while (end < r && end - i < 4
                    && (smooth ? MathHelper.ceil(inset(r, end)) : Math.round(inset(r, end))) == full) end++;
            float middle = (i + end - 1) / 2f / high;
            int upper = blend(top, bottom, middle);
            int lower = blend(top, bottom, 1 - middle);
            ctx.fill(full, i, wide - full, end, upper);
            ctx.fill(full, high - end, wide - full, high - i, lower);
            for (int j = i; smooth && full > 0 && j < end; j++) {
                float edge = full - inset(r, j);
                if (edge < 0.2f) continue;
                int last = high - 1 - j;
                ctx.fill(full - 1, j, full, j + 1, alpha(upper, edge));
                ctx.fill(wide - full, j, wide - full + 1, j + 1, alpha(upper, edge));
                ctx.fill(full - 1, last, full, last + 1, alpha(lower, edge));
                ctx.fill(wide - full, last, wide - full + 1, last + 1, alpha(lower, edge));
            }
            i = end;
        }
        if (high > 2 * r) {
            ctx.fillGradient(0, r, wide, high - r,
                    blend(top, bottom, (float) r / high), blend(top, bottom, 1 - (float) r / high));
        }
        matrices.pop();
    }

    /** Тонкая рамка по контуру скруглённого прямоугольника. */
    static void ring(DrawContext ctx, int x, int y, int w, int h, int radius, int top, int bottom) {
        ring(ctx, x, y, w, h, radius, 0.5f, top, bottom);
    }

    static void ring(DrawContext ctx, int x, int y, int w, int h, int radius, float thick, int top, int bottom) {
        if (w <= 2 || h <= 2) return;
        int k = detail();
        int line = Math.max(1, (int) (k * thick));
        int wide = w * k;
        int high = h * k;
        int r = Math.max(line, Math.min(radius, Math.min(w, h) / 2) * k);
        MatrixStack matrices = begin(ctx, x, y, k);
        for (int i = 0; i < r; ) {
            int outer = Math.round(inset(r, i));
            int inner = inner(r, i, line, outer);
            int end = i + 1;
            while (end < r && end - i < 4 && (i < line) == (end < line)
                    && Math.round(inset(r, end)) == outer && inner(r, end, line, outer) == inner) end++;
            float middle = (i + end - 1) / 2f / high;
            int upper = blend(top, bottom, middle);
            int lower = blend(top, bottom, 1 - middle);
            if (i < line) {
                ctx.fill(outer, i, wide - outer, end, upper);
                ctx.fill(outer, high - end, wide - outer, high - i, lower);
            } else {
                ctx.fill(outer, i, inner, end, upper);
                ctx.fill(wide - inner, i, wide - outer, end, upper);
                ctx.fill(outer, high - end, inner, high - i, lower);
                ctx.fill(wide - inner, high - end, wide - outer, high - i, lower);
            }
            i = end;
        }
        int from = blend(top, bottom, (float) r / high);
        int to = blend(top, bottom, 1 - (float) r / high);
        if (high > 2 * r) {
            ctx.fillGradient(0, r, line, high - r, from, to);
            ctx.fillGradient(wide - line, r, wide, high - r, from, to);
        }
        matrices.pop();
    }

    private static int inner(int r, int i, int line, int outer) {
        return i < line ? 0 : Math.max(outer + line, line + Math.round(inset(r - line, i - line)));
    }

    private static MatrixStack begin(DrawContext ctx, int x, int y, int k) {
        MatrixStack matrices = ctx.getMatrices();
        matrices.push();
        matrices.translate((float) x, (float) y, 0f);
        matrices.scale(1f / k, 1f / k, 1f);
        return matrices;
    }

    // Насколько строка i короче из-за скругления радиуса r
    private static float inset(int r, int i) {
        if (i >= r) return 0;
        float d = r - (i + 0.5f);
        return r - MathHelper.sqrt(r * r - d * d);
    }

    /** Стекло: мягкая тень, тело с оттенком темы, блик сверху и светлая кромка. */
    static void glass(DrawContext ctx, int x, int y, int w, int h) {
        glass(ctx, x, y, w, h, 1);
    }

    static void glass(DrawContext ctx, int x, int y, int w, int h, float show) {
        glass(ctx, x, y, w, h, show, Config.OPACITY.value);
    }

    /** Окно меню: почти непрозрачное, чтобы панели под ним не мешали читать. */
    static void window(DrawContext ctx, int x, int y, int w, int h) {
        glass(ctx, x, y, w, h, 1, Math.max(94, Config.OPACITY.value));
    }

    private static void glass(DrawContext ctx, int x, int y, int w, int h, float show, int opacity) {
        boolean light = Config.LIGHT.on;
        int radius = Config.RADIUS.value;
        int body = opacity * 255 / 100 << 24;
        int top = alpha(body | mix(light ? 0xF6F9FD : 0x2C3446, accent(), 0.14f), show);
        int bottom = alpha(body | mix(light ? 0xDAE1EB : 0x0E121B, accent(), 0.07f), show);
        round(ctx, x - 2, y - 1, w + 4, h + 4, radius + 2, alpha(0x18000000, show));
        round(ctx, x - 1, y - 1, w + 2, h + 3, radius + 1, alpha(0x24000000, show));
        round(ctx, x, y, w, h, radius, top, bottom);
        round(ctx, x, y, w, Math.max(radius * 2, h / 2), radius, alpha(0x1CFFFFFF, show), 0x00FFFFFF);
        if (Config.EDGE.on) {
            ring(ctx, x, y, w, h, radius, alpha(accent(), show), alpha(accent(), show * 0.3f));
        } else {
            ring(ctx, x, y, w, h, radius, alpha(0x78FFFFFF, show), alpha(0x1EFFFFFF, show));
        }
    }

    /** Плотная плашка для подписей поверх других панелей. */
    static void solid(DrawContext ctx, int x, int y, int w, int h) {
        int radius = Math.min(5, Config.RADIUS.value);
        int body = 0xFF000000 | mix(Config.LIGHT.on ? 0xEEF2F8 : 0x1B212E, accent(), 0.1f);
        round(ctx, x - 1, y - 1, w + 2, h + 3, radius + 1, 0x50000000);
        round(ctx, x, y, w, h, radius, body);
        ring(ctx, x, y, w, h, radius, alpha(accent(), 0.7f), alpha(accent(), 0.25f));
    }

    static void box(DrawContext ctx, int x, int y, int w, int h, int color) {
        round(ctx, x, y, w, h, Math.min(4, Config.RADIUS.value), color);
    }

    /** Полоска: длина считается в точках экрана, поэтому движется без рывков. */
    static void bar(DrawContext ctx, int x, int y, int w, float part, int color) {
        round(ctx, x, y, w, 2, 1, track());
        int k = detail();
        int filled = Math.round(w * k * MathHelper.clamp(part, 0f, 1f));
        if (filled <= 0) return;
        MatrixStack matrices = begin(ctx, x, y, k);
        int start = 0xFF000000 | mix(color, 0x000000, 0.28f);
        // Разгорается к концу: слева темнее, справа полный цвет
        int steps = Math.min(5, filled);
        for (int i = 0; i < steps; i++) {
            ctx.fill(filled * i / steps, 0, filled * (i + 1) / steps, 2 * k,
                    blend(start, color, (i + 1f) / steps));
        }
        matrices.pop();
    }

    /** Значок мода. */
    static void logo(DrawContext ctx, int x, int y) {
        round(ctx, x, y, 17, 12, 3, accent(), 0xFF000000 | mix(accent(), 0x000000, 0.22f));
        ctx.drawText(font(), "TH", x + 3, y + 2, 0xFF101722, false);
    }

    private Theme() {}
}
