package trepstudio;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;

/** Холст Студии: слои, инструменты и отмена. Не зависит от игры. */
final class Canvas {
    static final int MAX_LAYERS = 6;

    enum Tool {
        BRUSH("Кисть", 'B'), ERASER("Ластик", 'E'), FILL("Заливка", 'G'), GRADIENT("Градиент", 'D'),
        SPRAY("Распылитель", 'P'), LIGHTEN("Светлее", 'U'), DARKEN("Темнее", 'J'), SMUDGE("Размазать", 'K'),
        PICK("Пипетка", 'I'), LINE("Линия", 'L'), RECT("Рамка", 'R'), OVAL("Овал", 'O'), MOVE("Сдвиг", 'V'),
        SELECT("Выделение", 'M');

        final String title;
        final char key;

        Tool(String title, char key) {
            this.title = title;
            this.key = key;
        }
    }

    static final class Layer {
        int[] pixels;
        boolean visible = true;
        int opacity = 100;

        Layer(int[] pixels) {
            this.pixels = pixels;
        }

        Layer copy() {
            Layer l = new Layer(pixels.clone());
            l.visible = visible;
            l.opacity = opacity;
            return l;
        }
    }

    private record State(List<Layer> layers, int active) {}

    final int w;
    final int h;
    List<Layer> layers = new ArrayList<>();
    int active;
    int color = 0xFFFFA23A;
    int second = 0xFF2A0505; // конец градиента
    int size = 1;
    boolean mirror;
    boolean filled;          // рамка и овал с заливкой
    /** Выделение {x, y, правый, нижний} включительно или null. Рисовать можно только внутри него. */
    int[] selection;
    int version;             // растёт при каждом изменении

    private final Deque<State> undo = new ArrayDeque<>();
    private final Deque<State> redo = new ArrayDeque<>();
    private static int[] copied; // общий буфер: можно перенести кусок на другую вещь
    private static int copiedW;
    private static int copiedH;
    private int[] grabbed;   // где было выделение, когда его начали двигать
    private int[] before;    // слой до начала фигуры, чтобы она тянулась за мышью
    private int startX;
    private int startY;
    private int lastX;
    private int lastY;
    private boolean[] touched; // чтобы "светлее" не меняло пиксель дважды за один мазок

    Canvas(int[] pixels, int w, int h) {
        this.w = w;
        this.h = h;
        layers.add(new Layer(pixels.clone()));
    }

    Layer layer() {
        return layers.get(active);
    }

    /** Все видимые слои одной картинкой. */
    int[] flat() {
        int[] out = new int[w * h];
        for (Layer l : layers) {
            if (!l.visible) continue;
            for (int i = 0; i < out.length; i++) {
                if (l.pixels[i] >>> 24 != 0) out[i] = Color.over(out[i], Color.alpha(l.pixels[i], l.opacity / 100f));
            }
        }
        return out;
    }

    // ---------- Отмена ----------

    void remember() {
        undo.push(state());
        int limit = w * h > 20_000 ? 12 : 60; // большие картинки занимают много памяти
        while (undo.size() > limit) undo.removeLast();
        redo.clear();
        version++;
    }

    private State state() {
        return new State(layers.stream().map(Layer::copy).toList(), active);
    }

    void forgetHistory() {
        undo.clear();
        redo.clear();
    }

    void undo() {
        swap(undo, redo);
    }

    void redo() {
        swap(redo, undo);
    }

    private void swap(Deque<State> from, Deque<State> to) {
        if (from.isEmpty()) return;
        to.push(state());
        State s = from.pop();
        layers = new ArrayList<>(s.layers());
        active = s.active();
        before = null;
        version++;
    }

    // ---------- Слои ----------

    void addLayer(int[] pixels) {
        if (layers.size() >= MAX_LAYERS) return;
        remember();
        layers.add(active + 1, new Layer(pixels == null ? new int[w * h] : pixels.clone()));
        active++;
    }

    void removeLayer() {
        if (layers.size() < 2) return;
        remember();
        layers.remove(active);
        active = Math.max(0, active - 1);
    }

    void moveLayer(int by) {
        int to = active + by;
        if (to < 0 || to >= layers.size()) return;
        remember();
        layers.add(to, layers.remove(active));
        active = to;
    }

    // ---------- Действия над слоем целиком ----------

    void flip() {
        remember();
        int[] p = layer().pixels;
        int[] out = p.clone();
        int[] s = area();
        for (int y = s[1]; y <= s[3]; y++) {
            for (int x = s[0]; x <= s[2]; x++) out[y * w + s[0] + s[2] - x] = p[y * w + x];
        }
        layer().pixels = out;
    }

    /** Поворот на четверть. Только для квадратных картинок. */
    void rotate() {
        if (w != h) return;
        remember();
        selection = null;
        int[] p = layer().pixels;
        int[] out = new int[p.length];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) out[x * w + w - 1 - y] = p[y * w + x];
        }
        layer().pixels = out;
    }

    /** Обводит рисунок на слое текущим цветом. */
    void outline() {
        remember();
        int[] p = layer().pixels;
        int[] out = p.clone();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (p[y * w + x] >>> 24 != 0 || !allowed(x, y)) continue;
                if (solid(p, x - 1, y) || solid(p, x + 1, y) || solid(p, x, y - 1) || solid(p, x, y + 1)) {
                    out[y * w + x] = color;
                }
            }
        }
        layer().pixels = out;
    }

    /** Стирает выделенное, а без выделения весь слой. */
    void clear() {
        remember();
        int[] s = area();
        for (int y = s[1]; y <= s[3]; y++) Arrays.fill(layer().pixels, y * w + s[0], y * w + s[2] + 1, 0);
    }

    // ---------- Выделение ----------

    private int[] area() {
        return selection == null ? new int[]{0, 0, w - 1, h - 1} : selection;
    }

    private boolean allowed(int x, int y) {
        return inside(x, y) && (selection == null || x >= selection[0] && y >= selection[1]
                && x <= selection[2] && y <= selection[3]);
    }

    void copy() {
        int[] s = area();
        copiedW = s[2] - s[0] + 1;
        copiedH = s[3] - s[1] + 1;
        copied = new int[copiedW * copiedH];
        for (int y = 0; y < copiedH; y++) {
            System.arraycopy(layer().pixels, (s[1] + y) * w + s[0], copied, y * copiedW, copiedW);
        }
    }

    /** Вставляет новым слоем: туда, где выделено, иначе в левый верхний угол. */
    boolean paste() {
        if (copied == null || layers.size() >= MAX_LAYERS) return false;
        int[] s = area();
        int[] out = new int[w * h];
        for (int y = 0; y < copiedH; y++) {
            for (int x = 0; x < copiedW; x++) {
                if (inside(s[0] + x, s[1] + y)) out[(s[1] + y) * w + s[0] + x] = copied[y * copiedW + x];
            }
        }
        addLayer(out);
        selection = null; // вставленное сразу можно двигать целиком
        return true;
    }

    private boolean solid(int[] p, int x, int y) {
        return inside(x, y) && p[y * w + x] >>> 24 != 0;
    }

    // ---------- Мазок ----------

    /** Нажали мышь. Возвращает false, если рисовать нечем (пипетка). */
    boolean press(Tool tool, int x, int y) {
        if (tool == Tool.PICK) {
            pick(x, y);
            return false;
        }
        if (tool == Tool.SELECT) {
            before = null;
            selection = null;
            startX = x;
            startY = y;
            return true;
        }
        remember();
        grabbed = selection;
        before = layer().pixels.clone();
        touched = new boolean[w * h];
        startX = lastX = x;
        startY = lastY = y;
        if (tool == Tool.FILL) {
            fill(x, y);
            if (mirror) fill(w - 1 - x, y);
            return false;
        }
        drag(tool, x, y);
        return true;
    }

    void drag(Tool tool, int x, int y) {
        if (tool == Tool.SELECT) {
            int x0 = Math.max(0, Math.min(startX, x));
            int y0 = Math.max(0, Math.min(startY, y));
            int x1 = Math.min(w - 1, Math.max(startX, x));
            int y1 = Math.min(h - 1, Math.max(startY, y));
            selection = x0 > x1 || y0 > y1 ? null : new int[]{x0, y0, x1, y1};
            return;
        }
        if (before == null) return;
        switch (tool) {
            case LINE, RECT, OVAL, GRADIENT, MOVE -> {
                System.arraycopy(before, 0, layer().pixels, 0, before.length);
                shape(tool, x, y);
            }
            default -> line(lastX, lastY, x, y, (px, py) -> stamp(tool, px, py));
        }
        lastX = x;
        lastY = y;
        version++;
    }

    void release() {
        before = null;
        touched = null;
    }

    void pick(int x, int y) {
        if (!inside(x, y)) return;
        int c = flat()[y * w + x];
        if (c >>> 24 != 0) color = 0xFF000000 | c;
    }

    private interface Dot {
        void at(int x, int y);
    }

    private static void line(int x0, int y0, int x1, int y1, Dot dot) {
        int dx = Math.abs(x1 - x0);
        int dy = -Math.abs(y1 - y0);
        int sx = x0 < x1 ? 1 : -1;
        int sy = y0 < y1 ? 1 : -1;
        int error = dx + dy;
        while (true) {
            dot.at(x0, y0);
            if (x0 == x1 && y0 == y1) return;
            int twice = 2 * error;
            if (twice >= dy) {
                error += dy;
                x0 += sx;
            }
            if (twice <= dx) {
                error += dx;
                y0 += sy;
            }
        }
    }

    // Кисть нужного размера в точке и её отражение
    private void stamp(Tool tool, int x, int y) {
        int from = -(size - 1) / 2;
        for (int oy = from; oy < from + size; oy++) {
            for (int ox = from; ox < from + size; ox++) {
                dab(tool, x + ox, y + oy);
                if (mirror) dab(tool, w - 1 - x - ox, y + oy);
            }
        }
    }

    private void dab(Tool tool, int x, int y) {
        if (!allowed(x, y)) return;
        int i = y * w + x;
        int[] p = layer().pixels;
        switch (tool) {
            case ERASER -> p[i] = 0;
            case SPRAY -> {
                if (Math.random() < 0.3) p[i] = Color.over(p[i], Color.withAlpha(color, 170));
            }
            case LIGHTEN, DARKEN -> {
                if (p[i] >>> 24 == 0 || touched[i]) return;
                touched[i] = true;
                int to = tool == Tool.LIGHTEN ? 0xFFFFFFFF : 0xFF000000;
                p[i] = Color.withAlpha(Color.mix(0xFF000000 | p[i], to, 0.16f), p[i] >>> 24);
            }
            case SMUDGE -> {
                int px = Math.max(0, Math.min(w - 1, x - Integer.signum(x - lastX)));
                int py = Math.max(0, Math.min(h - 1, y - Integer.signum(y - lastY)));
                int from = p[py * w + px];
                if (p[i] >>> 24 == 0 || from >>> 24 == 0) return;
                p[i] = Color.withAlpha(Color.mix(0xFF000000 | p[i], 0xFF000000 | from, 0.5f), p[i] >>> 24);
            }
            default -> p[i] = color;
        }
    }

    private void shape(Tool tool, int x, int y) {
        int left = Math.min(startX, x);
        int right = Math.max(startX, x);
        int top = Math.min(startY, y);
        int bottom = Math.max(startY, y);
        switch (tool) {
            case LINE -> line(startX, startY, x, y, (px, py) -> stamp(Tool.BRUSH, px, py));
            case RECT -> {
                for (int py = top; py <= bottom; py++) {
                    for (int px = left; px <= right; px++) {
                        if (filled || px == left || px == right || py == top || py == bottom) both(px, py);
                    }
                }
            }
            case OVAL -> {
                for (int py = top; py <= bottom; py++) {
                    for (int px = left; px <= right; px++) {
                        if (!oval(px, py, left, top, right, bottom)) continue;
                        boolean edge = !oval(px - 1, py, left, top, right, bottom)
                                || !oval(px + 1, py, left, top, right, bottom)
                                || !oval(px, py - 1, left, top, right, bottom)
                                || !oval(px, py + 1, left, top, right, bottom);
                        if (filled || edge) both(px, py);
                    }
                }
            }
            case GRADIENT -> { // красит то, что уже нарисовано, форма не меняется
                int[] p = layer().pixels;
                float dx = x - startX;
                float dy = y - startY;
                float length = dx * dx + dy * dy;
                for (int i = 0; i < p.length; i++) {
                    if (p[i] >>> 24 == 0 || !allowed(i % w, i / w)) continue;
                    float t = length == 0 ? 0 : ((i % w - startX) * dx + (i / w - startY) * dy) / length;
                    p[i] = Color.withAlpha(Color.mix(color, second, t), p[i] >>> 24);
                }
            }
            case MOVE -> {
                int[] p = layer().pixels;
                int[] s = grabbed == null ? new int[]{0, 0, w - 1, h - 1} : grabbed;
                int byX = x - startX;
                int byY = y - startY;
                for (int py = s[1]; py <= s[3]; py++) Arrays.fill(p, py * w + s[0], py * w + s[2] + 1, 0);
                for (int py = s[1]; py <= s[3]; py++) {
                    for (int px = s[0]; px <= s[2]; px++) {
                        int c = before[py * w + px];
                        if (c != 0 && inside(px + byX, py + byY)) p[(py + byY) * w + px + byX] = c;
                    }
                }
                if (grabbed != null) selection = cut(s[0] + byX, s[1] + byY, s[2] + byX, s[3] + byY);
            }
            default -> { }
        }
    }

    // Часть прямоугольника внутри холста. Если он ушёл за край, остаётся крайняя полоска
    private int[] cut(int x0, int y0, int x1, int y1) {
        return new int[]{Math.max(0, Math.min(w - 1, x0)), Math.max(0, Math.min(h - 1, y0)),
                Math.max(0, Math.min(w - 1, x1)), Math.max(0, Math.min(h - 1, y1))};
    }

    private void both(int x, int y) {
        dab(Tool.BRUSH, x, y);
        if (mirror) dab(Tool.BRUSH, w - 1 - x, y);
    }

    private static boolean oval(int x, int y, int left, int top, int right, int bottom) {
        double rx = (right - left + 1) / 2.0;
        double ry = (bottom - top + 1) / 2.0;
        double dx = (x + 0.5 - left - rx) / rx;
        double dy = (y + 0.5 - top - ry) / ry;
        return dx * dx + dy * dy <= 1;
    }

    private void fill(int x, int y) {
        if (!allowed(x, y)) return;
        int[] p = layer().pixels;
        int old = p[y * w + x];
        if (old == color) return;
        Deque<Integer> queue = new ArrayDeque<>();
        queue.add(y * w + x);
        while (!queue.isEmpty()) {
            int i = queue.poll();
            if (p[i] != old || !allowed(i % w, i / w)) continue;
            p[i] = color;
            if (i % w > 0) queue.add(i - 1);
            if (i % w < w - 1) queue.add(i + 1);
            if (i >= w) queue.add(i - w);
            if (i + w < p.length) queue.add(i + w);
        }
        version++;
    }

    private boolean inside(int x, int y) {
        return x >= 0 && y >= 0 && x < w && y < h;
    }
}
