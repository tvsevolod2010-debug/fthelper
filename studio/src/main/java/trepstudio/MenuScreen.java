package trepstudio;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Util;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Окно мода. Рисуется в своих координатах W x H и подгоняется под экран.
 * Каждый кадр заново запоминает, где какие кнопки, поэтому отдельных виджетов нет.
 */
final class MenuScreen extends Screen {
    static final int W = 470;
    static final int H = 262;
    private static final int TOP = 28;
    private static final int LEFT = 84;
    private static final int RIGHT = W - 156; // начало правой панели

    private enum Tab { COLOR("Цвет"), PATTERN("Узор"), SHAPE("Вид"), MORE("Ещё");
        final String title;

        Tab(String title) {
            this.title = title;
        }
    }

    interface Press {
        void at(int button, double x, double y);
    }

    /** hold: пока кнопка мыши зажата, press вызывается снова при движении. */
    private record Hit(int x, int y, int w, int h, boolean hold, Press press) {}

    private static Catalog.Group group = Catalog.Group.WEAPONS;
    private static String selected = "netherite_sword";
    private static Tab tab = Tab.COLOR;
    private static Studio studio; // открытая Студия или null

    private final List<Hit> hits = new ArrayList<>();
    private int[] clip; // {x, y, правый край, нижний край} видимой части списка
    private Hit held;
    private float scale = 1;
    private float left;
    private float top;
    double mx;
    double my;
    private String tip;

    /** Прокрутка одного списка. */
    private static final class Scroll {
        final Ui.Smooth now = new Ui.Smooth();
        float goal;
        int max;
        int[] area = {0, 0, 0, 0};

        int shift() {
            return Math.round(now.value);
        }

        void toTop() {
            goal = 0;
            now.set(0);
        }
    }

    private final Scroll list = new Scroll();
    private final Scroll side = new Scroll(); // список видов справа
    private final Ui.Smooth opening = new Ui.Smooth();

    /** Поле, куда сейчас печатают: "search", "hex" или "build:Название". */
    private String field = "";
    private String typed = "";
    private String search = "";
    private String message = "";
    private long messageTime;
    private boolean modelsDirty; // форма вещи изменилась, а объёмная модель старая

    private final Deque<Map<String, Look>> undo = new ArrayDeque<>();
    private boolean bigModel; // манекен вместо списка вещей
    private final Mannequin mannequin = new Mannequin();

    MenuScreen() {
        super(Text.literal("TrepStudio"));
        Packs.scan(); // пак могли положить в папку, пока игра запущена
    }

    // ---------- Кадр ----------

    private boolean failed;

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        if (failed) return;
        try {
            draw(ctx, mouseX, mouseY);
        } catch (RuntimeException e) { // странный пак не должен закрывать игру вместе с меню
            failed = true;
            RenderSystem.disableScissor();
            Log.warn("Меню закрыто из-за ошибки: " + e + " " + where(e));
            // Иначе меню каждый раз открывалось бы на том же сломанном месте
            group = Catalog.Group.WEAPONS;
            selected = "netherite_sword";
            tab = Tab.COLOR;
            studio = null;
        }
    }

    private static String where(RuntimeException e) {
        return e.getStackTrace().length == 0 ? "" : e.getStackTrace()[0].toString();
    }

    /** Действие по нажатию. Ошибка в нём не должна закрывать игру. */
    private void safely(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException e) {
            Log.warn("Действие не удалось: " + e + " " + where(e));
            say("Не получилось. Нажми «?» и пришли отчёт");
        }
    }

    @Override
    public void tick() {
        if (failed) close(); // посреди кадра закрывать нельзя
    }

    private void draw(DrawContext ctx, int mouseX, int mouseY) {
        ctx.fill(0, 0, width, height, 0x90000000);
        scale = Math.min(1.6f, Math.min((width - 12) / (float) W, (height - 12) / (float) H));
        left = (width - W * scale) / 2;
        top = (height - H * scale) / 2 + (1 - opening.to(1, 14)) * 10;
        mx = (mouseX - left) / scale;
        my = (mouseY - top) / scale;
        hits.clear();
        skyBudget = 1;
        side.area = new int[4]; // если списка на экране нет, колесо его не крутит
        clip = null;
        tip = null;

        MatrixStack matrices = ctx.getMatrices();
        matrices.push();
        matrices.translate(left, top, 0f);
        matrices.scale(scale, scale, 1f);
        Ui.round(ctx, -2, -1, W + 4, H + 4, 10, 0x50000000);
        Ui.framed(ctx, 0, 0, W, H, 8, Ui.BACK, Ui.LINE);
        if (studio != null) {
            studio.render(this, ctx);
        } else {
            header(ctx);
            sidebar(ctx);
            // Поиск вещей работает из любого раздела, а в «Паках» он ищет паки
            boolean searching = !search.isBlank() && group != Catalog.Group.PACKS;
            switch (searching ? Catalog.Group.WEAPONS : group) {
                case SOUNDS -> sounds(ctx);
                case BUILDS -> builds(ctx);
                case PACKS -> packs(ctx);
                default -> {
                    if (bigModel && search.isBlank() && mannequin.fits(Catalog.get(selected))) model(ctx);
                    else grid(ctx);
                    details(ctx);
                }
            }
        }
        message(ctx);
        if (tip != null) tooltip(ctx, tip);
        matrices.pop();
    }

    private void header(DrawContext ctx) {
        Ui.round(ctx, 8, 8, 14, 14, 4, Ui.accent());
        ctx.fill(11, 11, 19, 13, Ui.on(Ui.accent()));
        ctx.fill(14, 13, 16, 19, Ui.on(Ui.accent()));
        Ui.text(ctx, "TrepStudio", 27, 11, Ui.TEXT);

        boolean typing = field.equals("search");
        int sx = LEFT + 6;
        Ui.framed(ctx, sx, 7, 132, 16, 5, Ui.PANEL, typing ? Ui.accent() : Ui.LINE);
        String text = typing || !search.isEmpty() ? search + (typing && blink() ? "_" : "") : group == Catalog.Group.PACKS ? "Поиск пака" : "Поиск вещи";
        Ui.text(ctx, tail(text, 118), sx + 6, 11, search.isEmpty() && !typing ? Ui.MUTED : Ui.TEXT);
        hit(sx, 7, 132, 16, () -> focus("search", search));

        int x = W - 8;
        x = button(ctx, "×", x - 18, 7, 18, false, "Закрыть", this::close);
        x = button(ctx, Config.enabled ? "Включено" : "Выключено", x - 62, 7, 58, Config.enabled,
                "Показать или спрятать весь новый вид", () -> {
                    Config.enabled = !Config.enabled;
                    Engine.applyAll();
                });
        x = button(ctx, "↶", x - 22, 7, 18, false, "Отменить (Ctrl+Z)", this::undo);
        x = button(ctx, "?", x - 22, 7, 18, false, "Скопировать отчёт об ошибках, чтобы прислать его", () -> {
            MinecraftClient.getInstance().keyboard.setClipboard(Log.report());
            say("Отчёт скопирован");
        });
        if (modelsDirty) {
            button(ctx, "Обновить форму", x - 92, 7, 88, true,
                    "Перезагрузит ресурсы: вещь в руке станет новой формы и чётче", this::rebuildModels);
        }
    }

    private void sidebar(DrawContext ctx) {
        int y = TOP + 4;
        for (Catalog.Group g : Catalog.Group.values()) {
            boolean on = g == group;
            boolean over = over(6, y, LEFT - 10, 21);
            if (on || over) Ui.round(ctx, 6, y, LEFT - 10, 21, 5, on ? Ui.CARD : Ui.PANEL);
            if (on) Ui.round(ctx, 6, y + 5, 2, 12, 1, Ui.accent());
            item(ctx, new ItemStack(Icons.of(g.icon)), 12, y + 5, 12);
            Ui.small(ctx, g.title, 28, y + 8, on ? Ui.TEXT : Ui.MUTED);
            hit(6, y, LEFT - 10, 21, () -> {
                group = g;
                search = "";
                field = "";
                list.toTop();
                List<Catalog.Thing> things = Catalog.of(g);
                if (!things.isEmpty()) select(things.get(0));
            });
            y += 22;
        }
        Ui.small(ctx, "Цвет меню", 10, H - 40, Ui.MUTED);
        int[] accents = {0xFFA23A, 0xFF6B6B, 0xE77BE0, 0x8B8CFF, 0x4FC3F7, 0x59D68A, 0xE8E0D5};
        for (int i = 0; i < accents.length; i++) {
            int x = 10 + i * 10;
            int color = accents[i];
            if (Config.accent == color) Ui.round(ctx, x - 1, H - 31, 10, 10, 5, Ui.TEXT);
            Ui.round(ctx, x, H - 30, 8, 8, 4, 0xFF000000 | color);
            hit(x - 1, H - 31, 10, 10, () -> Config.accent = color);
        }
    }

    // ---------- Вещи ----------

    private List<Catalog.Thing> shown() {
        if (search.isBlank()) return Catalog.of(group);
        String wanted = search.toLowerCase(Locale.ROOT).strip();
        return Catalog.all().stream().filter(t -> t.title().toLowerCase(Locale.ROOT).contains(wanted)).toList();
    }

    private void grid(DrawContext ctx) {
        int x0 = LEFT + 6;
        int y0 = TOP + 4;
        int w = RIGHT - x0 - 8;
        int h = H - y0 - 8;
        int columns = 4;
        int cw = (w - 6 - 4 * (columns - 1)) / columns;
        int ch = 48;
        List<Catalog.Thing> things = shown();
        if (things.isEmpty()) {
            Ui.center(ctx, "Ничего не нашлось", x0 + w / 2, y0 + h / 2 - 4, Ui.MUTED);
            return;
        }
        beginList(ctx, list, x0, y0, w, h, (things.size() + columns - 1) / columns * (ch + 4) - 4);
        for (int i = 0; i < things.size(); i++) {
            Catalog.Thing t = things.get(i);
            int x = x0 + i % columns * (cw + 4);
            int y = y0 + i / columns * (ch + 4) - list.shift();
            if (y > y0 + h || y + ch < y0) continue;
            Look look = Config.look(t.key());
            boolean on = t.key().equals(selected);
            boolean over = over(x, y, cw, ch);
            Ui.framed(ctx, x, y, cw, ch, 5, over ? Ui.HOVER : on ? Ui.CARD : Ui.PANEL,
                    on ? Ui.accent() : over ? Ui.LINE : Ui.PANEL);
            picture(ctx, "card/" + t.key(), t, look, x + (cw - 24) / 2, y + 5, 24, true);
            title(ctx, t.title(), x + cw / 2f, y + 32, cw - 4, on ? Ui.TEXT : Ui.MUTED);
            if (!look.isDefault()) Ui.round(ctx, x + cw - 9, y + 5, 4, 4, 2, Ui.accent());
            hit(x, y, cw, ch, () -> select(t));
        }
        endList(ctx, list);
    }

    // Название в одну или две строки
    private static void title(DrawContext ctx, String text, float middle, int y, int w, int color) {
        int space = text.lastIndexOf(' ');
        if (Ui.smallWidth(text) <= w || space < 0) {
            Ui.smallCenter(ctx, Ui.smallCut(text, w), middle, y + 4, color);
            return;
        }
        Ui.smallCenter(ctx, Ui.smallCut(text.substring(0, space), w), middle, y, color);
        Ui.smallCenter(ctx, Ui.smallCut(text.substring(space + 1), w), middle, y + 8, color);
    }

    // Крупный манекен смотрит за мышью. Стрелками рядом листаются вещи раздела
    private void model(DrawContext ctx) {
        int x = LEFT + 6;
        int y = TOP + 4;
        int w = RIGHT - x - 8;
        int h = H - y - 8;
        Ui.round(ctx, x, y, w, h, 6, Ui.PANEL);
        Catalog.Thing t = Catalog.get(selected);
        int[] a = toScreen(x + 4, y + 16);
        int[] b = toScreen(x + w - 4, y + h - 22);
        outside(ctx, () -> mannequin.render(ctx, t, a[0], a[1], b[0], b[1], this));
        Ui.center(ctx, t.title(), x + w / 2, y + h - 15, Ui.TEXT);
        button(ctx, "‹", x + 6, y + h - 20, 18, false, "Предыдущая вещь", () -> step(-1));
        button(ctx, "›", x + w - 24, y + h - 20, 18, false, "Следующая вещь", () -> step(1));
        button(ctx, "К списку", x + w - 56, y + 6, 50, false, null, () -> bigModel = false);
    }

    private void step(int by) {
        List<Catalog.Thing> things = shown().stream().filter(mannequin::fits).toList();
        if (things.isEmpty()) return;
        int at = things.indexOf(Catalog.get(selected));
        select(things.get(Math.floorMod(at + by, things.size())));
    }

    /** Картинка вещи. Движущийся узор в карточке обновляется реже, чем в игре. */
    private void picture(DrawContext ctx, String key, Catalog.Thing t, Look look, int x, int y, int size, boolean moves) {
        if (t.colorOnly() && look.art != null) {
            skyPicture(ctx, look.art, x, y, size);
            return;
        }
        if (t.colorOnly()) {
            int c = World.color(look);
            Ui.round(ctx, x, y, size, size, size / 5, c < 0 ? 0xFF5A5048 : 0xFF000000 | c);
            item(ctx, new ItemStack(t.item()), x + size / 4, y + size / 4, size / 2);
            return;
        }
        long frame = moves && (look.moving() || Engine.animated(t, look)) ? (long) (Engine.time() * 8) : 0;
        Ui.picture(ctx, key, System.identityHashCode(look) + ":" + frame + ":" + look.isDefault(),
                () -> Engine.preview(t, look, frame / 8f), x, y, size);
    }

    private void select(Catalog.Thing t) {
        selected = t.key();
        if (tab == Tab.SHAPE && !hasViews(t)) tab = Tab.COLOR;
        side.toTop();
        if (field.equals("hex")) field = "";
    }

    private void details(DrawContext ctx) {
        Catalog.Thing t = Catalog.get(selected);
        if (t == null) return;
        int x = RIGHT;
        int w = W - x - 8;
        int y = TOP + 4;
        Look look = Config.look(t.key());
        Ui.round(ctx, x, y, w, H - y - 8, 6, Ui.PANEL);

        // Крупная картинка и манекен
        Ui.checker(ctx, x + 6, y + 6, 56, 56, 7);
        picture(ctx, "big", t, look, x + 10, y + 10, 48, true);
        boolean worn = mannequin.fits(t);
        if (worn) {
            Ui.round(ctx, x + 66, y + 22, w - 72, 40, 4, Ui.BACK);
            int[] a = toScreen(x + 66, y + 22);
            int[] b = toScreen(x + w - 6, y + 62);
            outside(ctx, () -> mannequin.render(ctx, t, a[0], a[1], b[0], b[1], this));
            if (over(x + 66, y + 22, w - 72, 40)) tip = bigModel ? "Вернуть список вещей" : "Показать крупно";
            hit(x + 66, y + 22, w - 72, 40, () -> bigModel = !bigModel);
        }
        Ui.small(ctx, Ui.smallCut(t.title(), w - 72), x + 66, y + 7, Ui.TEXT);
        Ui.small(ctx, look.isDefault() ? "как в игре" : "свой вид", x + 66, y + 15,
                look.isDefault() ? Ui.MUTED : Ui.accent());

        // Вкладки
        y += 67;
        List<Tab> tabs = new ArrayList<>(List.of(Tab.values()));
        if (!hasViews(t)) tabs.remove(Tab.SHAPE);
        int tw = (w - 12) / tabs.size();
        for (int i = 0; i < tabs.size(); i++) {
            Tab v = tabs.get(i);
            int tx = x + 6 + i * tw;
            boolean on = v == tab;
            Ui.smallCenter(ctx, v.title, tx + tw / 2f, y + 3, on || over(tx, y, tw, 13) ? Ui.TEXT : Ui.MUTED);
            ctx.fill(tx + 1, y + 12, tx + tw - 1, y + 13, on ? Ui.accent() : Ui.LINE);
            hit(tx, y, tw, 13, () -> tab = v);
        }
        y += 17;
        switch (tab) {
            case COLOR -> colors(ctx, t, look, x + 6, y, w - 12);
            case PATTERN -> patterns(ctx, t, look, x + 6, y, w - 12);
            case SHAPE -> views(ctx, t, look, x + 6, y, w - 8);
            case MORE -> more(ctx, t, look, x + 6, y, w - 12);
        }

        int by = H - 30;
        int bw = (w - 20) / 3;
        button(ctx, "Сброс", x + 6, by, bw, false, "Вернуть вид игры", () -> change(t, new Look()));
        button(ctx, "Всем", x + 10 + bw, by, bw, false, "Такой же цвет и узор всему разделу «"
                + t.group().title + "»", () -> paintGroup(t));
        if (!t.colorOnly()) {
            button(ctx, "Студия", x + 14 + bw * 2, by, bw, true, "Нарисовать самому", () -> openStudio(t));
        }
    }

    private void colors(DrawContext ctx, Catalog.Thing t, Look look, int x, int y, int w) {
        int columns = 5;
        int cw = (w - 3 * (columns - 1)) / columns;
        for (int i = -1; i <= Palette.ALL.length; i++) {
            int cell = i + 1;
            int cx = x + cell % columns * (cw + 3);
            int cy = y + cell / columns * 16;
            int id = i == Palette.ALL.length ? Look.CUSTOM : i;
            boolean on = look.palette == id;
            boolean over = over(cx, cy, cw, 13);
            Ui.round(ctx, cx, cy, cw, 13, 3, on ? Ui.accent() : over ? Ui.MUTED : Ui.LINE);
            if (id == Look.NONE) {
                ctx.fill(cx + 1, cy + 1, cx + cw - 1, cy + 12, Ui.CARD);
                ctx.fill(cx + 6, cy + 6, cx + cw - 6, cy + 7, Ui.MUTED);
            } else {
                Palette p = id == Look.CUSTOM ? Palette.from(0xFF000000 | look.color) : Palette.ALL[i];
                Ui.strip(ctx, p, cx + 1, cy + 1, cw - 2, 11);
                if (id == Look.CUSTOM) Ui.smallCenter(ctx, "свой", cx + cw / 2f, cy + 4, 0xFFFFFFFF);
            }
            if (over) tip = id == Look.NONE ? "Цвета игры" : id == Look.CUSTOM ? "Свой цвет" : Palette.ALL[i].name();
            hit(cx, cy, cw, 13, () -> edit(t, l -> l.palette = id));
        }
        y += 66;
        if (look.palette != Look.CUSTOM) return;
        float[] c = Color.toHsv(look.color);
        hsvBar(ctx, x, y, w, 0, c, v -> live(t, l -> l.color = Color.hsv(v, Math.max(0.02f, c[1]), Math.max(0.05f, c[2])) & 0xFFFFFF));
        hsvBar(ctx, x, y + 10, w, 1, c, v -> live(t, l -> l.color = Color.hsv(c[0], Math.max(0.02f, v), Math.max(0.05f, c[2])) & 0xFFFFFF));
        hsvBar(ctx, x, y + 20, w, 2, c, v -> live(t, l -> l.color = Color.hsv(c[0], c[1], Math.max(0.05f, v)) & 0xFFFFFF));
        boolean typing = field.equals("hex");
        String text = typing ? typed + (blink() ? "_" : "") : Color.hex(look.color);
        Ui.small(ctx, text, x + w - 36, y - 1 + 31, typing ? Ui.TEXT : Ui.MUTED);
        hit(x + w - 40, y + 28, 40, 10, () -> focus("hex", ""));
    }

    interface Value {
        void set(float part);
    }

    /** Полоса выбора цвета. kind: 0 оттенок, 1 насыщенность, 2 яркость. */
    void hsvBar(DrawContext ctx, int x, int y, int w, int kind, float[] c, Value value) {
        int steps = 32;
        for (int i = 0; i < steps; i++) {
            float p = (i + 0.5f) / steps;
            int color = kind == 0 ? Color.hsv(p, 0.85f, 1) : kind == 1 ? Color.hsv(c[0], p, Math.max(0.3f, c[2]))
                    : Color.hsv(c[0], c[1], p);
            ctx.fill(x + w * i / steps, y, x + w * (i + 1) / steps, y + 6, color);
        }
        int at = x + Math.round((w - 3) * c[kind]);
        ctx.fill(at - 1, y - 1, at + 3, y + 7, 0xFF14110F);
        ctx.fill(at, y - 1, at + 2, y + 7, 0xFFFFFFFF);
        hold(x, y - 1, w, 8, (b, px, py) -> value.set(part(px, x, w)));
    }

    private void patterns(DrawContext ctx, Catalog.Thing t, Look look, int x, int y, int w) {
        List<Look.Pattern> list = t.colorOnly()
                ? List.of(Look.Pattern.PLAIN, Look.Pattern.FLOW, Look.Pattern.RAINBOW) : List.of(Look.Pattern.values());
        if (t.key().equals(Catalog.WATER)) {
            Ui.small(ctx, "Вода бывает только ровной:", x, y + 4, Ui.MUTED);
            Ui.small(ctx, "её цвет вшит в мир.", x, y + 13, Ui.MUTED);
            return;
        }
        int columns = 4;
        int cw = (w - 3 * (columns - 1)) / columns;
        for (int i = 0; i < list.size(); i++) {
            Look.Pattern p = list.get(i);
            int cx = x + i % columns * (cw + 3);
            int cy = y + i / columns * 34;
            Look sample = look.copy();
            sample.pattern = p;
            tile(ctx, "pattern/" + p, version(t, look), t, sample, cx, cy, cw, p.title, look.pattern == p,
                    () -> edit(t, l -> l.pattern = p));
        }
    }

    /** Один вариант вида: картинка из пака, вшитый рисунок или форма мода. */
    private record View(String title, String art, int shape, String id) {
        boolean on(Look look) {
            return look.pixels == null && look.shape == shape && java.util.Objects.equals(look.art, art);
        }

        void to(Look look) {
            look.art = art;
            look.shape = shape;
            look.pixels = null;
        }
    }

    // У неба нет картинки игры, но его можно взять из пака
    private static boolean hasViews(Catalog.Thing t) {
        return !t.colorOnly() || isSky(t);
    }

    private static boolean isSky(Catalog.Thing t) {
        return t.key().equals(Catalog.SKY) || t.key().equals(Catalog.NIGHT);
    }

    private int skyBudget; // большие картинки неба открываем по одной за кадр

    /** Значок неба или null, если его очередь ещё не пришла. */
    private void skyPicture(DrawContext ctx, String art, int x, int y, int size) {
        String version = "1";
        if (!skyShown.contains(art)) {
            if (skyBudget-- <= 0) return;
            skyShown.add(art);
        }
        Ui.picture(ctx, "sky/" + art, version, () -> SkyBox.thumb(art, 32), x, y, size);
    }

    private final Set<String> skyShown = new HashSet<>();

    private String viewsFor = "";
    private final List<View> views = new ArrayList<>();
    private final Map<Integer, String> headers = new TreeMap<>(); // заголовок перед видом с этим номером

    private void findViews(Catalog.Thing t) {
        if (viewsFor.equals(t.key())) return;
        viewsFor = t.key();
        views.clear();
        headers.clear();
        views.add(new View("Как в игре", null, 0, ""));
        if (t.colorOnly()) {
            section("Из паков", Packs.skies().stream()
                    .map(p -> new View(p.title(), p.source(), 0, "")).toList());
            return;
        }
        List<View> packs = new ArrayList<>();
        for (Packs.Pack p : Packs.all()) {
            boolean solid = Models.solid(p.source(), t);
            if (!solid && Packs.find(p.source(), t, t.main()) == null) continue;
            packs.add(new View(solid ? "3D " + p.title() : p.title(), p.source(), 0, p.source()));
        }
        List<View> arts = new ArrayList<>();
        for (Packs.Art a : Packs.arts(t)) arts.add(new View(a.title(), a.source(), 0, a.source()));
        List<View> shapes = new ArrayList<>();
        String[] names = Shapes.names(t.shapes());
        for (int i = 1; i < names.length; i++) shapes.add(new View(names[i], null, i, "s/" + t.shapes() + "/" + i));

        List<View> best = new ArrayList<>();
        for (List<View> part : List.of(packs, arts, shapes)) {
            part.stream().filter(v -> Config.FAVORITES.contains(v.id())).forEach(best::add);
            part.removeIf(v -> Config.FAVORITES.contains(v.id()));
        }
        section("Избранное", best);
        section("Из паков", packs);
        section("Рисунки", arts);
        section("Формы", shapes);
    }

    private void section(String title, List<View> part) {
        if (part.isEmpty()) return;
        headers.put(views.size(), title);
        views.addAll(part);
    }

    private void favorite(View view) {
        if (view.id().isEmpty()) return;
        if (!Config.FAVORITES.remove(view.id())) Config.FAVORITES.add(view.id());
        viewsFor = "";
        click();
    }

    private void views(DrawContext ctx, Catalog.Thing t, Look look, int x, int y, int w) {
        findViews(t);
        int columns = 4;
        int cw = (w - 4 - 3 * (columns - 1)) / columns;
        int h = H - 36 - y;
        // Сначала считаем места, потом рисуем: так известна высота списка
        int[][] places = new int[views.size()][];
        Map<Integer, String> titles = new TreeMap<>();
        int cy = 0;
        int column = 0;
        for (int i = 0; i < places.length; i++) {
            if (headers.containsKey(i)) {
                if (column > 0) cy += 34;
                titles.put(cy, headers.get(i));
                cy += 10;
                column = 0;
            } else if (column == columns) {
                cy += 34;
                column = 0;
            }
            places[i] = new int[]{column * (cw + 3), cy};
            column++;
        }
        beginList(ctx, side, x, y, w, h, cy + 31);
        titles.forEach((at, title) -> Ui.small(ctx, title, x, y + at + 1 - side.shift(), Ui.MUTED));
        for (int i = 0; i < places.length; i++) {
            View view = views.get(i);
            int ty = y + places[i][1] - side.shift();
            if (ty > y + h || ty + 31 < y) continue;
            Look sample = look.copy();
            view.to(sample);
            int tx = x + places[i][0];
            String id = view.id().isEmpty() ? "game" : view.id();
            tile(ctx, "view/" + id, version(t, look), t, sample, tx, ty, cw, view.title(), view.on(look),
                    () -> edit(t, view::to));
            if (Config.FAVORITES.contains(view.id())) Ui.round(ctx, tx + cw - 6, ty + 3, 3, 3, 1, Ui.accent());
            add(tx, ty, cw, 31, false, (button, px, py) -> {
                if (button == 1) {
                    favorite(view);
                } else if (button == 0) {
                    click();
                    edit(t, view::to);
                }
            });
        }
        boolean noSky = t.colorOnly() && views.size() == 1;
        Ui.small(ctx, t.colorOnly() ? noSky ? "В твоих паках" : "Палитра слегка" : "Правый клик:",
                x + cw + 9, y + 8 - side.shift(), Ui.MUTED);
        Ui.small(ctx, t.colorOnly() ? noSky ? "нет своего неба" : "красит картинку" : "в избранное",
                x + cw + 9, y + 17 - side.shift(), Ui.MUTED);
        endList(ctx, side);
    }

    // Плитка с образцом и подписью
    private void tile(DrawContext ctx, String key, String version, Catalog.Thing t, Look sample,
                      int x, int y, int w, String title, boolean on, Runnable press) {
        boolean over = over(x, y, w, 31);
        Ui.framed(ctx, x, y, w, 31, 4, over ? Ui.HOVER : Ui.CARD, on ? Ui.accent() : Ui.CARD);
        if (t.colorOnly() && sample.art != null) {
            skyPicture(ctx, sample.art, x + (w - 18) / 2, y + 2, 18);
        } else if (t.colorOnly()) {
            int c = World.color(sample);
            Ui.round(ctx, x + (w - 14) / 2, y + 4, 14, 14, 4, c < 0 ? 0xFF5A5048 : 0xFF000000 | c);
        } else {
            long frame = sample.moving() || Engine.animated(t, sample) ? (long) (Engine.time() * 7) : 0;
            Ui.picture(ctx, key, version + frame, () -> Engine.preview(t, sample, frame / 7f),
                    x + (w - 18) / 2, y + 2, 18);
        }
        Ui.smallCenter(ctx, Ui.smallCut(title, w - 2), x + w / 2f, y + 22, on ? Ui.TEXT : Ui.MUTED);
        if (over && Ui.smallWidth(title) > w - 2) tip = title;
        hit(x, y, w, 31, press);
    }

    private static String version(Catalog.Thing t, Look look) {
        return t.key() + System.identityHashCode(look) + ":";
    }

    private void more(DrawContext ctx, Catalog.Thing t, Look look, int x, int y, int w) {
        // Небо, вода и контур не имеют своей картинки: без выбранного цвета подкручивать нечего
        if (t.colorOnly() && look.colors() == null && look.pattern != Look.Pattern.RAINBOW) {
            if (look.art != null) {
                slider(ctx, "Яркость", Math.min(100, look.light), 40, 100, "%", x, y, w, v -> live(t, l -> l.light = v));
            } else {
                Ui.small(ctx, "Сначала выбери цвет", x, y + 4, Ui.MUTED);
                Ui.small(ctx, "во вкладке «Цвет».", x, y + 13, Ui.MUTED);
            }
            return;
        }
        if (look.colors() != null || look.pattern != Look.Pattern.PLAIN) {
            if (!t.colorOnly()) {
                y = slider(ctx, "Сила цвета", look.strength, 0, 100, "%", x, y, w, v -> live(t, l -> l.strength = v));
            }
        }
        y = slider(ctx, "Оттенок", look.hue, -180, 180, "°", x, y, w, v -> live(t, l -> l.hue = v));
        y = slider(ctx, "Насыщенность", look.saturation, 0, 200, "%", x, y, w, v -> live(t, l -> l.saturation = v));
        y = slider(ctx, "Яркость", look.light, 40, 180, "%", x, y, w, v -> live(t, l -> l.light = v));
        if (look.pattern.moving) {
            y = slider(ctx, "Скорость", look.speed, 0, 10, "", x, y, w, v -> live(t, l -> l.speed = v));
        }
        String trim = switch (t.trim()) {
            case SWORD -> "Короче клинок";
            case LOW -> "Опустить огонь";
            case SMALL -> "Сделать меньше";
            case NONE -> null;
        };
        if (trim != null) y = slider(ctx, trim, look.trim, 0, 100, "%", x, y, w, v -> live(t, l -> l.trim = v));
        if (t.group() == Catalog.Group.WEAPONS) {
            boolean on = look.keepHandle;
            Ui.framed(ctx, x, y + 1, 9, 9, 3, on ? Ui.accent() : Ui.CARD, on ? Ui.accent() : Ui.LINE);
            if (on) ctx.fill(x + 3, y + 4, x + 6, y + 7, Ui.on(Ui.accent()));
            Ui.small(ctx, "Рукоять как в игре", x + 13, y + 3, Ui.TEXT);
            hit(x, y, w, 11, () -> edit(t, l -> l.keepHandle = !on));
        }
    }

    interface Number {
        void set(int value);
    }

    int slider(DrawContext ctx, String title, int now, int min, int max, String unit, int x, int y, int w, Number set) {
        String text = now + unit;
        Ui.small(ctx, title, x, y, Ui.MUTED);
        Ui.small(ctx, text, x + w - Ui.smallWidth(text), y, Ui.TEXT);
        float part = (now - min) / (float) (max - min);
        Ui.round(ctx, x, y + 10, w, 3, 1, Ui.LINE);
        Ui.round(ctx, x, y + 10, Math.max(2, Math.round(w * part)), 3, 1, Ui.accent());
        Ui.round(ctx, x + Math.round((w - 6) * part), y + 8, 6, 7, 3, Ui.TEXT);
        hold(x, y + 6, w, 10, (b, px, py) -> set.set(Math.round(min + part(px, x + 3, w - 6) * (max - min))));
        return y + 18;
    }

    // ---------- Изменения ----------

    interface Edit {
        void to(Look look);
    }

    /** Правка с возможностью отмены. */
    private void edit(Catalog.Thing t, Edit edit) {
        remember();
        live(t, edit);
    }

    /** Правка ползунком: отмена запоминается один раз при нажатии. */
    private void live(Catalog.Thing t, Edit edit) {
        Look old = Config.look(t.key());
        Look look = old.copy();
        edit.to(look);
        // Узор без палитры на небе и контуре ничего не даст, поэтому сразу берём первую
        if (t.colorOnly() && look.pattern == Look.Pattern.FLOW && look.palette == Look.NONE) look.palette = 0;
        put(t, old, look);
    }

    private void change(Catalog.Thing t, Look look) {
        remember();
        put(t, Config.look(t.key()), look);
    }

    private void put(Catalog.Thing t, Look old, Look look) {
        Config.setLook(t.key(), look);
        Engine.apply(t);
        if (reshaped(t, old, look)) modelsDirty = true;
    }

    // Нужно ли после такой правки пересобрать модели: сменился контур, а не только цвет
    private static boolean reshaped(Catalog.Thing t, Look old, Look look) {
        boolean bakes = t.group() == Catalog.Group.WEAPONS || t.group() == Catalog.Group.STUFF;
        boolean art = !java.util.Objects.equals(old.art, look.art);
        boolean contour = old.shape != look.shape || old.pixels != look.pixels || old.trim != look.trim || art;
        return bakes && contour || art && t.group() == Catalog.Group.INTERFACE;
    }

    private void paintGroup(Catalog.Thing from) {
        remember();
        Look sample = Config.look(from.key());
        for (Catalog.Thing t : Catalog.of(from.group())) {
            if (t == from || t.colorOnly() != from.colorOnly()) continue;
            Look old = Config.look(t.key());
            Look look = old.copy();
            look.paintLike(sample);
            put(t, old, look);
        }
        say("Раздел «" + from.group().title + "» перекрашен");
    }

    private void remember() {
        undo.push(new TreeMap<>(Config.LOOKS));
        while (undo.size() > 80) undo.removeLast();
    }

    private void undo() {
        if (undo.isEmpty()) return;
        Map<String, Look> now = new TreeMap<>(Config.LOOKS);
        Config.LOOKS.clear();
        Config.LOOKS.putAll(undo.pop());
        for (Catalog.Thing t : Catalog.all()) {
            if (reshaped(t, now.getOrDefault(t.key(), new Look()), Config.look(t.key()))) modelsDirty = true;
        }
        Engine.applyAll();
    }

    private void rebuildModels() {
        modelsDirty = false;
        Config.save();
        if (PackWriter.write() < 0) {
            say("Не получилось записать файлы");
            return;
        }
        PackWriter.enable();
    }

    // ---------- Звуки ----------

    private static int slot;

    private String othersFor = "";
    private List<Sounds.Other> others = List.of(); // звуки из паков и свои файлы

    private void sounds(DrawContext ctx) {
        int x0 = LEFT + 6;
        int y = TOP + 4;
        int w = W - x0 - 8;
        int cw = (w - 12) / Sounds.SLOTS.length;
        for (int i = 0; i < Sounds.SLOTS.length; i++) {
            int id = i;
            Sounds.Slot s = Sounds.SLOTS[i];
            String now = Config.SOUNDS.get(s.key());
            int x = x0 + i * (cw + 4);
            boolean on = i == slot;
            Ui.framed(ctx, x, y, cw, 30, 5, on ? Ui.CARD : over(x, y, cw, 30) ? Ui.HOVER : Ui.PANEL,
                    on ? Ui.accent() : Ui.PANEL);
            Ui.small(ctx, Ui.smallCut(s.title(), cw - 12), x + 7, y + 7, Ui.TEXT);
            Ui.small(ctx, Ui.smallCut(soundTitle(now), cw - 12), x + 7, y + 18, now == null ? Ui.MUTED : Ui.accent());
            hit(x, y, cw, 30, () -> {
                slot = id;
                list.toTop();
            });
        }
        y += 36;
        Sounds.Slot s = Sounds.SLOTS[slot];
        if (!othersFor.equals(s.key())) {
            othersFor = s.key();
            others = Sounds.others(s);
        }
        Ui.small(ctx, "Нажми, чтобы послушать и выбрать. Свой звук .ogg можно перетащить сюда", x0, y, Ui.MUTED);
        y += 11;

        int columns = 4;
        int bw = (w - 6 - 4 * (columns - 1)) / columns;
        int rows = (Sounds.CHOICES.length + columns) / columns;
        int otherRows = (others.size() + columns - 1) / columns;
        int first = others.isEmpty() ? 0 : 12 + otherRows * 24; // свои звуки и паки выше остальных
        int h = H - y - 8;
        String now = Config.SOUNDS.get(s.key());
        beginList(ctx, list, x0, y, w, h, first + rows * 24 - 4);
        int top = y - list.shift();
        if (!others.isEmpty()) {
            Ui.small(ctx, "Мои файлы и паки: заиграют после «Обновить форму»", x0, top + 1, Ui.MUTED);
            for (int i = 0; i < others.size(); i++) {
                Sounds.Other o = others.get(i);
                soundTile(ctx, o.title(), x0 + i % columns * (bw + 4), top + 12 + i / columns * 24, bw, o.source().equals(now), () -> {
                    Config.SOUNDS.put(s.key(), o.source());
                    modelsDirty = true;
                    click();
                });
            }
        }
        for (int i = -1; i < Sounds.CHOICES.length; i++) {
            Sounds.Choice c = i < 0 ? null : Sounds.CHOICES[i];
            int cell = i + 1;
            boolean on = c == null ? now == null : c.code().equals(now);
            soundTile(ctx, c == null ? "Как в игре" : c.title(), x0 + cell % columns * (bw + 4),
                    top + first + cell / columns * 24, bw, on, () -> {
                        // Прежний звук из пака лежит в ресурспаке мода, его надо убрать
                        if (now != null && Sounds.find(now) == null) modelsDirty = true;
                        if (c == null) {
                            Config.SOUNDS.remove(s.key());
                        } else {
                            Config.SOUNDS.put(s.key(), c.code());
                            Sounds.preview(c);
                        }
                    });
        }
        endList(ctx, list);
    }

    private static String soundTitle(String code) {
        if (code == null) return "как в игре";
        Sounds.Choice choice = Sounds.find(code);
        return choice != null ? choice.title() : Packs.clean(code.substring(2).replaceAll("(?i)\\.ogg$", ""));
    }

    private void soundTile(DrawContext ctx, String title, int x, int y, int w, boolean on, Runnable press) {
        boolean over = over(x, y, w, 20);
        Ui.framed(ctx, x, y, w, 20, 5, over ? Ui.HOVER : Ui.PANEL, on ? Ui.accent() : Ui.PANEL);
        Ui.center(ctx, Ui.cut(title, w - 8), x + w / 2, y + 6, on ? Ui.TEXT : Ui.MUTED);
        silent(x, y, w, 20, press);
    }

    // ---------- Паки ----------

    private static final String[] SHOWN = {"netherite_sword", "diamond_sword", "netherite_axe", "ender_pearl",
            "golden_apple", "totem_of_undying"};

    private void packs(DrawContext ctx) {
        int x0 = LEFT + 6;
        int y = TOP + 4;
        int w = W - x0 - 8;
        Ui.small(ctx, "Перетащи сюда zip любого пака, например Iku.", x0, y + 1, Ui.TEXT);
        Ui.small(ctx, "Подойдут и старые, от 1.8. Включать их в игре не нужно.", x0, y + 10, Ui.MUTED);
        button(ctx, "Открыть папку", W - 8 - 76, y, 76, true, "Папка resourcepacks",
                () -> Util.getOperatingSystem().open(Packs.folder()));
        button(ctx, "Обновить", W - 8 - 76 - 58, y, 54, false, "Заново найти паки в папке", this::rescan);
        y += 24;
        int h = H - y - 8;
        String wanted = search.toLowerCase(Locale.ROOT).strip();
        List<Packs.Pack> all = Packs.all().stream()
                .filter(p -> p.title().toLowerCase(Locale.ROOT).contains(wanted)).toList();
        beginList(ctx, list, x0, y, w, h, all.size() * 38 - 4);
        for (int i = 0; i < all.size(); i++) {
            Packs.Pack p = all.get(i);
            int cy = y + i * 38 - list.shift();
            if (cy > y + h || cy + 34 < y) continue;
            Ui.round(ctx, x0, cy, w - 6, 34, 5, Ui.PANEL);
            Ui.text(ctx, Ui.cut(p.title(), 118), x0 + 8, cy + 7, Ui.TEXT);
            Ui.small(ctx, Ui.smallCut(p.author(), 118), x0 + 8, cy + 20, Ui.MUTED);
            int px = x0 + 130;
            for (String key : SHOWN) {
                Catalog.Thing t = Catalog.get(key);
                Look look = new Look();
                look.art = p.source();
                Ui.picture(ctx, "pack/" + p.source() + key, "1", () -> Packs.find(p.source(), t, t.main()) == null
                        ? null : Engine.preview(t, look, 0), px, cy + 9, 16);
                px += 18;
            }
            int bx = x0 + w - 10;
            if (!Packs.usable(p)) {
                Ui.small(ctx, "Здесь нет нужных картинок", x0 + 134, cy + 14, Ui.MUTED);
                continue;
            }
            bx = button(ctx, "Всё", bx - 30, cy + 9, 30, true, "Надеть всё, что есть в паке", () -> wearPack(p, null));
            bx = button(ctx, "Броня", bx - 40, cy + 9, 36, false, null, () -> wearPack(p, Catalog.Group.ARMOR));
            button(ctx, "Оружие", bx - 44, cy + 9, 40, false, null, () -> wearPack(p, Catalog.Group.WEAPONS));
        }
        endList(ctx, list);
    }

    private void rescan() {
        Packs.scan();
        viewsFor = "";
        othersFor = "";
        skyShown.clear();
        Ui.freePictures();
    }

    /** group == null: все разделы. Вещи, которых в паке нет, не меняются. */
    private void wearPack(Packs.Pack pack, Catalog.Group only) {
        remember();
        int count = 0;
        for (Catalog.Thing t : Catalog.all()) {
            if (t.colorOnly() || only != null && t.group() != only) continue;
            if (!Packs.has(pack.source(), t)) continue;
            Look look = new Look();
            look.art = pack.source();
            look.trim = Config.look(t.key()).trim; // короткий меч и низкий огонь остаются
            Config.setLook(t.key(), look);
            count++;
        }
        if (only == null) {
            List<Packs.Pack> skies = Packs.skies().stream()
                    .filter(p -> p.source().startsWith(pack.source() + "|")).toList();
            for (boolean night : new boolean[]{false, true}) {
                Packs.Pack sky = skies.stream().filter(p -> Packs.isNight(p.source()) == night).findFirst().orElse(null);
                if (sky == null) continue;
                Look look = new Look();
                look.art = sky.source();
                Config.setLook(night ? Catalog.NIGHT : Catalog.SKY, look);
                count++;
            }
        }
        if (count == 0) {
            say("В этом паке таких вещей нет");
            return;
        }
        modelsDirty = true;
        Engine.applyAll();
        say("Надето вещей: " + count + ". Теперь нажми «Обновить форму»");
    }

    private void addPack(Path file) {
        try {
            Path to = Packs.folder().resolve(file.getFileName().toString());
            if (Files.exists(to)) {
                say("Такой пак уже есть в папке");
                return;
            }
            Files.createDirectories(Packs.folder());
            Files.copy(file, to);
            rescan();
            say("Пак добавлен");
        } catch (IOException e) {
            say("Не получилось скопировать пак");
        }
    }

    // ---------- Сборки ----------

    private void builds(DrawContext ctx) {
        int x0 = LEFT + 6;
        int y = TOP + 4;
        int w = W - x0 - 8;
        Ui.small(ctx, "Готовые наборы", x0, y, Ui.MUTED);
        button(ctx, "Для боя", W - 8 - 60 - 54, y - 6, 50, true,
                "Короче мечи, ниже огонь, меньше тотем. Рисунки не меняются. Ещё раз: вернуть", this::fightMode);
        button(ctx, "Случайный", W - 8 - 60, y - 6, 60, false, "Придумать новый набор. Нажимай, пока не понравится", () -> {
            remember();
            Presets.random().wear();
            modelsDirty = true;
            Engine.applyAll();
        });
        y += 12;
        int cw = (w - 4 * (Presets.ALL.length - 1)) / Presets.ALL.length;
        for (int i = 0; i < Presets.ALL.length; i++) {
            Presets.Preset p = Presets.ALL[i];
            int x = x0 + i * (cw + 4);
            boolean over = over(x, y, cw, 44);
            Ui.framed(ctx, x, y, cw, 44, 5, over ? Ui.HOVER : Ui.PANEL, over ? Ui.LINE : Ui.PANEL);
            Catalog.Thing sword = Catalog.get("netherite_sword");
            Ui.picture(ctx, "preset/" + i, "1", () -> Engine.preview(sword, p.look(sword), 0.7f), x + (cw - 26) / 2, y + 4, 26);
            Ui.smallCenter(ctx, p.title(), x + cw / 2f, y + 34, Ui.TEXT);
            hit(x, y, cw, 44, () -> {
                remember();
                p.wear();
                modelsDirty = true;
                Engine.applyAll();
                say("Набор «" + p.title() + "» надет");
            });
        }
        y += 50;
        Ui.small(ctx, "Мои сборки", x0, y + 5, Ui.MUTED);
        button(ctx, "Сохранить вид", W - 8 - 84, y, 84, true, "Запомнить всё, что сейчас надето", () -> {
            String name = Builds.freeName(Config.BUILDS);
            Config.BUILDS.put(name, Builds.write(Config.LOOKS, Config.SOUNDS));
            say(name + " сохранена");
        });
        button(ctx, "Вставить код", W - 8 - 84 - 80, y, 76, false, "Взять сборку друга из буфера обмена", this::pasteBuild);
        button(ctx, "Ресурспак", W - 8 - 84 - 80 - 68, y, 64, false,
                "Записать вид папкой TrepStudio в resourcepacks. Её можно отдать другу без мода", () -> {
                    int n = PackWriter.write();
                    say(n < 0 ? "Не получилось записать файлы" : "Записано картинок: " + n);
                });
        y += 22;
        int h = H - y - 8;
        List<String> names = new ArrayList<>(Config.BUILDS.keySet());
        if (names.isEmpty()) {
            Ui.center(ctx, "Пока пусто. Собери вид и нажми «Сохранить вид»", x0 + w / 2, y + h / 2 - 4, Ui.MUTED);
            return;
        }
        beginList(ctx, list, x0, y, w, h, names.size() * 24 - 4);
        for (int i = 0; i < names.size(); i++) {
            String name = names.get(i);
            String code = Config.BUILDS.get(name);
            int cy = y + i * 24 - list.shift();
            if (cy > y + h || cy + 20 < y) continue;
            boolean typing = field.equals("build:" + name);
            Ui.framed(ctx, x0, cy, w - 6, 20, 5, Ui.PANEL, typing ? Ui.accent() : Ui.PANEL);
            Ui.text(ctx, typing ? tail(typed + (blink() ? "_" : ""), 170) : Ui.cut(name, 170), x0 + 8, cy + 6, Ui.TEXT);
            hit(x0, cy, 184, 20, () -> focus("build:" + name, name));
            if (!typing && over(x0, cy, 184, 20)) tip = "Нажми, чтобы переименовать";
            int bx = x0 + w - 6 - 4;
            bx = button(ctx, "×", bx - 16, cy + 2, 16, false, "Удалить сборку", () -> Config.BUILDS.remove(name));
            bx = button(ctx, "Код", bx - 38, cy + 2, 34, false, "Скопировать код для друга", () -> {
                MinecraftClient.getInstance().keyboard.setClipboard(code);
                say("Код скопирован");
            });
            button(ctx, "Надеть", bx - 54, cy + 2, 50, false, null, () -> wear(code, name + " надета"));
        }
        endList(ctx, list);
    }

    /** Всё, что закрывает обзор, становится меньше. Повторное нажатие возвращает обычный размер. */
    private void fightMode() {
        remember();
        List<Catalog.Thing> things = Catalog.all().stream().filter(t -> t.trim() == Pixels.Trim.SWORD
                || t.trim() == Pixels.Trim.LOW || t.key().equals("totem_of_undying")).toList();
        boolean on = things.stream().anyMatch(t -> Config.look(t.key()).trim == 0);
        for (Catalog.Thing t : things) {
            Look look = Config.look(t.key()).copy();
            look.trim = !on ? 0 : switch (t.trim()) {
                case SWORD -> 60;
                case LOW -> 65;
                default -> 50;
            };
            Config.setLook(t.key(), look);
        }
        modelsDirty = true;
        Engine.applyAll();
        say(on ? "Готово. Теперь нажми «Обновить форму»" : "Обычный размер. Нажми «Обновить форму»");
    }

    private void pasteBuild() {
        String code = MinecraftClient.getInstance().keyboard.getClipboard();
        if (!wear(code, "Сборка надета и сохранена")) return;
        Config.BUILDS.put(Builds.freeName(Config.BUILDS), code.strip());
    }

    private boolean wear(String code, String done) {
        Map<String, Look> before = new TreeMap<>(Config.LOOKS);
        if (!Builds.read(code, Config.LOOKS, Config.SOUNDS)) {
            say("В буфере нет кода сборки");
            return false;
        }
        Config.LOOKS.keySet().removeIf(key -> Catalog.get(key) == null);
        undo.push(before);
        modelsDirty = true;
        Engine.applyAll();
        say(done);
        return true;
    }

    // ---------- Студия ----------

    private void openStudio(Catalog.Thing t) {
        Studio opened = Studio.open(t);
        if (opened == null) say("Картинка этой вещи не нашлась");
        else studio = opened;
    }

    /** Студия закончила: pixels == null, если рисунок не сохраняют. */
    void closeStudio(Catalog.Thing t, Look look) {
        if (studio != null) studio.leave();
        studio = null;
        if (look != null) {
            change(t, look);
            say("Рисунок сохранён");
        }
    }

    // ---------- Кирпичики ----------

    boolean over(int x, int y, int w, int h) {
        return mx >= x && my >= y && mx < x + w && my < y + h
                && (clip == null || mx >= clip[0] && my >= clip[1] && mx < clip[2] && my < clip[3]);
    }

    void tip(String text) {
        tip = text;
    }

    private void add(int x, int y, int w, int h, boolean hold, Press press) {
        int right = x + w;
        int bottom = y + h;
        if (clip != null) {
            x = Math.max(x, clip[0]);
            y = Math.max(y, clip[1]);
            right = Math.min(right, clip[2]);
            bottom = Math.min(bottom, clip[3]);
        }
        if (right > x && bottom > y) hits.add(new Hit(x, y, right - x, bottom - y, hold, press));
    }

    /** Кнопка со щелчком. */
    void hit(int x, int y, int w, int h, Runnable press) {
        silent(x, y, w, h, () -> {
            click();
            press.run();
        });
    }

    private static void click() {
        MinecraftClient.getInstance().getSoundManager()
                .play(PositionedSoundInstance.master(SoundEvents.UI_BUTTON_CLICK, 1.1f));
    }

    private void silent(int x, int y, int w, int h, Runnable press) {
        add(x, y, w, h, false, (button, px, py) -> {
            if (button == 0) press.run();
        });
    }

    /** Ползунок: первое нажатие запоминает отмену, дальше только движение. */
    private void hold(int x, int y, int w, int h, Press press) {
        add(x, y, w, h, true, (button, px, py) -> {
            if (held == null && studio == null) remember();
            press.at(button, px, py);
        });
    }

    /** Холст: сам решает, что делать с нажатием и движением. */
    void area(int x, int y, int w, int h, Press press) {
        add(x, y, w, h, true, press);
    }

    boolean holding() {
        return held != null;
    }

    /** Возвращает левый край, чтобы ставить кнопки справа налево. */
    int button(DrawContext ctx, String title, int x, int y, int w, boolean bright, String hint, Runnable press) {
        boolean over = over(x, y, w, 16);
        int fill = bright ? over ? Color.mix(Ui.accent(), 0xFFFFFFFF, 0.2f) : Ui.accent() : over ? Ui.HOVER : Ui.CARD;
        Ui.round(ctx, x, y, w, 16, 5, fill);
        Ui.smallCenter(ctx, title, x + w / 2f, y + 5, bright ? Ui.on(Ui.accent()) : Ui.TEXT);
        if (over && hint != null) tip = hint;
        hit(x, y, w, 16, press);
        return x;
    }

    void item(DrawContext ctx, ItemStack stack, int x, int y, int size) {
        MatrixStack matrices = ctx.getMatrices();
        matrices.push();
        matrices.translate((float) x, (float) y, 0f);
        matrices.scale(size / 16f, size / 16f, 1f);
        ctx.drawItem(stack, 0, 0);
        matrices.pop();
    }

    private static float part(double at, int x, int w) {
        return (float) Math.max(0, Math.min(1, (at - x) / w));
    }

    /** Куда смотреть модели: от -1 (мышь слева) до 1 (справа). */
    double lookAt(int x1, int x2) {
        double mouse = left + mx * scale;
        return Math.max(-1, Math.min(1, (mouse - (x1 + x2) / 2.0) / (W * scale) * 2));
    }

    private int[] toScreen(int x, int y) {
        return new int[]{Math.round(left + x * scale), Math.round(top + y * scale)};
    }

    // Обрезка и модель игрока считают в координатах экрана, а не окна
    private void outside(DrawContext ctx, Runnable draw) {
        MatrixStack matrices = ctx.getMatrices();
        matrices.push();
        matrices.scale(1 / scale, 1 / scale, 1f);
        matrices.translate(-left, -top, 0f);
        draw.run();
        matrices.pop();
    }

    private void beginList(DrawContext ctx, Scroll scroll, int x, int y, int w, int h, int content) {
        scroll.max = Math.max(0, content - h);
        scroll.goal = Math.max(0, Math.min(scroll.max, scroll.goal));
        scroll.now.to(scroll.goal, 18);
        scroll.area = new int[]{x, y, x + w, y + h};
        scissor(ctx, x, y, w, h);
        clip = scroll.area;
    }

    /** Дальше рисуется только внутри прямоугольника, пока не вызвать disableScissor. */
    void scissor(DrawContext ctx, int x, int y, int w, int h) {
        int[] a = toScreen(x, y);
        int[] b = toScreen(x + w, y + h);
        outside(ctx, () -> ctx.enableScissor(a[0], a[1], b[0], b[1]));
    }

    private void endList(DrawContext ctx, Scroll scroll) {
        ctx.disableScissor();
        clip = null;
        if (scroll.max == 0) return;
        int y = scroll.area[1];
        int h = scroll.area[3] - y;
        int size = Math.max(16, h * h / (h + scroll.max));
        Ui.round(ctx, scroll.area[2] - 3, y, 2, h, 1, Ui.CARD);
        Ui.round(ctx, scroll.area[2] - 3, y + Math.round((h - size) * scroll.now.value / scroll.max), 2, size, 1, Ui.MUTED);
    }

    private void tooltip(DrawContext ctx, String text) {
        int w = Ui.smallWidth(text) + 10;
        int x = (int) Math.max(4, Math.min(W - w - 4, mx - w / 2f));
        int y = my > 24 ? (int) my - 17 : (int) my + 14;
        MatrixStack matrices = ctx.getMatrices();
        matrices.push();
        matrices.translate(0f, 0f, 400f); // выше предметов
        Ui.framed(ctx, x, y, w, 13, 4, Ui.BACK, Ui.LINE);
        Ui.small(ctx, text, x + 5, y + 4, Ui.TEXT);
        matrices.pop();
    }

    void say(String text) {
        message = text;
        messageTime = System.currentTimeMillis();
    }

    private void message(DrawContext ctx) {
        long age = System.currentTimeMillis() - messageTime;
        if (message.isEmpty() || age > 2600) return;
        int w = Ui.width(message) + 20;
        MatrixStack matrices = ctx.getMatrices();
        matrices.push();
        matrices.translate(0f, 0f, 390f);
        Ui.framed(ctx, (W - w) / 2, H - 28, w, 18, 6, Ui.CARD, Ui.accent());
        Ui.center(ctx, message, W / 2, H - 23, Ui.TEXT);
        matrices.pop();
    }

    // ---------- Печать ----------

    private void focus(String name, String text) {
        finishTyping();
        field = name;
        typed = text;
    }

    private static boolean blink() {
        return System.currentTimeMillis() / 500 % 2 == 0;
    }

    // Конец длинной строки, чтобы было видно, что печатаешь
    private static String tail(String text, int width) {
        while (Ui.width(text) > width) text = text.substring(1);
        return text;
    }

    private void type(String text) {
        String clean = text.replaceAll("[\\p{Cntrl}§]", "");
        if (field.equals("search")) {
            search = (search + clean).substring(0, Math.min(30, search.length() + clean.length()));
            list.toTop();
        } else {
            typed = (typed + clean).substring(0, Math.min(field.equals("hex") ? 7 : 28, typed.length() + clean.length()));
        }
    }

    private void finishTyping() {
        if (field.equals("hex")) {
            int color = Color.parse(typed);
            Catalog.Thing t = Catalog.get(selected);
            if (color >= 0 && t != null) edit(t, l -> l.color = color);
        } else if (field.startsWith("build:")) {
            rename(field.substring(6), typed.strip());
        }
        field = "";
    }

    private void rename(String old, String now) {
        if (now.isEmpty() || now.equals(old) || Config.BUILDS.containsKey(now)) return;
        Map<String, String> copy = new java.util.LinkedHashMap<>(Config.BUILDS);
        Config.BUILDS.clear();
        copy.forEach((name, code) -> Config.BUILDS.put(name.equals(old) ? now : name, code));
    }

    // ---------- Мышь и клавиши ----------

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        double x = (mouseX - left) / scale;
        double y = (mouseY - top) / scale;
        if (!field.isEmpty()) finishTyping();
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit hit = hits.get(i);
            if (x < hit.x || y < hit.y || x >= hit.x + hit.w || y >= hit.y + hit.h) continue;
            safely(() -> hit.press.at(button, x, y));
            if (hit.hold) held = hit;
            return true;
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        if (held == null) return false;
        safely(() -> held.press.at(button, (mouseX - left) / scale, (mouseY - top) / scale));
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        held = null;
        if (studio != null) studio.release();
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double sideways, double amount) {
        if (studio != null) studio.scroll(amount);
        else {
            int[] a = side.area;
            boolean right = tab == Tab.SHAPE && mx >= a[0] && my >= a[1] && mx < a[2] && my < a[3];
            (right ? side : list).goal -= (float) amount * 30;
        }
        return true;
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (field.isEmpty()) return false;
        type(String.valueOf(c));
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (!field.isEmpty()) {
            boolean isSearch = field.equals("search");
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                field = "";
                if (isSearch) search = "";
            } else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) finishTyping();
            else if (key == GLFW.GLFW_KEY_BACKSPACE && isSearch && !search.isEmpty()) {
                search = search.substring(0, search.length() - 1);
            } else if (key == GLFW.GLFW_KEY_BACKSPACE && !isSearch && !typed.isEmpty()) {
                typed = typed.substring(0, typed.length() - 1);
            } else if (isPaste(key)) type(MinecraftClient.getInstance().keyboard.getClipboard());
            return true;
        }
        if (studio != null) {
            safely(() -> studio.key(this, key));
            return true;
        }
        if (key == GLFW.GLFW_KEY_Z && hasControlDown()) {
            undo();
            return true;
        }
        if (key == GLFW.GLFW_KEY_F && hasControlDown()) {
            focus("search", search);
            return true;
        }
        if (key == GLFW.GLFW_KEY_ESCAPE || TrepStudio.menuKey.matchesKey(key, scan)) {
            close();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    /** Картинку можно бросить прямо в окно игры. */
    @Override
    public void onFilesDropped(List<Path> paths) {
        if (!paths.isEmpty()) safely(() -> drop(paths));
    }

    private void drop(List<Path> paths) {
        if (studio == null && paths.get(0).toString().toLowerCase(Locale.ROOT).endsWith(".zip")) {
            for (Path path : paths) if (path.toString().toLowerCase(Locale.ROOT).endsWith(".zip")) addPack(path);
            group = Catalog.Group.PACKS;
            list.toTop();
            return;
        }
        if (studio == null && paths.get(0).toString().toLowerCase(Locale.ROOT).endsWith(".ogg")) {
            say(Sounds.add(paths.get(0)) ? "Звук добавлен, выбери его в списке" : "Это не .ogg или файл больше 5 МБ");
            group = Catalog.Group.SOUNDS;
            othersFor = "";
            list.toTop();
            return;
        }
        if (studio == null) {
            Catalog.Thing t = Catalog.get(selected);
            if (t == null || t.colorOnly() || Catalog.of(group).isEmpty()) return;
            openStudio(t);
        }
        if (studio != null) say(studio.importImage(paths.get(0)) ? "Картинка добавлена новым слоем" : "Это не картинка или слоёв уже 6");
    }

    @Override
    public void removed() {
        if (!field.isEmpty()) finishTyping();
        Config.save();
        World.flush();
        Packs.rest();
        Ui.freePictures();
        super.removed();
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
