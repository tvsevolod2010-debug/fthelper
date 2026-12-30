package trepstudio;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.texture.NativeImage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Модели предметов из паков: объёмные мечи и то, как автор повернул вещь в руке.
 * Живьём их не подставить, поэтому они попадают в игру через ресурспак мода.
 */
final class Models {
    /** elements == null: вещь плоская, но у неё своя поза. */
    private record Model(JsonElement elements, JsonObject textures, JsonObject display, JsonElement light, String parent) {}

    private static final Set<String> PARENTS = Set.of("item/generated", "item/handheld", "item/handheld_rod",
            "item/handheld_mace", "builtin/generated");
    private static final Map<String, Model> CACHE = new HashMap<>(); // null тоже запоминаем

    static void forget() {
        CACHE.clear();
    }

    /** Есть ли в паке объёмная модель этой вещи. */
    static boolean solid(String source, Catalog.Thing thing) {
        String name = name(thing.main());
        Model model = name == null ? null : find(source, name);
        return model != null && model.elements() != null;
    }

    // Имя предмета, если это картинка предмета, который игра рисует обычной моделью
    private static String name(Catalog.Tex tex) {
        if (!tex.file().startsWith("textures/item/")) return null;
        String name = tex.file().substring("textures/item/".length(), tex.file().length() - ".png".length());
        return name.equals("trident") ? null : name;
    }

    private static Model find(String source, String name) {
        String key = source + "\n" + name;
        if (!CACHE.containsKey(key)) {
            Model model = null;
            try {
                model = read(source, name);
                if (model == null && name.startsWith("netherite_")) model = read(source, name.replace("netherite", "diamond"));
            } catch (RuntimeException e) { // в чужом файле может быть что угодно
                Log.warn("Не читается модель " + name + " в паке " + source + ": " + e.getClass().getSimpleName());
            }
            CACHE.put(key, model);
        }
        return CACHE.get(key);
    }

    private static Model read(String source, String name) {
        String id = Packs.modelId(source, name);
        JsonElement elements = null;
        JsonElement light = null;
        JsonObject textures = new JsonObject();
        JsonObject display = new JsonObject();
        String parent = null;
        for (int depth = 0; depth < 6 && id != null; depth++) { // от вещи к её родителям
            byte[] bytes = Packs.bytes(source, Packs.asset(id, "models", ".json"));
            if (bytes == null) {
                parent = id.replace("minecraft:", "");
                break;
            }
            JsonObject json = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
            if (elements == null) elements = json.get("elements");
            if (light == null) light = json.get("gui_light");
            addMissing(textures, json.get("textures"));
            addMissing(display, json.get("display"));
            id = json.has("parent") ? json.get("parent").getAsString() : null;
        }
        // До 1.9 поза в руке задавалась иначе, нынешняя игра её не понимает
        display.remove("firstperson");
        display.remove("thirdperson");
        if (!display.has("firstperson_righthand") && !display.has("thirdperson_righthand")) return null;
        if (elements != null && !understood(elements, textures)) return null;
        if (elements == null && !(textures.size() == 1 && textures.has("layer0"))) return null; // многослойные не трогаем
        return new Model(elements, textures, display, light, parent);
    }

    private static void addMissing(JsonObject to, JsonElement from) {
        if (from == null) return;
        for (Map.Entry<String, JsonElement> e : from.getAsJsonObject().entrySet()) {
            if (!to.has(e.getKey())) to.add(e.getKey(), e.getValue());
        }
    }

    /** Кладёт модели вещи в ресурспак мода. */
    static void write(Path root, Catalog.Thing thing, Look look) throws IOException {
        for (Catalog.Tex tex : thing.textures()) {
            String name = name(tex);
            Model model = name == null ? null : find(look.art, name);
            if (model == null) continue;
            try {
                write(root, look, name, model);
            } catch (RuntimeException e) {
                Log.warn("Модель " + name + " пропущена: " + e);
            }
        }
    }

    private static void write(Path root, Look look, String name, Model model) throws IOException {
        JsonObject out = new JsonObject();
        JsonObject textures = new JsonObject();
        if (model.elements() == null) {
            boolean known = model.parent() != null && PARENTS.contains(model.parent());
            out.addProperty("parent", known ? model.parent() : "item/handheld");
            textures.addProperty("layer0", "minecraft:item/" + name); // эту картинку мод уже записал
        } else {
            if (!textures(root, look, name, model, textures)) return;
            out.add("elements", model.elements());
            if (model.light() != null) out.add("gui_light", model.light());
        }
        out.add("textures", textures);
        out.add("display", model.display());
        Path file = root.resolve("assets/minecraft/models/item/" + name + ".json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, out.toString());
    }

    /**
     * Поймёт ли эту модель игра 1.21.4. В новых версиях углы и размеры свободнее, и такая
     * модель здесь превратилась бы в фиолетовый куб.
     */
    private static boolean understood(JsonElement elements, JsonObject textures) {
        for (JsonElement item : elements.getAsJsonArray()) {
            JsonObject part = item.getAsJsonObject();
            for (String corner : new String[]{"from", "to"}) {
                if (part.getAsJsonArray(corner).size() != 3) return false;
                for (JsonElement v : part.getAsJsonArray(corner)) if (v.getAsFloat() < -16 || v.getAsFloat() > 32) return false;
            }
            if (part.has("rotation")) {
                JsonObject turn = part.getAsJsonObject("rotation");
                if (!turn.has("angle") || !turn.has("axis") || !turn.has("origin")) return false;
                float angle = Math.abs(turn.get("angle").getAsFloat());
                if (angle != 0 && angle != 22.5f && angle != 45) return false;
            }
            for (Map.Entry<String, JsonElement> face : part.getAsJsonObject("faces").entrySet()) {
                String key = face.getValue().getAsJsonObject().get("texture").getAsString();
                for (int i = 0; i < 6 && key.startsWith("#"); i++) { // "#0" -> "#main" -> картинка
                    JsonElement next = textures.get(key.substring(1));
                    if (next == null) return false;
                    key = next.getAsString();
                }
                if (key.startsWith("#")) return false;
            }
        }
        return true;
    }

    // false, если какой-то картинки нет: тогда лучше обычная вещь, чем фиолетовая
    private static boolean textures(Path root, Look look, String name, Model model, JsonObject out) throws IOException {
        Map<Path, Engine.Image> images = new HashMap<>();
        Map<Path, byte[]> metas = new HashMap<>();
        int number = 0;
        for (Map.Entry<String, JsonElement> e : model.textures().entrySet()) {
            String id = e.getValue().getAsString();
            if (id.startsWith("#")) {
                out.addProperty(e.getKey(), id);
                continue;
            }
            String path = Packs.asset(id, "textures", ".png");
            Engine.Image image = Packs.image(look.art, path);
            if (image == null) {
                String game = "assets/minecraft/";
                if (!path.startsWith(game)
                        || Engine.base(new Catalog.Tex(null, null, path.substring(game.length()))) == null) return false;
                out.addProperty(e.getKey(), id); // картинка самой игры
                continue;
            }
            String own = "item/trepstudio_" + name + "_" + number++;
            Path file = root.resolve("assets/minecraft/textures/" + own + ".png");
            images.put(file, image);
            byte[] meta = Packs.bytes(look.art, path + ".mcmeta");
            if (meta != null) metas.put(file.resolveSibling(file.getFileName() + ".mcmeta"), meta);
            out.addProperty(e.getKey(), "minecraft:" + own);
        }
        for (Map.Entry<Path, Engine.Image> e : images.entrySet()) save(e.getKey(), even(e.getValue()), look);
        for (Map.Entry<Path, byte[]> e : metas.entrySet()) Files.write(e.getKey(), e.getValue());
        return true;
    }

    // Стороны должны быть 16, 32, 64 и так далее, иначе у всей игры пропадёт сглаживание вдали
    private static Engine.Image even(Engine.Image image) {
        int w = 16;
        while (w < image.w() && w < 512) w *= 2;
        boolean column = image.h() > image.w() && image.h() % image.w() == 0; // кадры друг под другом
        int h = 16;
        while (h < image.h() && h < 512) h *= 2;
        if (column) h = w * (image.h() / image.w());
        if (w == image.w() && h == image.h()) return image;
        return new Engine.Image(Pixels.resize(image.pixels(), image.w(), image.h(), w, h), w, h);
    }

    private static void save(Path file, Engine.Image image, Look look) throws IOException {
        Files.createDirectories(file.getParent());
        int[] pixels = Painter.paint(image.pixels(), image.w(), image.h(), image.h(), look, 0);
        try (NativeImage out = new NativeImage(image.w(), image.h(), false)) {
            Engine.write(out, pixels);
            out.writeTo(file);
        }
    }

    private Models() {}
}
