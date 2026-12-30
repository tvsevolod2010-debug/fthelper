package trepstudio;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.util.Identifier;

import java.io.ByteArrayInputStream;
import java.io.IOException;

/** Небо из паков: шесть граней одной картинкой, как их рисуют для OptiFine. */
public final class SkyBox {
    private static final float FAR = 50; // ближе края видимости даже при самой малой дальности прорисовки

    /**
     * Грани куба: номер клетки картинки (3 на 2) и четыре угла x, y, z.
     * Углы идут по картинке: слева сверху, слева снизу, справа снизу, справа сверху.
     */
    static final int[][] FACES = {
            {0, -1, -1, 1, 1, -1, 1, 1, -1, -1, -1, -1, -1}, // низ
            {1, 1, 1, 1, -1, 1, 1, -1, 1, -1, 1, 1, -1},     // верх
            {2, 1, 1, -1, 1, -1, -1, 1, -1, 1, 1, 1, 1},     // восток
            {3, 1, 1, 1, 1, -1, 1, -1, -1, 1, -1, 1, 1},     // юг
            {4, -1, 1, 1, -1, -1, 1, -1, -1, -1, -1, 1, -1}, // запад
            {5, -1, 1, -1, -1, -1, -1, 1, -1, -1, 1, 1, -1}  // север
    };

    /** Одна картинка неба в видеопамяти: дневная или ночная. */
    private static final class Layer {
        final Identifier id;
        final String key; // вещь каталога, у которой выбрана картинка
        String loaded = "";
        Blurred texture;

        Layer(String name, String key) {
            id = Identifier.of("trepstudio", name);
            this.key = key;
        }

        /** Загружает картинку, если выбрали другую. false, если показывать нечего. */
        boolean ready() {
            Look look = Config.enabled ? Config.LOOKS.get(key) : null;
            String art = look == null || look.art == null ? "" : look.art;
            if (!art.equals(loaded)) load(art);
            return texture != null;
        }

        private void load(String art) {
            loaded = art;
            broken = false;
            MinecraftClient mc = MinecraftClient.getInstance();
            if (texture != null) mc.getTextureManager().destroyTexture(id);
            NativeImage image = art.isEmpty() ? null : read(art);
            texture = image == null ? null : new Blurred(image);
            if (texture == null) return;
            mc.getTextureManager().registerTexture(id, texture);
            if (texture.getImage() != null) texture.getImage().close(); // картинка уже в видеопамяти, вторая копия заняла бы до 100 МБ
        }
    }

    private static final Layer DAY = new Layer("sky_day", Catalog.SKY);
    private static final Layer NIGHT = new Layer("sky_night", Catalog.NIGHT);
    private static boolean broken;

    /** Вызывает миксин: обычное небо уже нарисовано, а солнце, луна и звёзды ещё нет. */
    public static void render() {
        boolean day = DAY.ready();
        boolean night = NIGHT.ready();
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!day && !night || broken || mc.world == null) return;
        try {
            float light = mc.world.getSkyBrightness(1f);
            float dark = darkness(light);
            // Если ночная картинка есть, дневную не темним: ночная плавно её закроет
            if (day && !(night && dark >= 1)) draw(mc, DAY, tint(Config.look(Catalog.SKY), night ? 1 : light));
            if (night && dark > 0.01f) {
                draw(mc, NIGHT, Color.alpha(tint(Config.look(Catalog.NIGHT), 1), dark));
            }
        } catch (RuntimeException e) { // без неба играть можно, а вылетать нельзя
            broken = true;
            Log.warn("Небо из пака выключено: " + e);
        }
    }

    /** 0 днём, 1 ночью. Яркость неба в игре от 0.2 до 1. */
    static float darkness(float light) {
        return Math.max(0, Math.min(1, (0.85f - light) / 0.5f));
    }

    /** Без ночной картинки ночью темнее, а выбранная палитра слегка окрашивает картинку. */
    static int tint(Look look, float day) {
        int chosen = World.color(look);
        int color = chosen < 0 ? 0xFFFFFFFF : Color.mix(0xFFFFFFFF, 0xFF000000 | chosen, 0.55f);
        float bright = Math.max(0.35f, Math.min(1, day)) * Math.min(1, look.light / 100f);
        return Color.mix(0xFF000000, color, bright);
    }

    private static void draw(MinecraftClient mc, Layer sky, int color) {
        RenderLayer layer = RenderLayer.getGuiTexturedOverlay(sky.id); // рисует поверх неба и не мешает блокам
        VertexConsumerProvider.Immediate buffers = mc.getBufferBuilders().getEntityVertexConsumers();
        VertexConsumer out = buffers.getBuffer(layer);
        float padU = 0.5f / sky.texture.w; // полпикселя, чтобы на стыках не было видно соседнюю грань
        float padV = 0.5f / sky.texture.h;
        for (int[] face : FACES) {
            float u0 = face[0] % 3 / 3f + padU;
            float u1 = (face[0] % 3 + 1) / 3f - padU;
            float v0 = face[0] / 3 / 2f + padV;
            float v1 = (face[0] / 3 + 1) / 2f - padV;
            // Обе стороны: какая из них видна изнутри, решает игра
            for (int i = 0; i < 8; i++) {
                int corner = i < 4 ? i : 7 - i;
                out.vertex(face[1 + corner * 3] * FAR, face[2 + corner * 3] * FAR, face[3 + corner * 3] * FAR)
                        .texture(corner < 2 ? u0 : u1, corner == 0 || corner == 3 ? v0 : v1).color(color);
            }
        }
        buffers.draw(layer);
    }

    private static NativeImage read(String art) {
        byte[] png = Packs.sky(art);
        if (png == null) return null;
        try {
            return NativeImage.read(new ByteArrayInputStream(png));
        } catch (IOException e) {
            return null;
        }
    }

    /** Значок для меню: одна сторона неба. */
    static Engine.Image thumb(String art, int size) {
        try (NativeImage image = read(art)) {
            if (image == null) return null;
            int side = image.getHeight() / 2;
            int left = image.getWidth() / 3 * 2; // клетка с севером: справа внизу
            int[] out = new int[size * size];
            for (int i = 0; i < out.length; i++) {
                out[i] = 0xFF000000 | image.getColorArgb(left + i % size * side / size, side + i / size * side / size);
            }
            return new Engine.Image(out, size, size);
        }
    }

    private SkyBox() {}
}
