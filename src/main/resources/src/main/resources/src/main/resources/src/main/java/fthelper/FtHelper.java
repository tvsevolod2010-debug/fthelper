package fthelper;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.narration.NarrationMessageBuilder;
import net.minecraft.client.gui.widget.PressableWidget;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.entity.projectile.thrown.EnderPearlEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

public class FtHelper implements ClientModInitializer {
    static boolean timers = true;
    static boolean own = true;
    static boolean totems = true;
    static boolean autoSwap = true;
    static boolean auction = false; // запрещено правилами FunTime

    private static boolean greeted;
    private static KeyBinding hudKey;
    private static KeyBinding swapKey;

    private static final Path FILE =
            FabricLoader.getInstance().getConfigDir().resolve("fthelper.properties");

    @Override
    public void onInitializeClient() {
        load();
        KeyBinding menuKey = key("Меню настроек", GLFW.GLFW_KEY_RIGHT_SHIFT);
        hudKey = key("Таймеры противников", GLFW.GLFW_KEY_H);
        swapKey = key("Автосвап", GLFW.GLFW_KEY_V);

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (hudKey.wasPressed()) {
                timers = !timers;
                save();
                message(mc, "Таймеры" + (timers ? ": вкл" : ": выкл"),
                        timers ? Formatting.GREEN : Formatting.RED);
            }

            AutoSwap.tick();
            boolean swap = false;
            while (swapKey.wasPressed()) swap = true;
            if (swap && autoSwap) AutoSwap.run(mc);

            boolean openMenu = false;
            while (menuKey.wasPressed()) openMenu = true;
            if (openMenu) mc.setScreen(new SettingsScreen());

            EnemyCooldowns.tick(mc);
            AuctionHighlighter.tick(mc);
        });

        // Панели можно таскать мышкой, пока открыт чат
        ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
            if (!(screen instanceof ChatScreen)) return;
            ScreenMouseEvents.allowMouseClick(screen).register((s, x, y, button) ->
                    !(button == 0 && EnemyCooldowns.grab(x, y)));
            ScreenMouseEvents.beforeMouseRelease(screen).register((s, x, y, button) ->
                    EnemyCooldowns.release());
            ScreenEvents.afterRender(screen).register((s, ctx, x, y, delta) ->
                    EnemyCooldowns.drag(ctx, x, y));
            ScreenEvents.remove(screen).register(s -> {
                EnemyCooldowns.release();
                save();
            });
        });

        ClientEntityEvents.ENTITY_LOAD.register((entity, world) -> {
            if (entity instanceof EnderPearlEntity pearl
                    && pearl.getOwner() instanceof PlayerEntity owner) {
                EnemyCooldowns.record(owner, Items.ENDER_PEARL);
            }
        });

        HudRenderCallback.EVENT.register((ctx, counter) -> EnemyCooldowns.render(ctx));

        ItemTooltipCallback.EVENT.register((stack, context, type, lines) -> {
            if (!auction) return;
            long price = AuctionHighlighter.price(stack);
            if (price <= 0) return;
            if (stack.getCount() > 1) {
                lines.add(Text.literal(String.format("За штуку: %,d", price / stack.getCount()))
                        .formatted(Formatting.GREEN));
            }
            int discount = AuctionHighlighter.discount(stack);
            if (discount > 0) {
                lines.add(Text.literal("Дешевле обычной цены на странице на " + discount + "%")
                        .formatted(Formatting.GOLD));
            }
        });

        ClientPlayConnectionEvents.JOIN.register((handler, sender, mc) -> mc.execute(() -> {
            EnemyCooldowns.clear();
            if (greeted || mc.player == null) return;
            greeted = true;
            mc.player.sendMessage(Text.literal(
                    "[FT Helper] Меню: правый Shift. Панели двигаются мышкой в чате")
                    .formatted(Formatting.AQUA), false);
        }));

        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) ->
                mc.execute(EnemyCooldowns::clear));
    }

    private static KeyBinding key(String name, int code) {
        return KeyBindingHelper.registerKeyBinding(
                new KeyBinding(name, InputUtil.Type.KEYSYM, code, "FT Helper"));
    }

    private static void message(MinecraftClient mc, String text, Formatting color) {
        if (mc.player == null) return;
        mc.player.sendMessage(Text.literal(text).formatted(color), true);
    }

    // ---------- Настройки ----------

    private static void load() {
        if (!Files.exists(FILE)) return;
        Properties p = new Properties();
        try (Reader reader = Files.newBufferedReader(FILE)) {
            p.load(reader);
            timers = Boolean.parseBoolean(p.getProperty("timers", "true"));
            own = Boolean.parseBoolean(p.getProperty("own", "true"));
            totems = Boolean.parseBoolean(p.getProperty("totems", "true"));
            autoSwap = Boolean.parseBoolean(p.getProperty("autoSwap", "true"));
            auction = Boolean.parseBoolean(p.getProperty("auctionHighlight", "false"));
            EnemyCooldowns.load(p);
            AutoSwap.sphereMode = Boolean.parseBoolean(p.getProperty("swapSphere", "false"));
            AutoSwap.first = p.getProperty("swapFirst", "");
            AutoSwap.second = p.getProperty("swapSecond", "");
            AutoSwap.setDelay(Integer.parseInt(p.getProperty("swapDelay", "40")));
        } catch (IOException | IllegalArgumentException e) {
            System.err.println("[FT Helper] Не удалось прочитать настройки: " + e);
        }
    }

    static void save() {
        Properties p = new Properties();
        p.setProperty("timers", String.valueOf(timers));
        p.setProperty("own", String.valueOf(own));
        p.setProperty("totems", String.valueOf(totems));
        p.setProperty("autoSwap", String.valueOf(autoSwap));
        p.setProperty("auctionHighlight", String.valueOf(auction));
        p.setProperty("swapSphere", String.valueOf(AutoSwap.sphereMode));
        p.setProperty("swapFirst", AutoSwap.first);
        p.setProperty("swapSecond", AutoSwap.second);
        p.setProperty("swapDelay", String.valueOf(AutoSwap.delay));
        EnemyCooldowns.store(p);
        try (Writer writer = Files.newBufferedWriter(FILE)) {
            p.store(writer, "FT Helper");
        } catch (IOException e) {
            System.err.println("[FT Helper] Не удалось сохранить настройки: " + e);
        }
    }

    // ---------- Автосвап ----------

    private static final class AutoSwap {
        private static final int OFFHAND_BUTTON = 40; // номер левой руки, не кулдаун

        static boolean sphereMode;  // false: тотем - тотем, true: сфера - тотем
        static String first = "";   // пустое имя значит "любой"
        static String second = "";
        static int delay = 40;      // КД в тиках
        private static int cooldown;

        static void tick() {
            if (cooldown > 0) cooldown--;
        }

        static void setDelay(int ticks) {
            delay = Math.max(10, Math.min(200, ticks));
        }

        static void switchMode() {
            sphereMode = !sphereMode;
            first = ""; // тип первого предмета поменялся
        }

        static void run(MinecraftClient mc) {
            ClientPlayerEntity player = mc.player;
            if (player == null || mc.interactionManager == null || player.isSpectator()) return;
            if (player.currentScreenHandler != player.playerScreenHandler) return;
            if (cooldown > 0) {
                message(mc, String.format(Locale.ROOT, "Свап через %.1fс", cooldown / 20.0),
                        Formatting.YELLOW);
                return;
            }

            int slot = target(player.getInventory(), player.getOffHandStack());
            if (slot < 0) {
                message(mc, "Автосвап: нет подходящего предмета", Formatting.RED);
                return;
            }

            // В окне инвентаря хотбар занимает слоты 36-44
            int screenSlot = slot < 9 ? slot + 36 : slot;
            mc.interactionManager.clickSlot(player.playerScreenHandler.syncId, screenSlot,
                    OFFHAND_BUTTON, SlotActionType.SWAP, player);
            cooldown = delay;
            message(mc, "В руке: " + name(player.getOffHandStack()), Formatting.AQUA);
        }

        private static int target(PlayerInventory inventory, ItemStack hand) {
            boolean handFirst = isFirst(hand);
            boolean handSecond = isSecond(hand);
            if (handFirst && handSecond) {
                // Тотем на тотем: сначала ищем с другим названием, потом с другими чарами
                Predicate<ItemStack> any = s -> isFirst(s) || isSecond(s);
                int slot = find(inventory, any.and(s -> !name(s).equals(name(hand))));
                return slot >= 0 ? slot : find(inventory,
                        any.and(s -> !ItemStack.areItemsAndComponentsEqual(s, hand)));
            }
            if (handFirst) return find(inventory, AutoSwap::isSecond);
            int slot = find(inventory, AutoSwap::isFirst);
            return slot >= 0 || handSecond ? slot : find(inventory, AutoSwap::isSecond);
        }

        // Среди голов сначала берём ту, где в названии есть "сфера"
        private static int find(PlayerInventory inventory, Predicate<ItemStack> filter) {
            int fallback = -1;
            for (int i = 0; i < 36; i++) {
                ItemStack stack = inventory.getStack(i);
                if (!filter.test(stack)) continue;
                if (!isSphere(stack)
                        || name(stack).toLowerCase(Locale.ROOT).contains("сфер")) return i;
                if (fallback < 0) fallback = i;
            }
            return fallback;
        }

        private static boolean isFirst(ItemStack stack) {
            return isFirstType(stack) && (first.isEmpty() || first.equals(name(stack)));
        }

        private static boolean isSecond(ItemStack stack) {
            return isTotem(stack) && (second.isEmpty() || second.equals(name(stack)));
        }

        static boolean isFirstType(ItemStack stack) {
            return sphereMode ? isSphere(stack) : isTotem(stack);
        }

        static boolean isTotem(ItemStack stack) {
            return stack.isOf(Items.TOTEM_OF_UNDYING)
                    && (stack.hasEnchantments() || stack.hasGlint());
        }

        private static boolean isSphere(ItemStack stack) {
            return stack.isOf(Items.PLAYER_HEAD);
        }

        private static String name(ItemStack stack) {
            return stack.getName().getString();
        }

        // Следующий вариант из инвентаря: любой, потом названия по порядку
        static String next(String current, Predicate<ItemStack> type) {
            Set<String> names = new LinkedHashSet<>();
            names.add("");
            ClientPlayerEntity player = MinecraftClient.getInstance().player;
            if (player != null) {
                if (type.test(player.getOffHandStack())) names.add(name(player.getOffHandStack()));
                for (int i = 0; i < 36; i++) {
                    ItemStack stack = player.getInventory().getStack(i);
                    if (type.test(stack)) names.add(name(stack));
                }
            }
            List<String> list = new ArrayList<>(names);
            return list.get((list.indexOf(current) + 1) % list.size());
        }
    }

    // ---------- Меню ----------

    private abstract static class GlassScreen extends Screen {
        final int panelW;
        final int panelH;
        int left;
        int top;

        GlassScreen(String title, int panelW, int panelH) {
            super(Text.literal(title));
            this.panelW = panelW;
            this.panelH = panelH;
        }

        @Override
        protected void init() {
            left = (width - panelW) / 2;
            top = (height - panelH) / 2;
        }

        void toggle(int x, int y, int w, String name, KeyBinding key,
                    BooleanSupplier get, Consumer<Boolean> set) {
            addDrawableChild(new Switch(x, y, w, name, key, get, set));
        }

        void button(int x, int y, int w, Supplier<String> name, Runnable action) {
            addDrawableChild(new GlassButton(x, y, w, name, action));
        }

        @Override
        public void renderBackground(DrawContext ctx, int mouseX, int mouseY, float delta) {
            super.renderBackground(ctx, mouseX, mouseY, delta);
            glass(ctx, left, top, panelW, panelH);
        }

        @Override
        public void removed() {
            save();
            super.removed();
        }

        @Override
        public boolean shouldPause() {
            return false;
        }
    }

    private static class SettingsScreen extends GlassScreen {
        private static final int ROW = 23;

        SettingsScreen() {
            super("FT Helper", 250, 200);
        }

        @Override
        protected void init() {
            super.init();
            int x = left + 12;
            int y = top + 42;
            int w = panelW - 24;
            toggle(x, y, w, "Таймеры противников", hudKey, () -> timers, v -> timers = v);
            toggle(x, y + ROW, w, "Мои кулдауны", null, () -> own, v -> own = v);
            toggle(x, y + ROW * 2, w, "Счётчик тотемов", null, () -> totems, v -> totems = v);
            toggle(x, y + ROW * 3, w - 84, "Автосвап", swapKey, () -> autoSwap, v -> autoSwap = v);
            button(x + w - 80, y + ROW * 3, 80, () -> "Настроить",
                    () -> MinecraftClient.getInstance().setScreen(new SwapScreen(this)));
            toggle(x, y + ROW * 4, w, "Аукцион (риск бана)", null, () -> auction, v -> auction = v);

            int half = (w - 6) / 2;
            button(x, top + 168, half, () -> "Сбросить панели", EnemyCooldowns::resetLayout);
            button(x + w - half, top + 168, half, () -> "Готово", this::close);
        }

        @Override
        public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
            super.render(ctx, mouseX, mouseY, delta);
            ctx.drawCenteredTextWithShadow(textRenderer, "FT Helper",
                    width / 2, top + 11, 0xFF8FE3FF);
            ctx.drawCenteredTextWithShadow(textRenderer, "Панели двигаются мышкой в чате",
                    width / 2, top + 25, 0xFFC4CCD6);
        }
    }

    private static class SwapScreen extends GlassScreen {
        private final Screen parent;
        private boolean listening; // ждём нажатия новой кнопки

        SwapScreen(Screen parent) {
            super("Автосвап", 250, 188);
            this.parent = parent;
        }

        @Override
        protected void init() {
            super.init();
            int x = left + 12;
            int w = panelW - 24;
            button(x, top + 30, w,
                    () -> "Режим: " + (AutoSwap.sphereMode ? "Сфера - Тотем" : "Тотем - Тотем"),
                    AutoSwap::switchMode);
            button(x, top + 53, w, this::keyLabel, () -> listening = true);
            button(x, top + 76, w,
                    () -> (AutoSwap.sphereMode ? "Сфера: " : "Тотем 1: ")
                            + (AutoSwap.first.isEmpty()
                            ? (AutoSwap.sphereMode ? "любая" : "любой") : AutoSwap.first),
                    () -> AutoSwap.first = AutoSwap.next(AutoSwap.first, AutoSwap::isFirstType));
            button(x, top + 99, w,
                    () -> (AutoSwap.sphereMode ? "Тотем: " : "Тотем 2: ")
                            + (AutoSwap.second.isEmpty() ? "любой" : AutoSwap.second),
                    () -> AutoSwap.second = AutoSwap.next(AutoSwap.second, AutoSwap::isTotem));
            button(x, top + 126, 24, () -> "-", () -> AutoSwap.setDelay(AutoSwap.delay - 5));
            button(x + w - 24, top + 126, 24, () -> "+",
                    () -> AutoSwap.setDelay(AutoSwap.delay + 5));
            button(x, top + 156, w, () -> "Назад", this::close);
        }

        private String keyLabel() {
            if (listening) return "§eНажми кнопку, Esc уберёт бинд";
            if (swapKey.isUnbound()) return "Кнопка: не выбрана";
            String name = swapKey.getBoundKeyLocalizedText().getString();
            for (KeyBinding other : MinecraftClient.getInstance().options.allKeys) {
                if (other != swapKey && swapKey.equals(other)) {
                    return "§cКнопка: " + name + " (уже занята)";
                }
            }
            return "Кнопка: " + name;
        }

        private void bind(InputUtil.Key key) {
            swapKey.setBoundKey(key);
            KeyBinding.updateKeysByCode();
            MinecraftClient.getInstance().options.write();
            listening = false;
        }

        @Override
        public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
            if (listening) {
                bind(keyCode == GLFW.GLFW_KEY_ESCAPE
                        ? InputUtil.UNKNOWN_KEY : InputUtil.fromKeyCode(keyCode, scanCode));
                return true;
            }
            return super.keyPressed(keyCode, scanCode, modifiers);
        }

        @Override
        public boolean mouseClicked(double mouseX, double mouseY, int button) {
            if (listening) {
                if (button == 0) listening = false; // левый клик отменяет выбор
                else bind(InputUtil.Type.MOUSE.createFromCode(button));
                return true;
            }
            return super.mouseClicked(mouseX, mouseY, button);
        }

        @Override
        public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
            super.render(ctx, mouseX, mouseY, delta);
            ctx.drawCenteredTextWithShadow(textRenderer, "Автосвап",
                    width / 2, top + 12, 0xFF8FE3FF);
            ctx.drawCenteredTextWithShadow(textRenderer,
                    String.format(Locale.ROOT, "КД: %d тиков (%.2fс)",
                            AutoSwap.delay, AutoSwap.delay / 20.0),
                    width / 2, top + 132, 0xFFFFFFFF);
        }

        @Override
        public void close() {
            MinecraftClient.getInstance().setScreen(parent);
        }
    }

    private static class Switch extends PressableWidget {
        private final String name;
        private final KeyBinding key;
        private final BooleanSupplier get;
        private final Consumer<Boolean> set;
        private float position;

        Switch(int x, int y, int width, String name, KeyBinding key,
               BooleanSupplier get, Consumer<Boolean> set) {
            super(x, y, width, 20, Text.literal(name));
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
            TextRenderer font = MinecraftClient.getInstance().textRenderer;
            boolean on = get.getAsBoolean();
            position += ((on ? 1 : 0) - position) * Math.min(1, delta * 0.6f);

            int x = getX();
            int y = getY();
            box(ctx, x, y, getWidth(), 20, isSelected() ? 0x48FFFFFF : 0x20FFFFFF);
            ctx.drawTextWithShadow(font, name, x + 8, y + 6, 0xFFFFFFFF);
            int trackX = x + getWidth() - 34;
            if (key != null) {
                int bindX = x + 14 + font.getWidth(name);
                String bind = "[" + key.getBoundKeyLocalizedText().getString() + "]";
                ctx.drawTextWithShadow(font, font.trimToWidth(bind, trackX - bindX - 4),
                        bindX, y + 6, 0xFF8FE3FF);
            }

            box(ctx, trackX, y + 4, 26, 12, on ? 0xFF3FB6DC : 0x70202838);
            int knobX = trackX + 1 + Math.round(14 * position);
            box(ctx, knobX, y + 5, 10, 10, 0xFFFFFFFF);
        }

        @Override
        protected void appendClickableNarrations(NarrationMessageBuilder builder) {
            appendDefaultNarrations(builder);
        }
    }

    private static class GlassButton extends PressableWidget {
        private final Supplier<String> name;
        private final Runnable action;

        GlassButton(int x, int y, int width, Supplier<String> name, Runnable action) {
            super(x, y, width, 20, Text.literal(name.get()));
            this.name = name;
            this.action = action;
        }

        @Override
        public void onPress() {
            action.run();
        }

        @Override
        protected void renderWidget(DrawContext ctx, int mouseX, int mouseY, float delta) {
            TextRenderer font = MinecraftClient.getInstance().textRenderer;
            box(ctx, getX(), getY(), getWidth(), 20, isSelected() ? 0x903FB6DC : 0x38FFFFFF);
            ctx.drawCenteredTextWithShadow(font, font.trimToWidth(name.get(), getWidth() - 8),
                    getX() + getWidth() / 2, getY() + 6, 0xFFFFFFFF);
        }

        @Override
        protected void appendClickableNarrations(NarrationMessageBuilder builder) {
            appendDefaultNarrations(builder);
        }
    }

    // Прямоугольник со слегка скруглёнными углами
    private static void box(DrawContext ctx, int x, int y, int w, int h, int color) {
        ctx.fill(x + 2, y, x + w - 2, y + 1, color);
        ctx.fill(x + 1, y + 1, x + w - 1, y + 2, color);
        ctx.fill(x, y + 2, x + w, y + h - 2, color);
        ctx.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, color);
        ctx.fill(x + 2, y + h - 1, x + w - 2, y + h, color);
    }

    private static void glass(DrawContext ctx, int x, int y, int w, int h) {
        box(ctx, x - 1, y - 1, w + 2, h + 2, 0x40000000);
        box(ctx, x, y, w, h, 0x90343E52);
        ctx.fillGradient(x + 1, y + 2, x + w - 1, y + h / 2, 0x30FFFFFF, 0x00FFFFFF);
        ctx.fill(x + 2, y, x + w - 2, y + 1, 0xA0FFFFFF);
        ctx.fillGradient(x, y + 2, x + 1, y + h - 2, 0x70FFFFFF, 0x20FFFFFF);
        ctx.fillGradient(x + w - 1, y + 2, x + w, y + h - 2, 0x70FFFFFF, 0x20FFFFFF);
        ctx.fill(x + 2, y + h - 1, x + w - 2, y + h, 0x38FFFFFF);
    }
}
