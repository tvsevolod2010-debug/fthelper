package fthelper;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.client.gui.screen.narration.NarrationMessageBuilder;
import net.minecraft.client.gui.widget.PressableWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.entity.projectile.thrown.EnderPearlEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Field;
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
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

public class FtHelper implements ClientModInitializer {
    static boolean timers = true;
    static boolean pops = true;
    static boolean totems = true;
    static boolean swapPanel = true;
    static boolean autoSwap = true;
    static boolean auction = true; // на FunTime за это могут забанить

    // Для панели "Следующий свап"
    static ItemStack swapNext = ItemStack.EMPTY;
    static boolean swapReady;

    private static boolean greeted;
    private static boolean swapHeld;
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

        ClientTickEvents.START_CLIENT_TICK.register(AutoSwap::holdStill);

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (hudKey.wasPressed()) {
                timers = !timers;
                save();
                message(mc, "Кулдауны цели" + (timers ? ": вкл" : ": выкл"),
                        timers ? Formatting.GREEN : Formatting.RED);
            }

            AutoSwap.tick(mc);
            // Одно нажатие = один свап, удержание не спамит
            boolean swap = false;
            while (swapKey.wasPressed()) swap = true;
            if (swap && !swapHeld && autoSwap) AutoSwap.press(mc);
            swapHeld = swapKey.isPressed();
            AutoSwap.refresh(mc);

            boolean openMenu = false;
            while (menuKey.wasPressed()) openMenu = true;
            if (openMenu) mc.setScreen(new SettingsScreen());

            EnemyCooldowns.tick(mc);
            AuctionHighlighter.tick(mc);
        });

        ClientSendMessageEvents.COMMAND.register(AuctionHighlighter::onCommand);

        ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
            if (screen instanceof GenericContainerScreen) {
                ScreenEvents.afterRender(screen).register((s, ctx, x, y, delta) ->
                        AuctionHighlighter.overlay(ctx, mc));
            }
            // В чате панели двигаются мышкой, а колёсико меняет размер
            if (screen instanceof ChatScreen) {
                ScreenMouseEvents.allowMouseClick(screen).register((s, x, y, button) ->
                        !(button == 0 && EnemyCooldowns.grab(x, y)));
                ScreenMouseEvents.allowMouseScroll(screen).register(
                        (s, x, y, horizontal, vertical) -> !EnemyCooldowns.resize(x, y, vertical));
                ScreenMouseEvents.beforeMouseRelease(screen).register((s, x, y, button) ->
                        EnemyCooldowns.release());
                ScreenEvents.afterRender(screen).register((s, ctx, x, y, delta) ->
                        EnemyCooldowns.drag(ctx, x, y));
                ScreenEvents.remove(screen).register(s -> {
                    EnemyCooldowns.release();
                    save();
                });
            }
        });

        AttackEntityCallback.EVENT.register((player, world, hand, entity, hit) -> {
            if (player == MinecraftClient.getInstance().player
                    && entity instanceof PlayerEntity enemy) {
                EnemyCooldowns.hit(enemy);
            }
            return ActionResult.PASS;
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
            mc.player.sendMessage(Text.literal("[FT Helper] Меню: правый Shift")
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

    private static boolean flag(Properties p, String name) {
        return Boolean.parseBoolean(p.getProperty(name, "true"));
    }

    private static void load() {
        if (!Files.exists(FILE)) return;
        Properties p = new Properties();
        try (Reader reader = Files.newBufferedReader(FILE)) {
            p.load(reader);
        } catch (IOException | IllegalArgumentException e) {
            System.err.println("[FT Helper] Не удалось прочитать настройки: " + e);
            return;
        }
        timers = flag(p, "timers");
        pops = flag(p, "pops");
        totems = flag(p, "totems");
        swapPanel = flag(p, "swapPanel");
        autoSwap = flag(p, "autoSwap");
        auction = flag(p, "auctionOn");
        AutoSwap.sphereMode = Boolean.parseBoolean(p.getProperty("swapSphere", "false"));
        AutoSwap.first = p.getProperty("swapFirst", "");
        AutoSwap.second = p.getProperty("swapSecond", "");
        AutoSwap.pause = MathHelper.clamp(EnemyCooldowns.number(p, "swapPause", 2), 1, 6);
        Theme.hue = MathHelper.clamp(EnemyCooldowns.number(p, "themeHue", 195), 0, 359);
        Theme.saturation = MathHelper.clamp(EnemyCooldowns.number(p, "themeSaturation", 45), 0, 100);
        Theme.opacity = MathHelper.clamp(EnemyCooldowns.number(p, "themeOpacity", 60), 20, 100);
        Theme.light = Boolean.parseBoolean(p.getProperty("themeLight", "false"));
        EnemyCooldowns.load(p);
    }

    static void save() {
        Properties p = new Properties();
        p.setProperty("timers", String.valueOf(timers));
        p.setProperty("pops", String.valueOf(pops));
        p.setProperty("totems", String.valueOf(totems));
        p.setProperty("swapPanel", String.valueOf(swapPanel));
        p.setProperty("autoSwap", String.valueOf(autoSwap));
        p.setProperty("auctionOn", String.valueOf(auction));
        p.setProperty("swapSphere", String.valueOf(AutoSwap.sphereMode));
        p.setProperty("swapFirst", AutoSwap.first);
        p.setProperty("swapSecond", AutoSwap.second);
        p.setProperty("swapPause", String.valueOf(AutoSwap.pause));
        p.setProperty("themeHue", String.valueOf(Theme.hue));
        p.setProperty("themeSaturation", String.valueOf(Theme.saturation));
        p.setProperty("themeOpacity", String.valueOf(Theme.opacity));
        p.setProperty("themeLight", String.valueOf(Theme.light));
        EnemyCooldowns.store(p);
        try (Writer writer = Files.newBufferedWriter(FILE)) {
            p.store(writer, "FT Helper");
        } catch (IOException e) {
            System.err.println("[FT Helper] Не удалось сохранить настройки: " + e);
        }
    }

    // ---------- Автосвап ----------

    private static final class AutoSwap {
        private static final int OFFHAND_BUTTON = 40; // номер левой руки

        static boolean sphereMode;  // false: тотем - тотем, true: сфера - тотем
        static String first = "";   // пустое имя значит "любой"
        static String second = "";
        static int pause = 2;       // на сколько тиков остановиться на бегу
        private static int waiting; // сколько тиков остановки осталось
        private static Field selectedField;

        static void switchMode() {
            sphereMode = !sphereMode;
            first = ""; // тип первого предмета поменялся
        }

        static void refresh(MinecraftClient mc) {
            swapNext = ItemStack.EMPTY;
            swapReady = false;
            if (mc.player == null || !autoSwap) return;
            int slot = target(mc.player.getInventory(), mc.player.getOffHandStack());
            if (slot < 0) return;
            swapNext = mc.player.getInventory().getStack(slot);
            swapReady = true;
        }

        private static KeyBinding[] moveKeys(MinecraftClient mc) {
            return new KeyBinding[]{mc.options.forwardKey, mc.options.backKey,
                    mc.options.leftKey, mc.options.rightKey, mc.options.jumpKey};
        }

        // Начало тика: пока идёт остановка, держим кнопки движения отпущенными
        static void holdStill(MinecraftClient mc) {
            if (waiting == 0) return;
            for (KeyBinding key : moveKeys(mc)) key.setPressed(false);
        }

        // Конец тика: остановка закончилась, меняем предмет и бежим дальше
        static void tick(MinecraftClient mc) {
            if (waiting == 0 || --waiting > 0) return;
            swap(mc);
            if (mc.currentScreen == null) {
                for (KeyBinding key : moveKeys(mc)) key.setPressed(isHeld(mc, key));
            }
        }

        // Зажата ли кнопка на самом деле
        private static boolean isHeld(MinecraftClient mc, KeyBinding binding) {
            InputUtil.Key key = KeyBindingHelper.getBoundKeyOf(binding);
            if (key.getCode() < 0) return false;
            long window = mc.getWindow().getHandle();
            if (key.getCategory() == InputUtil.Type.MOUSE) {
                return GLFW.glfwGetMouseButton(window, key.getCode()) == GLFW.GLFW_PRESS;
            }
            return key.getCategory() == InputUtil.Type.KEYSYM
                    && InputUtil.isKeyPressed(window, key.getCode());
        }

        static void press(MinecraftClient mc) {
            if (mc.player == null || waiting > 0) return;
            int slot = target(mc.player.getInventory(), mc.player.getOffHandStack());
            boolean moving = mc.player.isSprinting();
            for (KeyBinding key : moveKeys(mc)) moving |= key.isPressed();

            // Из глубины инвентаря на бегу меняем после короткой остановки
            if (slot >= 9 && moving) waiting = pause;
            else swap(mc);
        }

        private static void swap(MinecraftClient mc) {
            ClientPlayerEntity player = mc.player;
            if (player == null || mc.interactionManager == null || player.isSpectator()) return;
            if (player.currentScreenHandler != player.playerScreenHandler) return;

            PlayerInventory inventory = player.getInventory();
            int slot = target(inventory, player.getOffHandStack());
            if (slot < 0) {
                message(mc, "Автосвап: нет подходящего предмета", Formatting.RED);
                return;
            }
            String name = name(inventory.getStack(slot));

            int selected = slot < 9 ? selected(inventory, player.getMainHandStack()) : -1;
            if (selected >= 0) {
                handSwap(player, slot, selected);
            } else {
                // В окне инвентаря хотбар занимает слоты 36-44
                mc.interactionManager.clickSlot(player.playerScreenHandler.syncId,
                        slot < 9 ? slot + 36 : slot, OFFHAND_BUTTON, SlotActionType.SWAP, player);
            }
            message(mc, "Свап: " + name, Formatting.AQUA);
        }

        // Предмет уже в хотбаре: выбрать слот, нажать F, вернуться обратно
        private static void handSwap(ClientPlayerEntity player, int slot, int selected) {
            if (slot != selected) {
                player.networkHandler.sendPacket(new UpdateSelectedSlotC2SPacket(slot));
            }
            player.networkHandler.sendPacket(new PlayerActionC2SPacket(
                    PlayerActionC2SPacket.Action.SWAP_ITEM_WITH_OFFHAND,
                    BlockPos.ORIGIN, Direction.DOWN));
            if (slot != selected) {
                player.networkHandler.sendPacket(new UpdateSelectedSlotC2SPacket(selected));
            }
        }

        // Номер выбранного слота. Поле закрыто в новых версиях, поэтому читаем его так
        private static int selected(PlayerInventory inventory, ItemStack hand) {
            try {
                if (selectedField == null) {
                    String name = FabricLoader.getInstance().getMappingResolver().mapFieldName(
                            "intermediary", "net.minecraft.class_1661", "field_7545", "I");
                    Field field = PlayerInventory.class.getDeclaredField(name);
                    field.setAccessible(true);
                    selectedField = field;
                }
                return selectedField.getInt(inventory);
            } catch (ReflectiveOperationException e) {
                if (hand.isEmpty()) return -1;
                for (int i = 0; i < 9; i++) {
                    if (inventory.getStack(i) == hand) return i;
                }
                return -1;
            }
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

    // ---------- Тема ----------

    static final class Theme {
        private static final int[] INSETS = {4, 2, 1, 1};
        // Готовые цвета: оттенок, насыщенность
        static final int[][] PRESETS = {
                {195, 45}, {150, 55}, {95, 60}, {45, 65}, {22, 75},
                {355, 65}, {325, 55}, {265, 55}, {220, 70}, {0, 0}};

        static int hue = 195;
        static int saturation = 45;
        static int opacity = 60;
        static boolean light;

        static int color(int hue, int saturation) {
            return MathHelper.hsvToRgb(hue / 360f, saturation / 100f, 1f) | 0xFF000000;
        }

        static int accent() {
            return color(hue, saturation);
        }

        static int accentText() {
            return light ? 0xFF000000 | mix(accent(), 0x101828, 0.6f) : accent();
        }

        static int main() {
            return light ? 0xFF18202C : 0xFFFFFFFF;
        }

        static int muted() {
            return light ? 0xFF4A5566 : 0xFFC4CCD6;
        }

        static int track() {
            return light ? 0x40000000 : 0x40FFFFFF;
        }

        static int field(boolean active) {
            if (light) return active ? 0x38000000 : 0x1C000000;
            return active ? 0x48FFFFFF : 0x20FFFFFF;
        }

        static void text(DrawContext ctx, TextRenderer font, String text, int x, int y, int color) {
            if (light) ctx.drawText(font, text, x, y, color, false);
            else ctx.drawTextWithShadow(font, text, x, y, color);
        }

        private static int mix(int a, int b, float part) {
            int red = Math.round((a >> 16 & 255) * (1 - part) + (b >> 16 & 255) * part);
            int green = Math.round((a >> 8 & 255) * (1 - part) + (b >> 8 & 255) * part);
            int blue = Math.round((a & 255) * (1 - part) + (b & 255) * part);
            return red << 16 | green << 8 | blue;
        }

        // Стекло: тень, тело с оттенком темы, блик сверху и светлая кромка
        static void glass(DrawContext ctx, int x, int y, int w, int h) {
            int alpha = opacity * 255 / 100 << 24;
            int top = alpha | mix(light ? 0xF4F7FB : 0x465066, accent(), 0.20f);
            int bottom = alpha | mix(light ? 0xD5DCE6 : 0x141926, accent(), 0.12f);
            rounded(ctx, x - 1, y - 1, w + 2, h + 2, 0x28000000, 0x40000000);
            rounded(ctx, x, y, w, h, top, bottom);
            ctx.fillGradient(x + 1, y + 4, x + w - 1, y + h / 2, 0x28FFFFFF, 0x00FFFFFF);

            ctx.fill(x + 4, y, x + w - 4, y + 1, 0xA0FFFFFF);
            ctx.fill(x + 2, y + 1, x + 4, y + 2, 0x80FFFFFF);
            ctx.fill(x + w - 4, y + 1, x + w - 2, y + 2, 0x80FFFFFF);
            ctx.fill(x + 1, y + 2, x + 2, y + 4, 0x70FFFFFF);
            ctx.fill(x + w - 2, y + 2, x + w - 1, y + 4, 0x70FFFFFF);
            ctx.fillGradient(x, y + 4, x + 1, y + h - 4, 0x70FFFFFF, 0x20FFFFFF);
            ctx.fillGradient(x + w - 1, y + 4, x + w, y + h - 4, 0x70FFFFFF, 0x20FFFFFF);
            ctx.fill(x + 4, y + h - 1, x + w - 4, y + h, 0x38FFFFFF);
        }

        private static void rounded(DrawContext ctx, int x, int y, int w, int h,
                                    int top, int bottom) {
            for (int i = 0; i < INSETS.length; i++) {
                int inset = INSETS[i];
                ctx.fill(x + inset, y + i, x + w - inset, y + i + 1, top);
                ctx.fill(x + inset, y + h - i - 1, x + w - inset, y + h - i, bottom);
            }
            ctx.fillGradient(x, y + 4, x + w, y + h - 4, top, bottom);
        }

        // Маленький прямоугольник со скруглёнными углами
        static void box(DrawContext ctx, int x, int y, int w, int h, int color) {
            ctx.fill(x + 2, y, x + w - 2, y + 1, color);
            ctx.fill(x + 1, y + 1, x + w - 1, y + 2, color);
            ctx.fill(x, y + 2, x + w, y + h - 2, color);
            ctx.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, color);
            ctx.fill(x + 2, y + h - 1, x + w - 2, y + h, color);
        }
    }

    // ---------- Меню ----------

    private static class SettingsScreen extends Screen {
        private static final int W = 316;
        private static final int H = 196;
        private static final int SIDE = 88;
        private static final int ROW = 23;
        private static final String[] TABS = {"Панели", "Автосвап", "Аукцион", "Тема"};
        private static int tab; // помним последнюю вкладку

        private int left;
        private int top;
        private int contentX;
        private int contentW;
        private boolean listening; // ждём новую кнопку свапа

        SettingsScreen() {
            super(Text.literal("FT Helper"));
        }

        @Override
        protected void init() {
            left = (width - W) / 2;
            top = (height - H) / 2;
            contentX = left + SIDE + 6;
            contentW = W - SIDE - 14;
            listening = false;

            for (int i = 0; i < TABS.length; i++) {
                int index = i;
                addDrawableChild(new GlassButton(left + 8, row(i), SIDE - 16,
                        () -> TABS[index], () -> open(index), () -> tab == index));
            }
            addDrawableChild(new GlassButton(left + 8, top + H - 28, SIDE - 16,
                    () -> "Готово", this::close, () -> false));

            switch (tab) {
                case 0 -> panels();
                case 1 -> swap();
                case 2 -> auction();
                default -> theme();
            }
        }

        private int row(int index) {
            return top + 30 + index * ROW;
        }

        private void open(int index) {
            tab = index;
            clearChildren();
            init();
        }

        private void panels() {
            toggle(0, "Кулдауны цели", hudKey, () -> timers, v -> timers = v);
            toggle(1, "Снятые тотемы цели", null, () -> pops, v -> pops = v);
            toggle(2, "Мои тотемы", null, () -> totems, v -> totems = v);
            toggle(3, "Следующий свап", null, () -> swapPanel, v -> swapPanel = v);
            slider(4, "Размер всех", "%", 50, 200, false,
                    EnemyCooldowns::getScale, EnemyCooldowns::setScale);
            button(5, () -> "Сбросить место и размер", EnemyCooldowns::resetLayout);
        }

        private void swap() {
            toggle(0, "Автосвап", swapKey, () -> autoSwap, v -> autoSwap = v);
            button(1, () -> "Режим: " + (AutoSwap.sphereMode ? "Сфера - Тотем" : "Тотем - Тотем"),
                    AutoSwap::switchMode);
            button(2, this::keyLabel, () -> listening = true);
            button(3, () -> (AutoSwap.sphereMode ? "Сфера: " : "Тотем 1: ")
                            + (AutoSwap.first.isEmpty()
                            ? (AutoSwap.sphereMode ? "любая" : "любой") : AutoSwap.first),
                    () -> AutoSwap.first = AutoSwap.next(AutoSwap.first, AutoSwap::isFirstType));
            button(4, () -> (AutoSwap.sphereMode ? "Тотем: " : "Тотем 2: ")
                            + (AutoSwap.second.isEmpty() ? "любой" : AutoSwap.second),
                    () -> AutoSwap.second = AutoSwap.next(AutoSwap.second, AutoSwap::isTotem));
            slider(5, "Остановка на бегу", " тик.", 1, 6, false,
                    () -> AutoSwap.pause, v -> AutoSwap.pause = v);
        }

        private void auction() {
            toggle(0, "Подсветка дешёвых", null,
                    () -> FtHelper.auction, v -> FtHelper.auction = v);
            button(1, () -> "Проверка: строки лота в чат",
                    () -> AuctionHighlighter.printSample(MinecraftClient.getInstance()));
        }

        private void theme() {
            int count = Theme.PRESETS.length;
            int size = (contentW - (count - 1) * 3) / count;
            for (int i = 0; i < count; i++) {
                addDrawableChild(new Swatch(contentX + i * (size + 3), row(0), size,
                        Theme.PRESETS[i][0], Theme.PRESETS[i][1]));
            }
            slider(1, "Цвет", "", 0, 359, true, () -> Theme.hue, v -> Theme.hue = v);
            slider(2, "Насыщенность", "%", 0, 100, false,
                    () -> Theme.saturation, v -> Theme.saturation = v);
            slider(3, "Плотность стекла", "%", 20, 100, false,
                    () -> Theme.opacity, v -> Theme.opacity = v);
            button(4, () -> "Стекло: " + (Theme.light ? "светлое" : "тёмное"),
                    () -> Theme.light = !Theme.light);
        }

        private void toggle(int row, String name, KeyBinding key,
                            BooleanSupplier get, Consumer<Boolean> set) {
            addDrawableChild(new Switch(contentX, row(row), contentW, name, key, get, set));
        }

        private void button(int row, Supplier<String> name, Runnable action) {
            addDrawableChild(new GlassButton(contentX, row(row), contentW, name, action, () -> false));
        }

        private void slider(int row, String name, String unit, int min, int max, boolean rainbow,
                            IntSupplier get, IntConsumer set) {
            addDrawableChild(new GlassSlider(contentX, row(row), contentW,
                    name, unit, min, max, rainbow, get, set));
        }

        private String keyLabel() {
            if (listening) return "Нажми кнопку (Esc: убрать)";
            if (swapKey.isUnbound()) return "Кнопка: не выбрана";
            String name = swapKey.getBoundKeyLocalizedText().getString();
            for (KeyBinding other : MinecraftClient.getInstance().options.allKeys) {
                if (other != swapKey && swapKey.equals(other)) {
                    return "§cКнопка: " + name + " (занята)";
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
        public void renderBackground(DrawContext ctx, int mouseX, int mouseY, float delta) {
            super.renderBackground(ctx, mouseX, mouseY, delta);
            Theme.glass(ctx, left, top, W, H);
            ctx.fill(left + SIDE, top + 10, left + SIDE + 1, top + H - 10, Theme.track());
        }

        @Override
        public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
            super.render(ctx, mouseX, mouseY, delta);
            Theme.text(ctx, textRenderer, "FT Helper", left + 12, top + 13, Theme.accentText());
            Theme.text(ctx, textRenderer, TABS[tab], contentX + 2, top + 13, Theme.main());

            switch (tab) {
                case 0 -> hint(ctx, 174, "В чате: тащи мышкой, колесо - размер", Theme.muted());
                case 1 -> hint(ctx, 174, "Не свапает на бегу? Добавь тики", Theme.muted());
                case 2 -> {
                    hint(ctx, 82, "Последнее окно: предметов " + AuctionHighlighter.lastItems
                            + ", с ценой " + AuctionHighlighter.lastPrices, Theme.muted());
                    String[] names = {"самый дешёвый", "чуть дороже", "ещё чуть дороже"};
                    for (int i = 0; i < names.length; i++) {
                        int y = top + 98 + i * 14;
                        Theme.box(ctx, contentX + 2, y, 10, 10,
                                AuctionHighlighter.COLORS[i] | 0xFF000000);
                        Theme.text(ctx, textRenderer, names[i], contentX + 18, y + 1, Theme.main());
                    }
                    hint(ctx, 174, "На FunTime могут забанить", 0xFFFF6B6B);
                }
                default -> {
                }
            }
        }

        private void hint(DrawContext ctx, int y, String text, int color) {
            Theme.text(ctx, textRenderer, textRenderer.trimToWidth(text, contentW),
                    contentX + 2, top + y, color);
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

    private abstract static class GlassWidget extends PressableWidget {
        GlassWidget(int x, int y, int width, String name) {
            super(x, y, width, 20, Text.literal(name));
        }

        @Override
        protected void appendClickableNarrations(NarrationMessageBuilder builder) {
            appendDefaultNarrations(builder);
        }
    }

    private static class Switch extends GlassWidget {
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
            TextRenderer font = MinecraftClient.getInstance().textRenderer;
            boolean on = get.getAsBoolean();
            position += ((on ? 1 : 0) - position) * Math.min(1, delta * 0.6f);

            int x = getX();
            int y = getY();
            int trackX = x + getWidth() - 34;
            Theme.box(ctx, x, y, getWidth(), 20, Theme.field(isSelected()));
            Theme.text(ctx, font, name, x + 8, y + 6, Theme.main());
            if (key != null) {
                int bindX = x + 14 + font.getWidth(name);
                String bind = "[" + key.getBoundKeyLocalizedText().getString() + "]";
                Theme.text(ctx, font, font.trimToWidth(bind, trackX - bindX - 4),
                        bindX, y + 6, Theme.accentText());
            }
            Theme.box(ctx, trackX, y + 4, 26, 12, on ? Theme.accent() : 0x70202838);
            Theme.box(ctx, trackX + 1 + Math.round(14 * position), y + 5, 10, 10, 0xFFFFFFFF);
        }
    }

    private static class GlassButton extends GlassWidget {
        private final Supplier<String> name;
        private final Runnable action;
        private final BooleanSupplier active;

        GlassButton(int x, int y, int width, Supplier<String> name, Runnable action,
                    BooleanSupplier active) {
            super(x, y, width, name.get());
            this.name = name;
            this.action = action;
            this.active = active;
        }

        @Override
        public void onPress() {
            action.run();
        }

        @Override
        protected void renderWidget(DrawContext ctx, int mouseX, int mouseY, float delta) {
            TextRenderer font = MinecraftClient.getInstance().textRenderer;
            int x = getX();
            int y = getY();
            Theme.box(ctx, x, y, getWidth(), 20, Theme.field(isSelected()));
            if (active.getAsBoolean()) {
                Theme.box(ctx, x, y, getWidth(), 20, Theme.accent() & 0x60FFFFFF);
                ctx.fill(x, y + 4, x + 2, y + 16, Theme.accent());
            }
            String text = font.trimToWidth(name.get(), getWidth() - 8);
            Theme.text(ctx, font, text, x + (getWidth() - font.getWidth(text)) / 2, y + 6,
                    Theme.main());
        }
    }

    private static class Swatch extends GlassWidget {
        private final int hue;
        private final int saturation;

        Swatch(int x, int y, int size, int hue, int saturation) {
            super(x, y, size, "Цвет темы");
            this.hue = hue;
            this.saturation = saturation;
        }

        @Override
        public void onPress() {
            Theme.hue = hue;
            Theme.saturation = saturation;
        }

        @Override
        protected void renderWidget(DrawContext ctx, int mouseX, int mouseY, float delta) {
            boolean chosen = Theme.hue == hue && Theme.saturation == saturation;
            if (chosen || isSelected()) {
                Theme.box(ctx, getX() - 1, getY() - 1, getWidth() + 2, 22,
                        chosen ? Theme.main() : Theme.muted());
            }
            Theme.box(ctx, getX(), getY(), getWidth(), 20, Theme.color(hue, saturation));
        }
    }

    private static class GlassSlider extends SliderWidget {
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
            TextRenderer font = MinecraftClient.getInstance().textRenderer;
            value = fraction(); // цвет могли поменять готовым образцом
            int x = getX();
            int y = getY();
            int w = getWidth();
            Theme.box(ctx, x, y, w, 20, Theme.field(isSelected()));
            Theme.text(ctx, font, name, x + 8, y + 4, Theme.main());
            String text = get.getAsInt() + unit;
            Theme.text(ctx, font, text, x + w - 8 - font.getWidth(text), y + 4, Theme.accentText());

            int trackW = w - 8;
            int knob = x + 4 + (int) Math.round((trackW - 4) * value);
            if (rainbow) {
                for (int i = 0; i < trackW; i += 4) {
                    ctx.fill(x + 4 + i, y + 15, x + 4 + Math.min(i + 4, trackW), y + 17,
                            Theme.color(i * 359 / trackW, 80));
                }
            } else {
                ctx.fill(x + 4, y + 15, x + 4 + trackW, y + 17, Theme.track());
                ctx.fill(x + 4, y + 15, knob, y + 17, Theme.accent());
            }
            ctx.fill(knob, y + 13, knob + 4, y + 19, 0xFFFFFFFF);
        }
    }
}
