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
    static final int W = 480;
    static final int H = 270;
    private static final int TOP = 24;
    private static final int LEFT = 96;       // правый край разделов
    private static final int RIGHT = W - 130; // начало правой панели

    private enum Tab { COLOR("Цвет"), PATTERN("Узор"), MORE("Ещё");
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
    private static int zone; // какой цвет сейчас меняют: 0 основа, 1 детали, 2 тени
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
    private final Scroll side = new Scroll(); // настройки справа
    private final Scroll menu = new Scroll(); // разделы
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
        for (Scroll scroll : new Scroll[]{list, side, menu}) scroll.area = new int[4]; // чего нет на экране, то колесо не крутит
        clip = null;
        tip = null;

        MatrixStack matrices = ctx.getMatrices();
        matrices.push();
        matrices.translate(left, top, 0f);
        matrices.scale(scale, scale, 1f);
        Ui.round(ctx, -2, -1, W + 4, H + 4, 10, 0x50000000);
        Ui.framed(ctx, 0, 0, W, H, 9, Ui.BACK, Ui.LINE);
        if (studio != null) {
            studio.render(this, ctx);
        } else {
            sidebar(ctx);
            header(ctx);
            switch (group) {
                case SOUNDS -> sounds(ctx);
                case BUILDS -> builds(ctx);
                case PACKS -> packs(ctx);
                default -> {
                    Catalog.Thing t = Catalog.get(selected);
                    if (bigModel && mannequin.fits(t)) model(ctx, t);
                    else things(ctx, t);
                    details(ctx, t);
                }
            }
        }
        message(ctx);
        if (tip != null) tooltip(ctx, tip);
        matrices.pop();
    }

    /** Раздел занимает всё окно, без правой панели. */
    private static boolean wide() {
        return Catalog.of(group).isEmpty();
    }

    private void header(DrawContext ctx) {
        int x = wide() ? W - 8 : RIGHT - 6;
        x = button(ctx, "×", x - 14, 6, 14, false, "Закрыть", this::close);
        x = button(ctx, "?", x - 17, 6, 14, false, "Скопировать отчёт об ошибках, чтобы прислать его", () -> {
            MinecraftClient.getInstance().keyboard.setClipboard(Log.report());
            say("Отчёт скопирован");
        });
        x = button(ctx, "↶", x - 17, 6, 14, false, "Отменить (Ctrl+Z)", this::undo);
        if (group != Catalog.Group.SOUNDS && group != Catalog.Group.BUILDS) {
            boolean typing = field.equals("search");
            x -= 65;
            Ui.framed(ctx, x, 6, 62, 16, 5, Ui.PANEL, typing ? Ui.accent() : Ui.PANEL);
            String text = typing || !search.isEmpty() ? search + (typing && blink() ? "_" : "") : "Поиск...";
            while (Ui.smallWidth(text) > 52) text = text.substring(1);
            Ui.small(ctx, text, x + 5, 11, search.isEmpty() && !typing ? Ui.MUTED : Ui.TEXT);
            hit(x, 6, 62, 16, () -> focus("search", search));
        }
        if (wide() && modelsDirty) {
            x = button(ctx, "Сохранить", x - 62, 6, 58, true, "Записать вид и обновить ресурсы игры", this::save);
        }
        int left = LEFT + 8;
        Ui.text(ctx, group.title, left, 10, Ui.TEXT);
        if (wide()) return;
        int at = left + Ui.width(group.title) + 5;
        String title = Catalog.get(selected).title();
        if (!title.equals(group.title)) Ui.small(ctx, Ui.smallCut(title, x - at - 3), at, 12, Ui.MUTED);
    }

    private void sidebar(DrawContext ctx) {
        int w = LEFT - 8;
        int bottom = H - 56;
        Ui.round(ctx, 8, 8, w, bottom - 12, 7, Ui.PANEL);
        // Знак мода: буква T в ромбе цвета меню
        int c = Ui.accent();
        for (int i = 0; i < 7; i++) ctx.fill(22 - i, 14 + i, 23 + i, 15 + i, c);
        for (int i = 0; i < 6; i++) ctx.fill(17 + i, 21 + i, 28 - i, 22 + i, c);
        ctx.fill(19, 18, 26, 20, Ui.on(c));
        ctx.fill(21, 20, 24, 24, Ui.on(c));
        Ui.text(ctx, "TrepStudio", 34, 17, Ui.TEXT);

        int y0 = 32;
        int h = bottom - 8 - y0;
        int row = 14;
        beginList(ctx, menu, 12, y0, w - 6, h, Catalog.Group.values().length * row + 20);
        int y = y0 - menu.shift();
        for (Catalog.Group g : Catalog.Group.values()) {
            if (g == Catalog.Group.WEAPONS || g == Catalog.Group.WORLD) {
                Ui.small(ctx, g == Catalog.Group.WEAPONS ? "ПРЕДМЕТЫ" : "РЕСУРСЫ", 16, y + 3, Ui.DIM);
                y += 10;
            }
            boolean on = g == group;
            if (on || over(12, y, w - 10, row - 1)) Ui.round(ctx, 12, y, w - 10, row - 1, 4, on ? Ui.HOVER : Ui.CARD);
            item(ctx, new ItemStack(Icons.of(g.icon)), 16, y + 1, 11);
            Ui.small(ctx, g.title, 32, y + 4, on ? Ui.TEXT : Ui.MUTED);
            hit(12, y, w - 10, row - 1, () -> open(g));
            y += row;
        }
        endList(ctx, menu);

        Ui.round(ctx, 8, bottom, w, 48, 7, Ui.PANEL);
        toggle(ctx, "Замена", 14, bottom + 6, w - 12, Config.enabled, "Показать или спрятать весь новый вид", () -> {
            Config.enabled = !Config.enabled;
            Engine.applyAll();
        });
        toggle(ctx, "Блеск", 14, bottom + 20, w - 12, Config.glint, "Переливы на зачарованных вещах", () -> {
            Config.glint = !Config.glint;
            Engine.apply(Catalog.get("glint"));
        });
        int[] accents = {0xFFA23A, 0xFF6B6B, 0xE77BE0, 0x8B8CFF, 0x4FC3F7, 0x59D68A, 0xE4E4EA};
        for (int i = 0; i < accents.length; i++) {
            int x = 14 + i * 11;
            int color = accents[i];
            if (Config.accent == color) Ui.round(ctx, x - 1, bottom + 35, 10, 10, 5, Ui.TEXT);
            Ui.round(ctx, x, bottom + 36, 8, 8, 4, 0xFF000000 | color);
            if (over(x - 1, bottom + 35, 10, 10)) tip = "Цвет меню";
            hit(x - 1, bottom + 35, 10, 10, () -> Config.accent = color);
        }
    }

    private void open(Catalog.Group g) {
        group = g;
        search = "";
        field = "";
        list.toTop();
        List<Catalog.Thing> things = Catalog.of(g);
        if (!things.isEmpty()) select(things.get(0));
    }

    /** Строка с переключателем справа. */
    private void toggle(DrawContext ctx, String title, int x, int y, int w, boolean on, String hint, Runnable press) {
        Ui.small(ctx, title, x, y + 2, on ? Ui.TEXT : Ui.MUTED);
        int sx = x + w - 17;
        Ui.round(ctx, sx, y, 17, 10, 5, on ? Ui.accent() : Ui.LINE);
        Ui.round(ctx, on ? sx + 8 : sx + 1, y + 1, 8, 8, 4, on ? Ui.on(Ui.accent()) : Ui.MUTED);
        if (over(x, y - 1, w, 12) && hint != null) tip = hint;
        hit(x, y - 1, w, 12, press);
    }

    // ---------- Вещи и их варианты ----------

    /** Вещи в полоске сверху: раздел или то, что нашёл поиск. */
    private List<Catalog.Thing> shown() {
        List<Catalog.Thing> found = found();
        return found.isEmpty() ? Catalog.of(group) : found;
    }

    private List<Catalog.Thing> found() {
        if (search.isBlank()) return List.of();
        String wanted = search.toLowerCase(Locale.ROOT).strip();
        return Catalog.all().stream().filter(t -> t.title().toLowerCase(Locale.ROOT).contains(wanted)).toList();
    }

    /** Разные материалы одной вещи: незеритовый и алмазный меч. */
    private static List<Catalog.Thing> metals(Catalog.Thing t) {
        if (t.metal() < 0) return List.of();
        return Catalog.of(t.group()).stream().filter(o -> o.metal() >= 0 && o.family().equals(t.family())).toList();
    }

    private void things(DrawContext ctx, Catalog.Thing now) {
        int x0 = LEFT + 6;
        int w = RIGHT - 6 - x0;
        int y = TOP + 2;

        // Полоска вещей. Один и тот же предмет из разных материалов показываем один раз
        List<Catalog.Thing> cells = new ArrayList<>();
        for (Catalog.Thing t : shown()) {
            if (cells.stream().noneMatch(o -> o.group() == t.group() && o.family().equals(t.family()))) cells.add(t);
        }
        if (cells.size() > 1) {
            int columns = Math.min(cells.size(), 11);
            int rows = Math.min(3, (cells.size() + columns - 1) / columns);
            Ui.round(ctx, x0, y, w, rows * 19 + 3, 6, Ui.PANEL);
            int cw = (w - 4) / columns;
            for (int i = 0; i < Math.min(cells.size(), rows * columns); i++) {
                Catalog.Thing t = cells.get(i);
                boolean on = t.group() == now.group() && t.family().equals(now.family());
                int x = x0 + 2 + i % columns * cw;
                int cy = y + 2 + i / columns * 19;
                boolean over = over(x, cy, cw, 18);
                if (on || over) Ui.framed(ctx, x, cy, cw, 18, 5, on ? Ui.HOVER : Ui.CARD, on ? Ui.LINE : Ui.CARD);
                item(ctx, new ItemStack(t.item()), x + (cw - 14) / 2, cy + 2, 14);
                boolean own = !Config.look(t.key()).isDefault()
                        || metals(t).stream().anyMatch(o -> !Config.look(o.key()).isDefault());
                if (own) Ui.round(ctx, x + cw - 6, cy + 3, 3, 3, 1, Ui.accent());
                if (over) tip = metals(t).size() > 1 ? t.title().substring(t.title().indexOf(' ') + 1) : t.title();
                hit(x, cy, cw, 18, () -> {
                    // Материал остаётся прежним: из алмазного меча попадаем в алмазную кирку
                    select(metals(t).stream().filter(o -> o.metal() == now.metal()).findFirst().orElse(t));
                });
            }
            y += rows * 19 + 6;
        }
        List<Catalog.Thing> metals = metals(now);
        if (metals.size() > 1) {
            Ui.round(ctx, x0, y, w, 16, 6, Ui.PANEL);
            int cw = (w - 4) / metals.size();
            for (int i = 0; i < metals.size(); i++) {
                Catalog.Thing t = metals.get(i);
                int x = x0 + 2 + i * cw;
                boolean on = t == now;
                boolean over = over(x, y + 2, cw, 12);
                if (on || over) Ui.round(ctx, x, y + 2, cw, 12, 4, on ? Ui.HOVER : Ui.CARD);
                Ui.smallCenter(ctx, t.metal() == 0 ? "Незерит" : "Алмаз", x + cw / 2f, y + 5, on ? Ui.TEXT : Ui.MUTED);
                if (!Config.look(t.key()).isDefault()) Ui.round(ctx, x + cw - 7, y + 6, 3, 3, 1, Ui.accent());
                hit(x, y + 2, cw, 12, () -> select(t));
            }
            y += 19;
        }

        findViews(now);
        List<View> views = visible();
        Ui.small(ctx, "Варианты", x0 + 1, y + 2, Ui.TEXT);
        Ui.small(ctx, String.valueOf(views.size()), x0 + 4 + Ui.smallWidth("Варианты"), y + 2, Ui.DIM);
        if (now.group() == Catalog.Group.ARMOR) {
            String title = "Убрать отделку";
            int tw = Ui.smallWidth(title) + 23;
            toggle(ctx, title, x0 + w - tw, y, tw, !Config.trims, "Спрятать узоры отделки на броне у всех игроков",
                    () -> Config.trims = !Config.trims);
        } else {
            String hint = "Правый клик: в избранное";
            Ui.small(ctx, hint, x0 + w - Ui.smallWidth(hint), y + 2, Ui.DIM);
        }
        y += 13;
        grid(ctx, now, views, x0, y, w, H - 8 - y);
    }

    private void grid(DrawContext ctx, Catalog.Thing t, List<View> views, int x0, int y0, int w, int h) {
        if (views.isEmpty()) {
            Ui.center(ctx, "Ничего не нашлось", x0 + w / 2, y0 + h / 2 - 4, Ui.MUTED);
            return;
        }
        int columns = 5;
        int cw = (w - 5 - 4 * (columns - 1)) / columns;
        int ch = 48;
        Look look = Config.look(t.key());
        beginList(ctx, list, x0, y0, w, h, (views.size() + columns - 1) / columns * (ch + 4) - 4);
        for (int i = 0; i < views.size(); i++) {
            View view = views.get(i);
            int x = x0 + i % columns * (cw + 4);
            int y = y0 + i / columns * (ch + 4) - list.shift();
            if (y > y0 + h || y + ch < y0) continue;
            boolean on = view.on(look);
            boolean over = over(x, y, cw, ch);
            Ui.framed(ctx, x, y, cw, ch, 6, on ? Ui.HOVER : over ? Ui.CARD : Ui.PANEL,
                    on ? Ui.accent() : over ? Ui.LINE : Ui.PANEL);
            Look sample = view.sample(look);
            // Меняющийся вид узнаём по объекту, готовые варианты всегда одинаковые
            String version = t.key() + "/" + view.id() + (view.follows() ? System.identityHashCode(look) : "");
            if (view.kind() == Kind.DRAW && look.pixels == null) pencil(ctx, x + cw / 2 - 8, y + 11);
            else picture(ctx, "card/" + i, version, t, sample, x + (cw - 28) / 2, y + 5, 28);
            Ui.smallCenter(ctx, Ui.smallCut(view.title(), cw - 4), x + cw / 2f, y + 38, on || over ? Ui.TEXT : Ui.MUTED);
            if (over && Ui.smallWidth(view.title()) > cw - 4) tip = view.title();
            if (Config.FAVORITES.contains(view.id())) Ui.round(ctx, x + cw - 8, y + 4, 4, 4, 2, Ui.accent());
            add(x, y, cw, ch, false, (button, px, py) -> {
                if (button == 1) {
                    favorite(view);
                } else if (button == 0) {
                    click();
                    if (view.kind() == Kind.DRAW) openStudio(t);
                    else edit(t, view::to);
                }
            });
        }
        endList(ctx, list);
    }

    // Карандаш на карточке «Свой рисунок», пока рисунка нет
    private static void pencil(DrawContext ctx, int x, int y) {
        for (int i = 0; i < 10; i++) {
            int px = x + 2 + i;
            int py = y + 12 - i;
            int c = i < 2 ? Ui.TEXT : i > 7 ? 0xFFE77B8E : Ui.accent();
            ctx.fill(px, py, px + (i < 1 ? 1 : 3), py + 1, c);
            ctx.fill(px, py - 1, px + (i < 1 ? 1 : 2), py, c);
        }
        ctx.fill(x + 1, y + 15, x + 15, y + 16, Ui.LINE);
    }

    // Крупный игрок вместо списка. Мышью его можно крутить
    private void model(DrawContext ctx, Catalog.Thing t) {
        int x = LEFT + 6;
        int y = TOP + 2;
        int w = RIGHT - 6 - x;
        int h = H - y - 8;
        Ui.round(ctx, x, y, w, h, 7, Ui.PANEL);
        player(ctx, t, x + 4, y + 4, w - 8, h - 28);
        Ui.center(ctx, t.title(), x + w / 2, y + h - 15, Ui.TEXT);
        button(ctx, "‹", x + 6, y + h - 20, 18, false, "Предыдущая вещь", () -> step(-1));
        button(ctx, "›", x + w - 24, y + h - 20, 18, false, "Следующая вещь", () -> step(1));
        button(ctx, "К списку", x + w - 56, y + 6, 50, false, null, () -> bigModel = false);
    }

    private double grabbed; // где мышь взялась за игрока

    private void player(DrawContext ctx, Catalog.Thing t, int x, int y, int w, int h) {
        int[] a = toScreen(x, y);
        int[] b = toScreen(x + w, y + h);
        outside(ctx, () -> mannequin.render(ctx, t, a[0], a[1], b[0], b[1], (float) lookAt(a[0], b[0])));
        area(x, y, w, h, (button, px, py) -> {
            if (held != null) mannequin.turn += (float) (px - grabbed) * 2.4f;
            grabbed = px;
        });
    }

    private void step(int by) {
        List<Catalog.Thing> things = shown().stream().filter(mannequin::fits).toList();
        if (things.isEmpty()) return;
        int at = things.indexOf(Catalog.get(selected));
        select(things.get(Math.floorMod(at + by, things.size())));
    }

    /** Картинка вещи, у брони все четыре части. Движущийся узор здесь обновляется реже, чем в игре. */
    private void picture(DrawContext ctx, String key, String version, Catalog.Thing t, Look look, int x, int y, int size) {
        if (t.colorOnly() && look.art != null) {
            skyPicture(ctx, look.art, x, y, size);
            return;
        }
        if (t.colorOnly()) {
            int c = World.color(look);
            Ui.round(ctx, x, y, size, size, size / 5, c < 0 ? 0xFF3A3A42 : 0xFF000000 | c);
            item(ctx, new ItemStack(t.item()), x + size / 4, y + size / 4, size / 2);
            return;
        }
        long frame = look.moving() || Engine.animated(t, look) ? (long) (Engine.time() * 8) : 0;
        if (t.shapes() == Shapes.Kind.ARMOR && look.pixels == null) {
            int part = size / 2;
            for (int i = 0; i < 4; i++) { // шлем и нагрудник сверху, поножи и ботинки снизу
                Catalog.Tex tex = t.textures().get(i == 0 ? 1 : i == 1 ? 0 : i);
                Ui.picture(ctx, key + "/" + i, version + ":" + frame, () -> Engine.preview(t, tex, look, frame / 8f),
                        x + i % 2 * (part + 1), y + i / 2 * (part + 1), part);
            }
            return;
        }
        Catalog.Tex tex = look.pixels == null ? t.main() : t.canvas();
        Ui.picture(ctx, key, version + ":" + frame, () -> Engine.preview(t, tex, look, frame / 8f), x, y, size);
    }

    private void select(Catalog.Thing t) {
        if (!t.key().equals(selected)) list.toTop();
        selected = t.key();
        group = t.group();
        side.toTop();
        zone = 0;
        if (field.equals("hex")) field = "";
    }

    // ---------- Правая панель ----------

    private void details(DrawContext ctx, Catalog.Thing t) {
        int x = RIGHT;
        int w = W - x - 8;
        Look look = Config.look(t.key());

        // Как это выглядит: броня сразу на игроке, остальное крупной картинкой
        Ui.round(ctx, x, 8, w, 112, 7, Ui.PANEL);
        boolean fits = mannequin.fits(t);
        boolean worn = fits && !bigModel && onPlayer(t);
        for (int i = 0; i < 4; i++) { // мягкий свет под вещью
            int r = 34 - i * 8;
            Ui.round(ctx, x + w / 2 - r, 88 - r / 8, r * 2, r / 4 + 2, r / 8 + 1, Color.alpha(Ui.accent(), 0.07f));
        }
        if (worn) {
            player(ctx, t, x + 4, 10, w - 8, 86);
        } else {
            picture(ctx, "big", t.key() + System.identityHashCode(look) + look.isDefault(), t, look, x + w / 2 - 30, 22, 60);
        }
        if (fits) {
            button(ctx, "", x + w - 18, 12, 14, false, worn ? "Показать предмет" : "Показать на игроке",
                    () -> flip(t));
            int ix = x + w - 13;
            if (worn) { // предмет в рамке
                Ui.framed(ctx, ix - 2, 16, 8, 8, 1, Ui.CARD, Ui.TEXT);
                ctx.fill(ix + 1, 19, ix + 3, 21, Ui.TEXT);
            } else { // человечек
                ctx.fill(ix, 15, ix + 3, 18, Ui.TEXT);
                ctx.fill(ix - 1, 19, ix + 4, 21, Ui.TEXT);
                ctx.fill(ix, 21, ix + 3, 25, Ui.TEXT);
            }
            button(ctx, "+", x + 4, 12, 14, false, bigModel ? "Вернуть список" : "Показать крупно", () -> bigModel = !bigModel);
        }
        Ui.center(ctx, Ui.cut(viewTitle(t, look), w - 10), x + w / 2, 98, Ui.TEXT);
        Ui.smallCenter(ctx, Ui.smallCut(t.title(), w - 10), x + w / 2f, 109, Ui.MUTED);

        Ui.round(ctx, x, 124, w, H - 124 - 30, 7, Ui.PANEL);
        int tw = (w - 12) / Tab.values().length;
        for (int i = 0; i < Tab.values().length; i++) {
            Tab v = Tab.values()[i];
            int tx = x + 6 + i * tw;
            boolean on = v == tab;
            Ui.smallCenter(ctx, v.title, tx + tw / 2f, 129, on || over(tx, 126, tw, 12) ? Ui.TEXT : Ui.MUTED);
            ctx.fill(tx + 1, 138, tx + tw - 1, 139, on ? Ui.accent() : Ui.LINE);
            hit(tx, 126, tw, 13, () -> {
                tab = v;
                side.toTop();
            });
        }
        switch (tab) {
            case COLOR -> colors(ctx, t, look, x + 6, 143, w - 12);
            case PATTERN -> patterns(ctx, t, look, x + 6, 142, w - 12);
            case MORE -> more(ctx, t, look, x + 6, 143, w - 12);
        }

        int bw = (w - 4) / 2;
        button(ctx, "Сбросить", x, H - 24, bw, false, "Вернуть вид игры", () -> change(t, new Look()));
        button(ctx, "Сохранить", x + bw + 4, H - 24, bw, modelsDirty,
                modelsDirty ? "Обновит ресурсы: вещь в руке станет новой формы" : "Запомнить всё, что выбрано", this::save);
    }

    private static final Set<Catalog.Group> FLIPPED = new HashSet<>(); // где вид справа сменили на другой

    // Броню и блеск понятнее видно на игроке, а мечи и предметы крупной картинкой
    private static boolean onPlayer(Catalog.Thing t) {
        return (t.group() == Catalog.Group.ARMOR || t.glint()) != FLIPPED.contains(t.group());
    }

    private void flip(Catalog.Thing t) {
        if (!FLIPPED.remove(t.group())) FLIPPED.add(t.group());
        bigModel = false;
        mannequin.turn = 0;
    }

    private String viewTitle(Catalog.Thing t, Look look) {
        findViews(t);
        return views.stream().filter(v -> v.on(look)).map(View::title).findFirst().orElse("Свой вид");
    }

    private static String zoneTitle(Catalog.Thing t, int zone) {
        boolean weapon = t.group() == Catalog.Group.WEAPONS;
        return switch (zone) {
            case 0 -> t.shapes() == Shapes.Kind.SWORD ? "Лезвие" : "Основа";
            case 1 -> weapon ? "Рукоять" : "Детали";
            default -> "Тени";
        };
    }

    private void colors(DrawContext ctx, Catalog.Thing t, Look look, int x, int y, int w) {
        int[] zones = t.colorOnly() ? null : Engine.zones(t, look);
        int count = zones == null ? 1 : 3;
        if (zone >= count) zone = 0;
        int[] now = new int[count];
        for (int i = 0; i < count; i++) {
            int chosen = i == 0 ? look.palette == Look.CUSTOM ? look.color : -1 : i == 1 ? look.detail : look.shade;
            int worn = t.colorOnly() ? World.color(look) : zones[i];
            now[i] = chosen >= 0 ? chosen : worn < 0 ? look.color : worn;
        }
        if (count > 1) {
            int cw = (w - 4) / 3;
            for (int i = 0; i < 3; i++) {
                int id = i;
                int cx = x + i * (cw + 2);
                boolean on = i == zone;
                Ui.round(ctx, cx, y, cw, 13, 4, on ? Ui.HOVER : over(cx, y, cw, 13) ? Ui.CARD : Ui.PANEL);
                Ui.smallCenter(ctx, zoneTitle(t, i), cx + cw / 2f, y + 2, on ? Ui.TEXT : Ui.MUTED);
                Ui.round(ctx, cx + 5, y + 10, cw - 10, 2, 1, 0xFF000000 | now[i]);
                hit(cx, y, cw, 13, () -> {
                    zone = id;
                    if (field.equals("hex")) field = "";
                });
            }
        }
        y += count > 1 ? 16 : 2;

        // Серый цвет не помнит оттенка, а чёрный и насыщенности: берём их из прошлого движения
        float[] c = Color.toHsv(now[zone]);
        if (picked == now[zone] && pickedHsv != null) c = pickedHsv;
        float[] hsv = c;
        int high = count > 1 ? 36 : 46;
        int up = y;
        int steps = 27;
        for (int i = 0; i < steps; i++) {
            int top = Color.hsv(hsv[0], i / (steps - 1f), 1);
            ctx.fillGradient(x + w * i / steps, y, x + w * (i + 1) / steps, y + high, top, 0xFF000000);
        }
        int px = x + Math.round(hsv[1] * (w - 1));
        int py = y + Math.round((1 - hsv[2]) * (high - 1));
        Ui.round(ctx, px - 3, py - 3, 7, 7, 3, 0xFFFFFFFF);
        Ui.round(ctx, px - 2, py - 2, 5, 5, 2, 0xFF000000 | now[zone]);
        hold(x, y, w, high, (b, mxx, myy) -> pick(t, hsv[0], part(mxx, x, w), 1 - part(myy, up, high)));
        y += high + 4;
        for (int i = 0; i < 32; i++) {
            ctx.fill(x + w * i / 32, y, x + w * (i + 1) / 32, y + 4, Color.hsv((i + 0.5f) / 32, 0.9f, 1));
        }
        int at = x + Math.round((w - 6) * hsv[0]);
        Ui.round(ctx, at - 1, y - 2, 8, 8, 4, 0xFFFFFFFF);
        Ui.round(ctx, at, y - 1, 6, 6, 3, Color.hsv(hsv[0], 0.9f, 1));
        hold(x, y - 2, w, 8, (b, mxx, myy) -> pick(t, Math.min(0.999f, part(mxx, x + 3, w - 6)),
                Math.max(0.05f, hsv[1]), Math.max(0.05f, hsv[2])));
        y += 8;

        boolean typing = field.equals("hex");
        Ui.framed(ctx, x, y, w, 13, 4, Ui.CARD, typing ? Ui.accent() : Ui.CARD);
        Ui.round(ctx, x + 4, y + 3, 7, 7, 3, 0xFF000000 | now[zone]);
        Ui.small(ctx, typing ? typed + (blink() ? "_" : "") : Color.hex(now[zone]).substring(1), x + 15, y + 4, Ui.TEXT);
        Ui.small(ctx, "HEX", x + w - 5 - Ui.smallWidth("HEX"), y + 4, Ui.DIM);
        if (over(x, y, w, 13)) tip = "Нажми и впиши цвет, например FF5722";
        hit(x, y, w, 13, () -> focus("hex", ""));
        y += 16;

        // Броня в игре не умеет быть полупрозрачной
        if (!t.group().items() && t.group() != Catalog.Group.WEAPONS) return;
        String text = "Прозрачность " + look.clear + "%";
        Ui.small(ctx, text, x, y + 1, Ui.MUTED);
        int sx = x + Ui.smallWidth("Прозрачность 00%") + 4;
        int sw = x + w - sx;
        float clear = look.clear / (float) Look.MAX_CLEAR;
        Ui.round(ctx, sx, y + 3, sw, 2, 1, Ui.LINE);
        Ui.round(ctx, sx + Math.round((sw - 6) * clear), y + 1, 6, 6, 3, Ui.TEXT);
        hold(sx, y - 1, sw, 10, (b, mxx, myy) -> live(t, l -> l.clear = Math.round(part(mxx, sx + 3, sw - 6) * Look.MAX_CLEAR)));
    }

    private int picked = -1;
    private float[] pickedHsv;

    private void pick(Catalog.Thing t, float hue, float saturation, float value) {
        int color = Color.hsv(hue, saturation, value) & 0xFFFFFF;
        picked = color;
        pickedHsv = new float[]{hue, saturation, value};
        live(t, l -> paint(l, color));
    }

    /** Ставит цвет выбранной зоне. */
    private static void paint(Look look, int color) {
        if (zone == 1) {
            look.detail = color;
        } else if (zone == 2) {
            look.shade = color;
        } else {
            look.palette = Look.CUSTOM;
            look.color = color;
        }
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
            int cy = y + i / columns * 32;
            Look sample = look.copy();
            sample.pattern = p;
            tile(ctx, "pattern/" + p, version(t, look), t, sample, cx, cy, cw, p.title, look.pattern == p,
                    () -> edit(t, l -> l.pattern = p));
        }
    }

    private enum Kind { GAME, COLOR, DRAW, READY }

    /** Одна карточка: вид игры, свой цвет, свой рисунок или готовый вариант. */
    private record View(String title, Kind kind, String id, String art, int shape, int palette, Look.Pattern pattern) {
        static View special(String title, Kind kind) {
            return new View(title, kind, kind.name(), null, 0, Look.NONE, Look.Pattern.PLAIN);
        }

        static View art(String title, String source) {
            return new View(title, Kind.READY, source, source, 0, Look.NONE, Look.Pattern.PLAIN);
        }

        /** Карточка меняется вместе с нынешним видом вещи. */
        boolean follows() {
            return kind == Kind.COLOR || kind == Kind.DRAW;
        }

        boolean on(Look look) {
            boolean own = look.palette == Look.CUSTOM || look.detail >= 0 || look.shade >= 0;
            if (kind == Kind.COLOR) return own;
            if (kind == Kind.DRAW) return look.pixels != null;
            return !own && look.pixels == null && look.shape == shape && java.util.Objects.equals(look.art, art)
                    && look.palette == palette && look.pattern == pattern;
        }

        /** Прозрачность, размер и скорость остаются прежними, остальное как на карточке. */
        void to(Look look) {
            if (kind == Kind.COLOR) {
                look.palette = Look.CUSTOM;
                return;
            }
            look.art = art;
            look.shape = shape;
            look.palette = palette;
            look.pattern = pattern;
            look.pixels = null;
            look.detail = Look.NO_COLOR;
            look.shade = Look.NO_COLOR;
            look.hue = 0;
            look.saturation = 100;
            look.light = 100;
            look.strength = 100;
        }

        Look sample(Look now) {
            Look look = follows() ? now.copy() : new Look();
            if (kind != Kind.DRAW) to(look);
            look.clear = 0;
            return look;
        }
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
    private static final int[] BRIGHT = {0, 1, 2, 5, 8, 6}; // палитры, с которыми показываем формы и узоры

    private void findViews(Catalog.Thing t) {
        if (viewsFor.equals(t.key())) return;
        viewsFor = t.key();
        views.clear();
        views.add(View.special("Обычный", Kind.GAME));
        views.add(View.special("Свой цвет", Kind.COLOR));
        List<View> ready = new ArrayList<>();
        if (isSky(t)) Packs.skies().forEach(p -> ready.add(View.art(p.title(), p.source())));
        if (!t.colorOnly()) {
            views.add(View.special("Свой рисунок", Kind.DRAW));
            for (Packs.Pack p : Packs.all()) {
                boolean solid = Models.solid(p.source(), t);
                if (!solid && Packs.find(p.source(), t, t.main()) == null) continue;
                ready.add(View.art(solid ? "3D " + p.title() : p.title(), p.source()));
            }
            for (Packs.Art a : Packs.arts(t)) ready.add(View.art(a.title(), a.source()));
        }
        String[] names = Shapes.names(t.shapes());
        for (int i = 1; i < names.length; i++) {
            ready.add(new View(names[i], Kind.READY, "s/" + t.shapes() + "/" + i, null, i, Look.NONE, Look.Pattern.PLAIN));
        }
        for (int i = 0; i < Palette.ALL.length; i++) ready.add(colored("p", "", 0, i, Look.Pattern.PLAIN));
        // Прицелу хватает формы и цвета, а броня с рисунком уже раскрашена
        if (t.shapes() != Shapes.Kind.CROSSHAIR && t.shapes() != Shapes.Kind.ARMOR) {
            for (int i = 1; i < names.length; i++) {
                for (int p : BRIGHT) ready.add(colored("s/" + t.shapes() + "/" + i, names[i] + " ", i, p, Look.Pattern.PLAIN));
            }
        }
        for (Look.Pattern pattern : Look.Pattern.values()) {
            if (pattern == Look.Pattern.PLAIN || t.key().equals(Catalog.WATER)) continue;
            if (t.colorOnly() && pattern != Look.Pattern.FLOW && pattern != Look.Pattern.RAINBOW) continue;
            if (pattern == Look.Pattern.RAINBOW) {
                ready.add(new View(pattern.title, Kind.READY, "m/" + pattern, null, 0, Look.NONE, pattern));
                continue;
            }
            for (int p : BRIGHT) ready.add(colored("m/" + pattern, pattern.title + " ", 0, p, pattern));
        }
        ready.stream().filter(v -> Config.FAVORITES.contains(v.id())).forEach(views::add);
        ready.stream().filter(v -> !Config.FAVORITES.contains(v.id())).forEach(views::add);
    }

    private static View colored(String id, String before, int shape, int palette, Look.Pattern pattern) {
        String name = Palette.ALL[palette].name();
        String title = before.isEmpty() ? name : before + name.toLowerCase(Locale.ROOT);
        return new View(title, Kind.READY, id + "/" + palette, null, shape, palette, pattern);
    }

    /** Варианты с учётом поиска. Если нашлись только вещи, показываем все варианты. */
    private List<View> visible() {
        if (search.isBlank()) return views;
        String wanted = search.toLowerCase(Locale.ROOT).strip();
        List<View> fit = views.stream().filter(v -> v.title().toLowerCase(Locale.ROOT).contains(wanted)).toList();
        return fit.isEmpty() && !found().isEmpty() ? views : fit;
    }

    private void favorite(View view) {
        if (view.kind() != Kind.READY) return;
        if (!Config.FAVORITES.remove(view.id())) Config.FAVORITES.add(view.id());
        viewsFor = "";
        click();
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

    private void more(DrawContext ctx, Catalog.Thing t, Look look, int x, int y0, int w) {
        int h = H - 34 - y0;
        beginList(ctx, side, x, y0, w + 4, h, moreHeight);
        int y = y0 - side.shift();
        moreHeight = settings(ctx, t, look, x, y, w - 2) - y;
        endList(ctx, side);
    }

    private int moreHeight; // высота настроек в прошлом кадре

    private int settings(DrawContext ctx, Catalog.Thing t, Look look, int x, int y, int w) {
        // Небо, вода и контур не имеют своей картинки: без выбранного цвета подкручивать нечего
        if (t.colorOnly() && look.colors() == null && look.pattern != Look.Pattern.RAINBOW) {
            if (look.art != null) {
                slider(ctx, "Яркость", Math.min(100, look.light), 40, 100, "%", x, y, w, v -> live(t, l -> l.light = v));
            } else {
                Ui.small(ctx, "Сначала выбери цвет", x, y + 4, Ui.MUTED);
                Ui.small(ctx, "во вкладке «Цвет».", x, y + 13, Ui.MUTED);
            }
            return y + 22;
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
            y += 15;
        }
        button(ctx, "На весь раздел", x, y, w, false, "Такие же цвета и узор всему разделу «" + t.group().title + "»",
                () -> paintGroup(t));
        return y + 17;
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
        boolean bakes = t.group() == Catalog.Group.WEAPONS || t.group().items();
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

    private void save() {
        Config.save();
        if (!modelsDirty) {
            say("Сохранено");
            return;
        }
        modelsDirty = false;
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
            Ui.small(ctx, "Мои файлы и паки: заиграют после «Сохранить»", x0, top + 1, Ui.MUTED);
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

    private static final String[] SHOWN = {"netherite_sword", "diamond_sword", "netherite_pickaxe", "ender_pearl",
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
        say("Надето вещей: " + count + ". Теперь нажми «Сохранить»");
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
        int y = TOP + 10;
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
        say(on ? "Готово. Теперь нажми «Сохранить»" : "Обычный размер. Нажми «Сохранить»");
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
        if (opened == null) {
            say("Картинка этой вещи не нашлась");
            return;
        }
        studio = opened;
        if (t.group() == Catalog.Group.ARMOR) say("Это выкройка брони, как у скина. Лицо и грудь слева");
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
            if (color >= 0 && t != null) edit(t, l -> paint(l, color));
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
            Scroll at = list;
            for (Scroll scroll : new Scroll[]{side, menu}) {
                int[] a = scroll.area;
                if (mx >= a[0] && my >= a[1] && mx < a[2] && my < a[3]) at = scroll;
            }
            at.goal -= (float) amount * 30;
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
            } else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                finishTyping();
                List<Catalog.Thing> found = isSearch && group != Catalog.Group.PACKS ? found() : List.of();
                if (!found.isEmpty() && !found.contains(Catalog.get(selected))) select(found.get(0));
            }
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
            if (t.colorOnly() || Catalog.of(group).isEmpty()) return;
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
