package fthelper.mixin;

import fthelper.Auction;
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
    private void fthelper$under(DrawContext ctx, Slot slot, CallbackInfo ci) {
        Auction.underItem(ctx, slot);
    }

    @Inject(method = "drawSlot", at = @At("TAIL"))
    private void fthelper$over(DrawContext ctx, Slot slot, CallbackInfo ci) {
        Auction.overItem(ctx, slot);
    }

    // Рисуем панель здесь, чтобы подсказки предметов были поверх неё
    @Inject(method = "drawForeground", at = @At("HEAD"))
    private void fthelper$panel(DrawContext ctx, int mouseX, int mouseY, CallbackInfo ci) {
        Auction.panel(ctx, (HandledScreen<?>) (Object) this, mouseX, mouseY);
    }
}
