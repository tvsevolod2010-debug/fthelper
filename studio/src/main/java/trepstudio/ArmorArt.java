package trepstudio;

import java.util.Arrays;

/**
 * Рисунки брони, придуманные для этого мода. Каждый перекрашивает броню игры, а сверху кладёт
 * маску на лицо и знак на грудь: и на развёртку, которую видно на игроке, и на значки предметов.
 */
final class ArmorArt {
    private enum Cover { NONE, CRACKS, SCALES, STRIPES, STARS, SHARDS, PLATES, BONES }

    /** palette: номер в Palette.ALL. colors: цвета точек 1, 2 и 3. Маски: лицо 8x8 и грудь 8x12. */
    private record Design(String title, int palette, float light, Cover cover, int[] colors, String[] face, String[] chest) {}

    private static final String[] EMPTY = {};

    private static final Design[] ALL = {
            new Design("Скелет", 12, 0.75f, Cover.BONES, colors(0x8E8672, 0xD9D0B8, 0xFFFFFF),
                    rows("..3333..", ".333333.", "33333333", "3..33..3", "3..33..3", "333..333", ".333333.", ".3.33.3."),
                    rows("........", "33333333", "...33...", "3333333.", "3..33..3", "3333333.", "3..33..3", "3333333.",
                            "...33...", "...22...", ".222222.", ".2....2.")),
            new Design("Паладин", 16, 1.05f, Cover.PLATES, colors(0x9A5A0C, 0xE6A41C, 0xFFF0A8),
                    rows("...22...", "...22...", "22222222", "1..22..1", "1..22..1", "22222222", "...22...", "...22..."),
                    rows("........", "...33...", "...33...", ".222222.", ".222222.", "...33...", "...22...", "...22...",
                            "...22...", "........", "22222222", "........")),
            new Design("Магма", 12, 0.6f, Cover.CRACKS, colors(0xC4320A, 0xFF7A1E, 0xFFE07A),
                    rows("........", "........", "2......2", "33....33", ".33..33.", "........", "..2222..", ".2.22.2."),
                    rows("........", "........", "........", "...22...", "..2332..", ".233332.", ".233332.", "..2332..",
                            "...22...", "........", "........", "........")),
            new Design("Ядро", 16, 0.5f, Cover.PLATES, colors(0x0E8F98, 0x45E0E6, 0xE4FFFF),
                    rows("........", "........", "........", "22222222", "33333333", "........", "..1..1..", "........"),
                    rows("........", "........", "..2222..", ".233332.", "23.33.32", "233..332", "23.33.32", ".233332.",
                            "..2222..", "...11...", "...11...", "...11...")),
            new Design("Дракон", 5, 0.8f, Cover.SCALES, colors(0x7A5A08, 0xFFC93C, 0xFFF6B0),
                    rows("2......2", ".2....2.", "........", "23....32", ".33..33.", "........", ".1.11.1.", "3.3..3.3"),
                    rows("........", "2......2", "22....22", ".22..22.", "..2222..", "...22...", "........", "...22...",
                            "..2222..", ".22..22.", "........", "........")),
            new Design("Звёзды", 11, 0.75f, Cover.STARS, colors(0x6F86E0, 0xBFD0FF, 0xFFFFFF),
                    rows("....3...", "........", "........", ".22..22.", ".33..33.", "........", ".3......", "......2."),
                    rows("........", "...333..", "..33....", ".33.....", ".33.....", ".33...3.", "..33.33.", "...333..",
                            "........", ".3....2.", "...2....", "......3.")),
            new Design("Тигр", 0, 1.1f, Cover.STRIPES, colors(0x1A0E08, 0x1A0E08, 0xFFF3D8),
                    rows("..1..1..", "...11...", "........", ".33..33.", ".31..13.", "...11...", ".333333.", "..3113.."),
                    EMPTY),
            new Design("Ледник", 1, 1.0f, Cover.SHARDS, colors(0x4DB4E6, 0xC8F4FF, 0xFFFFFF),
                    rows("3..33..3", ".3.33.3.", "..3333..", ".12..21.", ".22..22.", "........", "..3..3..", "...33..."),
                    rows("........", "...33...", "..3223..", ".32..23.", "32.33.23", "3.3223.3", "32.33.23", ".32..23.",
                            "..3223..", "...33...", "........", "........")),
            new Design("Сердце", 8, 1.0f, Cover.NONE, colors(0xC81E5A, 0xFF4F8B, 0xFFFFFF),
                    rows("........", "........", "........", ".22..22.", ".32..32.", "........", "1......1", "...22..."),
                    rows("........", "........", ".22..22.", "23322222", "23222222", "22222222", ".222222.", "..2222..",
                            "...22...", "........", "........", "........")),
            new Design("Охотник", 11, 0.35f, Cover.NONE, colors(0x5A0610, 0xFF1F3A, 0xFFB0B8),
                    rows("........", "........", "2......2", ".22..22.", "..3..3..", "........", "........", "........"),
                    rows("........", "2......2", ".2....2.", "..2..2..", "...22...", "...33...", "...22...", "..2..2..",
                            ".2....2.", "2......2", "........", "22222222")),
            new Design("Улей", 6, 1.0f, Cover.STRIPES, colors(0x241303, 0x241303, 0xFFFFFF),
                    rows(".1....1.", "..1..1..", "........", ".11..11.", ".31..13.", "........", "..1..1..", "...11..."),
                    EMPTY),
            new Design("Король", 4, 0.8f, Cover.NONE, colors(0x9A5A0C, 0xFFC93C, 0xFFF6C8),
                    rows("2.2222.2", "22222222", "23.22.32", "........", "........", "........", "........", "........"),
                    rows("33333333", ".3.33.3.", "...22...", "..2222..", "...22...", "........", "...22...", "........",
                            "...22...", "........", "22222222", "22233222")),
    };

    private static final String[] NAMES = new String[ALL.length + 1];

    static {
        NAMES[0] = "Как в игре";
        for (int i = 0; i < ALL.length; i++) NAMES[i + 1] = ALL[i].title();
    }

    private static int[] colors(int... c) {
        return c;
    }

    private static String[] rows(String... rows) {
        return rows;
    }

    static String[] names() {
        return NAMES;
    }

    /** Номера рисунков с единицы, как у остальных форм. Незнакомый номер ничего не меняет. */
    static int[] paint(int[] from, int w, int h, Catalog.Tex tex, int number) {
        if (number < 1 || number > ALL.length) return from;
        Design d = ALL[number - 1];
        boolean icon = tex.sprite() != null;
        int k = Math.max(1, w / (icon ? 16 : 64)); // во сколько раз пак крупнее обычного
        int[] out = cover(from, w, k, d);
        if (icon) {
            if (tex.sprite().endsWith("_helmet")) mask(out, w, h, k, 4, 5, d.face(), d, true);
            if (tex.sprite().endsWith("_chestplate")) mask(out, w, h, k, 4, 3, d.chest(), d, false);
        } else if (!tex.file().contains("leggings")) {
            mask(out, w, h, k, 8, 8, d.face(), d, true);
            mask(out, w, h, k, 20, 20, d.chest(), d, false);
        }
        return out;
    }

    private static int[] cover(int[] from, int w, int k, Design d) {
        Palette p = Palette.ALL[d.palette()];
        float[] lights = new float[from.length];
        int n = 0;
        for (int c : from) if (c >>> 24 >= 8) lights[n++] = Color.light(c);
        Arrays.sort(lights, 0, n);
        // Самые крайние точки пропускаем, иначе одна белая искра затемнит всю броню
        float low = n == 0 ? 0 : lights[n / 20];
        float range = n == 0 ? 1 : Math.max(0.08f, lights[n - 1 - n / 20] - low);
        int[] out = new int[from.length];
        for (int i = 0; i < from.length; i++) {
            int alpha = from[i] >>> 24;
            if (alpha == 0) continue;
            float l = Math.max(0, Math.min(1, (Color.light(from[i]) - low) / range));
            int x = i % w / k;
            int y = i / w / k;
            int c = Color.mix(0xFF000000, p.at(0.14f + l * 0.66f), Math.min(1, d.light()));
            if (d.light() > 1) c = Color.mix(c, p.at(0.75f), (d.light() - 1) * 3);
            out[i] = Color.withAlpha(over(c, l, x, y, d), alpha);
        }
        return out;
    }

    private static int over(int c, float l, int x, int y, Design d) {
        int first = 0xFF000000 | d.colors()[0];
        int second = 0xFF000000 | d.colors()[1];
        int third = 0xFF000000 | d.colors()[2];
        return switch (d.cover()) {
            case NONE -> c;
            case CRACKS -> {
                float n = Painter.noise(x / 2, y, 3) * 0.5f + Painter.noise(x, y / 2, 11) * 0.5f;
                float near = Math.abs(n - 0.5f);
                yield near < 0.035f ? third : near < 0.075f ? second : near < 0.11f ? Color.mix(c, first, 0.7f) : c;
            }
            case SCALES -> (x + y / 2 * 2) % 4 == 0 && y % 2 == 0 ? Color.mix(c, second, 0.5f)
                    : y % 2 == 1 && (x + y / 2 * 2) % 4 == 1 ? Color.mix(c, 0xFF000000, 0.4f) : c;
            case STRIPES -> (y + (x % 4 == 0 ? 1 : 0)) % 4 == 0 ? Color.mix(first, c, 0.12f + l * 0.12f) : c;
            case STARS -> {
                float n = Painter.noise(x, y, 21);
                yield n > 0.965f ? third : n > 0.92f ? Color.mix(c, second, 0.6f) : c;
            }
            case SHARDS -> (x * 2 + y) % 7 == 0 ? Color.mix(c, third, 0.75f) : (x * 2 + y) % 7 == 1 ? Color.mix(c, first, 0.4f) : c;
            case PLATES -> y % 4 == 0 ? Color.mix(c, 0xFF000000, 0.35f) : y % 4 == 1 ? Color.mix(c, 0xFFFFFFFF, 0.16f) : c;
            case BONES -> y >= 20 && x < 16 && x % 4 > 0 && x % 4 < 3 ? Color.mix(second, 0xFF000000, y % 4 == 3 ? 0.35f : 0) : c;
        };
    }

    // everywhere: маска на лице рисуется и там, где у шлема вырез
    private static void mask(int[] out, int w, int h, int k, int atX, int atY, String[] rows, Design d, boolean everywhere) {
        for (int y = 0; y < rows.length * k; y++) {
            for (int x = 0; x < 8 * k; x++) {
                char c = rows[y / k].charAt(x / k);
                int px = atX * k + x;
                int py = atY * k + y;
                if (c == '.' || px >= w || py >= h) continue;
                int i = py * w + px;
                if (!everywhere && out[i] >>> 24 < 8) continue;
                out[i] = 0xFF000000 | d.colors()[c - '1'];
            }
        }
    }

    private ArmorArt() {}
}
