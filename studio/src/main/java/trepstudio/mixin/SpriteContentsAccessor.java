package trepstudio.mixin;

import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.SpriteContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(SpriteContents.class)
public interface SpriteContentsAccessor {
    /** Картинка предмета и её уменьшенные копии для далёких блоков. */
    @Accessor("mipmapLevelsImages")
    NativeImage[] trepstudio$getImages();
}
