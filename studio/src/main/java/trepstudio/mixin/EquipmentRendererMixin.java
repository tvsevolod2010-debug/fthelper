package trepstudio.mixin;

import net.minecraft.client.render.entity.equipment.EquipmentRenderer;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import trepstudio.World;

@Mixin(EquipmentRenderer.class)
public class EquipmentRendererMixin {
    // Если отделку выключили, рисуется копия брони без неё. Настоящий предмет не меняется
    @ModifyVariable(method = "render(Lnet/minecraft/client/render/entity/equipment/EquipmentModel$LayerType;Lnet/minecraft/registry/RegistryKey;Lnet/minecraft/client/model/Model;Lnet/minecraft/item/ItemStack;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;ILnet/minecraft/util/Identifier;)V",
            at = @At("HEAD"), argsOnly = true, require = 0)
    private ItemStack trepstudio$trim(ItemStack stack) {
        return World.withoutTrim(stack);
    }
}
