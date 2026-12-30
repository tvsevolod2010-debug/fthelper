package trepstudio;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** Настройки и выбранный вид вещей. Файл config/trepstudio/settings.properties. */
final class Config {
    /** Ключ вещи из каталога -> её вид. Здесь только то, что отличается от игры. */
    static final Map<String, Look> LOOKS = new TreeMap<>();
    static final Map<String, String> SOUNDS = new TreeMap<>();
    /** Сборки в порядке добавления: название -> код. */
    static final Map<String, String> BUILDS = new LinkedHashMap<>();

    /** Избранные виды: паки, рисунки и формы. */
    static final Set<String> FAVORITES = new TreeSet<>();

    static boolean enabled = true;
    static boolean glint = true;   // блеск зачарованных вещей
    static boolean trims = true;   // узоры отделки на броне
    static int accent = 0xFFA23A;

    private static final Path DIR = FabricLoader.getInstance().getConfigDir().resolve("trepstudio");
    private static final Path FILE = DIR.resolve("settings.properties");

    static Path dir() {
        return DIR;
    }

    static Look look(String key) {
        Look look = LOOKS.get(key);
        return look == null ? new Look() : look;
    }

    static void setLook(String key, Look look) {
        if (look.isDefault()) LOOKS.remove(key);
        else LOOKS.put(key, look);
    }

    static void load() {
        if (!Files.exists(FILE)) return;
        Properties p = new Properties();
        try (Reader reader = Files.newBufferedReader(FILE)) {
            p.load(reader);
        } catch (IOException | IllegalArgumentException e) {
            Log.warn("Не удалось прочитать настройки: " + e);
            keepBroken();
            return;
        }
        enabled = Boolean.parseBoolean(p.getProperty("enabled", "true"));
        glint = Boolean.parseBoolean(p.getProperty("glint", "true"));
        trims = Boolean.parseBoolean(p.getProperty("trims", "true"));
        int color = Color.parse(p.getProperty("accent", ""));
        if (color >= 0) accent = color;
        for (String id : p.getProperty("favorites", "").split("\n")) if (!id.isBlank()) FAVORITES.add(id);
        for (String key : p.stringPropertyNames()) {
            String value = p.getProperty(key);
            if (key.startsWith("look.")) {
                Look look = Look.read(value);
                if (look != null) LOOKS.put(key.substring(5), look);
            } else if (key.startsWith("sound.")) {
                SOUNDS.put(key.substring(6), value);
            }
        }
        for (int i = 0; p.containsKey("build." + i + ".name"); i++) {
            BUILDS.put(p.getProperty("build." + i + ".name"), p.getProperty("build." + i + ".code", ""));
        }
    }

    // Иначе при выходе испорченный файл заменился бы пустыми настройками и сборки пропали бы насовсем
    private static void keepBroken() {
        try {
            Files.copy(FILE, DIR.resolve("settings-broken.properties"), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            Log.warn("Не удалось сохранить копию настроек: " + e);
        }
    }

    static void save() {
        Properties p = new Properties();
        p.setProperty("enabled", String.valueOf(enabled));
        p.setProperty("glint", String.valueOf(glint));
        p.setProperty("trims", String.valueOf(trims));
        p.setProperty("accent", Color.hex(accent));
        p.setProperty("favorites", String.join("\n", FAVORITES));
        LOOKS.forEach((key, look) -> p.setProperty("look." + key, look.write()));
        SOUNDS.forEach((key, sound) -> p.setProperty("sound." + key, sound));
        int i = 0;
        for (Map.Entry<String, String> build : BUILDS.entrySet()) {
            p.setProperty("build." + i + ".name", build.getKey());
            p.setProperty("build." + i++ + ".code", build.getValue());
        }
        StringWriter text = new StringWriter();
        try {
            p.store(text, "TrepStudio");
            Files.createDirectories(DIR);
            Path temp = DIR.resolve("settings.tmp");
            Files.writeString(temp, text.toString(), StandardCharsets.UTF_8);
            Files.move(temp, FILE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            Log.warn("Не удалось сохранить настройки: " + e);
        }
    }

    private Config() {}
}
