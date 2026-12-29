package fthelper.mixin;

import fthelper.Visuals;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
public class GameRendererMixin {
    // changingFov == false это рука, её не приближаем
    @Inject(method = "getFov", at = @At("RETURN"), cancellable = true, require = 0)
    private void fthelper$zoom(Camera camera, float tickDelta, boolean changingFov,
                               CallbackInfoReturnable<Float> cir) {
        if (changingFov) cir.setReturnValue(Visuals.fov(cir.getReturnValueF()));
    }
}
