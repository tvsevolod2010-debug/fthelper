package fthelper;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.thrown.EnderPearlEntity;
import net.minecraft.item.Items;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

public class FtHelper implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            EnemyCooldowns.tick(mc);
            AuctionHighlighter.tick(mc);
        });

        ClientEntityEvents.ENTITY_LOAD.register((entity, world) -> {
            if (entity instanceof EnderPearlEntity pearl
                    && pearl.getOwner() instanceof PlayerEntity owner) {
                EnemyCooldowns.record(owner, Items.ENDER_PEARL);
            }
        });

        HudRenderCallback.EVENT.register((ctx, counter) -> EnemyCooldowns.render(ctx));

        ItemTooltipCallback.EVENT.register((stack, context, type, lines) -> {
            long price = AuctionHighlighter.price(stack);
            if (price > 0 && stack.getCount() > 1) {
                lines.add(Text.literal(String.format("За штуку: %,d", price / stack.getCount()))
                        .formatted(Formatting.GREEN));
            }
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) ->
                mc.execute(EnemyCooldowns::clear));
    }
}
