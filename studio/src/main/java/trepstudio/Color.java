package trepstudio;

/** Работа с цветом ARGB. Не зависит от игры. */
final class Color {
    static int rgb(int r, int g, int b) {
        return 0xFF000000 | clamp(r) << 16 | clamp(g) << 8 | clamp(b);
    }

    static int clamp(int v) {
        return Math.max(0, Math.min(255, v));
    }

    static int alpha(int color, float part) {
        return clamp(Math.round((color >>> 24) * part)) << 24 | color & 0xFFFFFF;
    }

    static int withAlpha(int color, int alpha) {
        return clamp(alpha) << 24 | color & 0xFFFFFF;
    }

    /** Смешивает все четыре канала, part от 0 до 1. */
    static int mix(int a, int b, float part) {
        float p = Math.max(0, Math.min(1, part));
        int result = 0;
        for (int shift = 0; shift <= 24; shift += 8) {
            float v = (a >>> shift & 255) * (1 - p) + (b >>> shift & 255) * p;
            result |= clamp(Math.round(v)) << shift;
        }
        return result;
    }

    /** Кладёт полупрозрачный цвет поверх другого. */
    static int over(int below, int above) {
        float a = (above >>> 24) / 255f;
        float b = (below >>> 24) / 255f;
        float out = a + b * (1 - a);
        if (out <= 0) return 0;
        int result = clamp(Math.round(out * 255)) << 24;
        for (int shift = 0; shift <= 16; shift += 8) {
            float v = ((above >>> shift & 255) * a + (below >>> shift & 255) * b * (1 - a)) / out;
            result |= clamp(Math.round(v)) << shift;
        }
        return result;
    }

    static float light(int color) {
        return ((color >> 16 & 255) * 0.299f + (color >> 8 & 255) * 0.587f + (color & 255) * 0.114f) / 255f;
    }

    /** h от 0 до 1 (дальше по кругу), s и v от 0 до 1. */
    static int hsv(float h, float s, float v) {
        h = (h - (float) Math.floor(h)) * 6;
        s = Math.max(0, Math.min(1, s));
        v = Math.max(0, Math.min(1, v));
        int i = (int) h;
        float f = h - i;
        float p = v * (1 - s);
        float q = v * (1 - s * f);
        float t = v * (1 - s * (1 - f));
        float[] c = switch (i % 6) {
            case 0 -> new float[]{v, t, p};
            case 1 -> new float[]{q, v, p};
            case 2 -> new float[]{p, v, t};
            case 3 -> new float[]{p, q, v};
            case 4 -> new float[]{t, p, v};
            default -> new float[]{v, p, q};
        };
        return rgb(Math.round(c[0] * 255), Math.round(c[1] * 255), Math.round(c[2] * 255));
    }

    static float[] toHsv(int color) {
        float r = (color >> 16 & 255) / 255f;
        float g = (color >> 8 & 255) / 255f;
        float b = (color & 255) / 255f;
        float max = Math.max(r, Math.max(g, b));
        float d = max - Math.min(r, Math.min(g, b));
        float h = 0;
        if (d > 0) {
            if (max == r) h = (g - b) / d;
            else if (max == g) h = 2 + (b - r) / d;
            else h = 4 + (r - g) / d;
            h /= 6;
            if (h < 0) h += 1;
        }
        return new float[]{h, max == 0 ? 0 : d / max, max};
    }

    static String hex(int color) {
        return String.format("#%06X", color & 0xFFFFFF);
    }

    /** Понимает "#FF5722" и "ff5722". -1, если это не цвет. */
    static int parse(String text) {
        String s = text.strip().replace("#", "");
        if (!s.matches("[0-9a-fA-F]{6}")) return -1;
        return Integer.parseInt(s, 16);
    }

    private Color() {}
}
