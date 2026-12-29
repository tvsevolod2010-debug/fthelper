package fthelper;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * Меню на правый Shift. Это небольшое окно: его можно таскать, растягивать за угол
 * и крутить колёсиком. Панели HUD под ним тоже двигаются мышкой.
 */
final class SettingsScreen extends Screen {
    private static final int W = 262;
    private static final int HEAD = 25;
    private static final int RAIL = 30;     // колонка со значками вкладок
    private static final int FOOT = 17;
    private static final int ROW = 21;
    private static final int ROW_H = 19;
    private static final int MIN_ROWS = 6;  // столько же, сколько вкладок
    private static final int MAX_ROWS = 7;
    private static final int GRIP = 10;     // уголок для размера
    private static final int BUDGET_LENGTH = 12;

    private enum Tab {
        PANELS("Панели", Items.PAINTING, "Панели на экране тоже можно тащить"),
        TARGET("Цель", Items.DIAMOND_SWORD, "Цель: кого ударил или на кого смотришь"),
        SWAP("Автосвап", Items.TOTEM_OF_UNDYING, "Не свапает на бегу? Добавь тики"),
        AUCTION("Аукцион", Items.GOLD_INGOT, "§cНа форуме FunTime под запретом"),
        USEFUL("Полезное", Items.LANTERN, "Клик по кнопке справа меняет её"),
        THEME("Тема", Items.BRUSH, "Меняется сразу на всех панелях");

        final String title;
        final Item icon;
        final String hint;

        Tab(String title, Item icon, String hint) {
            this.title = title;
            this.icon = icon;
            this.hint = hint;
        }
    }

    private enum Drag { NONE, WINDOW, SIZE, ROW, HUD }

    private static Tab tab = Tab.PANELS; // помним последнюю вкладку

    private final List<Row> rows = new ArrayList<>();
    private final long opened = System.currentTimeMillis();
    private final Theme.Smooth tabLine = new Theme.Smooth(tab.ordinal());
    private final Theme.Smooth tall = new Theme.Smooth(0);
    private long switched = opened;
    private int scroll;

    private Drag drag = Drag.NONE;
    private double grabX;
    private double grabY;
    private Row active;           // строка, которую держат мышкой
    private KeyBinding listening; // ждём новую кнопку
    private boolean typing;       // вводим бюджет

    // Где окно нарисовано сейчас
    private float scale = 1;
    private int left;
    private int top;
    private int high;

    SettingsScreen() {
        super(Text.literal("TrepHelper"));
    }

    @Override
    protected void init() {
        open(tab);
        tall.set(goalHeight());
        place();
    }

    private void open(Tab next) {
        tab = next;
        scroll = 0;
        listening = null;
        typing = false;
        active = null;
        switched = System.currentTimeMillis();
        rows.clear();
        switch (tab) {
            case PANELS -> panels();
            case TARGET -> target();
            case SWAP -> swap();
            case AUCTION -> auction();
            case USEFUL -> useful();
            case THEME -> theme();
        }
    }

    // ---------- Место и размер ----------

    private int shownRows() {
        return Math.max(MIN_ROWS, Math.min(MAX_ROWS, rows.size()));
    }

    private int goalHeight() {
        return HEAD + shownRows() * ROW + FOOT;
    }

    private int maxScroll() {
        return Math.max(0, rows.size() - MAX_ROWS);
    }

    private void place() {
        high = Math.round(tall.get());
        // Окно всегда помещается на экран целиком
        float fit = Math.min((width - 4f) / W, (height - 4f) / (HEAD + MAX_ROWS * ROW + FOOT));
        scale = Math.min(fit, Config.MENU_SCALE.value / 100f);
        int w = Math.round(W * scale);
        int h = Math.round(high * scale);
        left = limit((width - w) / 2 + Config.MENU_X.value, width - w);
        top = limit((height - Math.round((HEAD + MIN_ROWS * ROW + FOOT) * scale)) / 2 + Config.MENU_Y.value, height - h);
    }

    private void moveTo(int x, int y) {
        Config.MENU_X.set(x - (width - Math.round(W * scale)) / 2);
        Config.MENU_Y.set(y - (height - Math.round((HEAD + MIN_ROWS * ROW + FOOT) * scale)) / 2);
        place();
    }

    private void resize(int percent) {
        int x = left;
        int y = top;
        Config.MENU_SCALE.set(percent);
        place();
        // Больше экрана окно не бывает, лишние проценты не копим
        if (scale * 100 < Config.MENU_SCALE.value) Config.MENU_SCALE.set((int) (scale * 100));
        moveTo(x, y); // левый верхний угол остаётся на месте
    }

    private static int limit(int value, int max) {
        return Math.max(0, Math.min(value, Math.max(0, max)));
    }

    // Координаты мышки внутри окна
    private double inX(double mouseX) {
        return (mouseX - left) / scale;
    }

    private double inY(double mouseY) {
        return (mouseY - top) / scale;
    }

    private boolean inside(double x, double y) {
        return x >= 0 && x < W && y >= 0 && y < high;
    }

    private int rowY(int index) {
        return HEAD + (index - scroll) * ROW;
    }

    private Row rowAt(double x, double y) {
        if (x < RAIL + 6 || x >= W - 8) return null;
        for (int i = scroll; i < Math.min(rows.size(), scroll + MAX_ROWS); i++) {
            if (y >= rowY(i) && y < rowY(i) + ROW_H) return rows.get(i);
        }
        return null;
    }

    private static int tabAt(double x, double y) {
        if (x < 4 || x >= RAIL || y < HEAD) return -1;
        int index = (int) ((y - HEAD) / ROW);
        return index < Tab.values().length ? index : -1;
    }

    // ---------- Вкладки ----------

    private void panels() {
        toggle("FPS, пинг, время", null, Config.INFO);
        toggle("Координаты", null, Config.COORDS);
        toggle("Мои тотемы", null, Config.TOTEMS);
        toggle("Мои расходники", null, Config.SUPPLIES);
        toggle("Прочность брони", null, Config.ARMOR);
        toggle("Мои эффекты", null, Config.EFFECTS);
        toggle("Уведомления", null, Config.TOASTS);
        slider("Размер панелей", "%", 50, 200, false, Hud::getScale, Hud::setScale);
        confirm("Вернуть панели на место", () -> "", Hud::resetLayout);
    }

    private void target() {
        toggle("Кулдауны цели", FtHelper.hudKey, Config.TIMERS);
        toggle("Снятые тотемы", null, Config.POPS);
        confirm("Забыть длительности", () -> String.valueOf(Target.learned()), Target::forget);
    }

    private void swap() {
        toggle("Автосвап", FtHelper.swapKey, Config.SWAP);
        choice(new String[]{"Тотем - тотем", "Сфера - тотем"},
                () -> Config.SWAP_SPHERE.on ? 1 : 0, picked -> {
                    if (picked == 1 != Config.SWAP_SPHERE.on) AutoSwap.switchMode();
                });
        action("Первый", () -> Config.SWAP_FIRST.value.isEmpty() ? "любой" : Config.SWAP_FIRST.value,
                () -> Config.SWAP_FIRST.value =
                        AutoSwap.next(Config.SWAP_FIRST.value, AutoSwap::isFirstType));
        action("Второй", () -> Config.SWAP_SECOND.value.isEmpty() ? "любой" : Config.SWAP_SECOND.value,
                () -> Config.SWAP_SECOND.value =
                        AutoSwap.next(Config.SWAP_SECOND.value, AutoSwap::isTotem));
        slider("Остановка на бегу", " тик.", Config.SWAP_PAUSE);
    }

    private void auction() {
        toggle("Помощник на /ah", null, Config.AUCTION);
        Ranking.Mode[] modes = Ranking.Mode.values();
        String[] names = new String[modes.length];
        for (int i = 0; i < modes.length; i++) names[i] = modes[i].title;
        choice(names, Config.AH_MODE::get, Config.AH_MODE::set);
        toggle("Ценники на предметах", null, Config.AH_TAGS);
        toggle("Затемнять остальные", null, Config.AH_DIM);
        toggle("Не советовать битое", null, Config.AH_SKIP_WORN);
        toggle("Звук на выгодный лот", null, Config.AH_SOUND);
        slider("Звук, если дешевле на", "%", Config.AH_ALERT);
        action("Бюджет", this::budget, () -> typing = true);
        confirm("Забыть цены", () -> Auction.MEMORY.size() + " предм.", () -> {
            Auction.MEMORY.clear();
            Auction.saveMemory();
        });
    }

    private void useful() {
        rows.add(new Toggle("Полная яркость", FtHelper.brightKey, Config.BRIGHT::get, Visuals::setBright));
        bind("Найти предмет на /ah", FtHelper.searchKey);
        bind("Продать из руки", FtHelper.sellKey);
        bind("Открыть это меню", FtHelper.menuKey);
    }

    private void theme() {
        rows.add(new Swatches());
        slider("Цвет", "", 0, 359, true, Config.HUE::get, Config.HUE::set);
        slider("Насыщенность", "%", Config.SATURATION);
        toggle("Переливающийся цвет", null, Config.RAINBOW);
        toggle("Цветная кромка", null, Config.EDGE);
        slider("Плотность стекла", "%", Config.OPACITY);
        slider("Скругление", "", Config.RADIUS);
        choice(new String[]{"Тёмное", "Светлое"}, () -> Config.LIGHT.on ? 1 : 0,
                picked -> Config.LIGHT.on = picked == 1);
        action("Меню в центр, 100%", () -> Config.MENU_SCALE.value + "%", () -> {
            Config.MENU_SCALE.set(100);
            Config.MENU_X.set(0);
            Config.MENU_Y.set(0);
        });
    }

    private void toggle(String name, KeyBinding key, Config.Flag flag) {
        rows.add(new Toggle(name, key, flag::get, flag::set));
    }

    private void action(String name, Supplier<String> value, Runnable action) {
        rows.add(new Action(name, value, action, false));
    }

    // Вернуть нельзя, поэтому срабатывает со второго клика
    private void confirm(String name, Supplier<String> value, Runnable action) {
        rows.add(new Action(name, value, action, true));
    }

    private void slider(String name, String unit, Config.Number number) {
        slider(name, unit, number.min, number.max, false, number::get, number::set);
    }

    private void slider(String name, String unit, int min, int max, boolean rainbow,
                        IntSupplier get, IntConsumer set) {
        rows.add(new Slider(name, unit, min, max, rainbow, get, set));
    }

    private void bind(String name, KeyBinding key) {
        rows.add(new Bind(name, key));
    }

    private void choice(String[] names, IntSupplier get, IntConsumer set) {
        rows.add(new Choice(names, get, set));
    }

    private String budget() {
        String text = Config.AH_BUDGET.value;
        if (typing) return text + (System.currentTimeMillis() / 500 % 2 == 0 ? "_" : " ");
        if (text.isEmpty()) return "любой";
        long value = PriceParser.budget(text);
        return value > 0 ? PriceParser.full(value) : "§cне понял";
    }

    // ---------- Кнопки ----------

    private void setKey(InputUtil.Key key) {
        listening.setBoundKey(key);
        KeyBinding.updateKeysByCode();
        MinecraftClient.getInstance().options.write();
        listening = null;
    }

    private String keyName(KeyBinding key) {
        if (listening == key) return "...";
        return key.isUnbound() ? "нет" : Theme.cut(key.getBoundKeyLocalizedText().getString(), 74);
    }

    private static boolean taken(KeyBinding key) {
        if (key.isUnbound()) return false;
        for (KeyBinding other : MinecraftClient.getInstance().options.allKeys) {
            if (other != key && key.equals(other)) return true;
        }
        return false;
    }

    // Плашка с кнопкой, возвращает её левый край
    private int keyChip(DrawContext ctx, KeyBinding key, int right, int y, boolean hover) {
        String text = keyName(key);
        int w = Math.max(16, Theme.width(text) + 10);
        int x = right - w;
        boolean waiting = listening == key;
        Theme.round(ctx, x, y + 3, w, 13, 4, waiting ? Theme.alpha(Theme.accent(), 0.45f) : Theme.field(hover));
        Theme.textCenter(ctx, text, x + w / 2, y + 6, taken(key) ? Theme.strong(Theme.RED)
                : key.isUnbound() && !waiting ? Theme.muted() : Theme.accentText());
        return x;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (listening != null) {
            // Без кнопки меню больше не открыть, поэтому его Esc не убирает
            if (keyCode != GLFW.GLFW_KEY_ESCAPE) setKey(InputUtil.fromKeyCode(keyCode, scanCode));
            else if (listening == FtHelper.menuKey) listening = null;
            else setKey(InputUtil.UNKNOWN_KEY);
            return true;
        }
        if (typing) {
            String text = Config.AH_BUDGET.value;
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE && !text.isEmpty()) {
                Config.AH_BUDGET.value = text.substring(0, text.length() - 1);
            } else if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER
                    || keyCode == GLFW.GLFW_KEY_ESCAPE) {
                typing = false;
            }
            return true;
        }
        if (FtHelper.menuKey.matchesKey(keyCode, scanCode)) {
            close();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char chr, int modifiers) {
        if (!typing) return super.charTyped(chr, modifiers);
        String text = Config.AH_BUDGET.value;
        if (text.length() < BUDGET_LENGTH && "0123456789., кkКKмmМM".indexOf(chr) >= 0) {
            Config.AH_BUDGET.value = text + chr;
        }
        return true;
    }

    // ---------- Мышка ----------

    private static void sound() {
        MinecraftClient.getInstance().getSoundManager().play(
                PositionedSoundInstance.master(SoundEvents.UI_BUTTON_CLICK, 1f));
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (listening != null) {
            if (button == 0) listening = null; // левый клик отменяет выбор
            else setKey(InputUtil.Type.MOUSE.createFromCode(button));
            return true;
        }
        typing = false;
        if (button != 0) return true;

        double x = inX(mouseX);
        double y = inY(mouseY);
        if (!inside(x, y)) {
            if (Hud.grab(mouseX, mouseY)) drag = Drag.HUD;
            return true;
        }
        if (x >= W - 20 && y < HEAD - 3) {
            sound();
            close();
            return true;
        }
        if (x >= W - GRIP && y >= high - GRIP) {
            drag = Drag.SIZE;
            return true;
        }
        int picked = tabAt(x, y);
        if (picked >= 0) {
            if (picked != tab.ordinal()) {
                sound();
                open(Tab.values()[picked]);
            }
            return true;
        }
        Row row = rowAt(x, y);
        if (row != null) {
            active = row;
            drag = Drag.ROW;
            if (row.click(x)) sound();
            return true;
        }
        // Всё остальное место окна тащит его
        drag = Drag.WINDOW;
        grabX = mouseX - left;
        grabY = mouseY - top;
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        switch (drag) {
            case WINDOW -> moveTo((int) Math.round(mouseX - grabX), (int) Math.round(mouseY - grabY));
            case SIZE -> resize((int) Math.round((mouseX - left + 3) * 100 / W));
            case ROW -> {
                if (active != null) active.drag(inX(mouseX));
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        Hud.release();
        drag = Drag.NONE;
        active = null;
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (vertical == 0) return false;
        double x = inX(mouseX);
        double y = inY(mouseY);
        if (!inside(x, y)) return Hud.resize(mouseX, mouseY, vertical);
        if (y < HEAD) resize(Config.MENU_SCALE.value + (vertical > 0 ? 5 : -5));
        else scroll = limit(scroll + (vertical > 0 ? -1 : 1), maxScroll());
        return true;
    }

    // ---------- Рисование ----------

    // Без размытия: видно игру и панели, которые настраиваешь
    @Override
    public void renderBackground(DrawContext ctx, int mouseX, int mouseY, float delta) {
        ctx.fill(0, 0, width, height, 0x48000000);
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        renderBackground(ctx, mouseX, mouseY, delta);
        tall.to(goalHeight(), 18);
        place();
        double x = inX(mouseX);
        double y = inY(mouseY);
        boolean over = inside(x, y);
        if (drag == Drag.HUD || drag == Drag.NONE && !over) Hud.edit(ctx, mouseX, mouseY);

        float show = ease((System.currentTimeMillis() - opened) / 160f);
        MatrixStack matrices = ctx.getMatrices();
        matrices.push();
        matrices.translate(left + W * scale * (1 - show) * 0.04f, top + (1 - show) * 10, 400f);
        float size = scale * (0.92f + 0.08f * show);
        matrices.scale(size, size, 1f);
        window(ctx, over ? x : -1, over ? y : -1);
        matrices.pop();
    }

    private static float ease(float part) {
        float left = 1 - Math.max(0, Math.min(1, part));
        return 1 - left * left * left;
    }

    private void window(DrawContext ctx, double mouseX, double mouseY) {
        Theme.window(ctx, 0, 0, W, high);
        Theme.logo(ctx, 8, 7);
        Theme.text(ctx, "TrepHelper", RAIL + 8, 9, Theme.main());
        Theme.small(ctx, tab.title, RAIL + 13 + Theme.width("TrepHelper"), 10.5f, Theme.accentText());
        boolean closing = mouseX >= W - 20 && mouseY >= 0 && mouseY < HEAD - 3;
        if (closing) Theme.round(ctx, W - 21, 6, 14, 14, 4, Theme.alpha(Theme.RED, 0.45f));
        Theme.textCenter(ctx, "×", W - 14, 9, closing ? Theme.main() : Theme.muted());
        // Точки показывают, что за шапку можно тащить
        for (int i = 0; i < 3; i++) {
            Theme.round(ctx, W / 2 + 40 + i * 5, 11, 2, 2, 1,
                    drag == Drag.WINDOW ? Theme.accent() : Theme.track());
        }

        rail(ctx, mouseX, mouseY);

        Row hovered = drag == Drag.NONE ? rowAt(mouseX, mouseY) : active;
        int rowX = RAIL + 6;
        int rowW = W - rowX - (maxScroll() > 0 ? 12 : 8);
        long age = System.currentTimeMillis() - switched;
        for (int i = scroll; i < Math.min(rows.size(), scroll + MAX_ROWS); i++) {
            int y = rowY(i);
            if (y + ROW_H > high - FOOT + 3) break; // окно ещё раскрывается
            // Строки выезжают одна за другой
            float slide = 1 - ease((age - (i - scroll) * 18) / 170f);
            Row row = rows.get(i);
            row.x = rowX + Math.round(slide * 14);
            row.y = y;
            row.w = rowW - Math.round(slide * 14);
            row.render(ctx, row == hovered, mouseX);
        }
        if (maxScroll() > 0) {
            int track = MAX_ROWS * ROW - 2;
            int thumb = track * MAX_ROWS / rows.size();
            Theme.round(ctx, W - 8, HEAD, 3, track, 1, Theme.track());
            Theme.round(ctx, W - 8, HEAD + (track - thumb) * scroll / maxScroll(), 3, thumb, 1, Theme.accent());
        }

        String hint = listening != null
                ? listening == FtHelper.menuKey ? "Нажми новую кнопку" : "Нажми кнопку, Esc: убрать"
                : typing ? "Например 500к или 1.5кк, потом Enter" : tab.hint;
        Theme.small(ctx, Theme.smallCut(hint, W - rowX - 16), rowX + 1, high - 11, Theme.muted());
        // Уголок размера
        boolean grip = drag == Drag.SIZE || mouseX >= W - GRIP && mouseY >= high - GRIP;
        int color = grip ? Theme.accent() : Theme.muted();
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j <= i; j++) {
                ctx.fill(W - 5 - j * 2, high - 9 + i * 2, W - 4 - j * 2, high - 8 + i * 2, color);
            }
        }
        tabName(ctx, mouseX, mouseY);
        if (drag == Drag.SIZE) {
            Theme.chipRight(ctx, Math.round(scale * 100) + "%", W - 14, high - 15, Theme.accent());
        }
    }

    private void rail(DrawContext ctx, double mouseX, double mouseY) {
        int hover = drag == Drag.NONE ? tabAt(mouseX, mouseY) : -1;
        int lineY = HEAD + Math.round(tabLine.to(tab.ordinal(), 20) * ROW);
        Theme.round(ctx, 6, lineY - 1, 23, 21, 5, Theme.alpha(Theme.accent(), 0.34f), Theme.alpha(Theme.accent(), 0.16f));
        Theme.round(ctx, 3, lineY + 4, 2, 11, 1, Theme.accent());
        for (Tab t : Tab.values()) {
            int y = HEAD + t.ordinal() * ROW;
            if (t.ordinal() == hover && t != tab) Theme.round(ctx, 6, y - 1, 23, 21, 5, Theme.field(false));
            ctx.drawItem(new ItemStack(t.icon), 9, y + 1);
        }
    }

    // Название вкладки под курсором, поверх строк
    private void tabName(DrawContext ctx, double mouseX, double mouseY) {
        int hover = drag == Drag.NONE ? tabAt(mouseX, mouseY) : -1;
        if (hover < 0 || Tab.values()[hover] == tab) return;
        String name = Tab.values()[hover].title;
        int w = Theme.width(name) + 12;
        MatrixStack matrices = ctx.getMatrices();
        matrices.push();
        matrices.translate(0f, 0f, 200f);
        Theme.solid(ctx, RAIL + 4, HEAD + hover * ROW + 1, w, 16);
        Theme.text(ctx, name, RAIL + 10, HEAD + hover * ROW + 5, Theme.main());
        matrices.pop();
    }

    @Override
    public void removed() {
        Hud.release();
        Config.save();
        super.removed();
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    // ---------- Строки ----------

    private abstract static class Row {
        int x;
        int y;
        int w;
        private final Theme.Smooth light = new Theme.Smooth(0);

        final void render(DrawContext ctx, boolean hover, double mouseX) {
            float glow = light.to(hover ? 1 : 0, 22);
            Theme.box(ctx, x, y, w, ROW_H, Theme.field(false));
            if (glow > 0) Theme.box(ctx, x, y, w, ROW_H, Theme.alpha(Theme.field(true), glow * 0.7f));
            draw(ctx, hover, mouseX);
        }

        abstract void draw(DrawContext ctx, boolean hover, double mouseX);

        /** true, если нужен звук клика. */
        abstract boolean click(double mouseX);

        void drag(double mouseX) {}
    }

    private final class Toggle extends Row {
        private final String name;
        private final KeyBinding key;
        private final BooleanSupplier get;
        private final Consumer<Boolean> set;
        private final Theme.Smooth position;
        private int chipX;

        Toggle(String name, KeyBinding key, BooleanSupplier get, Consumer<Boolean> set) {
            this.name = name;
            this.key = key;
            this.get = get;
            this.set = set;
            this.position = new Theme.Smooth(get.getAsBoolean() ? 1 : 0);
        }

        private boolean onChip(double mouseX) {
            return key != null && mouseX >= chipX && mouseX < x + w - 34;
        }

        @Override
        void draw(DrawContext ctx, boolean hover, double mouseX) {
            boolean on = get.getAsBoolean();
            float part = position.to(on ? 1 : 0, 20);
            Theme.text(ctx, name, x + 8, y + 6, on ? Theme.main() : Theme.muted());
            if (key != null) chipX = keyChip(ctx, key, x + w - 36, y, hover && onChip(mouseX));
            int trackX = x + w - 30;
            Theme.round(ctx, trackX, y + 4, 23, 11, 5, Theme.track());
            Theme.round(ctx, trackX, y + 4, 23, 11, 5, Theme.alpha(Theme.accent(), part));
            Theme.round(ctx, trackX + 1 + Math.round(12 * part), y + 5, 9, 9, 4, 0xFFFFFFFF, 0xFFDDE4EE);
        }

        @Override
        boolean click(double mouseX) {
            if (onChip(mouseX)) listening = key;
            else set.accept(!get.getAsBoolean());
            return true;
        }
    }

    private final class Bind extends Row {
        private final String name;
        private final KeyBinding key;

        Bind(String name, KeyBinding key) {
            this.name = name;
            this.key = key;
        }

        @Override
        void draw(DrawContext ctx, boolean hover, double mouseX) {
            Theme.text(ctx, name, x + 8, y + 6, Theme.main());
            keyChip(ctx, key, x + w - 6, y, hover);
        }

        @Override
        boolean click(double mouseX) {
            listening = key;
            return true;
        }
    }

    private static final class Action extends Row {
        private final String name;
        private final Supplier<String> value;
        private final Runnable action;
        private final boolean careful;
        private long asked;

        Action(String name, Supplier<String> value, Runnable action, boolean careful) {
            this.careful = careful;
            this.name = name;
            this.value = value;
            this.action = action;
        }

        @Override
        void draw(DrawContext ctx, boolean hover, double mouseX) {
            if (asking()) {
                Theme.box(ctx, x, y, w, ROW_H, Theme.alpha(Theme.RED, 0.3f));
                Theme.text(ctx, "Точно? Нажми ещё раз", x + 8, y + 6, Theme.main());
                return;
            }
            Theme.text(ctx, name, x + 8, y + 6, Theme.main());
            Theme.text(ctx, "›", x + w - 11, y + 6, hover ? Theme.accentText() : Theme.muted());
            String text = Theme.cut(value.get(), w - Theme.width(name) - 34);
            Theme.textRight(ctx, text, x + w - 16, y + 6, Theme.accentText());
        }

        private boolean asking() {
            return System.currentTimeMillis() - asked < 3_000;
        }

        @Override
        boolean click(double mouseX) {
            if (careful && !asking()) {
                asked = System.currentTimeMillis();
                return true;
            }
            asked = 0;
            action.run();
            return true;
        }
    }

    /** Несколько вариантов рядом, выбранный подсвечен. */
    private static final class Choice extends Row {
        private final String[] names;
        private final IntSupplier get;
        private final IntConsumer set;
        private final Theme.Smooth position;

        Choice(String[] names, IntSupplier get, IntConsumer set) {
            this.names = names;
            this.get = get;
            this.set = set;
            this.position = new Theme.Smooth(get.getAsInt());
        }

        @Override
        void draw(DrawContext ctx, boolean hover, double mouseX) {
            int part = (w - 4) / names.length;
            int chosen = x + 2 + Math.round(position.to(get.getAsInt(), 20) * part);
            Theme.box(ctx, chosen, y + 2, part, ROW_H - 4, Theme.alpha(Theme.accent(), 0.42f));
            for (int i = 0; i < names.length; i++) {
                Theme.textCenter(ctx, Theme.cut(names[i], part - 4), x + 2 + part * i + part / 2, y + 6,
                        i == get.getAsInt() ? Theme.main() : Theme.muted());
            }
        }

        @Override
        boolean click(double mouseX) {
            int picked = (int) ((mouseX - x - 2) * names.length / (w - 4));
            set.accept(Math.max(0, Math.min(names.length - 1, picked)));
            return true;
        }
    }

    private static final class Slider extends Row {
        private final String name;
        private final String unit;
        private final int min;
        private final int max;
        private final boolean rainbow;
        private final IntSupplier get;
        private final IntConsumer set;

        Slider(String name, String unit, int min, int max, boolean rainbow, IntSupplier get, IntConsumer set) {
            this.name = name;
            this.unit = unit;
            this.min = min;
            this.max = max;
            this.rainbow = rainbow;
            this.get = get;
            this.set = set;
        }

        @Override
        void draw(DrawContext ctx, boolean hover, double mouseX) {
            float part = (get.getAsInt() - min) / (float) (max - min);
            Theme.text(ctx, name, x + 8, y + 3, Theme.main());
            Theme.textRight(ctx, get.getAsInt() + unit, x + w - 8, y + 3, Theme.accentText());
            int trackW = w - 16;
            if (rainbow) {
                for (int i = 0; i < trackW; i += 3) {
                    ctx.fill(x + 8 + i, y + 14, x + 8 + Math.min(i + 3, trackW), y + 16,
                            Theme.color(i * 359 / trackW, 75));
                }
            } else {
                Theme.bar(ctx, x + 8, y + 14, trackW, part, Theme.accent());
            }
            int knob = x + 8 + Math.round((trackW - 6) * part);
            Theme.round(ctx, knob - 1, y + 11, 8, 8, 4, 0x50000000);
            Theme.round(ctx, knob, y + 12, 6, 6, 3, 0xFFFFFFFF, 0xFFDDE4EE);
        }

        @Override
        boolean click(double mouseX) {
            drag(mouseX);
            return false;
        }

        @Override
        void drag(double mouseX) {
            double part = Math.max(0, Math.min(1, (mouseX - x - 11) / (w - 22)));
            set.accept(min + (int) Math.round(part * (max - min)));
        }
    }

    /** Готовые цвета темы. */
    private static final class Swatches extends Row {
        private int at(double mouseX) {
            int index = (int) ((mouseX - x - 4) * Theme.PRESETS.length / (w - 8));
            return Math.max(0, Math.min(Theme.PRESETS.length - 1, index));
        }

        @Override
        void draw(DrawContext ctx, boolean hover, double mouseX) {
            float step = (w - 8f) / Theme.PRESETS.length;
            for (int i = 0; i < Theme.PRESETS.length; i++) {
                int hue = Theme.PRESETS[i][0];
                int saturation = Theme.PRESETS[i][1];
                int px = x + 4 + Math.round(step * i + (step - 13) / 2);
                boolean chosen = !Config.RAINBOW.on && Config.HUE.value == hue
                        && Config.SATURATION.value == saturation;
                if (chosen || hover && at(mouseX) == i) {
                    int color = chosen ? Theme.main() : Theme.muted();
                    Theme.ring(ctx, px - 2, y + 1, 17, 17, 8, color, color);
                }
                Theme.round(ctx, px, y + 3, 13, 13, 6, Theme.color(hue, saturation));
            }
        }

        @Override
        boolean click(double mouseX) {
            int[] preset = Theme.PRESETS[at(mouseX)];
            Config.HUE.set(preset[0]);
            Config.SATURATION.set(preset[1]);
            Config.RAINBOW.on = false;
            return true;
        }
    }
}
