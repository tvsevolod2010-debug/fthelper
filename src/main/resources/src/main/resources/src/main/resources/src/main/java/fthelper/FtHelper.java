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
import java.util.Locale;
import java.util.Properties;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;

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
        swapKey = key("Свап тотем / сфера", GLFW.GLFW_KEY_V);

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
            if (swap && autoSwap) AutoSwap.swap(mc);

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
        EnemyCooldowns.store(p);
        try (Writer writer = Files.newBufferedWriter(FILE)) {
            p.store(writer, "FT Helper");
        } catch (IOException e) {
            System.err.println("[FT Helper] Не удалось сохранить настройки: " + e);
        }
    }

    // ---------- Свап тотем / сфера ----------

    private static final class AutoSwap {
        private static final int COOLDOWN_TICKS = 40;
        private static final int OFFHAND_BUTTON = 40; // номер левой руки, не кулдаун
        private static int cooldown;

        static void tick() {
            if (cooldown > 0) cooldown--;
        }

        static void swap(MinecraftClient mc) {
            ClientPlayerEntity player = mc.player;
            if (player == null || mc.interactionManager == null || player.isSpectator()) return;
            if (player.currentScreenHandler != player.playerScreenHandler) return;
            if (cooldown > 0) {
                message(mc, String.format(Locale.ROOT, "Свап через %.1fс", cooldown / 20.0),
                        Formatting.YELLOW);
                return;
            }

            PlayerInventory inventory = player.getInventory();
            ItemStack hand = player.getOffHandStack();
            int slot;
            if (isTotem(hand)) {
                slot = findSphere(inventory);
            } else {
                slot = find(inventory, AutoSwap::isTotem);
                if (slot < 0 && !isSphere(hand)) slot = findSphere(inventory);
            }
            if (slot < 0) {
                message(mc, isTotem(hand) ? "Сфера не найдена" : "Зачарованный тотем не найден",
                        Formatting.RED);
                return;
            }

            // В окне инвентаря хотбар занимает слоты 36-44
            int screenSlot = slot < 9 ? slot + 36 : slot;
            mc.interactionManager.clickSlot(player.playerScreenHandler.syncId, screenSlot,
                    OFFHAND_BUTTON, SlotActionType.SWAP, player);
            cooldown = COOLDOWN_TICKS;
            message(mc, "В руке: " + player.getOffHandStack().getName().getString(),
                    Formatting.AQUA);
        }

        private static boolean isTotem(ItemStack stack) {
            return stack.isOf(Items.TOTEM_OF_UNDYING)
                    && (stack.hasEnchantments() || stack.hasGlint());
        }

        private static boolean isSphere(ItemStack stack) {
            return stack.isOf(Items.PLAYER_HEAD);
        }

        // Сначала голова со словом "сфера" в названии, потом любая
        private static int findSphere(PlayerInventory inventory) {
            int named = find(inventory, s -> isSphere(s)
                    && s.getName().getString().toLowerCase(Locale.ROOT).contains("сфер"));
            return named >= 0 ? named : find(inventory, AutoSwap::isSphere);
        }

        private static int find(PlayerInventory inventory, Predicate<ItemStack> filter) {
            for (int i = 0; i < 36; i++) {
                if (filter.test(inventory.getStack(i))) return i;
            }
            return -1;
        }
    }

    // ---------- Меню ----------

    static class SettingsScreen extends Screen {
        private static final int PANEL_W = 250;
        private static final int PANEL_H = 200;
        private static final int ROW = 23;
        private int left;
        private int top;

        SettingsScreen() {
            super(Text.literal("FT Helper"));
        }

        @Override
        protected void init() {
            left = (width - PANEL_W) / 2;
            top = (height - PANEL_H) / 2;
            int y = top + 42;
            toggle(y, "Таймеры противников", hudKey, () -> timers, v -> timers = v);
            toggle(y + ROW, "Мои кулдауны", null, () -> own, v -> own = v);
            toggle(y + ROW * 2, "Счётчик тотемов", null, () -> totems, v -> totems = v);
            toggle(y + ROW * 3, "Свап тотем / сфера", swapKey, () -> autoSwap, v -> autoSwap = v);
            toggle(y + ROW * 4, "Аукцион (риск бана)", null, () -> auction, v -> auction = v);

            int half = (PANEL_W - 30) / 2;
            addDrawableChild(new GlassButton(left + 12, top + 168, half,
                    "Сбросить панели", EnemyCooldowns::resetLayout));
            addDrawableChild(new GlassButton(left + PANEL_W - 12 - half, top + 168, half,
                    "Готово", this::close));
        }

        private void toggle(int y, String name, KeyBinding key,
                            BooleanSupplier get, Consumer<Boolean> set) {
            addDrawableChild(new Switch(left + 12, y, PANEL_W - 24, name, key, get, set));
        }

        @Override
        public void renderBackground(DrawContext ctx, int mouseX, int mouseY, float delta) {
            super.renderBackground(ctx, mouseX, mouseY, delta);
            glass(ctx, left, top, PANEL_W, PANEL_H);
        }

        @Override
        public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
            super.render(ctx, mouseX, mouseY, delta);
            ctx.drawCenteredTextWithShadow(textRenderer, "FT Helper",
                    width / 2, top + 11, 0xFF8FE3FF);
            ctx.drawCenteredTextWithShadow(textRenderer, "Панели двигаются мышкой в чате",
                    width / 2, top + 25, 0xFFC4CCD6);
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
            if (key != null) {
                String bind = "[" + key.getBoundKeyLocalizedText().getString() + "]";
                ctx.drawTextWithShadow(font, bind,
                        x + 14 + font.getWidth(name), y + 6, 0xFF8FE3FF);
            }

            int trackX = x + getWidth() - 34;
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
        private final String name;
        private final Runnable action;

        GlassButton(int x, int y, int width, String name, Runnable action) {
            super(x, y, width, 20, Text.literal(name));
            this.name = name;
            this.action = action;
        }

        @Override
        public void onPress() {
            action.run();
        }

        @Override
        protected void renderWidget(DrawContext ctx, int mouseX, int mouseY, float delta) {
            box(ctx, getX(), getY(), getWidth(), 20, isSelected() ? 0x903FB6DC : 0x38FFFFFF);
            ctx.drawCenteredTextWithShadow(MinecraftClient.getInstance().textRenderer, name,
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
