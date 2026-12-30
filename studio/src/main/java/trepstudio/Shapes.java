package trepstudio;

/**
 * Свои формы вещей 16x16. Рисуются формулами, а цвет потом даёт палитра.
 * s идёт вдоль клинка от рукояти к острию, d поперёк него.
 */
final class Shapes {
    enum Kind { NONE, SWORD, AXE, ORB, TOTEM, CROSSHAIR }

    private static final int SIZE = 16;
    private static final int[] METAL = {0xFF1B1E26, 0xFF4A5160, 0xFF858E9F, 0xFFC3CAD6, 0xFFFFFFFF};
    private static final int[] WOOD = {0xFF2B1A0B, 0xFF523418, 0xFF7A5026};

    private static final String[] SWORDS = {"Как в игре", "Катана", "Пламя", "Осколок", "Двуручник", "Рапира",
            "Ятаган", "Пила", "Лист", "Молния"};
    private static final String[] AXES = {"Как в игре", "Секира", "Двойной", "Клык", "Молот", "Коса"};
    private static final String[] ORBS = {"Как в игре", "Планета", "Глаз", "Месяц", "Снежинка"};
    private static final String[] TOTEMS = {"Как в игре", "Сердце", "Череп", "Кристалл", "Звезда"};
    private static final String[] CROSSHAIRS = {"Как в игре", "Точка", "Плюс", "Уголки", "Круг", "Галка", "Скобки"};

    static String[] names(Kind kind) {
        return switch (kind) {
            case SWORD -> SWORDS;
            case AXE -> AXES;
            case ORB -> ORBS;
            case TOTEM -> TOTEMS;
            case CROSSHAIR -> CROSSHAIRS;
            case NONE -> new String[]{"Как в игре"};
        };
    }

    /** null, если такой формы нет. */
    static int[] draw(Kind kind, int shape, int w, int h) {
        if (shape <= 0 || shape >= names(kind).length) return null;
        if (kind == Kind.CROSSHAIR) return crosshair(shape, w, h);
        int[] pixels = switch (kind) {
            case SWORD -> sword(shape);
            case AXE -> art(AXE_ART[shape - 1]);
            case ORB -> orb(shape);
            default -> art(TOTEM_ART[shape - 1]);
        };
        return Pixels.resize(pixels, SIZE, SIZE, w, h);
    }

    // ---------- Мечи ----------

    /** Тон точки: от -1 (свет) до 1 (тень). NaN, если точка снаружи. */
    private interface Form {
        float at(float s, float d);
    }

    private static int[] sword(int shape) {
        int[] out = raster((s, d) -> {
            float[] blade = blade(shape, s);
            float half = (blade[1] - blade[0]) / 2;
            float side = (d - (blade[0] + blade[1]) / 2) / half;
            return half <= 0 || Math.abs(side) > 1 ? Float.NaN : side;
        });
        handle(out, shape);
        return out;
    }

    private static int[] raster(Form form) {
        // Считаем на сетке вчетверо мельче, потом решаем, есть ли пиксель
        float[] cover = new float[SIZE * SIZE];
        float[] shade = new float[SIZE * SIZE];
        int grid = 4;
        for (int i = 0; i < cover.length; i++) {
            for (int g = 0; g < grid * grid; g++) {
                float px = i % SIZE + (g % grid + 0.5f) / grid;
                float py = SIZE - i / SIZE - (g / grid + 0.5f) / grid;
                float tone = form.at((px + py) * 0.7071f, (px - py) * 0.7071f);
                if (Float.isNaN(tone)) continue;
                cover[i] += 1f / (grid * grid);
                shade[i] += tone / (grid * grid);
            }
        }
        int[] out = new int[SIZE * SIZE];
        boolean[] solid = new boolean[SIZE * SIZE];
        for (int i = 0; i < out.length; i++) {
            solid[i] = cover[i] >= 0.42f;
            if (!solid[i]) continue;
            float side = shade[i] / cover[i];
            out[i] = METAL[side < -0.12f ? 4 : side < 0.42f ? 3 : 2];
        }
        // Тёмный контур снаружи, как у предметов игры
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                if (solid[y * SIZE + x]) continue;
                boolean right = at(solid, x - 1, y) || at(solid, x, y - 1);
                boolean left = at(solid, x + 1, y) || at(solid, x, y + 1);
                if (right || left) out[y * SIZE + x] = right ? METAL[0] : METAL[1];
            }
        }
        return out;
    }

    // ---------- Топоры: x, y, z это дерево рукояти ----------

    private static final String[][] AXE_ART = {
            { // Секира
                    ".....AAAA.......", "...AAEEDCA..xy..", "..AEEDDDCCAxyz..", ".AEEDDDCCCBAz...",
                    ".AEDDDCCCBAyA...", ".AEDDCCCBAzxCA..", "AEEDCCCBAzxABA..", "AEDDCCBAzx..A...",
                    "AEDCCBAyx.......", ".ADCBAzx........", ".AECAzx.........", "..AAzx..........",
                    "..yzx...........", ".yzx............", "xzx.............", "xx.............."},
            { // Двойной
                    "....AAAAA...xy..", "..AAEEDCA..xyz..", ".AEEDDDCCAxyz...", ".AEDDDCCCByzA...",
                    "AEEDDCCCBzxBCA..", "AEDDCCCBzxCCCBA.", "AEDCCCAzxCCCCCA.", "AEDCAAzxBCCCCCBA",
                    ".AAA.zxABCCCCBBA", "....zx..ACCCCBBA", "...zx...ABCCBBA.", "..zx.....ABBBBA.",
                    ".zx......ABBAA..", "yzx......AAA....", "xx..............", "................"},
            { // Клык
                    "....AAAAAAA.....", "..AAEEEEEDDAAxy.", ".AEEDDDDDDDCCyz.", "AEEDCCCAAACCByA.",
                    "AEDCAAA..ACBzxA.", "AEDA....AAAzxA..", "AEDA.....Ayx....", "AEA......zx.....",
                    "AEA.....yx......", ".A.....zx.......", "......yx........", ".....zx.........",
                    "...yzx..........", "..yzx...........", ".zzx............", ".xx............."},
            { // Молот
                    ".......AAA......", "......AEEDA.....", ".....AEEDDCA....", "....AEEDDCCCA...",
                    "...AEEDDCCCCBA..", "..AEEDDCCCCBBBA.", "..ACDDCCCCBBBBA.", "...ACCCCCBBBBA..",
                    "....ACCCBBBBA...", "....zACBBBBA....", "...zyxABBBA.....", "..zyx..AAA......",
                    ".zyx............", "zyx.............", "yx..............", "................"},
            { // Коса
                    "....AAAAAAAA....", "..AAEEEEEEDDAA..", ".AEEDDDDDDDCCCA.", "AEDDAAAAAADCCBzy",
                    "AEAA......AACzyx", "AA...........yx.", "............yx..", "...........zx...",
                    "..........yx....", ".........yx.....", "........zx......", ".......yx.......",
                    "......yx........", ".....zx.........", "....yx..........", "...yx..........."},
    };

    // ---------- Шарики: жемчуг, снежок, око ----------

    private static int[] snowflake() {
        boolean[] solid = new boolean[SIZE * SIZE];
        for (int i = 0; i < solid.length; i++) {
            int x = Math.abs(i % SIZE - 7);
            int y = Math.abs(i / SIZE - 7);
            int near = Math.min(x, y);
            int far = Math.max(x, y);
            solid[i] = near == 0 && far <= 6 || near == far && far <= 4 || near == 1 && far == 5 || near == 2 && far == 4;
        }
        int[] out = new int[SIZE * SIZE];
        for (int i = 0; i < out.length; i++) {
            int x = i % SIZE;
            int y = i / SIZE;
            if (solid[i]) out[i] = METAL[x + y < 14 ? 4 : 3];
            else if (at(solid, x - 1, y) || at(solid, x + 1, y) || at(solid, x, y - 1) || at(solid, x, y + 1)) {
                out[i] = METAL[1];
            }
        }
        return out;
    }

    private static int[] orb(int shape) {
        if (shape == 4) return snowflake();
        int[] out = new int[SIZE * SIZE];
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                float dx = x - 7.5f;
                float dy = y - 7.5f;
                float r = (float) Math.sqrt(dx * dx + dy * dy);
                float lit = (float) Math.sqrt((dx + 2.2f) * (dx + 2.2f) + (dy + 2.2f) * (dy + 2.2f));
                int ball = lit < 1.7f ? 4 : lit < 4 ? 3 : lit < 6.6f ? 2 : 1;
                int tone = switch (shape) {
                    case 1 -> { // Планета с кольцом
                        float along = (dx - dy) * 0.7071f;
                        float across = (dx + dy) * 0.7071f;
                        float ring = along * along / 57f + across * across / 5.5f;
                        boolean front = across > 0 || r > 5.4f;
                        if (ring < 1.12f && ring > 0.62f && front) yield across > 1 ? 4 : 3;
                        yield r < 4.6f ? ball == 4 ? 3 : ball : r < 5.5f ? 0 : -1;
                    }
                    case 2 -> { // Глаз: зрачок щелью
                        float lid = 5.6f * (1 - dx * dx / 58f);
                        if (Math.abs(dy) > lid + 0.6f) yield -1;
                        if (Math.abs(dy) > lid - 0.7f || Math.abs(dx) > 7) yield 0;
                        if (Math.abs(dx) < 1 && Math.abs(dy) < 3.2f) yield 0;
                        if (r < 3.7f) yield dx < 0 && dy < 0 ? 3 : 2;
                        yield r < 4.4f ? 1 : 4;
                    }
                    case 3 -> { // Месяц
                        float bite = (float) Math.sqrt((dx - 3.2f) * (dx - 3.2f) + (dy + 2.4f) * (dy + 2.4f));
                        if (r > 7 || bite < 4.6f) yield -1;
                        yield r > 6.1f || bite < 5.5f ? 0 : dx + dy < -4 ? 4 : dx + dy < 3 ? 3 : 2;
                    }
                    default -> -1;
                };
                if (tone >= 0) out[y * SIZE + x] = METAL[tone];
            }
        }
        return out;
    }

    /** Края клинка поперёк в точке s. */
    private static float[] blade(int shape, float s) {
        float start = 7.2f;
        float end = 21.4f;
        if (s < start || s > end) return new float[]{0, 0};
        float p = (s - start) / (end - start);
        float tip = Math.min(1, (end - s) / 2.6f);
        return switch (shape) {
            case 1 -> { // Катана: узкая и чуть изогнутая
                float bend = 1.9f * p * p - 0.35f;
                yield new float[]{bend - 0.85f * tip, bend + 0.95f};
            }
            case 2 -> { // Пламя: волнистые края
                float wave = (float) Math.sin(p * 13.5f) * 0.85f * (1 - p * 0.35f);
                yield new float[]{wave - 1.35f * tip, wave + 1.35f * tip};
            }
            case 3 -> { // Осколок: ломаный кристалл
                float step = (int) (p * 5) % 2 == 0 ? 2.5f : 1.55f;
                yield new float[]{-step * tip, (3.6f - step) * tip};
            }
            case 4 -> { // Двуручник: широкий с прямыми краями
                float t = Math.min(1, (end - s) / 3.8f);
                yield new float[]{-2.2f * t, 2.2f * t};
            }
            case 5 -> { // Рапира: игла
                float t = 0.8f - 0.25f * p;
                yield new float[]{-t, t};
            }
            case 6 -> { // Ятаган: расширяется к концу
                float bend = 2.2f * p * p - 0.6f;
                float wide = 0.95f + 1.7f * p * (p > 0.82f ? (1 - p) / 0.18f : 1);
                yield new float[]{bend - wide, bend + 1f * tip};
            }
            case 7 -> { // Пила: зубцы с одной стороны
                float tooth = 1 - (p * 5.2f - (float) Math.floor(p * 5.2f));
                yield new float[]{-1.2f * tip - tooth * 1.7f * tip, 1.3f * tip};
            }
            case 8 -> { // Лист: пузатая середина
                float t = 0.6f + 1.8f * (float) Math.sin(Math.PI * Math.min(1, p * 1.02f));
                yield new float[]{-t * Math.min(1, tip * 1.2f), t * Math.min(1, tip * 1.2f)};
            }
            default -> { // Молния: два излома
                float shift = p < 0.36f ? p * 5f - 0.9f : p < 0.68f ? (p - 0.36f) * 5.4f - 1.5f : (p - 0.68f) * 5.4f - 1f;
                yield new float[]{shift - 1.5f * tip, shift + 1.35f * tip};
            }
        };
    }

    private static void handle(int[] out, int shape) {
        for (int i = 0; i < 4; i++) { // рукоять по диагонали
            set(out, 1 + i, 14 - i, WOOD[i % 2 + 1]);
            set(out, 2 + i, 14 - i, WOOD[0]);
            if (i > 0) set(out, 1 + i, 13 - i + 1, WOOD[2 - i % 2]);
        }
        set(out, 0, 15, METAL[1]);
        set(out, 1, 15, METAL[0]);
        set(out, 0, 14, METAL[2]);
        // Гарда поперёк клинка, у двуручника длиннее
        int half = shape == 4 ? 4 : shape == 5 ? 2 : 3;
        if (shape == 1) half = 2;
        for (int k = -half; k <= half; k++) {
            int x = 5 + Math.floorDiv(k + 1, 1) - (k > 0 ? 1 : 0);
            int y = 10 + k - (k > 0 ? 1 : 0) + 1;
            boolean end = Math.abs(k) == half;
            set(out, x, y, end ? METAL[3] : METAL[1]);
            set(out, x, y - 1, end ? METAL[4] : METAL[2]);
        }
    }

    // ---------- Рисунки: буквы A..E это тона от тёмного к светлому ----------

    private static final String[][] TOTEM_ART = {
            { // Сердце
                    "................", "................", "..AAAA....AAAA..", ".ABCCBA..ABCCBA.",
                    "ABDEDCCAABCCCCBA", "ABDDCCCCCCCCCCBA", "ABDCCCCCCCCCCBBA", "ABCCCCCCCCCCCBBA",
                    ".ABCCCCCCCCCBBA.", "..ABCCCCCCCBBA..", "...ABCCCCCBBA...", "....ABCCCBBA....",
                    ".....ABCBBA.....", "......ABBA......", ".......AA.......", "................"},
            { // Череп
                    "................", "....AAAAAAAA....", "...ABCDDDDCBA...", "..ABCDEEDDDCBA..",
                    "..ACDEEDDDDDCA..", "..ACDDDDDDDDCA..", "..ACAAADDAAACA..", "..ACAAADDAAACA..",
                    "..ACAADDDDAACA..", "..ABCDDAADDCBA..", "...ABCDDDDCBA...", "....ACDDDDCA....",
                    "....ACADADCA....", "....ABABABBA....", ".....AAAAAA.....", "................"},
            { // Кристалл
                    ".......AA.......", "......ADDA......", ".....ADEDCA.....", ".....ADEDCA.....",
                    "....ADEDDCBA....", "....ADEDDCBA....", "...ADEEDDCCBA...", "...ADEDDDCCBA...",
                    "...ADEDDDCCBA...", "...ACDDDDCBBA...", "....ACDDCCBA....", "....ACDDCCBA....",
                    ".....ACDCBA.....", ".....ACCCBA.....", "......ACBA......", ".......AA......."},
            { // Звезда
                    ".......AA.......", ".......EA.......", "......AEDA......", "......AEDA......",
                    ".....ADEDCA.....", "AAAAAADEDCAAAAAA", "ADEEEEEDDDCCCCBA", ".ADEDDDDDDCCCBA.",
                    "..ADDDDDDCCCBA..", "...ADDDDDCCBA...", "...ADDDDDCCBA...", "..ADDDDCCCCCBA..",
                    "..ADDDCAACCCBA..", ".ADDCAA..AACCBA.", ".ACAA......AABA.", ".AA..........AA."},
    };

    private static int[] art(String[] rows) {
        int[] out = new int[SIZE * SIZE];
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                char c = rows[y].charAt(x);
                if (c != '.') out[y * SIZE + x] = c >= 'x' ? WOOD[c - 'x'] : METAL[c - 'A'];
            }
        }
        return out;
    }

    // ---------- Прицелы: белым, игра сама делает их контрастными ----------

    private static int[] crosshair(int shape, int w, int h) {
        int[] out = new int[w * h];
        int k = Math.max(1, Math.min(w, h) / 15);
        int cx = w / 2 / k;
        int cy = h / 2 / k;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int dx = Math.abs(x / k - cx);
                int dy = Math.abs(y / k - cy);
                double r = Math.sqrt(dx * dx + dy * dy);
                boolean on = switch (shape) {
                    case 1 -> dx + dy <= 1;
                    case 2 -> dx == 0 && dy <= 3 || dy == 0 && dx <= 3;
                    case 3 -> dx == 4 && dy >= 2 && dy <= 4 || dy == 4 && dx >= 2 && dx <= 4 || dx + dy == 0;
                    case 4 -> r > 3.4 && r < 4.6 || dx + dy == 0;
                    case 5 -> y / k - cy == dx && dx <= 4;
                    default -> dx == 4 && dy <= 3 || dx == 3 && dy == 4 || dx + dy == 0;
                };
                if (on) out[y * w + x] = 0xFFFFFFFF;
            }
        }
        return out;
    }

    private static boolean at(boolean[] solid, int x, int y) {
        return x >= 0 && y >= 0 && x < SIZE && y < SIZE && solid[y * SIZE + x];
    }

    private static void set(int[] out, int x, int y, int color) {
        if (x >= 0 && y >= 0 && x < SIZE && y < SIZE) out[y * SIZE + x] = color;
    }

    private Shapes() {}
}
