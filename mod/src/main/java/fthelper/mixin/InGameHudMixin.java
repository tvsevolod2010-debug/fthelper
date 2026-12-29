package fthelper.mixin;

import fthelper.Hud;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.InGameHud;
import net.minecraft.client.render.RenderTickCounter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(InGameHud.class)
public class InGameHudMixin {
    // Свои эффекты уже видны на панели, второй раз значки справа сверху не нужны
    @Inject(method = "renderStatusEffectOverlay", at = @At("HEAD"), cancellable = true, require = 0)
    private void fthelper$hideEffects(DrawContext ctx, RenderTickCounter counter, CallbackInfo ci) {
        if (Hud.replacesEffects()) ci.cancel();
    }
}
