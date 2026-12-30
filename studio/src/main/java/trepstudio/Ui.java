package trepstudio;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;

import java.util.HashMap;
import java.util.Map;

/** Рисование меню: цвета, скругления, текст и маленькие картинки. */
final class Ui {
    static final int BACK = 0xFF0B0B0D;
    static final int PANEL = 0xFF141417;
    static final int CARD = 0xFF1C1C20;
    static final int HOVER = 0xFF28282E;
    static final int LINE = 0xFF34343C;
    static final int TEXT = 0xFFF2F2F5;
    static final int MUTED = 0xFF9A9AA6;
    static final int DIM = 0xFF66666F;

    private static final float SMALL = 0.75f;

    /** Число, которое плавно догоняет цель. Скорость не зависит от FPS. */
    static final class Smooth {
        float value;
        private long time;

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
    }

    static int accent() {
        return 0xFF000000 | Config.accent;
    }

    /** Текст поверх заливки: тёмный на светлой и светлый на тёмной. */
    static int on(int color) {
        return Color.light(color) > 0.5f ? 0xFF1A1410 : 0xFFFFFFFF;
    }

    // ---------- Текст ----------

    static TextRenderer font() {
        return MinecraftClient.getInstance().textRenderer;
    }

    static int width(String text) {
        return font().getWidth(text);
    }

    static void text(DrawContext ctx, String text, int x, int y, int color) {
        if (color >>> 24 < 8) return; // почти прозрачный текст игра рисует непрозрачным
        ctx.drawText(font(), text, x, y, color, false);
    }

    static void center(DrawContext ctx, String text, int middle, int y, int color) {
        text(ctx, text, middle - width(text) / 2, y, color);
    }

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

    static void smallCenter(DrawContext ctx, String text, float middle, float y, int color) {
        small(ctx, text, middle - width(text) * SMALL / 2, y, color);
    }

    static String cut(String text, int width) {
        if (width(text) <= width) return text;
        return font().trimToWidth(text, Math.max(0, width - width("…"))) + "…";
    }

    static String smallCut(String text, int width) {
        return cut(text, (int) (width / SMALL));
    }

    // ---------- Формы ----------

    // Во сколько раз делим пиксель интерфейса, чтобы углы были гладкими
    private static int detail() {
        return MathHelper.clamp((int) Math.round(MinecraftClient.getInstance().getWindow().getScaleFactor()), 1, 4);
    }

    static void round(DrawContext ctx, int x, int y, int w, int h, int radius, int color) {
        if (w <= 0 || h <= 0 || color >>> 24 == 0) return;
        int k = detail();
        int wide = w * k;
        int high = h * k;
        int r = Math.min(radius, Math.min(w, h) / 2) * k;
        MatrixStack matrices = begin(ctx, x, y, k);
        for (int i = 0; i < r; i++) {
            float inset = inset(r, i);
            int full = MathHelper.ceil(inset);
            ctx.fill(full, i, wide - full, i + 1, color);
            ctx.fill(full, high - i - 1, wide - full, high - i, color);
            float edge = full - inset;
            if (edge < 0.2f || full == 0) continue;
            int soft = Color.alpha(color, edge);
            ctx.fill(full - 1, i, full, i + 1, soft);
            ctx.fill(wide - full, i, wide - full + 1, i + 1, soft);
            ctx.fill(full - 1, high - i - 1, full, high - i, soft);
            ctx.fill(wide - full, high - i - 1, wide - full + 1, high - i, soft);
        }
        if (high > 2 * r) ctx.fill(0, r, wide, high - r, color);
        matrices.pop();
    }

    /** Плашка с рамкой: рамка это плашка чуть больше под ней. */
    static void framed(DrawContext ctx, int x, int y, int w, int h, int radius, int color, int line) {
        round(ctx, x, y, w, h, radius, line);
        round(ctx, x + 1, y + 1, w - 2, h - 2, Math.max(0, radius - 1), color);
    }

    private static MatrixStack begin(DrawContext ctx, int x, int y, int k) {
        MatrixStack matrices = ctx.getMatrices();
        matrices.push();
        matrices.translate((float) x, (float) y, 0f);
        matrices.scale(1f / k, 1f / k, 1f);
        return matrices;
    }

    private static float inset(int r, int i) {
        float d = r - (i + 0.5f);
        return r - MathHelper.sqrt(r * r - d * d);
    }

    /** Полоса палитры: от тени к блику. */
    static void strip(DrawContext ctx, Palette palette, int x, int y, int w, int h) {
        int steps = Math.min(w, 24);
        for (int i = 0; i < steps; i++) {
            ctx.fill(x + w * i / steps, y, x + w * (i + 1) / steps, y + h, palette.at((i + 0.5f) / steps));
        }
    }

    /** Шахматка под прозрачной картинкой. */
    static void checker(DrawContext ctx, int x, int y, int w, int h, int cell) {
        ctx.fill(x, y, x + w, y + h, 0xFF1E1E22);
        for (int cy = 0; cy * cell < h; cy++) {
            for (int cx = cy % 2; cx * cell < w; cx += 2) {
                ctx.fill(x + cx * cell, y + cy * cell, x + Math.min(w, (cx + 1) * cell),
                        y + Math.min(h, (cy + 1) * cell), 0xFF26262B);
            }
        }
    }

    // ---------- Картинки ----------

    private static final class Picture {
        final Identifier id;
        NativeImageBackedTexture texture;
        String version = "";
        int w;
        int h;

        Picture(Identifier id) {
            this.id = id;
        }
    }

    private static final Map<String, Picture> PICTURES = new HashMap<>();

    interface Source {
        /** Пиксели с размером или null, если картинки нет. */
        Engine.Image get();
    }

    /** Рисует картинку, вписав её в квадрат. Считает заново, только если изменилась version. */
    static void picture(DrawContext ctx, String key, String version, Source source, int x, int y, int size) {
        Picture p = PICTURES.computeIfAbsent(key, k -> new Picture(Identifier.of("trepstudio", "ui/" + PICTURES.size())));
        if (!p.version.equals(version)) {
            Engine.Image image = source.get();
            p.version = version;
            if (image == null) {
                p.w = 0;
            } else {
                if (p.texture == null || p.w != image.w() || p.h != image.h()) {
                    p.texture = new NativeImageBackedTexture(image.w(), image.h(), false);
                    MinecraftClient.getInstance().getTextureManager().registerTexture(p.id, p.texture);
                }
                p.w = image.w();
                p.h = image.h();
                Engine.write(p.texture.getImage(), image.pixels());
                p.texture.upload();
            }
        }
        if (p.w == 0) return;
        int w = p.w >= p.h ? size : Math.max(1, size * p.w / p.h);
        int h = p.h >= p.w ? size : Math.max(1, size * p.h / p.w);
        ctx.drawTexture(RenderLayer::getGuiTextured, p.id, x + (size - w) / 2, y + (size - h) / 2, 0f, 0f, w, h, w, h);
    }

    /** Освобождает видеопамять, когда меню закрыто. */
    static void freePictures() {
        for (Picture p : PICTURES.values()) {
            if (p.texture != null) MinecraftClient.getInstance().getTextureManager().destroyTexture(p.id);
        }
        PICTURES.clear();
    }

    private Ui() {}
}
