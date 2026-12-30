package trepstudio.mixin;

import net.minecraft.client.sound.SoundInstance;
import net.minecraft.client.sound.SoundSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import trepstudio.Sounds;

@Mixin(SoundSystem.class)
public class SoundSystemMixin {
    @ModifyVariable(method = "play(Lnet/minecraft/client/sound/SoundInstance;)V",
            at = @At("HEAD"), argsOnly = true, require = 0)
    private SoundInstance trepstudio$replace(SoundInstance sound) {
        return Sounds.replace(sound);
    }
}
