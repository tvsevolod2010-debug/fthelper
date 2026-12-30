package trepstudio;

/** Перекрашивает текстуру по настройкам. Не зависит от игры, поэтому проверяется отдельно. */
final class Painter {
    /**
     * from: исходные пиксели, time: секунды для движущихся узоров.
     * Кадры анимации лежат в текстуре друг под другом, frame это высота одного.
     */
    static int[] paint(int[] from, int w, int h, int frame, Look look, float time) {
        if (look.isDefault()) return from.clone();

        // Самый тёмный и самый светлый пиксель растягиваем на всю палитру
        float min = 1;
        float max = 0;
        for (int c : from) {
            if (c >>> 24 < 8 || look.keepHandle && isHandle(c)) continue;
            float l = Color.light(c);
            min = Math.min(min, l);
            max = Math.max(max, l);
        }
        float range = Math.max(0.12f, max - min);
        // Одноцветная картинка, например прицел, берёт середину палитры, а не самую тень
        if (max - min < 0.12f) min = (min + max) / 2 - range / 2;
        Palette palette = look.colors();
        // Узор без палитры берёт средний цвет картинки. Считаем его один раз, а не для каждой точки
        if (palette == null && look.pattern != Look.Pattern.PLAIN) palette = Palette.from(average(from, look.keepHandle));
        float t = look.moving() ? time * look.speed / 5f : 0;
        boolean[] details = look.detail >= 0 ? details(from, w, frame, look.keepHandle) : null;
        Palette detail = look.detail >= 0 ? Palette.from(0xFF000000 | look.detail) : null;
        int solid = 100 - look.clear;

        int[] out = new int[from.length];
        for (int i = 0; i < from.length; i++) {
            int c = from[i];
            int alpha = c >>> 24;
            if (alpha == 0) continue;
            if (details != null && details[i]) {
                int colored = shade(detail.at(0.12f + Color.light(c) * 0.95f), Color.light(c), look);
                out[i] = Color.withAlpha(tune(colored, look), alpha * solid / 100);
                continue;
            }
            if (look.keepHandle && isHandle(c)) {
                out[i] = Color.withAlpha(c, alpha * solid / 100);
                continue;
            }
            int x = i % w;
            int y = i / w % frame;
            float l = (Color.light(c) - min) / range;
            int painted = c;
            if (palette != null) {
                painted = pattern(look.pattern, palette, l, (float) x / w, (float) y / frame, x, y, t);
                painted = Color.mix(0xFF000000 | c, painted, look.strength / 100f);
            }
            out[i] = Color.withAlpha(tune(shade(painted, l, look), look), alpha * solid / 100);
        }
        return out;
    }

    // Чем темнее точка, тем сильнее в ней цвет теней
    private static int shade(int c, float light, Look look) {
        if (look.shade < 0 || light > 0.5f) return c;
        int color = Color.mix(0xFF000000, 0xFF000000 | look.shade, 0.45f + light);
        return Color.mix(c, color, Math.min(1, (0.5f - light) * 3.2f));
    }

    /**
     * Точки деталей. У оружия это рукоять, у остального то, что сильнее всего отличается по цвету,
     * а у одноцветных вещей самые светлые места.
     */
    static boolean[] details(int[] from, int w, int frame, boolean weapon) {
        boolean[] out = new boolean[from.length];
        int all = 0;
        int found = 0;
        for (int c : from) if (c >>> 24 >= 8) all++;
        if (weapon) {
            for (int i = 0; i < from.length; i++) {
                if (from[i] >>> 24 < 8 || !isHandle(from[i])) continue;
                out[i] = true;
                found++;
            }
            if (found * 12 >= all) return out;
            for (int i = 0; i < from.length; i++) { // рукоять не деревянная: берём левый нижний угол
                float along = ((float) (i % w) / w + 1 - (float) (i / w % frame) / frame) / 2;
                out[i] = from[i] >>> 24 >= 8 && along < 0.34f;
            }
            return out;
        }
        int middle = average(from, false);
        for (int i = 0; i < from.length; i++) {
            if (from[i] >>> 24 < 8 || tint(from[i], middle) < 0.2f) continue;
            out[i] = true;
            found++;
        }
        if (found * 16 >= all && found * 10 <= all * 6) return out;
        java.util.Arrays.fill(out, false);
        float[] lights = new float[all];
        int n = 0;
        for (int c : from) if (c >>> 24 >= 8) lights[n++] = Color.light(c);
        java.util.Arrays.sort(lights);
        float edge = all == 0 ? 2 : lights[Math.min(all - 1, all * 4 / 5)];
        for (int i = 0; i < from.length; i++) out[i] = from[i] >>> 24 >= 8 && Color.light(from[i]) >= edge;
        return out;
    }

    // Разница оттенков без учёта яркости: 0 одинаковые
    private static float tint(int a, int b) {
        float la = Color.light(a) * 255;
        float lb = Color.light(b) * 255;
        float red = (a >> 16 & 255) - la - ((b >> 16 & 255) - lb);
        float blue = (a & 255) - la - ((b & 255) - lb);
        return (float) Math.sqrt(red * red + blue * blue) / 255f;
    }

    /** Цвета, с которых начинает палитра справа: основа, детали, тени. */
    static int[] zones(int[] pixels, int w, int frame, boolean weapon) {
        boolean[] details = details(pixels, w, frame, weapon);
        int[] base = pixels.clone();
        int[] detail = pixels.clone();
        int[] dark = pixels.clone();
        float middle = Color.light(average(pixels, false)) * 0.7f;
        for (int i = 0; i < pixels.length; i++) {
            if (details[i]) base[i] = 0;
            else detail[i] = 0;
            if (Color.light(pixels[i]) > middle) dark[i] = 0;
        }
        return new int[]{average(base, false) & 0xFFFFFF, average(detail, false) & 0xFFFFFF,
                average(dark, false) & 0xFFFFFF};
    }

    private static int pattern(Look.Pattern pattern, Palette p, float l, float u, float v, int x, int y, float t) {
        float diagonal = (u + 1 - v) / 2;
        return switch (pattern) {
            case PLAIN -> p.at(l);
            case DIAGONAL -> p.at(l * 0.5f + diagonal * 0.55f);
            case HALVES -> u + v < 0.98f ? p.at(l * 0.75f) : p.at(0.32f + l * 0.68f);
            case STRIPES -> p.at(((x + y) / 2 % 3 == 0 ? 0.42f : 0f) + l * 0.62f);
            case SPARKS -> noise(x, y, 7) > 0.86f ? p.at(1) : p.at(l * 0.8f);
            case CRACKS -> {
                float n = noise(x / 2, y, 3) * 0.5f + noise(x, y / 2, 11) * 0.5f;
                yield Math.abs(n - 0.5f) < 0.07f ? p.at(0.95f) : p.at(l * 0.55f);
            }
            case FLOW -> Color.mix(p.at(l), p.loop(diagonal * 1.2f - t * 0.35f), 0.68f);
            case WAVE -> p.at(l * 0.6f + 0.22f + 0.22f * (float) Math.sin(v * 9 + u * 3 - t * 3.2f));
            case PULSE -> p.at(l * 0.72f + 0.26f * (0.5f + 0.5f * (float) Math.sin(t * 3)));
            case TWINKLE -> {
                float star = (float) Math.sin(t * 2.4f + noise(x, y, 5) * 40);
                yield star > 0.9f ? p.at(1) : p.at(l * 0.85f);
            }
            case RAINBOW -> Color.hsv(diagonal * 0.9f - t * 0.18f, 0.72f, 0.38f + l * 0.62f);
            case SCAN -> {
                float place = t * 0.55f - (float) Math.floor(t * 0.55f);
                float near = Math.abs(diagonal - (place * 1.8f - 0.4f));
                yield Color.mix(p.at(l * 0.9f), p.at(1), Math.max(0, 1 - near * 9));
            }
        };
    }

    // Оттенок, насыщенность и яркость поверх всего
    private static int tune(int c, Look look) {
        if (look.hue == 0 && look.saturation == 100 && look.light == 100) return c;
        float[] v = Color.toHsv(c);
        return Color.hsv(v[0] + look.hue / 360f, v[1] * look.saturation / 100f, v[2] * look.light / 100f);
    }

    /** Коричневое дерево рукояти: его можно не перекрашивать. */
    static boolean isHandle(int c) {
        float[] v = Color.toHsv(c);
        return v[0] > 0.055f && v[0] < 0.125f && v[1] > 0.42f && v[2] > 0.1f && v[2] < 0.62f;
    }

    /** Красит новую форму в цвета старой картинки, рукоять остаётся деревянной. */
    static int[] like(int[] shape, int[] original) {
        Palette p = Palette.from(average(original, true));
        int[] out = new int[shape.length];
        for (int i = 0; i < shape.length; i++) {
            if (shape[i] >>> 24 == 0) continue;
            out[i] = isHandle(shape[i]) ? shape[i] : p.at(Color.light(shape[i]));
        }
        return out;
    }

    private static int average(int[] pixels, boolean keepHandle) {
        long r = 0, g = 0, b = 0, n = 0;
        for (int c : pixels) {
            if (c >>> 24 < 8 || keepHandle && isHandle(c)) continue;
            r += c >> 16 & 255;
            g += c >> 8 & 255;
            b += c & 255;
            n++;
        }
        return n == 0 ? 0xFF808080 : Color.rgb((int) (r / n), (int) (g / n), (int) (b / n));
    }

    // Случайное, но всегда одинаковое число для точки
    static float noise(int x, int y, int seed) {
        int n = x * 374761393 + y * 668265263 + seed * 1274126177;
        n = (n ^ n >>> 13) * 1274126177;
        return ((n ^ n >>> 16) & 0xFFFF) / 65535f;
    }

    private Painter() {}
}
