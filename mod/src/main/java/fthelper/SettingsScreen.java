package fthelper;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.narration.NarrationMessageBuilder;
import net.minecraft.client.gui.widget.PressableWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/** Меню на правый Shift. */
final class SettingsScreen extends Screen {
    private static final int W = 344;
    private static final int H = 232;
    private static final int SIDE = 92;
    private static final int ROW = 22;
    private static final String[] TABS = {"Панели", "Цель", "Автосвап", "Аукцион", "Полезное", "Тема"};
    private static final int BUDGET_LENGTH = 12;
    private static int tab; // помним последнюю вкладку

    private int left;
    private int top;
    private int contentX;
    private int contentW;
    private int wide;
    private KeyBinding listening; // ждём новую кнопку
    private boolean typing;       // вводим бюджет

    SettingsScreen() {
        super(Text.literal("FT Helper"));
    }

    @Override
    protected void init() {
        wide = Math.min(W, width - 4);
        left = (width - wide) / 2;
        top = Math.max(2, (height - H) / 2);
        contentX = left + SIDE + 8;
        contentW = wide - SIDE - 16;
        listening = null;
        typing = false;

        for (int i = 0; i < TABS.length; i++) {
            int index = i;
            addDrawableChild(new GlassButton(left + 8, top + 34 + i * ROW, SIDE - 14,
                    () -> TABS[index], () -> open(index), () -> tab == index));
        }
        addDrawableChild(new GlassButton(left + 8, top + H - 28, SIDE - 14,
                () -> "Готово", this::close, () -> false));

        switch (tab) {
            case 0 -> panels();
            case 1 -> target();
            case 2 -> swap();
            case 3 -> auction();
            case 4 -> useful();
            default -> theme();
        }
    }

    private int row(int index) {
        return top + 28 + index * ROW;
    }

    private void open(int index) {
        tab = index;
        clearAndInit();
    }

    // ---------- Вкладки ----------

    private void panels() {
        toggle(0, "FPS, пинг, время", null, Config.INFO);
        toggle(1, "Координаты", null, Config.COORDS);
        toggle(2, "Мои тотемы", null, Config.TOTEMS);
        toggle(3, "Мои расходники", null, Config.SUPPLIES);
        toggle(4, "Прочность брони", null, Config.ARMOR);
        toggle(5, "Мои эффекты", null, Config.EFFECTS);
        slider(6, "Размер всех", "%", 50, 200, false, Hud::getScale, Hud::setScale);
        button(7, () -> "Сбросить место и размер", Hud::resetLayout);
    }

    private void target() {
        toggle(0, "Кулдауны цели", FtHelper.hudKey, Config.TIMERS);
        toggle(1, "Снятые тотемы", null, Config.POPS);
        bind(2, "Кнопка", FtHelper.hudKey);
        button(3, () -> "Забыть длительности (" + Target.learned() + ")", Target::forget);
    }

    private void swap() {
        toggle(0, "Автосвап", FtHelper.swapKey, Config.SWAP);
        button(1, () -> "Режим: " + (Config.SWAP_SPHERE.on ? "Сфера - Тотем" : "Тотем - Тотем"),
                AutoSwap::switchMode);
        bind(2, "Кнопка", FtHelper.swapKey);
        button(3, () -> (Config.SWAP_SPHERE.on ? "Сфера: " : "Тотем 1: ")
                        + (Config.SWAP_FIRST.value.isEmpty()
                        ? (Config.SWAP_SPHERE.on ? "любая" : "любой") : Config.SWAP_FIRST.value),
                () -> Config.SWAP_FIRST.value =
                        AutoSwap.next(Config.SWAP_FIRST.value, AutoSwap::isFirstType));
        button(4, () -> (Config.SWAP_SPHERE.on ? "Тотем: " : "Тотем 2: ")
                        + (Config.SWAP_SECOND.value.isEmpty() ? "любой" : Config.SWAP_SECOND.value),
                () -> Config.SWAP_SECOND.value =
                        AutoSwap.next(Config.SWAP_SECOND.value, AutoSwap::isTotem));
        slider(5, "Остановка на бегу", " тик.", Config.SWAP_PAUSE);
    }

    private void auction() {
        toggle(0, "Помощник на /ah", null, Config.AUCTION);
        button(1, () -> "Показывать: " + Config.auctionMode().title,
                () -> Config.AH_MODE.set(Config.auctionMode().next().ordinal()));
        toggle(2, "Ценники на предметах", null, Config.AH_TAGS);
        toggle(3, "Не советовать битое", null, Config.AH_SKIP_WORN);
        toggle(4, "Звук на выгодный лот", null, Config.AH_SOUND);
        slider(5, "Звук, если дешевле на", "%", Config.AH_ALERT);
        button(6, this::budgetLabel, () -> typing = true);
        button(7, () -> "Забыть цены (" + Auction.MEMORY.size() + " предм.)", () -> {
            Auction.MEMORY.clear();
            Auction.saveMemory();
        });
        button(8, () -> "Скопировать отчёт о ценах", Auction::copyReport);
    }

    private void useful() {
        toggle(0, "Зум", FtHelper.zoomKey, Config.ZOOM);
        slider(1, "Сила зума", "x", Config.ZOOM_POWER);
        addDrawableChild(new Switch(contentX, row(2), contentW, "Полная яркость", FtHelper.brightKey,
                Config.BRIGHT::get, Visuals::setBright));
        bind(3, "Зум", FtHelper.zoomKey);
        bind(4, "Яркость", FtHelper.brightKey);
        bind(5, "Найти на /ah", FtHelper.searchKey);
        bind(6, "Продать из руки", FtHelper.sellKey);
        toggle(7, "Уведомления", null, Config.TOASTS);
    }

    private void theme() {
        int count = Theme.PRESETS.length;
        int size = (contentW - (count - 1) * 3) / count;
        for (int i = 0; i < count; i++) {
            addDrawableChild(new Swatch(contentX + i * (size + 3), row(0), size,
                    Theme.PRESETS[i][0], Theme.PRESETS[i][1]));
        }
        slider(1, "Цвет", "", 0, 359, true, Config.HUE::get, Config.HUE::set);
        slider(2, "Насыщенность", "%", Config.SATURATION);
        slider(3, "Плотность стекла", "%", Config.OPACITY);
        slider(4, "Скругление", "", Config.RADIUS);
        button(5, () -> "Стекло: " + (Config.LIGHT.on ? "светлое" : "тёмное"),
                () -> Config.LIGHT.on = !Config.LIGHT.on);
    }

    private String hint() {
        return switch (tab) {
            case 0 -> "Открой чат: там панели двигаются мышкой";
            case 1 -> "Цель: кого ударил или на кого смотришь";
            case 2 -> "Не свапает на бегу? Добавь тики";
            case 4 -> "Поиск работает и на предмете под курсором";
            case 5 -> "Меняется сразу, можно смотреть вживую";
            default -> "";
        };
    }

    // ---------- Строки меню ----------

    private void toggle(int row, String name, KeyBinding key, Config.Flag flag) {
        addDrawableChild(new Switch(contentX, row(row), contentW, name, key, flag::get, flag::set));
    }

    private void button(int row, Supplier<String> name, Runnable action) {
        addDrawableChild(new GlassButton(contentX, row(row), contentW, name, action, () -> false));
    }

    private void slider(int row, String name, String unit, Config.Number number) {
        slider(row, name, unit, number.min, number.max, false, number::get, number::set);
    }

    private void slider(int row, String name, String unit, int min, int max, boolean rainbow,
                        IntSupplier get, IntConsumer set) {
        addDrawableChild(new GlassSlider(contentX, row(row), contentW, name, unit, min, max, rainbow, get, set));
    }

    private void bind(int row, String name, KeyBinding key) {
        button(row, () -> keyLabel(name, key), () -> listening = key);
    }

    private String keyLabel(String name, KeyBinding key) {
        if (listening == key) return "Нажми кнопку (Esc: убрать)";
        if (key.isUnbound()) return name + ": не выбрана";
        String bound = key.getBoundKeyLocalizedText().getString();
        for (KeyBinding other : MinecraftClient.getInstance().options.allKeys) {
            if (other != key && key.equals(other)) return "§c" + name + ": " + bound + " (занята)";
        }
        return name + ": " + bound;
    }

    private String budgetLabel() {
        String text = Config.AH_BUDGET.value;
        if (typing) return "Бюджет: " + text + (System.currentTimeMillis() / 500 % 2 == 0 ? "_" : " ");
        if (text.isEmpty()) return "Бюджет: любой (500к, 1.5кк)";
        long value = PriceParser.budget(text);
        return value > 0 ? "Бюджет: " + PriceParser.full(value) : "§cБюджет: не понял «" + text + "»";
    }

    private void setKey(InputUtil.Key key) {
        listening.setBoundKey(key);
        KeyBinding.updateKeysByCode();
        MinecraftClient.getInstance().options.write();
        listening = null;
    }

    // ---------- Ввод ----------

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (listening != null) {
            setKey(keyCode == GLFW.GLFW_KEY_ESCAPE
                    ? InputUtil.UNKNOWN_KEY : InputUtil.fromKeyCode(keyCode, scanCode));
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

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (listening != null) {
            if (button == 0) listening = null; // левый клик отменяет выбор
            else setKey(InputUtil.Type.MOUSE.createFromCode(button));
            return true;
        }
        typing = false;
        return super.mouseClicked(mouseX, mouseY, button);
    }

    // ---------- Рисование ----------

    @Override
    public void renderBackground(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.renderBackground(ctx, mouseX, mouseY, delta);
        Theme.glass(ctx, left, top, wide, H);
        ctx.fillGradient(left + SIDE, top + 10, left + SIDE + 1, top + H - 10,
                Theme.alpha(Theme.accent(), 0.6f), Theme.alpha(Theme.accent(), 0.1f));
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        Theme.round(ctx, left + 10, top + 11, 17, 12, 3, Theme.accent());
        ctx.drawText(textRenderer, "FT", left + 13, top + 13, 0xFF101722, false);
        Theme.text(ctx, "Helper", left + 31, top + 13, Theme.main());
        Theme.text(ctx, TABS[tab], contentX + 2, top + 13, Theme.accentText());
        String hint = hint();
        if (!hint.isEmpty()) {
            Theme.text(ctx, Theme.cut(hint, contentW), contentX + 2, top + H - 17, Theme.muted());
        }
        if (tab == 3) {
            Theme.textRight(ctx, "форум: под запретом", left + wide - 10, top + 13, Theme.strong(Theme.RED));
        }
    }

    @Override
    public void removed() {
        Config.save();
        super.removed();
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    // ---------- Кнопки ----------

    private abstract static class GlassWidget extends PressableWidget {
        GlassWidget(int x, int y, int width, String name) {
            super(x, y, width, 20, Text.literal(name));
        }

        @Override
        protected void appendClickableNarrations(NarrationMessageBuilder builder) {
            appendDefaultNarrations(builder);
        }
    }

    private static final class Switch extends GlassWidget {
        private final String name;
        private final KeyBinding key;
        private final BooleanSupplier get;
        private final Consumer<Boolean> set;
        private float position;

        Switch(int x, int y, int width, String name, KeyBinding key,
               BooleanSupplier get, Consumer<Boolean> set) {
            super(x, y, width, name);
            this.name = name;
            this.key = key;
            this.get = get;
            this.set = set;
            this.position = get.getAsBoolean() ? 1 : 0;
        }

        @Override
        public void onPress() {
            set.accept(!get.getAsBoolean());
        }

        @Override
        protected void renderWidget(DrawContext ctx, int mouseX, int mouseY, float delta) {
            boolean on = get.getAsBoolean();
            position += ((on ? 1 : 0) - position) * Math.min(1, delta * 0.6f);
            int x = getX();
            int y = getY();
            int trackX = x + getWidth() - 34;
            Theme.box(ctx, x, y, getWidth(), 20, Theme.field(isSelected()));
            Theme.text(ctx, name, x + 8, y + 6, Theme.main());
            if (key != null && !key.isUnbound()) {
                String bind = key.getBoundKeyLocalizedText().getString();
                int bindX = x + 14 + Theme.width(name);
                if (trackX - bindX > 24) {
                    bind = Theme.cut(bind, trackX - bindX - 14);
                    Theme.box(ctx, bindX, y + 4, Theme.width(bind) + 7, 12, Theme.field(true));
                    Theme.text(ctx, bind, bindX + 4, y + 6, Theme.accentText());
                }
            }
            Theme.round(ctx, trackX, y + 4, 26, 12, 6, on ? Theme.accent() : 0x70202838);
            Theme.round(ctx, trackX + 1 + Math.round(14 * position), y + 5, 10, 10, 5, 0xFFFFFFFF);
        }
    }

    private static final class GlassButton extends GlassWidget {
        private final Supplier<String> name;
        private final Runnable action;
        private final BooleanSupplier chosen;

        GlassButton(int x, int y, int width, Supplier<String> name, Runnable action, BooleanSupplier chosen) {
            super(x, y, width, name.get());
            this.name = name;
            this.action = action;
            this.chosen = chosen;
        }

        @Override
        public void onPress() {
            action.run();
        }

        @Override
        protected void renderWidget(DrawContext ctx, int mouseX, int mouseY, float delta) {
            int x = getX();
            int y = getY();
            Theme.box(ctx, x, y, getWidth(), 20, Theme.field(isSelected()));
            if (chosen.getAsBoolean()) {
                Theme.box(ctx, x, y, getWidth(), 20, Theme.alpha(Theme.accent(), 0.38f));
                Theme.round(ctx, x, y + 4, 2, 12, 1, Theme.accent());
            }
            Theme.textCenter(ctx, Theme.cut(name.get(), getWidth() - 8), x + getWidth() / 2, y + 6, Theme.main());
        }
    }

    private static final class Swatch extends GlassWidget {
        private final int hue;
        private final int saturation;

        Swatch(int x, int y, int size, int hue, int saturation) {
            super(x, y, size, "Цвет темы");
            this.hue = hue;
            this.saturation = saturation;
        }

        @Override
        public void onPress() {
            Config.HUE.set(hue);
            Config.SATURATION.set(saturation);
        }

        @Override
        protected void renderWidget(DrawContext ctx, int mouseX, int mouseY, float delta) {
            boolean chosen = Config.HUE.value == hue && Config.SATURATION.value == saturation;
            Theme.round(ctx, getX(), getY(), getWidth(), 18, 5, Theme.color(hue, saturation));
            if (chosen || isSelected()) {
                Theme.ring(ctx, getX() - 1, getY() - 1, getWidth() + 2, 20, 6,
                        chosen ? Theme.main() : Theme.muted(), chosen ? Theme.main() : Theme.muted());
            }
        }
    }

    private static final class GlassSlider extends SliderWidget {
        private final String name;
        private final String unit;
        private final int min;
        private final int max;
        private final boolean rainbow;
        private final IntSupplier get;
        private final IntConsumer set;

        GlassSlider(int x, int y, int width, String name, String unit, int min, int max,
                    boolean rainbow, IntSupplier get, IntConsumer set) {
            super(x, y, width, 20, Text.literal(name), 0);
            this.name = name;
            this.unit = unit;
            this.min = min;
            this.max = max;
            this.rainbow = rainbow;
            this.get = get;
            this.set = set;
            this.value = fraction();
        }

        private double fraction() {
            return (get.getAsInt() - min) / (double) (max - min);
        }

        @Override
        protected void updateMessage() {
            setMessage(Text.literal(name + ": " + get.getAsInt() + unit));
        }

        @Override
        protected void applyValue() {
            set.accept(min + (int) Math.round(value * (max - min)));
        }

        @Override
        public void renderWidget(DrawContext ctx, int mouseX, int mouseY, float delta) {
            value = fraction(); // цвет могли поменять готовым образцом
            int x = getX();
            int y = getY();
            int w = getWidth();
            Theme.box(ctx, x, y, w, 20, Theme.field(isSelected()));
            Theme.text(ctx, name, x + 8, y + 4, Theme.main());
            Theme.textRight(ctx, get.getAsInt() + unit, x + w - 8, y + 4, Theme.accentText());

            int trackW = w - 16;
            int knob = x + 8 + (int) Math.round((trackW - 6) * value);
            if (rainbow) {
                for (int i = 0; i < trackW; i += 4) {
                    ctx.fill(x + 8 + i, y + 15, x + 8 + Math.min(i + 4, trackW), y + 17,
                            Theme.color(i * 359 / trackW, 80));
                }
            } else {
                Theme.bar(ctx, x + 8, y + 15, trackW, (knob + 3 - x - 8) / (float) trackW, Theme.accent());
            }
            Theme.round(ctx, knob, y + 13, 6, 6, 3, 0xFFFFFFFF);
        }
    }
}
