package trepstudio;

import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;

/** Текстура со сглаживанием: для блеска чар и неба. Без него видны квадратики. */
final class Blurred extends NativeImageBackedTexture {
    final int w;
    final int h;

    Blurred(int w, int h) {
        super(w, h, false);
        this.w = w;
        this.h = h;
        bilinear = true;
    }

    Blurred(NativeImage image) {
        super(image);
        w = image.getWidth();
        h = image.getHeight();
        bilinear = true;
    }
}
