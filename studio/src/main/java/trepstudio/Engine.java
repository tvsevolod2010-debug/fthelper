package trepstudio;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.AbstractTexture;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.texture.ResourceTexture;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.texture.SpriteAtlasTexture;
import net.minecraft.resource.Resource;
import net.minecraft.util.Identifier;
import trepstudio.mixin.SpriteContentsAccessor;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Меняет текстуры прямо в видеопамяти, поэтому перезапуск и перезагрузка ресурсов не нужны. */
final class Engine {
    /** motion: порядок кадров, если картинка состоит из них. Иначе null. */
    record Image(int[] pixels, int w, int h, Motion motion) {
        Image(int[] pixels, int w, int h) {
            this(pixels, w, h, null);
        }
    }

    /** Текстуры без наших правок, как в игре или в твоём ресурспаке. */
    private static final Map<String, Image> BASES = new HashMap<>();
    /** Отдельные файлы, которые мы подменили: их надо вернуть, если вид сбросили. */
    private static final Map<String, NativeImageBackedTexture> REPLACED = new HashMap<>();
    private static final Set<String> CHANGED = new HashSet<>(); // вещи, которые сейчас перекрашены
    private static final Set<String> BROKEN = new HashSet<>();
    private static final long START = System.nanoTime();

    private static Sprite witness; // после перезагрузки ресурсов игра создаёт спрайты заново
    private static int ticks;

    static float time() {
        return (System.nanoTime() - START) / 1e9f;
    }

    static void tick(MinecraftClient mc) {
        if (mc.getOverlay() != null) return; // идёт загрузка ресурсов
        Sprite now = sprite(mc, Catalog.Tex.item("stick"));
        if (now == null) return;
        if (now != witness) {
            witness = now;
            Config.LOOKS.keySet().removeIf(key -> Catalog.get(key) == null); // таких вещей в моде больше нет
            BASES.clear();
            BROKEN.clear();
            CHANGED.clear();
            // Наш пак мог принести старый вид вещи, которую потом сбросили
            for (Catalog.Thing thing : Catalog.all()) if (fromOurPack(mc, thing)) CHANGED.add(thing.key());
            applyAll();
            if (!(mc.currentScreen instanceof MenuScreen)) Packs.rest();
            return;
        }
        // Движущиеся узоры обновляем 10 раз в секунду, а кадры из паков каждый такт
        if (!Config.enabled) return;
        ticks++;
        for (Map.Entry<String, Look> e : Config.LOOKS.entrySet()) {
            Catalog.Thing thing = Catalog.get(e.getKey());
            if (thing == null || thing.colorOnly() || thing.glint() && !Config.glint) continue;
            int pace = e.getValue().moving() ? pace(thing, e.getValue()) : 0;
            if (pace > 0 && ticks % pace == 0 || animated(thing, e.getValue())) paint(thing, e.getValue());
        }
        if (!(mc.currentScreen instanceof MenuScreen)) Packs.close();
    }

    /** Раз во сколько тактов двигать узор. Большие картинки реже, огромные стоят: иначе игра начнёт дёргаться. */
    private static int pace(Catalog.Thing thing, Look look) {
        int points = 0;
        for (Catalog.Tex tex : thing.textures()) {
            Image base = base(tex);
            if (base == null) continue;
            Image from = tex.atlas() == null ? source(thing, tex, look, base) : base;
            points += from.w() * from.h();
        }
        return points <= 40_000 ? 2 : points <= 200_000 ? 10 : 0;
    }

    private static boolean fromOurPack(MinecraftClient mc, Catalog.Thing thing) {
        for (Catalog.Tex tex : thing.textures()) {
            List<Resource> found = mc.getResourceManager().getAllResources(Identifier.of(tex.file()));
            if (!found.isEmpty() && ours(found.get(found.size() - 1))) return true;
        }
        return false;
    }

    private static boolean ours(Resource resource) {
        return resource.getPackId().contains(PackWriter.NAME);
    }

    static void applyAll() {
        for (Catalog.Thing thing : Catalog.all()) apply(thing);
        World.changed();
    }

    /** Показывает в игре то, что сейчас выбрано для вещи. */
    static void apply(Catalog.Thing thing) {
        if (thing.colorOnly()) {
            World.changed();
            return;
        }
        Look look = thing.glint() && !Config.glint ? NO_GLINT : Config.look(thing.key());
        boolean own = Config.enabled && !look.isDefault();
        if (!own && !CHANGED.contains(thing.key())) return;
        paint(thing, own ? look : new Look());
        if (own) CHANGED.add(thing.key());
        else CHANGED.remove(thing.key());
    }

    private static final Look NO_GLINT = new Look();

    static {
        NO_GLINT.light = 0; // блеск складывается с картинкой, поэтому чёрного не видно
    }

    private static void paint(Catalog.Thing thing, Look look) {
        MinecraftClient mc = MinecraftClient.getInstance();
        for (Catalog.Tex tex : thing.textures()) {
            Image base = base(tex);
            if (base == null || BROKEN.contains(tex.file())) continue;
            try {
                if (tex.atlas() == null) replaceFile(mc, thing, tex, base, look);
                else repaintSprite(mc, thing, tex, base, look);
            } catch (RuntimeException e) { // одна странная текстура не должна ронять игру
                BROKEN.add(tex.file());
                Log.warn("Пропускаю " + tex.file() + ": " + e);
            }
        }
    }

    // ---------- Исходные картинки ----------

    static Image base(Catalog.Tex tex) {
        // containsKey, а не computeIfAbsent: отсутствие файла тоже надо запомнить
        if (!BASES.containsKey(tex.file())) BASES.put(tex.file(), read(Identifier.of(tex.file())));
        return BASES.get(tex.file());
    }

    private static Image read(Identifier id) {
        // Свой же пакет пропускаем, иначе перекрашивали бы уже перекрашенное
        List<Resource> found = MinecraftClient.getInstance().getResourceManager().getAllResources(id);
        for (int i = found.size() - 1; i >= 0; i--) {
            if (ours(found.get(i))) continue;
            try (InputStream in = found.get(i).getInputStream(); NativeImage image = NativeImage.read(in)) {
                return new Image(image.copyPixelsArgb(), image.getWidth(), image.getHeight());
            } catch (IOException e) {
                Log.warn("Не читается " + id + ": " + e);
            }
        }
        return null;
    }

    /** Готовые пиксели одной текстуры вещи. */
    static int[] render(Catalog.Thing thing, Catalog.Tex tex, Image image, Look look, int frame, float time) {
        int[] from = image.pixels();
        boolean first = tex.equals(thing.main());
        if (first && look.pixels == null && look.art == null && look.shape > 0 && image.h() == frame) {
            int[] shape = Shapes.draw(thing.shapes(), look.shape, image.w(), frame);
            if (shape != null) {
                // Без своей палитры новая форма берёт цвет самой вещи: алмазный меч остаётся голубым
                boolean colored = look.colors() != null || thing.shapes() == Shapes.Kind.CROSSHAIR;
                from = colored ? shape : Painter.like(shape, from);
            }
        }
        if (thing.shapes() == Shapes.Kind.ARMOR && look.pixels == null && look.art == null && look.shape > 0) {
            from = ArmorArt.paint(from, image.w(), image.h(), tex, look.shape);
        }
        from = Pixels.trim(from, image.w(), image.h(), frame, thing.trim(), look.trim);
        Look use = look;
        if (look.keepHandle && thing.group() != Catalog.Group.WEAPONS) { // деревянная рукоять бывает лишь у оружия
            use = look.copy();
            use.keepHandle = false;
        }
        return Painter.paint(from, image.w(), image.h(), frame, use, time);
    }

    // Рисунок другой формы сделан для прежней картинки, например для значка нагрудника
    private static boolean fits(Look look, Image base) {
        boolean wide = base.w() > base.h();
        return base.w() == look.pixelW && base.h() == look.pixelH || wide == look.pixelW > look.pixelH;
    }

    /** Откуда брать пиксели: рисунок из Студии, чужой рисунок или картинка игры. */
    static Image source(Catalog.Thing thing, Catalog.Tex tex, Look look, Image base) {
        if (look.pixels != null && tex.equals(thing.canvas()) && fits(look, base)) return new Image(look.pixels, look.pixelW, look.pixelH);
        Image art = look.art == null ? null : Packs.find(look.art, thing, tex);
        return art == null ? base : art;
    }

    /** Высота одного кадра: у предметов и блоков кадры лежат столбиком. */
    static int frameOf(Catalog.Tex tex, Image image) {
        boolean column = tex.atlas() != null && image.h() > image.w() && image.h() % image.w() == 0;
        return column ? image.w() : image.h();
    }

    /** Чужой рисунок сам состоит из кадров, хотя у игры он неподвижный. */
    static boolean animated(Catalog.Thing thing, Look look) {
        if (look.art == null || look.pixels != null || thing.colorOnly()) return false;
        Catalog.Tex tex = thing.main();
        Image art = Packs.find(look.art, thing, tex);
        Image base = art == null ? null : base(tex);
        return base != null && frameOf(tex, art) < art.h() && frameOf(tex, base) == base.h();
    }

    /** Один кадр в нужный момент. */
    static Image frame(Catalog.Tex tex, Image image, float time) {
        int size = frameOf(tex, image);
        if (size == image.h()) return image;
        Motion motion = image.motion();
        int number = motion == null ? (int) (time * 10) % (image.h() / size) : motion.at(time);
        int at = number * size * image.w();
        return new Image(java.util.Arrays.copyOfRange(image.pixels(), at, at + size * image.w()), image.w(), size);
    }

    private static final int SMALL = 96;

    /** Картинка для меню: один кадр главной текстуры. Большие сначала уменьшает. */
    static Image preview(Catalog.Thing thing, Look look, float time) {
        return picture(thing, thing.main(), look, time, SMALL);
    }

    /** Одна из текстур вещи, например шлем из набора брони. */
    static Image preview(Catalog.Thing thing, Catalog.Tex tex, Look look, float time) {
        return picture(thing, tex, look, time, SMALL);
    }

    private static final Map<String, int[]> ZONES = new HashMap<>();

    /** Нынешние цвета вещи: основа, детали, тени. null, если картинки нет. */
    static int[] zones(Catalog.Thing thing, Look look) {
        String key = thing.key() + System.identityHashCode(look);
        if (!ZONES.containsKey(key)) {
            ZONES.clear();
            Look solid = look.copy();
            solid.clear = 0;
            Image image = preview(thing, solid, 0);
            ZONES.put(key, image == null ? null
                    : Painter.zones(image.pixels(), image.w(), image.h(), thing.group() == Catalog.Group.WEAPONS));
        }
        return ZONES.get(key);
    }

    /** То же самое в полном размере, для Студии. */
    static Image full(Catalog.Thing thing, Look look) {
        return picture(thing, thing.canvas(), look, 0, Integer.MAX_VALUE);
    }

    private static Image picture(Catalog.Thing thing, Catalog.Tex tex, Look look, float time, int max) {
        Image base = base(tex);
        Image image = base == null ? null : source(thing, tex, look, base);
        if (image == null) return null;
        Image one = frame(tex, image, time);
        int big = Math.max(one.w(), one.h());
        if (big > max) {
            int w = Math.max(1, one.w() * max / big);
            int h = Math.max(1, one.h() * max / big);
            one = new Image(Pixels.shrink(one.pixels(), one.w(), one.h(), w, h, true), w, h);
        }
        return new Image(render(thing, tex, one, look, one.h(), time), one.w(), one.h());
    }

    // ---------- Спрайты на общем листе ----------

    private static Sprite sprite(MinecraftClient mc, Catalog.Tex tex) {
        AbstractTexture atlas = mc.getTextureManager().getTexture(Identifier.of(tex.atlas()));
        if (!(atlas instanceof SpriteAtlasTexture sheet)) return null;
        Identifier id = Identifier.of(tex.sprite());
        Sprite sprite = sheet.getSprite(id);
        return sprite != null && sprite.getContents().getId().equals(id) ? sprite : null;
    }

    private static void repaintSprite(MinecraftClient mc, Catalog.Thing thing, Catalog.Tex tex, Image base, Look look) {
        Sprite sprite = sprite(mc, tex);
        if (sprite == null) return;
        NativeImage[] levels = ((SpriteContentsAccessor) (Object) sprite.getContents()).trepstudio$getImages();
        int w = levels[0].getWidth();
        int h = levels[0].getHeight();
        int frame = sprite.getContents().getHeight();
        Image from = source(thing, tex, look, base);
        if (h == frame) from = frame(tex, from, time());
        if (from.w() != w || from.h() != h) { // место на листе игры фиксировано, подгоняем под него
            boolean soft = !tex.sprite().startsWith("item/");
            from = new Image(Pixels.fitFrames(from.pixels(), from.w(), from.h(), frameOf(tex, from), w, h, frame, soft), w, h);
        }
        int[] pixels = render(thing, tex, from, look, frame, time());
        for (NativeImage level : levels) {
            int lw = level.getWidth();
            int lh = level.getHeight();
            write(level, lw == w ? pixels : average(pixels, w, h, lw, lh));
        }
        mc.getTextureManager().getTexture(Identifier.of(tex.atlas())).bindTexture();
        sprite.upload();
    }

    // Уменьшенные копии: среднее по видимым пикселям
    private static int[] average(int[] from, int w, int h, int toW, int toH) {
        int[] to = new int[toW * toH];
        int kx = w / toW;
        int ky = h / toH;
        for (int y = 0; y < toH; y++) {
            for (int x = 0; x < toW; x++) {
                int a = 0, r = 0, g = 0, b = 0, n = 0;
                for (int i = 0; i < kx * ky; i++) {
                    int c = from[(y * ky + i / kx) * w + x * kx + i % kx];
                    a += c >>> 24;
                    if (c >>> 24 == 0) continue;
                    r += c >> 16 & 255;
                    g += c >> 8 & 255;
                    b += c & 255;
                    n++;
                }
                if (n > 0) to[y * toW + x] = Color.withAlpha(Color.rgb(r / n, g / n, b / n), a / (kx * ky));
            }
        }
        return to;
    }

    static void write(NativeImage image, int[] pixels) {
        int w = image.getWidth();
        for (int i = 0; i < pixels.length; i++) image.setColorArgb(i % w, i / w, pixels[i]);
    }

    // ---------- Отдельные файлы: броня, солнце, окна ----------

    private static void replaceFile(MinecraftClient mc, Catalog.Thing thing, Catalog.Tex tex, Image base, Look look) {
        Identifier id = Identifier.of(tex.file());
        NativeImageBackedTexture ours = REPLACED.get(tex.file());
        if (look.isDefault() && !fromOurPack(mc, thing)) {
            if (ours == null) return;
            REPLACED.remove(tex.file());
            mc.getTextureManager().registerTexture(id, new ResourceTexture(id));
            return;
        }
        Image from = source(thing, tex, look, base); // отдельный файл может быть любого размера
        int[] pixels = render(thing, tex, from, look, from.h(), time());
        boolean alive = ours != null && mc.getTextureManager().getTexture(id) == ours
                && ours.getImage() != null && ours.getImage().getWidth() == from.w()
                && ours.getImage().getHeight() == from.h();
        if (!alive) {
            ours = thing.glint() ? new Blurred(from.w(), from.h())
                    : new NativeImageBackedTexture(from.w(), from.h(), false);
            mc.getTextureManager().registerTexture(id, ours);
            REPLACED.put(tex.file(), ours);
        }
        write(ours.getImage(), pixels);
        ours.upload();
    }

    private Engine() {}
}
