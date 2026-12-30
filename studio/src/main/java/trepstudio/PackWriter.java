package trepstudio;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.resource.ResourcePackManager;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Записывает вид вещей обычным ресурспаком. Нужен в двух случаях: чтобы у новой формы
 * появилась правильная толщина в руке и чтобы отдать набор тому, у кого нет мода.
 */
final class PackWriter {
    static final String NAME = "TrepStudio";
    private static final int FORMAT = 46; // Minecraft 1.21.4

    /** Сколько текстур записано, -1 при ошибке. */
    static int write() {
        MinecraftClient mc = MinecraftClient.getInstance();
        Path root = mc.getResourcePackDir().resolve(NAME);
        int count = 0;
        try {
            clear(root.resolve("assets"));
            Files.createDirectories(root);
            Files.writeString(root.resolve("pack.mcmeta"), "{\"pack\":{\"pack_format\":" + FORMAT
                    + ",\"description\":\"Сделано в TrepStudio\"}}\n");
            for (Map.Entry<String, Look> e : Config.LOOKS.entrySet()) {
                Catalog.Thing thing = Catalog.get(e.getKey());
                if (thing == null || thing.colorOnly()) continue;
                for (Catalog.Tex tex : thing.textures()) {
                    Engine.Image base = Engine.base(tex);
                    // Кадры огня и лавы описаны в отдельном файле, их пак не трогает
                    if (base == null || thing.group() == Catalog.Group.WORLD && base.h() > base.w() * 2) continue;
                    Engine.Image from = fit(tex, Engine.source(thing, tex, e.getValue(), base), base);
                    int[] pixels = Engine.render(thing, tex, from, e.getValue(), from.h(), 0);
                    Path file = root.resolve("assets/minecraft").resolve(tex.file());
                    Files.createDirectories(file.getParent());
                    try (NativeImage image = new NativeImage(from.w(), from.h(), false)) {
                        Engine.write(image, pixels);
                        image.writeTo(file);
                    }
                    if (thing.glint()) { // без этого блеск станет квадратиками
                        Files.writeString(file.resolveSibling(file.getFileName() + ".mcmeta"),
                                "{\"texture\":{\"blur\":true}}\n");
                    }
                    count++;
                }
                Look look = e.getValue();
                if (look.art != null && look.pixels == null) Models.write(root, thing, look);
            }
            return count + Sounds.write(root);
        } catch (IOException e) {
            Log.warn("Не удалось записать ресурспак: " + e);
            return -1;
        }
    }

    // На лист предметов годятся только квадраты 16, 32, 64 или 128: иначе у всей игры пропадёт сглаживание вдали
    private static Engine.Image fit(Catalog.Tex tex, Engine.Image image, Engine.Image base) {
        if (image == base) return base;
        Engine.Image one = Engine.frame(tex, image, 0);
        if (!Catalog.BLOCKS.equals(tex.atlas())) return one;
        int side = 16;
        while (side < 128 && side < one.w()) side *= 2;
        if (one.w() == side && one.h() == side) return one;
        return new Engine.Image(Pixels.shrink(one.pixels(), one.w(), one.h(), side, side, false), side, side);
    }

    /** Включает пак и перезагружает ресурсы: модели предметов соберутся по новому контуру. */
    static void enable() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ResourcePackManager manager = mc.getResourcePackManager();
        manager.scanPacks();
        String id = "file/" + NAME;
        boolean was = manager.getEnabledIds().contains(id);
        manager.enable(id);
        if (was) mc.reloadResources();
        else mc.options.refreshResourcePacks(manager);
    }

    // Удаляем только картинки, которые сами же и записали
    private static void clear(Path assets) throws IOException {
        if (!Files.isDirectory(assets)) return;
        List<Path> files;
        try (Stream<Path> tree = Files.walk(assets)) {
            files = tree.sorted(Comparator.reverseOrder()).toList();
        }
        for (Path file : files) {
            try {
                Files.deleteIfExists(file);
            } catch (IOException e) { // игра ещё читает этот файл: остальное из-за него не бросаем
                Log.warn("Не удалился старый файл " + file.getFileName() + ": " + e.getClass().getSimpleName());
            }
        }
    }

    private PackWriter() {}
}
