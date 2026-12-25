package fthelper;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.thrown.EnderPearlEntity;
import net.minecraft.item.Items;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import org.lwjgl.glfw.GLFW;

public class FtHelper implements ClientModInitializer {
    private static boolean showHud = true;
    private static boolean showAuction = true;

    @Override
    public void onInitializeClient() {
        KeyBinding hudKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "Таймеры противников", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_H, "FT Helper"));
        KeyBinding auctionKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "Подсветка аукциона", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_J, "FT Helper"));

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (hudKey.wasPressed()) {
                showHud = !showHud;
                notify(mc, "Таймеры", showHud);
            }
            while (auctionKey.wasPressed()) {
                showAuction = !showAuction;
                notify(mc, "Подсветка аукциона", showAuction);
            }
            EnemyCooldowns.tick(mc);
            if (showAuction) AuctionHighlighter.tick(mc);
        });

        ClientEntityEvents.ENTITY_LOAD.register((entity, world) -> {
            if (entity instanceof EnderPearlEntity pearl
                    && pearl.getOwner() instanceof PlayerEntity owner) {
                EnemyCooldowns.record(owner, Items.ENDER_PEARL);
            }
        });

        HudRenderCallback.EVENT.register((ctx, counter) -> {
            if (showHud) EnemyCooldowns.render(ctx);
        });

        ItemTooltipCallback.EVENT.register((stack, context, type, lines) -> {
            if (!showAuction) return;
            long price = AuctionHighlighter.price(stack);
            if (price > 0 && stack.getCount() > 1) {
                lines.add(Text.literal(String.format("За штуку: %,d", price / stack.getCount()))
                        .formatted(Formatting.GREEN));
            }
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) ->
                mc.execute(EnemyCooldowns::clear));
    }

    private static void notify(MinecraftClient mc, String name, boolean on) {
        if (mc.player == null) return;
        mc.player.sendMessage(Text.literal(name + (on ? ": вкл" : ": выкл"))
                .formatted(on ? Formatting.GREEN : Formatting.RED), true);
    }
}
