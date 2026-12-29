package fthelper;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;

/** Цвета и рисование: сглаженные скругления, стекло, полоски. */
final class Theme {
    static final int RED = 0xFFFF6B6B;
    static final int YELLOW = 0xFFFFC857;
    static final int GREEN = 0xFF5CE08A;
    static final int ORANGE = 0xFFFF9A3D;

    // Готовые цвета: оттенок, насыщенность
    static final int[][] PRESETS = {
            {195, 45}, {150, 55}, {95, 60}, {45, 65}, {22, 75},
            {355, 65}, {325, 55}, {265, 55}, {220, 70}, {0, 0}};

    static int color(int hue, int saturation) {
        return MathHelper.hsvToRgb(hue / 360f, saturation / 100f, 1f) | 0xFF000000;
    }

    static int accent() {
        return color(Config.HUE.value, Config.SATURATION.value);
    }

    static int accentText() {
        return Config.LIGHT.on ? 0xFF000000 | mix(accent(), 0x101828, 0.6f) : accent();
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
        if (Config.LIGHT.on) return active ? 0x30000000 : 0x18000000;
        return active ? 0x3CFFFFFF : 0x1AFFFFFF;
    }

    /** Цвет предупреждений, читаемый и на светлом стекле. */
    static int strong(int color) {
        return Config.LIGHT.on ? 0xFF000000 | mix(color, 0x101010, 0.45f) : color;
    }

    static int alpha(int color, float part) {
        int a = Math.round((color >>> 24) * MathHelper.clamp(part, 0f, 1f));
        return a << 24 | color & 0xFFFFFF;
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
    private static int detail() {
        return MathHelper.clamp((int) Math.round(MinecraftClient.getInstance().getWindow().getScaleFactor()), 1, 4);
    }

    static void round(DrawContext ctx, int x, int y, int w, int h, int radius, int color) {
        round(ctx, x, y, w, h, radius, color, color);
    }

    static void round(DrawContext ctx, int x, int y, int w, int h, int radius, int top, int bottom) {
        if (w <= 0 || h <= 0) return;
        int k = detail();
        int wide = w * k;
        int high = h * k;
        int r = Math.min(radius, Math.min(w, h) / 2) * k;
        MatrixStack matrices = begin(ctx, x, y, k);
        for (int i = 0; i < r; i++) {
            float inset = inset(r, i);
            int full = MathHelper.ceil(inset);
            float edge = full - inset;
            int upper = blend(top, bottom, (float) i / high);
            int lower = blend(top, bottom, 1 - (float) i / high);
            int last = high - 1 - i;
            ctx.fill(full, i, wide - full, i + 1, upper);
            ctx.fill(full, last, wide - full, last + 1, lower);
            if (edge > 0.05f && full > 0) {
                ctx.fill(full - 1, i, full, i + 1, alpha(upper, edge));
                ctx.fill(wide - full, i, wide - full + 1, i + 1, alpha(upper, edge));
                ctx.fill(full - 1, last, full, last + 1, alpha(lower, edge));
                ctx.fill(wide - full, last, wide - full + 1, last + 1, alpha(lower, edge));
            }
        }
        if (high > 2 * r) {
            ctx.fillGradient(0, r, wide, high - r,
                    blend(top, bottom, (float) r / high), blend(top, bottom, 1 - (float) r / high));
        }
        matrices.pop();
    }

    /** Тонкая рамка по контуру скруглённого прямоугольника. */
    static void ring(DrawContext ctx, int x, int y, int w, int h, int radius, int top, int bottom) {
        if (w <= 2 || h <= 2) return;
        int k = detail();
        int line = Math.max(1, k / 2);
        int wide = w * k;
        int high = h * k;
        int r = Math.max(line, Math.min(radius, Math.min(w, h) / 2) * k);
        MatrixStack matrices = begin(ctx, x, y, k);
        for (int i = 0; i < r; i++) {
            int outer = Math.round(inset(r, i));
            int upper = blend(top, bottom, (float) i / high);
            int lower = blend(top, bottom, 1 - (float) i / high);
            int last = high - 1 - i;
            if (i < line) {
                ctx.fill(outer, i, wide - outer, i + 1, upper);
                ctx.fill(outer, last, wide - outer, last + 1, lower);
                continue;
            }
            int inner = Math.max(outer + line, line + Math.round(inset(r - line, i - line)));
            ctx.fill(outer, i, inner, i + 1, upper);
            ctx.fill(wide - inner, i, wide - outer, i + 1, upper);
            ctx.fill(outer, last, inner, last + 1, lower);
            ctx.fill(wide - inner, last, wide - outer, last + 1, lower);
        }
        int from = blend(top, bottom, (float) r / high);
        int to = blend(top, bottom, 1 - (float) r / high);
        if (high > 2 * r) {
            ctx.fillGradient(0, r, line, high - r, from, to);
            ctx.fillGradient(wide - line, r, wide, high - r, from, to);
        }
        matrices.pop();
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
        boolean light = Config.LIGHT.on;
        int radius = Config.RADIUS.value;
        int body = Config.OPACITY.value * 255 / 100 << 24;
        int top = alpha(body | mix(light ? 0xF6F9FD : 0x2C3446, accent(), 0.14f), show);
        int bottom = alpha(body | mix(light ? 0xDAE1EB : 0x0E121B, accent(), 0.07f), show);
        round(ctx, x - 2, y - 1, w + 4, h + 4, radius + 2, alpha(0x18000000, show));
        round(ctx, x - 1, y - 1, w + 2, h + 3, radius + 1, alpha(0x24000000, show));
        round(ctx, x, y, w, h, radius, top, bottom);
        round(ctx, x, y, w, Math.max(radius * 2, h / 2), radius, alpha(0x1CFFFFFF, show), 0x00FFFFFF);
        ring(ctx, x, y, w, h, radius, alpha(0x78FFFFFF, show), alpha(0x1EFFFFFF, show));
    }

    static void box(DrawContext ctx, int x, int y, int w, int h, int color) {
        round(ctx, x, y, w, h, Math.min(4, Config.RADIUS.value), color);
    }

    static void bar(DrawContext ctx, int x, int y, int w, float part, int color) {
        round(ctx, x, y, w, 2, 1, track());
        int filled = Math.round(w * MathHelper.clamp(part, 0f, 1f));
        if (filled > 0) round(ctx, x, y, filled, 2, 1, color);
    }

    private Theme() {}
}
