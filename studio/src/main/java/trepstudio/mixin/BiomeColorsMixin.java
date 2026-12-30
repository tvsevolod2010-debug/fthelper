package trepstudio.mixin;

import net.minecraft.client.color.world.BiomeColors;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockRenderView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import trepstudio.World;

@Mixin(BiomeColors.class)
public class BiomeColorsMixin {
    @Inject(method = "getWaterColor", at = @At("HEAD"), cancellable = true, require = 0)
    private static void trepstudio$water(BlockRenderView world, BlockPos pos, CallbackInfoReturnable<Integer> cir) {
        int color = World.water();
        if (color >= 0) cir.setReturnValue(color);
    }
}
