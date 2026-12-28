package fthelper;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.thrown.EnderPearlEntity;
import net.minecraft.item.Items;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public class FtHelper implements ClientModInitializer {
    static boolean timers = true;
    static boolean own = true;
    static boolean totems = true;
    static boolean auction = true;
    static int hudX = 6;
    static int hudY = 40;

    private static boolean greeted;

    private static final Path FILE =
            FabricLoader.getInstance().getConfigDir().resolve("fthelper.properties");

    @Override
    public void onInitializeClient() {
        load();
        KeyBinding menuKey = key("Меню настроек", GLFW.GLFW_KEY_RIGHT_SHIFT);
        KeyBinding hudKey = key("Таймеры противников", GLFW.GLFW_KEY_H);
        KeyBinding auctionKey = key("Подсветка аукциона", GLFW.GLFW_KEY_J);

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (hudKey.wasPressed()) {
                timers = !timers;
                save();
                status(mc, "Таймеры", timers);
            }
            while (auctionKey.wasPressed()) toggleAuction(mc);

            boolean openMenu = false;
            while (menuKey.wasPressed()) openMenu = true;
            if (openMenu) mc.setScreen(new SettingsScreen());

            EnemyCooldowns.tick(mc);
            AuctionHighlighter.tick(mc);
        });

        // Обычные бинды не работают при открытом сундуке, поэтому ловим клавишу отдельно
        ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
            if (!(screen instanceof GenericContainerScreen)) return;
            ScreenKeyboardEvents.afterKeyPress(screen).register((s, code, scancode, modifiers) -> {
                if (auctionKey.matchesKey(code, scancode)) toggleAuction(mc);
            });
        });

        ClientEntityEvents.ENTITY_LOAD.register((entity, world) -> {
            if (entity instanceof EnderPearlEntity pearl
                    && pearl.getOwner() instanceof PlayerEntity owner) {
                EnemyCooldowns.record(owner, Items.ENDER_PEARL);
            }
        });

        HudRenderCallback.EVENT.register((ctx, counter) -> {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (!(mc.currentScreen instanceof SettingsScreen)) {
                EnemyCooldowns.render(ctx, false);
            }
        });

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
            mc.player.sendMessage(Text.literal("[FT Helper] Мод работает. Меню: правый Shift")
                    .formatted(Formatting.GREEN), false);
        }));

        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) ->
                mc.execute(EnemyCooldowns::clear));
    }

    private static void toggleAuction(MinecraftClient mc) {
        auction = !auction;
        save();
        status(mc, "Подсветка аукциона", auction);
    }

    private static KeyBinding key(String name, int code) {
        return KeyBindingHelper.registerKeyBinding(
                new KeyBinding(name, InputUtil.Type.KEYSYM, code, "FT Helper"));
    }

    private static void status(MinecraftClient mc, String name, boolean on) {
        if (mc.player == null) return;
        mc.player.sendMessage(Text.literal(name + (on ? ": вкл" : ": выкл"))
                .formatted(on ? Formatting.GREEN : Formatting.RED), true);
    }

    private static void load() {
        if (!Files.exists(FILE)) return;
        Properties p = new Properties();
        try (Reader reader = Files.newBufferedReader(FILE)) {
            p.load(reader);
            timers = Boolean.parseBoolean(p.getProperty("timers", "true"));
            own = Boolean.parseBoolean(p.getProperty("own", "true"));
            totems = Boolean.parseBoolean(p.getProperty("totems", "true"));
            auction = Boolean.parseBoolean(p.getProperty("auction", "true"));
            EnemyCooldowns.loadDurations(p);
            hudX = Integer.parseInt(p.getProperty("hudX", "6"));
            hudY = Integer.parseInt(p.getProperty("hudY", "40"));
        } catch (IOException | IllegalArgumentException e) {
            System.err.println("[FT Helper] Не удалось прочитать настройки: " + e);
        }
    }

    static void save() {
        Properties p = new Properties();
        p.setProperty("timers", String.valueOf(timers));
        p.setProperty("own", String.valueOf(own));
        p.setProperty("totems", String.valueOf(totems));
        p.setProperty("auction", String.valueOf(auction));
        p.setProperty("hudX", String.valueOf(hudX));
        p.setProperty("hudY", String.valueOf(hudY));
        EnemyCooldowns.saveDurations(p);
        try (Writer writer = Files.newBufferedWriter(FILE)) {
            p.store(writer, "FT Helper");
        } catch (IOException e) {
            System.err.println("[FT Helper] Не удалось сохранить настройки: " + e);
        }
    }

    static class SettingsScreen extends Screen {
        private boolean dragging;
        private double grabX;
        private double grabY;

        SettingsScreen() {
            super(Text.literal("FT Helper"));
        }

        @Override
        protected void init() {
            int y = height / 2 - 60;
            toggle(y, "Таймеры противников", () -> timers, v -> timers = v);
            toggle(y + 24, "Мои кулдауны", () -> own, v -> own = v);
            toggle(y + 48, "Счётчик тотемов", () -> totems, v -> totems = v);
            toggle(y + 72, "Подсветка аукциона", () -> auction, v -> auction = v);
            button(y + 96, "Вернуть HUD на место", b -> {
                hudX = 6;
                hudY = 40;
            });
            button(y + 126, "Готово", b -> close());
        }

        private void button(int y, String name, ButtonWidget.PressAction action) {
            addDrawableChild(ButtonWidget.builder(Text.literal(name), action)
                    .dimensions(width / 2 - 100, y, 200, 20).build());
        }

        private void toggle(int y, String name, BooleanSupplier get, Consumer<Boolean> set) {
            addDrawableChild(ButtonWidget.builder(label(name, get.getAsBoolean()), b -> {
                set.accept(!get.getAsBoolean());
                b.setMessage(label(name, get.getAsBoolean()));
            }).dimensions(width / 2 - 100, y, 200, 20).build());
        }

        private static Text label(String name, boolean on) {
            return Text.literal(name + ": ").append(Text.literal(on ? "вкл" : "выкл")
                    .formatted(on ? Formatting.GREEN : Formatting.RED));
        }

        @Override
        public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
            super.render(ctx, mouseX, mouseY, delta);
            ctx.drawCenteredTextWithShadow(textRenderer, "FT Helper",
                    width / 2, height / 2 - 90, 0xFF55FFAA);
            ctx.drawCenteredTextWithShadow(textRenderer, "Перетащи панель мышкой",
                    width / 2, height / 2 - 76, 0xFFAAAAAA);
            EnemyCooldowns.render(ctx, true);
        }

        @Override
        public boolean mouseClicked(double mouseX, double mouseY, int button) {
            if (super.mouseClicked(mouseX, mouseY, button)) return true;
            if (button == 0 && EnemyCooldowns.isInside(mouseX, mouseY)) {
                dragging = true;
                grabX = mouseX - hudX;
                grabY = mouseY - hudY;
                return true;
            }
            return false;
        }

        @Override
        public boolean mouseDragged(double mouseX, double mouseY, int button,
                                    double deltaX, double deltaY) {
            if (dragging) {
                hudX = (int) (mouseX - grabX);
                hudY = (int) (mouseY - grabY);
                return true;
            }
            return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
        }

        @Override
        public boolean mouseReleased(double mouseX, double mouseY, int button) {
            dragging = false;
            return super.mouseReleased(mouseX, mouseY, button);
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
}
