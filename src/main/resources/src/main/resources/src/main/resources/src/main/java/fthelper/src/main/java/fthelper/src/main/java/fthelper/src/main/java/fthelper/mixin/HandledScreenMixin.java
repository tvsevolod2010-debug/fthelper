package fthelper.mixin;

import fthelper.AuctionHighlighter;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.screen.slot.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HandledScreen.class)
public class HandledScreenMixin {
    @Inject(method = "drawSlot", at = @At("HEAD"))
    private void fthelper$highlight(DrawContext ctx, Slot slot, CallbackInfo ci) {
        int color = AuctionHighlighter.color(slot);
        if (color != 0) ctx.fill(slot.x, slot.y, slot.x + 16, slot.y + 16, color);
    }
}
