package fthelper.mixin;

import fthelper.EnemyCooldowns;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.network.packet.s2c.play.CooldownUpdateS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPlayNetworkHandler.class)
public class NetworkHandlerMixin {
    @Inject(method = "onCooldownUpdate", at = @At("TAIL"))
    private void fthelper$learn(CooldownUpdateS2CPacket packet, CallbackInfo ci) {
        EnemyCooldowns.learn(packet.cooldownGroup(), packet.cooldown());
    }
}
