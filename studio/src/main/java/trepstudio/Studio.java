package trepstudio;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import org.lwjgl.glfw.GLFW;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** Студия: рисование картинки вещи по пикселям. Окно внутри меню. */
final class Studio {
    private static final int W = MenuScreen.W;
    private static final int H = MenuScreen.H;
    private static final int BOX_X = 72;
    private static final int BOX_Y = 28;
    private static final int BOX_W = 250;
    private static final int BOX_H = H - 36;
    private static final int SIDE = BOX_X + BOX_W + 8;

    /** Незаконченные рисунки: слои живут, пока игра не закрыта. */
    private static final Map<String, Canvas> OPENED = new HashMap<>();
    private static Canvas.Tool tool = Canvas.Tool.BRUSH;
    private static final Set<Canvas.Tool> PAINTS = EnumSet.of(Canvas.Tool.BRUSH, Canvas.Tool.FILL,
            Canvas.Tool.GRADIENT, Canvas.Tool.SPRAY, Canvas.Tool.LINE, Canvas.Tool.RECT, Canvas.Tool.OVAL);
    private static boolean lines = true;
    private static final int[] recent = {0xFFFFFFFF, 0xFF14110F, 0xFFC81E3E, 0xFFFFA63D, 0xFFFFDD5C, 0xFF1FB565,
            0xFF4DB4E6, 0xFF5B0FC4, 0xFFEC7BA4, 0xFF7A5026};
    private static int palette = 6;

    private final Catalog.Thing thing;
    private final Canvas canvas;
    private double zoom = 1;
    private double panX;
    private double panY;
    private double grabX;
    private double grabY;
    private boolean panning;
    private boolean drawing;

    private Studio(Catalog.Thing thing, Canvas canvas) {
        this.thing = thing;
        this.canvas = canvas;
    }

    /** null, если у игры нет такой картинки. */
    static Studio open(Catalog.Thing thing) {
        Engine.Image now = Engine.full(thing, Config.look(thing.key()));
        if (now == null) return null;
        int big = Math.max(now.w(), now.h());
        if (big > Pixels.MAX) { // паки 512x рисовать по пикселям нет смысла
            int w = Math.max(1, now.w() * Pixels.MAX / big);
            int h = Math.max(1, now.h() * Pixels.MAX / big);
            now = new Engine.Image(Pixels.shrink(now.pixels(), now.w(), now.h(), w, h, true), w, h);
        }
        Canvas old = OPENED.get(thing.key());
        // Слои продолжаем, только если вещь с тех пор не перекрашивали
        boolean same = old != null && old.w == now.w() && old.h == now.h()
                && java.util.Arrays.equals(old.flat(), now.pixels());
        Canvas canvas = same ? old : new Canvas(now.pixels(), now.w(), now.h());
        OPENED.put(thing.key(), canvas);
        return new Studio(thing, canvas);
    }

    // ---------- Кадр ----------

    void render(MenuScreen menu, DrawContext ctx) {
        Ui.text(ctx, "Студия", 10, 10, Ui.TEXT);
        Ui.small(ctx, thing.title() + "  " + canvas.w + "×" + canvas.h, 10 + Ui.width("Студия") + 8, 12, Ui.MUTED);
        int x = W - 8;
        x = menu.button(ctx, "Сохранить", x - 64, 7, 64, true, "Надеть рисунок на вещь (Ctrl+S)", () -> save(menu));
        x = menu.button(ctx, "Назад", x - 44, 7, 40, false, "Выйти без сохранения", () -> menu.closeStudio(thing, null));
        x = menu.button(ctx, "PNG", x - 34, 7, 30, false, "Сохранить картинку в config/trepstudio", () -> export(menu));
        x = menu.button(ctx, "↷", x - 22, 7, 18, false, "Вернуть (Ctrl+Y)", canvas::redo);
        menu.button(ctx, "↶", x - 20, 7, 18, false, "Отменить (Ctrl+Z)", canvas::undo);

        tools(menu, ctx);
        board(menu, ctx);
        side(menu, ctx);
    }

    private void tools(MenuScreen menu, DrawContext ctx) {
        Canvas.Tool[] all = Canvas.Tool.values();
        for (int i = 0; i < all.length; i++) {
            Canvas.Tool t = all[i];
            int x = 8 + i % 3 * 20;
            int y = BOX_Y + i / 3 * 20;
            boolean on = t == tool;
            boolean over = menu.over(x, y, 18, 18);
            Ui.round(ctx, x, y, 18, 18, 4, on ? Ui.accent() : over ? Ui.HOVER : Ui.PANEL);
            icon(ctx, ICONS[i], x + 5, y + 5, on ? Ui.on(Ui.accent()) : Ui.TEXT);
            if (over) menu.tip(t.title + " (" + t.key + ")");
            menu.hit(x, y, 18, 18, () -> tool = t);
        }
        int y = BOX_Y + 106;
        y = menu.slider(ctx, "Размер", canvas.size, 1, 8, "", 8, y, 58, v -> canvas.size = v);
        y = toggle(menu, ctx, "Зеркало", canvas.mirror, y, () -> canvas.mirror = !canvas.mirror);
        y = toggle(menu, ctx, "Сетка", lines, y, () -> lines = !lines);
        y = toggle(menu, ctx, "Сплошные", canvas.filled, y, () -> canvas.filled = !canvas.filled);
        y += 2;
        menu.button(ctx, "Обвести", 8, y, 58, false, "Контур вокруг рисунка на этом слое", canvas::outline);
        menu.button(ctx, "Отразить", 8, y + 18, 58, false, "Отразить слой слева направо", canvas::flip);
        if (canvas.w == canvas.h) menu.button(ctx, "Повернуть", 8, y + 36, 58, false, "На четверть оборота", canvas::rotate);
    }

    private int toggle(MenuScreen menu, DrawContext ctx, String title, boolean on, int y, Runnable press) {
        Ui.framed(ctx, 8, y, 8, 8, 2, on ? Ui.accent() : Ui.CARD, on ? Ui.accent() : Ui.LINE);
        Ui.small(ctx, title, 20, y + 1, on ? Ui.TEXT : Ui.MUTED);
        menu.hit(8, y - 1, 58, 10, press);
        return y + 11;
    }

    private double cell() {
        double fit = Math.min((BOX_W - 12) / (double) canvas.w, (BOX_H - 12) / (double) canvas.h);
        return (fit >= 1 ? Math.floor(fit) : fit) * zoom;
    }

    private double originX() {
        return BOX_X + (BOX_W - canvas.w * cell()) / 2 + panX;
    }

    private double originY() {
        return BOX_Y + (BOX_H - canvas.h * cell()) / 2 + panY;
    }

    private void board(MenuScreen menu, DrawContext ctx) {
        Ui.round(ctx, BOX_X, BOX_Y, BOX_W, BOX_H, 6, Ui.PANEL);
        double cell = cell();
        int x = (int) Math.round(originX());
        int y = (int) Math.round(originY());
        int w = (int) Math.round(canvas.w * cell);
        int h = (int) Math.round(canvas.h * cell);
        menu.scissor(ctx, BOX_X + 2, BOX_Y + 2, BOX_W - 4, BOX_H - 4);
        Ui.checker(ctx, x, y, w, h, Math.max(4, (int) Math.round(Math.max(cell / 2, w / 40.0))));
        int size = Math.max(w, h);
        Ui.picture(ctx, "canvas", thing.key() + System.identityHashCode(canvas) + ":" + canvas.version,
                () -> new Engine.Image(canvas.flat(), canvas.w, canvas.h), x - (size - w) / 2, y - (size - h) / 2, size);
        if (lines && cell >= 6) {
            for (int i = 1; i < canvas.w; i++) line(ctx, x + (int) Math.round(i * cell), y, 1, h, i * 2 == canvas.w);
            for (int i = 1; i < canvas.h; i++) line(ctx, x, y + (int) Math.round(i * cell), w, 1, i * 2 == canvas.h);
        }
        if (canvas.selection != null) selection(ctx, x, y, cell);
        boolean over = menu.over(BOX_X, BOX_Y, BOX_W, BOX_H);
        int cx = cellX(menu.mx);
        int cy = cellY(menu.my);
        if (over && !panning && tool != Canvas.Tool.SELECT && tool != Canvas.Tool.MOVE) {
            int from = -(canvas.size - 1) / 2;
            brush(ctx, x, y, cell, cx + from, cy + from);
            if (canvas.mirror) brush(ctx, x, y, cell, canvas.w - cx - from - canvas.size, cy + from);
        }
        ctx.disableScissor();
        if (over && cx >= 0 && cy >= 0 && cx < canvas.w && cy < canvas.h) {
            Ui.small(ctx, cx + ", " + cy, BOX_X + 5, BOX_Y + BOX_H - 10, Ui.MUTED);
        }
        if (zoom > 1) {
            String text = "×" + (int) zoom;
            Ui.small(ctx, text, BOX_X + BOX_W - 5 - Ui.smallWidth(text), BOX_Y + BOX_H - 10, Ui.MUTED);
        }
        menu.area(BOX_X, BOX_Y, BOX_W, BOX_H, (button, px, py) -> draw(menu, button, px, py));
    }

    // Бегущий пунктир по краю выделения
    private void selection(DrawContext ctx, int x, int y, double cell) {
        int[] s = canvas.selection;
        int x0 = x + (int) Math.round(s[0] * cell);
        int y0 = y + (int) Math.round(s[1] * cell);
        int x1 = x + (int) Math.round((s[2] + 1) * cell);
        int y1 = y + (int) Math.round((s[3] + 1) * cell);
        int shift = (int) (System.currentTimeMillis() / 120 % 6);
        for (int i = x0; i < x1; i++) {
            ctx.fill(i, y0, i + 1, y0 + 1, dash(i - shift));
            ctx.fill(i, y1 - 1, i + 1, y1, dash(i + shift));
        }
        for (int i = y0; i < y1; i++) {
            ctx.fill(x0, i, x0 + 1, i + 1, dash(i + shift));
            ctx.fill(x1 - 1, i, x1, i + 1, dash(i - shift));
        }
    }

    private static int dash(int at) {
        return Math.floorMod(at, 6) < 3 ? 0xFFFFFFFF : 0xFF14110F;
    }

    private static void line(DrawContext ctx, int x, int y, int w, int h, boolean middle) {
        ctx.fill(x, y, x + w, y + h, middle ? 0x60FFFFFF : 0x22FFFFFF);
    }

    private void brush(DrawContext ctx, int x, int y, double cell, int cx, int cy) {
        int x0 = x + (int) Math.round(cx * cell);
        int y0 = y + (int) Math.round(cy * cell);
        int x1 = x + (int) Math.round((cx + canvas.size) * cell);
        int y1 = y + (int) Math.round((cy + canvas.size) * cell);
        ctx.fill(x0, y0, x1, y0 + 1, 0xC0FFFFFF);
        ctx.fill(x0, y1 - 1, x1, y1, 0xC0FFFFFF);
        ctx.fill(x0, y0, x0 + 1, y1, 0xC0FFFFFF);
        ctx.fill(x1 - 1, y0, x1, y1, 0xC0FFFFFF);
    }

    private int cellX(double x) {
        return (int) Math.floor((x - originX()) / cell());
    }

    private int cellY(double y) {
        return (int) Math.floor((y - originY()) / cell());
    }

    private void draw(MenuScreen menu, int button, double x, double y) {
        if (!menu.holding()) { // первое нажатие
            panning = button != 0;
            grabX = x - panX;
            grabY = y - panY;
            drawing = false;
            if (!panning) {
                if (!canvas.layer().visible) {
                    menu.say("Этот слой скрыт");
                    return;
                }
                drawing = canvas.press(tool, cellX(x), cellY(y));
                if (tool == Canvas.Tool.PICK) tool = Canvas.Tool.BRUSH;
                else if (PAINTS.contains(tool)) use(canvas.color);
            }
            return;
        }
        if (panning) {
            panX = x - grabX;
            panY = y - grabY;
        } else if (drawing) {
            canvas.drag(tool, cellX(x), cellY(y));
        }
    }

    /** Слои остаются, а история отмен больше не нужна: она занимает много памяти. */
    void leave() {
        canvas.forgetHistory();
    }

    void release() {
        panning = false;
        drawing = false;
        canvas.release();
    }

    void scroll(double amount) {
        zoom = Math.max(1, Math.min(8, zoom + Math.signum(amount)));
        if (zoom == 1) panX = panY = 0;
    }

    // Недавние цвета: использованный встаёт первым
    private static void use(int color) {
        int at = recent.length - 1;
        for (int i = 0; i < recent.length; i++) if (recent[i] == color) at = i;
        System.arraycopy(recent, 0, recent, 1, at);
        recent[0] = color;
    }

    // ---------- Правая сторона: цвет, слои, пример ----------

    private void side(MenuScreen menu, DrawContext ctx) {
        int x = SIDE;
        int w = W - x - 8;
        int y = BOX_Y;
        Ui.round(ctx, x, y, w, 96, 6, Ui.PANEL);
        Ui.round(ctx, x + 6, y + 6, 22, 22, 4, canvas.color);
        Ui.round(ctx, x + 32, y + 14, 14, 14, 3, canvas.second);
        if (menu.over(x + 32, y + 14, 14, 14)) menu.tip("Конец градиента. Нажми, чтобы поменять местами");
        menu.hit(x + 6, y + 6, 40, 22, () -> {
            int c = canvas.color;
            canvas.color = canvas.second;
            canvas.second = c;
        });
        Ui.small(ctx, Color.hex(canvas.color), x + 52, y + 8, Ui.TEXT);
        float[] c = Color.toHsv(canvas.color);
        bar(menu, ctx, x + 6, y + 33, w - 12, 0, c);
        bar(menu, ctx, x + 6, y + 43, w - 12, 1, c);
        bar(menu, ctx, x + 6, y + 53, w - 12, 2, c);
        int cw = (w - 12) / recent.length;
        for (int i = 0; i < recent.length; i++) swatch(menu, ctx, recent[i], x + 6 + i * cw, y + 65, cw - 1, 11);

        // Палитра мода: пять опорных цветов, по нажатию на название следующая
        Palette p = Palette.ALL[palette];
        for (int i = 0; i < 5; i++) swatch(menu, ctx, 0xFF000000 | p.stops()[i], x + 6 + i * 15, y + 80, 14, 11);
        Ui.small(ctx, Ui.smallCut(p.name() + " ›", w - 90), x + 85, y + 83, Ui.MUTED);
        menu.hit(x + 83, y + 79, w - 88, 13, () -> palette = (palette + 1) % Palette.ALL.length);

        y += 102;
        layers(menu, ctx, x, y, w);
        // Как будет на вещи обычного размера
        int by = H - 8 - 42;
        Ui.round(ctx, x, by, w, 42, 6, Ui.PANEL);
        Ui.small(ctx, "В слоте", x + 7, by + 5, Ui.MUTED);
        for (int i = 0; i < 3; i++) {
            int size = i == 0 ? 16 : i == 1 ? 24 : 32;
            int px = x + (i == 0 ? 8 : i == 1 ? 34 : 68);
            ctx.fill(px - 1, by + 39 - size, px + size + 1, by + 41 - size + size - 1, i == 1 ? 0xFF8B8B8B : i == 0 ? 0xFF373737 : 0xFF6FA8DC);
            Ui.picture(ctx, "small", String.valueOf(canvas.version) + System.identityHashCode(canvas),
                    () -> new Engine.Image(canvas.flat(), canvas.w, canvas.h), px, by + 39 - size, size);
        }
    }

    private void bar(MenuScreen menu, DrawContext ctx, int x, int y, int w, int kind, float[] c) {
        menu.hsvBar(ctx, x, y, w, kind, c, v -> {
            float[] n = c.clone();
            n[kind] = v;
            // Совсем серый или чёрный цвет забыл бы оттенок
            canvas.color = Color.hsv(n[0], Math.max(0.004f, n[1]), Math.max(0.02f, n[2]));
        });
    }

    private void swatch(MenuScreen menu, DrawContext ctx, int color, int x, int y, int w, int h) {
        boolean on = color == canvas.color;
        Ui.round(ctx, x, y, w, h, 2, on ? Ui.TEXT : Ui.LINE);
        Ui.round(ctx, x + 1, y + 1, w - 2, h - 2, 1, color);
        menu.hit(x, y, w, h, () -> canvas.color = color);
    }

    private void layers(MenuScreen menu, DrawContext ctx, int x, int y, int w) {
        int rows = canvas.layers.size();
        Ui.small(ctx, "Слои", x + 2, y + 3, Ui.MUTED);
        int bx = x + w;
        bx = menu.button(ctx, "−", bx - 16, y - 3, 16, false, "Удалить слой", canvas::removeLayer);
        bx = menu.button(ctx, "+", bx - 18, y - 3, 16, false, "Новый слой", () -> canvas.addLayer(null));
        bx = menu.button(ctx, "↓", bx - 18, y - 3, 16, false, "Слой ниже", () -> canvas.moveLayer(-1));
        menu.button(ctx, "↑", bx - 18, y - 3, 16, false, "Слой выше", () -> canvas.moveLayer(1));
        y += 16;
        for (int i = rows - 1; i >= 0; i--) {
            int id = i;
            Canvas.Layer l = canvas.layers.get(i);
            boolean on = i == canvas.active;
            Ui.round(ctx, x, y, w, 10, 3, on ? Ui.CARD : Ui.PANEL);
            if (on) Ui.round(ctx, x, y + 2, 2, 6, 1, Ui.accent());
            Ui.small(ctx, i == 0 ? "Основа" : "Слой " + (i + 1), x + 6, y + 2, l.visible ? Ui.TEXT : Ui.MUTED);
            String part = l.opacity + "%";
            Ui.small(ctx, part, x + w - 46, y + 2, Ui.MUTED);
            Ui.small(ctx, l.visible ? "виден" : "скрыт", x + w - 24, y + 2, l.visible ? Ui.accent() : Ui.MUTED);
            menu.hit(x, y, w - 50, 10, () -> canvas.active = id);
            if (menu.over(x + w - 48, y, 22, 10)) menu.tip("Прозрачность слоя");
            menu.hit(x + w - 48, y, 22, 10, () -> {
                canvas.remember();
                Canvas.Layer now = canvas.layers.get(id);
                now.opacity = now.opacity <= 25 ? 100 : now.opacity - 25;
            });
            menu.hit(x + w - 26, y, 26, 10, () -> {
                canvas.remember();
                Canvas.Layer now = canvas.layers.get(id);
                now.visible = !now.visible;
            });
            y += 11;
        }
    }

    // ---------- Файлы и клавиши ----------

    private void save(MenuScreen menu) {
        Look look = new Look();
        look.pixels = canvas.flat();
        look.pixelW = canvas.w;
        look.pixelH = canvas.h;
        menu.closeStudio(thing, look);
    }

    private void export(MenuScreen menu) {
        BufferedImage image = new BufferedImage(canvas.w, canvas.h, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, canvas.w, canvas.h, canvas.flat(), 0, canvas.w);
        try {
            Files.createDirectories(Config.dir());
            String name = thing.key().replace('/', '_') + ".png";
            ImageIO.write(image, "png", Config.dir().resolve(name).toFile());
            menu.say("Сохранено: config/trepstudio/" + name);
        } catch (IOException e) {
            menu.say("Не получилось записать файл");
        }
    }

    /** PNG, JPG, BMP или первый кадр GIF ложится новым слоем. */
    boolean importImage(Path file) {
        if (canvas.layers.size() >= Canvas.MAX_LAYERS) return false;
        try {
            BufferedImage image = ImageIO.read(file.toFile());
            if (image == null) return false;
            int iw = image.getWidth();
            int ih = image.getHeight();
            if ((long) iw * ih > 40_000_000) return false;
            double k = Math.min(canvas.w / (double) iw, canvas.h / (double) ih);
            int w = Math.max(1, (int) Math.round(iw * k));
            int h = Math.max(1, (int) Math.round(ih * k));
            int[] small = Pixels.shrink(image.getRGB(0, 0, iw, ih, null, 0, iw), iw, ih, w, h, false);
            int[] layer = new int[canvas.w * canvas.h];
            int dx = (canvas.w - w) / 2;
            int dy = (canvas.h - h) / 2;
            for (int y = 0; y < h; y++) System.arraycopy(small, y * w, layer, (y + dy) * canvas.w + dx, w);
            canvas.addLayer(layer);
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    void key(MenuScreen menu, int key) {
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            if (canvas.selection != null) canvas.selection = null; // сначала снимаем выделение
            else menu.closeStudio(thing, null);
            return;
        }
        if (Screen.hasControlDown()) {
            if (key == GLFW.GLFW_KEY_Z) canvas.undo();
            else if (key == GLFW.GLFW_KEY_Y) canvas.redo();
            else if (key == GLFW.GLFW_KEY_S) save(menu);
            else if (key == GLFW.GLFW_KEY_A) canvas.selection = new int[]{0, 0, canvas.w - 1, canvas.h - 1};
            else if (key == GLFW.GLFW_KEY_C) {
                canvas.copy();
                menu.say("Скопировано");
            } else if (key == GLFW.GLFW_KEY_V) {
                if (canvas.paste()) tool = Canvas.Tool.MOVE;
                else menu.say("Нечего вставить или слоёв уже 6");
            }
            return;
        }
        if (menu.holding()) return;
        if (key == GLFW.GLFW_KEY_DELETE) canvas.clear();
        else if (key == GLFW.GLFW_KEY_S) canvas.mirror = !canvas.mirror;
        else if (key == GLFW.GLFW_KEY_X) {
            int c = canvas.color;
            canvas.color = canvas.second;
            canvas.second = c;
        } else if (key == GLFW.GLFW_KEY_LEFT_BRACKET) canvas.size = Math.max(1, canvas.size - 1);
        else if (key == GLFW.GLFW_KEY_RIGHT_BRACKET) canvas.size = Math.min(8, canvas.size + 1);
        else for (Canvas.Tool t : Canvas.Tool.values()) if (t.key == key) tool = t;
    }

    // ---------- Значки инструментов 8x8 ----------

    private static void icon(DrawContext ctx, String rows, int x, int y, int color) {
        for (int i = 0; i < rows.length(); i++) {
            if (rows.charAt(i) == '#') ctx.fill(x + i % 8, y + i / 8, x + i % 8 + 1, y + i / 8 + 1, color);
        }
    }

    private static final String[] ICONS = {
            "......##" + ".....###" + "....###." + "...###.." + "..###..." + ".###...." + ".##....." + "#.......",
            "...####." + "..#####." + ".######." + "#######." + "#..###.." + "#...#..." + ".####..." + "........",
            "...#...." + "..#.#..." + ".#...#.." + "#######." + ".#####.#" + "..###..#" + "...#...#" + "........",
            "#######." + "#######." + "#.#.#.#." + ".#.#.#.." + "#...#..." + "..#...#." + "........" + "........",
            "#..#..#." + "........" + ".#..#..#" + "...#...." + "#....#.." + "..#....#" + ".....#.." + ".#..#...",
            "...#...." + ".#...#.." + "...#...." + "#.###.#." + "...#...." + ".#...#.." + "...#...." + "........",
            "..###..." + ".##....." + "##......" + "##......" + "##....#." + ".##..##." + "..####.." + "........",
            "........" + ".##....." + "#..#..#." + "....##.." + ".##....." + "#..#..#." + "....##.." + "........",
            ".....##." + "....####" + "...#.###" + "..#.##.." + ".#.##..." + "#.##...." + "###....." + "........",
            ".......#" + "......#." + ".....#.." + "....#..." + "...#...." + "..#....." + ".#......" + "#.......",
            "########" + "#......#" + "#......#" + "#......#" + "#......#" + "#......#" + "#......#" + "########",
            "..####.." + ".#....#." + "#......#" + "#......#" + "#......#" + "#......#" + ".#....#." + "..####..",
            "...#...." + "..###..." + "...#...." + "#######." + "...#...." + "..###..." + "...#...." + "........",
            "##.##.##" + "#......#" + "........" + "#......#" + "#......#" + "........" + "#......#" + "##.##.##"};
}
