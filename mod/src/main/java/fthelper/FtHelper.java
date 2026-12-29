package fthelper;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.thrown.EnderPearlEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import org.lwjgl.glfw.GLFW;

/** Точка входа: кнопки и события игры. Сама логика в остальных файлах. */
public class FtHelper implements ClientModInitializer {
    static KeyBinding menuKey;
    static KeyBinding hudKey;
    static KeyBinding swapKey;
    static KeyBinding zoomKey;
    static KeyBinding brightKey;
    static KeyBinding searchKey;
    static KeyBinding sellKey;

    private static boolean greeted;
    private static boolean swapHeld;

    @Override
    public void onInitializeClient() {
        Config.load();
        Auction.load();

        // Старые названия не менять: по ним игра помнит выбранные кнопки
        menuKey = key("Меню настроек", GLFW.GLFW_KEY_RIGHT_SHIFT);
        hudKey = key("Таймеры противников", GLFW.GLFW_KEY_H);
        swapKey = key("Автосвап", GLFW.GLFW_KEY_V);
        zoomKey = key("Зум", GLFW.GLFW_KEY_Z);
        brightKey = key("Полная яркость", GLFW.GLFW_KEY_UNKNOWN);
        searchKey = key("Найти предмет на аукционе", GLFW.GLFW_KEY_G);
        sellKey = key("Продать предмет из руки", GLFW.GLFW_KEY_K);

        ClientTickEvents.START_CLIENT_TICK.register(AutoSwap::holdStill);
        ClientTickEvents.END_CLIENT_TICK.register(FtHelper::tick);
        ClientSendMessageEvents.COMMAND.register(Auction::onCommand);
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> {
            Config.save();
            Auction.saveNow();
        });
        ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> onScreen(mc, screen));
        HudRenderCallback.EVENT.register((ctx, counter) -> {
            Hud.render(ctx);
            // Поверх открытых окон сообщения рисует onScreen
            Screen open = MinecraftClient.getInstance().currentScreen;
            if (open == null || open instanceof ChatScreen) Toasts.render(ctx, counter.getLastFrameDuration());
        });
        ItemTooltipCallback.EVENT.register((stack, context, type, lines) -> Auction.tooltip(stack, lines));

        AttackEntityCallback.EVENT.register((player, world, hand, entity, hit) -> {
            if (player == MinecraftClient.getInstance().player && entity instanceof PlayerEntity enemy) {
                Target.hit(enemy);
            }
            return ActionResult.PASS;
        });
        ClientEntityEvents.ENTITY_LOAD.register((entity, world) -> {
            if (entity instanceof EnderPearlEntity pearl && pearl.getOwner() instanceof PlayerEntity owner) {
                Target.used(owner, Items.ENDER_PEARL);
            }
        });

        ClientPlayConnectionEvents.JOIN.register((handler, sender, mc) -> mc.execute(() -> {
            clear();
            if (greeted || mc.player == null) return;
            greeted = true;
            mc.player.sendMessage(Text.literal("[FT Helper] Меню: правый Shift")
                    .formatted(Formatting.AQUA), false);
        }));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> mc.execute(() -> {
            clear();
            Auction.saveMemory();
        }));
    }

    private static void clear() {
        Target.clear();
        Hud.clear();
        Toasts.clear();
    }

    private static void tick(MinecraftClient mc) {
        if (pressed(hudKey)) {
            Config.TIMERS.on = !Config.TIMERS.on;
            Config.save();
            toggled("Кулдауны цели", Config.TIMERS.on);
        }
        if (pressed(brightKey)) {
            Visuals.setBright(!Config.BRIGHT.on);
            Config.save();
            toggled("Полная яркость", Config.BRIGHT.on);
        }

        AutoSwap.tick(mc);
        // Одно нажатие = один свап, удержание не спамит
        boolean swap = pressed(swapKey);
        if (swap && !swapHeld && Config.SWAP.on) AutoSwap.press(mc);
        swapHeld = swapKey.isPressed();

        Visuals.zoomHeld = zoomKey.isPressed() && mc.currentScreen == null;
        Visuals.tick(mc);
        Hud.tick(mc);
        Target.tick(mc);
        Auction.tick(mc);

        if (pressed(searchKey) && mc.player != null) Auction.search(mc, mc.player.getMainHandStack());
        if (pressed(sellKey)) Auction.sell(mc);
        if (pressed(menuKey)) mc.setScreen(new SettingsScreen());
    }

    private static void onScreen(MinecraftClient mc, Screen screen) {
        if (!(screen instanceof ChatScreen)) {
            ScreenEvents.afterRender(screen).register((s, ctx, x, y, delta) -> Toasts.render(ctx, delta));
        }
        if (screen instanceof GenericContainerScreen) {
            ScreenMouseEvents.allowMouseClick(screen).register((s, x, y, button) ->
                    !Auction.click(x, y, button));
            // Кнопка поиска на предмете под курсором
            ScreenKeyboardEvents.allowKeyPress(screen).register((s, code, scan, modifiers) -> {
                if (!Config.AUCTION.on || !searchKey.matchesKey(code, scan)) return true;
                ItemStack stack = Auction.hoveredStack(s);
                if (stack.isEmpty()) return true;
                Auction.search(mc, stack);
                return false;
            });
        }
        // В чате панели двигаются мышкой, а колёсико меняет размер
        if (screen instanceof ChatScreen) {
            ScreenMouseEvents.allowMouseClick(screen).register((s, x, y, button) ->
                    !(button == 0 && Hud.grab(x, y)));
            ScreenMouseEvents.allowMouseScroll(screen).register(
                    (s, x, y, horizontal, vertical) -> !Hud.resize(x, y, vertical));
            ScreenMouseEvents.beforeMouseRelease(screen).register((s, x, y, button) -> Hud.release());
            ScreenEvents.afterRender(screen).register((s, ctx, x, y, delta) -> Hud.edit(ctx, x, y));
            ScreenEvents.remove(screen).register(s -> {
                Hud.release();
                Config.save();
            });
        }
    }

    // Все накопленные нажатия считаем за одно
    private static boolean pressed(KeyBinding key) {
        boolean pressed = false;
        while (key.wasPressed()) pressed = true;
        return pressed;
    }

    private static void toggled(String name, boolean on) {
        Toasts.show(ItemStack.EMPTY, name + (on ? ": вкл" : ": выкл"), on ? Theme.GREEN : Theme.RED);
    }

    private static KeyBinding key(String name, int code) {
        return KeyBindingHelper.registerKeyBinding(
                new KeyBinding(name, InputUtil.Type.KEYSYM, code, "FT Helper"));
    }
}
