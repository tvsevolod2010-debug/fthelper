package trepstudio.mixin;

import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import trepstudio.World;

@Mixin(ClientWorld.class)
public class ClientWorldMixin {
    @Inject(method = "getSkyColor", at = @At("RETURN"), cancellable = true, require = 0)
    private void trepstudio$sky(Vec3d cameraPos, float tickDelta, CallbackInfoReturnable<Integer> cir) {
        cir.setReturnValue(World.sky(cir.getReturnValueI()));
    }

    @Inject(method = "getCloudsColor", at = @At("RETURN"), cancellable = true, require = 0)
    private void trepstudio$clouds(float tickDelta, CallbackInfoReturnable<Integer> cir) {
        cir.setReturnValue(World.clouds(cir.getReturnValueI()));
    }
}
