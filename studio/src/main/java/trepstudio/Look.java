package trepstudio;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;

/** Как выглядит одна вещь. Сохраняется одной строкой. */
final class Look {
    static final int NONE = -1;    // палитра не выбрана, цвета игры
    static final int CUSTOM = -2;  // палитра из своего цвета

    static final int NO_COLOR = -1;

    enum Pattern {
        PLAIN("Ровный", false), DIAGONAL("Перелив", false), HALVES("Две стороны", false),
        STRIPES("Полосы", false), SPARKS("Искры", false), CRACKS("Трещины", false),
        FLOW("Поток", true), WAVE("Волна", true), PULSE("Пульс", true),
        TWINKLE("Мерцание", true), RAINBOW("Радуга", true), SCAN("Блик", true);

        final String title;
        final boolean moving;

        Pattern(String title, boolean moving) {
            this.title = title;
            this.moving = moving;
        }
    }

    static final int MAX_CLEAR = 85; // совсем невидимую вещь легко потерять

    int palette = NONE;
    int color = 0xFF7A2F;
    Pattern pattern = Pattern.PLAIN;
    int shape;                     // 0 значит форма игры
    String art;                    // чужой рисунок, см. Packs. null значит рисунок игры
    int detail = NO_COLOR;         // цвет рукояти или деталей, NO_COLOR значит не менять
    int shade = NO_COLOR;          // цвет теней
    int clear;                     // 0..85: прозрачность
    int trim;                      // 0..100: короче меч, ниже огонь, меньше тотем
    boolean keepHandle = true;
    int strength = 100;            // насколько сильно перекрашивать
    int hue;                       // -180..180
    int saturation = 100;          // 0..200
    int light = 100;               // 40..180
    int speed = 5;                 // 0..10
    int[] pixels;                  // нарисовано в Студии, после создания не меняется
    int pixelW;
    int pixelH;

    boolean isDefault() {
        return palette == NONE && pattern == Pattern.PLAIN && shape == 0 && hue == 0
                && saturation == 100 && light == 100 && pixels == null && art == null && trim == 0
                && detail == NO_COLOR && shade == NO_COLOR && clear == 0;
    }

    boolean moving() {
        return pattern.moving && speed > 0;
    }

    Palette colors() {
        if (palette >= 0 && palette < Palette.ALL.length) return Palette.ALL[palette];
        return palette == CUSTOM ? Palette.from(0xFF000000 | color) : null;
    }

    Look copy() {
        Look l = new Look();
        l.palette = palette;
        l.color = color;
        l.pattern = pattern;
        l.shape = shape;
        l.art = art;
        l.detail = detail;
        l.shade = shade;
        l.clear = clear;
        l.trim = trim;
        l.keepHandle = keepHandle;
        l.strength = strength;
        l.hue = hue;
        l.saturation = saturation;
        l.light = light;
        l.speed = speed;
        l.pixels = pixels;
        l.pixelW = pixelW;
        l.pixelH = pixelH;
        return l;
    }

    /** Берёт цвета и узор у другой вещи, но оставляет свою форму и рисунок. */
    void paintLike(Look other) {
        palette = other.palette;
        color = other.color;
        detail = other.detail;
        shade = other.shade;
        pattern = other.pattern;
        keepHandle = other.keepHandle;
        strength = other.strength;
        hue = other.hue;
        saturation = other.saturation;
        light = other.light;
        speed = other.speed;
    }

    // ---------- Строка: поля через запятую, рисунок последним ----------

    String write() {
        String base = String.format(Locale.ROOT, "%d,%06x,%s,%d,%d,%d,%d,%d,%d,%d", palette, color & 0xFFFFFF,
                pattern.name(), shape, keepHandle ? 1 : 0, strength, hue, saturation, light, speed);
        if (art != null) base += ",@" + URLEncoder.encode(art, StandardCharsets.UTF_8).replace("+", "%20");
        if (trim > 0) base += ",t" + trim;
        if (detail >= 0) base += String.format(Locale.ROOT, ",d%06x", detail);
        if (shade >= 0) base += String.format(Locale.ROOT, ",s%06x", shade);
        if (clear > 0) base += ",c" + clear;
        return pixels == null ? base : base + "," + pixelW + "x" + pixelH + "," + Pixels.pack(pixels);
    }

    /** null, если строка испорчена. */
    static Look read(String text) {
        try {
            String[] p = text.strip().split(",");
            if (p.length < 10) return null;
            Look l = new Look();
            l.palette = limit(Integer.parseInt(p[0]), CUSTOM, Palette.ALL.length - 1);
            l.color = Integer.parseInt(p[1], 16) & 0xFFFFFF;
            l.pattern = Arrays.stream(Pattern.values()).filter(v -> v.name().equals(p[2]))
                    .findFirst().orElse(Pattern.PLAIN);
            l.shape = Math.max(0, Integer.parseInt(p[3]));
            l.keepHandle = p[4].equals("1");
            l.strength = limit(Integer.parseInt(p[5]), 0, 100);
            l.hue = limit(Integer.parseInt(p[6]), -180, 180);
            l.saturation = limit(Integer.parseInt(p[7]), 0, 200);
            l.light = limit(Integer.parseInt(p[8]), 40, 180);
            l.speed = limit(Integer.parseInt(p[9]), 0, 10);
            int next = 10;
            if (p.length > next && p[next].startsWith("@")) {
                l.art = URLDecoder.decode(p[next++].substring(1), StandardCharsets.UTF_8);
            }
            if (p.length > next && p[next].startsWith("t")) {
                l.trim = limit(Integer.parseInt(p[next++].substring(1)), 0, 100);
            }
            if (p.length > next && p[next].startsWith("d")) {
                l.detail = Integer.parseInt(p[next++].substring(1), 16) & 0xFFFFFF;
            }
            if (p.length > next && p[next].startsWith("s")) {
                l.shade = Integer.parseInt(p[next++].substring(1), 16) & 0xFFFFFF;
            }
            if (p.length > next && p[next].startsWith("c")) {
                l.clear = limit(Integer.parseInt(p[next++].substring(1)), 0, MAX_CLEAR);
            }
            if (p.length > next + 1) {
                String[] size = p[next].split("x");
                int w = Integer.parseInt(size[0]);
                int h = Integer.parseInt(size[1]);
                if (w < 1 || h < 1 || w > Pixels.MAX || h > Pixels.MAX) return null;
                int[] pixels = Pixels.unpack(p[next + 1], w * h);
                if (pixels == null) return null;
                l.pixels = pixels;
                l.pixelW = w;
                l.pixelH = h;
            }
            return l;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static int limit(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}
