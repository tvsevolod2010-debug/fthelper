package trepstudio;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/**
 * Чужие рисунки: вшитые в мод (по открытым лицензиям) и любые ресурспаки из папки resourcepacks.
 * Паки игрока только читаются с диска. Подходят и старые, от версии 1.8.
 */
final class Packs {
    /** Полный вшитый пак. */
    static final String PIXEL = "pp";
    private static final String FILE = "f/";
    private static final String ART = "a/";
    private static final String GAME = "assets/minecraft/";
    private static final String ROOT = GAME + "textures/";
    private static final int MAX_SIDE = 2048;

    /** Пак целиком: source это ключ, который хранится в виде вещи. */
    record Pack(String source, String title, String author) {}

    /** Отдельный вшитый рисунок. kind говорит, каким вещам он подходит. */
    record Art(String kind, String id, String title) {
        String source() {
            return ART + id;
        }
    }

    private static final List<Art> ARTS = new ArrayList<>();
    private static final Map<String, Engine.Image> CACHE = new HashMap<>(); // null тоже запоминаем
    private static final Map<String, byte[]> BUILT_IN = new HashMap<>();
    private static final Map<String, Opened> OPEN = new HashMap<>();
    private static final Pattern SKY = Pattern.compile("assets/minecraft/(optifine|mcpatcher)/sky/world0/[^|]+\\.png");
    private static final int MAX_FILE = 48_000_000;
    private static List<Pack> packs = List.of();
    private static List<Pack> skies; // null: ещё не искали

    // ---------- Списки ----------

    /** Заново смотрит, какие паки лежат в папке. */
    static void scan() {
        CACHE.clear();
        skies = null;
        Models.forget();
        close();
        List<Pack> found = new ArrayList<>();
        Path dir = folder();
        if (Files.isDirectory(dir)) {
            try (Stream<Path> files = Files.list(dir)) {
                for (Path file : files.sorted().toList()) {
                    String name = file.getFileName().toString();
                    boolean zip = name.toLowerCase().endsWith(".zip") && Files.isRegularFile(file);
                    boolean unpacked = Files.isDirectory(file.resolve("assets")) && !name.equals(PackWriter.NAME);
                    if (zip || unpacked) found.add(new Pack(FILE + name, clean(name), "твоя папка resourcepacks"));
                }
            } catch (IOException e) {
                Log.warn("Не читается папка паков: " + e);
            }
        }
        found.add(new Pack(PIXEL, "Pixel Perfection", "XSSheep, CC BY-SA 4.0")); // свои паки игрока выше
        packs = found;
    }

    static List<Pack> all() {
        if (packs.isEmpty()) scan();
        return packs;
    }

    /** Все картинки неба из паков. source это "пак|путь внутри него". */
    static List<Pack> skies() {
        if (skies != null) return skies;
        List<Pack> found = new ArrayList<>();
        for (Pack pack : all()) {
            Opened opened = open(pack.source());
            if (opened == null) continue;
            for (String path : opened.skies()) {
                String name = path.substring(path.lastIndexOf('/') + 1, path.length() - 4);
                found.add(new Pack(pack.source() + "|" + path, pack.title() + ": " + name, pack.author()));
            }
        }
        skies = found;
        return found;
    }

    private static final Pattern TIME = Pattern.compile("(?m)^\\s*(start|end)Fade(In|Out)\\s*=\\s*(\\d{1,2}):(\\d{2})");
    private static final Pattern FROM = Pattern.compile("(?m)^\\s*source\\s*=\\s*(\\S+)");

    /** Ночная ли картинка: по часам в её файле .properties, а без него по названию. */
    static boolean isNight(String source) {
        String path = source.substring(source.indexOf('|') + 1);
        String dir = path.substring(0, path.lastIndexOf('/') + 1);
        String name = path.substring(dir.length(), path.length() - 4);
        List<String> files = new ArrayList<>(List.of(dir + name + ".properties"));
        for (int i = 1; i <= 12; i++) files.add(dir + "sky" + i + ".properties");
        for (String file : files) {
            byte[] bytes = bytes(source.substring(0, source.indexOf('|')), file);
            if (bytes == null) continue;
            String text = new String(bytes, StandardCharsets.UTF_8);
            Matcher from = FROM.matcher(text);
            String image = from.find() ? from.group(1) : file.replace(".properties", ".png");
            if (!image.substring(image.lastIndexOf('/') + 1).equals(name + ".png")) continue;
            int begin = -1;
            int end = -1;
            Matcher time = TIME.matcher(text);
            while (time.find()) {
                int minutes = Integer.parseInt(time.group(3)) * 60 + Integer.parseInt(time.group(4));
                if (time.group(1).equals("end") && time.group(2).equals("In")) begin = minutes;
                if (time.group(1).equals("start") && time.group(2).equals("Out")) end = minutes;
            }
            if (begin >= 0 && end >= 0) return begin > end; // видна через полночь
        }
        return name.toLowerCase(Locale.ROOT).matches(".*(night|star|moon|space).*");
    }

    /** Файл неба или null. Имя сверяется со списком найденных. */
    static byte[] sky(String source) {
        if (skies().stream().noneMatch(s -> s.source().equals(source))) return null;
        int at = source.indexOf('|');
        return bytes(source.substring(0, at), source.substring(at + 1));
    }

    /** Есть ли в паке эта вещь: картинка или объёмная модель. */
    static boolean has(String source, Catalog.Thing t) {
        for (Catalog.Tex tex : t.textures()) if (find(source, t, tex) != null) return true;
        return !t.colorOnly() && Models.solid(source, t);
    }

    /** Есть ли в паке хоть что-то для этого мода. */
    static boolean usable(Pack pack) {
        for (Catalog.Thing t : Catalog.all()) {
            if (has(pack.source(), t)) return true;
        }
        return false;
    }

    static Path folder() {
        return MinecraftClient.getInstance().getResourcePackDir();
    }

    /** "! §d§lIku §7[16x].zip" -> "Iku [16x]". */
    static String clean(String name) {
        String s = name.replaceAll("(?i)\\.zip$", "").replaceAll("§.", "").replaceAll("^[!\\s_.-]+", "").strip();
        return s.isEmpty() ? name : s;
    }

    static List<Art> arts(Catalog.Thing thing) {
        if (ARTS.isEmpty()) loadIndex();
        String kind = kind(thing.key());
        return ARTS.stream().filter(a -> a.kind().equals(kind)).toList();
    }

    private static String kind(String key) {
        for (String tool : new String[]{"sword", "pickaxe", "shovel"}) if (key.endsWith("_" + tool)) return tool;
        if (key.endsWith("_axe") || key.equals("mace")) return "axe";
        return switch (key) {
            case "bow" -> "bow";
            case "totem_of_undying" -> "totem";
            case "ender_pearl", "ender_eye", "snowball" -> "orb";
            case "experience_bottle" -> "bottle";
            case "end_crystal" -> "crystal";
            case "diamond", "emerald" -> "gem";
            case "netherite_ingot", "gold_ingot" -> "ingot";
            default -> "";
        };
    }

    private static void loadIndex() {
        byte[] index = builtIn().getOrDefault("art/index.txt", new byte[0]);
        for (String line : new String(index, StandardCharsets.UTF_8).split("\n")) {
            String[] p = line.strip().split("\\|");
            if (p.length == 3) ARTS.add(new Art(p[0], p[1], p[2]));
        }
    }

    // ---------- Картинки ----------

    /** Рисунок для одной текстуры вещи или null, если в источнике его нет. */
    static Engine.Image find(String source, Catalog.Thing thing, Catalog.Tex tex) {
        String key = source + "\n" + thing.key() + "\n" + tex.file();
        if (!CACHE.containsKey(key)) CACHE.put(key, load(source, thing, tex));
        return CACHE.get(key);
    }

    private static Engine.Image load(String source, Catalog.Thing thing, Catalog.Tex tex) {
        if (source.startsWith(ART)) {
            String id = source.substring(ART.length());
            if (!id.matches("[a-z0-9_]+")) return null;
            int at = thing.textures().indexOf(tex);
            String path = "art/" + id + (at == 0 ? "" : "_" + at) + ".png";
            return moving(resource(path), builtIn().get(path + ".mcmeta"));
        }
        for (OldNames.Place place : OldNames.places(tex.file())) {
            Engine.Image modern = source.equals(PIXEL) ? null : fromModel(source, place.path());
            if (modern != null) return modern;
            Engine.Image image = source.equals(PIXEL)
                    ? resource("pp/" + place.path()) : fromPack(source, place.path());
            if (image != null && place.crop() != null) image = crop(image, place.crop());
            if (image == null) continue;
            return place.crop() != null || source.equals(PIXEL) ? image
                    : moving(image, bytes(source, ROOT + place.path() + ".mcmeta"));
        }
        return null;
    }

    private static final Pattern LAYER = Pattern.compile("\"layer0\"\\s*:\\s*\"([a-z0-9_.:/-]+)\"");
    private static final Pattern MODEL = Pattern.compile("\"model\"\\s*:\\s*\"([a-z0-9_.:/-]+)\"");

    /** Пак может хранить рисунок под своим именем и указать его только в файле модели. */
    private static Engine.Image fromModel(String source, String path) {
        if (!path.startsWith("item/")) return null;
        String model = modelId(source, path.substring(5, path.length() - 4));
        List<String> layers = matches(LAYER, bytes(source, asset(model, "models", ".json")));
        if (layers.isEmpty()) return null;
        String texture = asset(layers.get(0), "textures", ".png");
        return moving(image(source, texture), bytes(source, texture + ".mcmeta"));
    }

    /** С 1.21.4 имя модели лежит в отдельном файле. Если моделей несколько (лук), берём обычную. */
    static String modelId(String source, String name) {
        List<String> named = matches(MODEL, bytes(source, GAME + "items/" + name + ".json"));
        return named.size() == 1 ? named.get(0) : "minecraft:item/" + name;
    }

    /** Картинка по полному пути внутри пака или null. */
    static Engine.Image image(String source, String path) {
        byte[] png = bytes(source, path);
        try {
            return png == null ? null : decode(png);
        } catch (IOException e) { // битая картинка
            return null;
        }
    }

    // "iku:item/sword" -> "assets/iku/textures/item/sword.png"
    static String asset(String id, String folder, String end) {
        int at = id.indexOf(':');
        return "assets/" + (at < 0 ? "minecraft" : id.substring(0, at)) + "/" + folder + "/" + id.substring(at + 1) + end;
    }

    private static List<String> matches(Pattern pattern, byte[] json) {
        List<String> out = new ArrayList<>();
        if (json == null) return out;
        Matcher m = pattern.matcher(new String(json, StandardCharsets.UTF_8));
        while (m.find()) if (!out.contains(m.group(1))) out.add(m.group(1));
        return out;
    }

    // Добавляет скорость кадров, если картинка это столбик кадров
    private static Engine.Image moving(Engine.Image image, byte[] meta) {
        if (image == null || image.h() <= image.w() || image.h() % image.w() != 0) return image;
        String json = meta == null ? null : new String(meta, StandardCharsets.UTF_8);
        return new Engine.Image(image.pixels(), image.w(), image.h(), Motion.read(json, image.h() / image.w()));
    }

    private static Engine.Image resource(String path) {
        byte[] png = builtIn().get(path);
        try {
            return png == null ? null : decode(png);
        } catch (IOException e) {
            return null;
        }
    }

    /** Все вшитые рисунки: они лежат в моде одним архивом. */
    private static Map<String, byte[]> builtIn() {
        if (!BUILT_IN.isEmpty()) return BUILT_IN;
        try (InputStream in = Packs.class.getResourceAsStream("/trepstudio/pictures.zip")) {
            if (in == null) return BUILT_IN;
            ZipInputStream zip = new ZipInputStream(in);
            for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
                BUILT_IN.put(e.getName(), zip.readAllBytes());
            }
        } catch (IOException e) {
            Log.warn("Не читаются вшитые рисунки: " + e);
        }
        return BUILT_IN;
    }

    private static Engine.Image fromPack(String source, String path) {
        return image(source, ROOT + path);
    }

    /** Любой файл из пака игрока. path начинается с assets/. */
    static byte[] bytes(String source, String path) {
        Opened pack = open(source);
        try {
            return pack == null ? null : pack.read(path);
        } catch (IOException | IllegalArgumentException e) {
            return null;
        }
    }

    // null, если это не пак игрока или архив битый
    private static Opened open(String source) {
        // Имя могло прийти из чужого кода сборки, поэтому берём только то, что нашли в папке сами
        if (!source.startsWith(FILE) || all().stream().noneMatch(p -> p.source().equals(source))) return null;
        if (!OPEN.containsKey(source)) {
            Opened pack = null;
            try {
                pack = new Opened(folder().resolve(source.substring(FILE.length())));
            } catch (IOException | IllegalArgumentException e) {
                Log.warn("Не открывается пак " + source + ": " + e);
            }
            OPEN.put(source, pack);
        }
        return OPEN.get(source);
    }

    /** Пак на диске: папка или архив. Архив открыт, пока открыто меню. */
    private static final class Opened {
        private final Path dir;
        private final ZipFile zip;
        private String prefix = ""; // паки часто запакованы вместе с лишней папкой

        Opened(Path path) throws IOException {
            if (Files.isDirectory(path)) {
                dir = path;
                zip = null;
                return;
            }
            dir = null;
            ZipFile opened;
            try {
                opened = new ZipFile(path.toFile());
            } catch (IllegalArgumentException e) { // русские имена в старой кодировке
                opened = new ZipFile(path.toFile(), StandardCharsets.ISO_8859_1);
            }
            zip = opened;
            for (Iterator<? extends ZipEntry> it = zip.entries().asIterator(); it.hasNext(); ) {
                String name = it.next().getName();
                int at = name.indexOf(GAME);
                if (at < 0) continue;
                prefix = name.substring(0, at);
                if (at == 0) break;
            }
        }

        /** Картинки неба: шесть граней, поэтому ширина к высоте как 3 к 2. */
        List<String> skies() {
            List<String> out = new ArrayList<>();
            if (zip != null) {
                for (Iterator<? extends ZipEntry> it = zip.entries().asIterator(); it.hasNext(); ) {
                    String name = it.next().getName();
                    if (name.startsWith(prefix) && SKY.matcher(name.substring(prefix.length())).matches()) {
                        out.add(name.substring(prefix.length()));
                    }
                }
            } else {
                for (String mod : new String[]{"optifine", "mcpatcher"}) {
                    Path sky = dir.resolve(GAME + mod + "/sky/world0");
                    if (!Files.isDirectory(sky)) continue;
                    try (Stream<Path> files = Files.walk(sky, 3)) {
                        files.map(f -> dir.relativize(f).toString().replace('\\', '/'))
                                .filter(f -> SKY.matcher(f).matches()).forEach(out::add);
                    } catch (IOException e) {
                        Log.warn("Не читается небо: " + e);
                    }
                }
            }
            out.removeIf(path -> !isSky(path));
            out.sort(null);
            return out;
        }

        private boolean isSky(String path) {
            try (InputStream in = zip == null ? Files.newInputStream(dir.resolve(path))
                    : zip.getInputStream(zip.getEntry(prefix + path))) {
                byte[] head = in.readNBytes(24);
                if (head.length < 24) return false;
                long w = side(head, 16);
                long h = side(head, 20);
                return w * 2 == h * 3 && h >= 32 && w * h <= 6144L * 4096;
            } catch (IOException e) {
                return false;
            }
        }

        byte[] read(String path) throws IOException {
            if (dir != null) {
                Path file = dir.resolve(path).normalize();
                return file.startsWith(dir.normalize()) && Files.isRegularFile(file) ? Files.readAllBytes(file) : null;
            }
            ZipEntry entry = zip.getEntry(prefix + path);
            if (entry == null || entry.getSize() > MAX_FILE) return null;
            try (InputStream in = zip.getInputStream(entry)) {
                return in.readNBytes(MAX_FILE);
            }
        }
    }

    /**
     * Освобождает память, когда меню закрыто. Картинки движущихся вещей прочитаются
     * снова сами, а остальные уже лежат в видеопамяти.
     */
    static void rest() {
        CACHE.clear();
        Models.forget();
        close();
    }

    /** Закрывает архивы, чтобы их можно было удалить или заменить. */
    static void close() {
        for (Opened pack : OPEN.values()) {
            if (pack == null || pack.zip == null) continue;
            try {
                pack.zip.close();
            } catch (IOException ignored) {
                // читать из него мы уже закончили
            }
        }
        OPEN.clear();
    }

    private static Engine.Image decode(byte[] png) throws IOException {
        // Размер лежит в начале файла: проверяем до распаковки
        if (png.length < 24 || side(png, 16) > MAX_SIDE * 16 || side(png, 20) > MAX_SIDE * 16
                || (long) side(png, 16) * side(png, 20) > (long) MAX_SIDE * MAX_SIDE) return null;
        try (NativeImage image = NativeImage.read(new ByteArrayInputStream(png))) {
            return new Engine.Image(image.copyPixelsArgb(), image.getWidth(), image.getHeight());
        }
    }

    private static int side(byte[] png, int at) {
        int v = (png[at] & 255) << 24 | (png[at + 1] & 255) << 16 | (png[at + 2] & 255) << 8 | png[at + 3] & 255;
        return v <= 0 ? Integer.MAX_VALUE : v;
    }

    // Кусок старого общего листа интерфейса. Координаты даны для листа 256x256
    private static Engine.Image crop(Engine.Image sheet, int[] c) {
        float k = sheet.w() / 256f;
        int x = Math.round(c[0] * k);
        int y = Math.round(c[1] * k);
        int w = Math.round(c[2] * k);
        int h = Math.round(c[3] * k);
        if (w < 1 || h < 1 || x + w > sheet.w() || y + h > sheet.h()) return null;
        int[] out = new int[w * h];
        boolean empty = true;
        for (int i = 0; i < h; i++) System.arraycopy(sheet.pixels(), (y + i) * sheet.w() + x, out, i * w, w);
        for (int p : out) empty &= p >>> 24 == 0;
        return empty ? null : new Engine.Image(out, w, h);
    }

    private Packs() {}
}
