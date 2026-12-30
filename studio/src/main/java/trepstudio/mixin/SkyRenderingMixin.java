package trepstudio.mixin;

import net.minecraft.client.render.SkyRendering;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import trepstudio.SkyBox;

@Mixin(SkyRendering.class)
public class SkyRenderingMixin {
    @Inject(method = "renderCelestialBodies", at = @At("HEAD"), require = 0)
    private void trepstudio$sky(CallbackInfo ci) {
        SkyBox.render();
    }
}
