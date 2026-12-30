package trepstudio.mixin;

import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import trepstudio.World;

@Mixin(Entity.class)
public class EntityMixin {
    // Контур появляется только тогда, когда его показывает игра. Мы меняем лишь цвет
    @Inject(method = "getTeamColorValue", at = @At("RETURN"), cancellable = true, require = 0)
    private void trepstudio$glow(CallbackInfoReturnable<Integer> cir) {
        if ((Object) this instanceof PlayerEntity) cir.setReturnValue(World.glow(cir.getReturnValueI()));
    }
}
