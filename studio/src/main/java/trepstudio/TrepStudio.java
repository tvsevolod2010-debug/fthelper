package trepstudio;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

/** Точка входа: кнопка меню и обновление текстур. */
public class TrepStudio implements ClientModInitializer {
    static KeyBinding menuKey;

    @Override
    public void onInitializeClient() {
        Config.load();
        menuKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("Открыть TrepStudio",
                InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_CONTROL, "TrepStudio"));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            Engine.tick(mc);
            while (menuKey.wasPressed()) {
                if (mc.currentScreen == null) mc.setScreen(new MenuScreen());
            }
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> Config.save());
    }
}
