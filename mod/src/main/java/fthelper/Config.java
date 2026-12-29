package fthelper;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/** Все настройки. Имена в файле старые, поэтому прошлые настройки не слетят. */
final class Config {
    static final class Flag {
        private final String id;
        private final boolean standard;
        boolean on;

        private Flag(String id, boolean standard) {
            this.id = id;
            this.standard = standard;
            this.on = standard;
            FLAGS.add(this);
        }

        void set(boolean value) {
            on = value;
        }

        boolean get() {
            return on;
        }
    }

    static final class Number {
        private final String id;
        private final int standard;
        final int min;
        final int max;
        int value;

        private Number(String id, int standard, int min, int max) {
            this.id = id;
            this.standard = standard;
            this.min = min;
            this.max = max;
            this.value = standard;
            NUMBERS.add(this);
        }

        void set(int number) {
            value = Math.max(min, Math.min(max, number));
        }

        int get() {
            return value;
        }
    }

    static final class Line {
        private final String id;
        String value = "";

        private Line(String id) {
            this.id = id;
            LINES.add(this);
        }
    }

    private static final List<Flag> FLAGS = new ArrayList<>();
    private static final List<Number> NUMBERS = new ArrayList<>();
    private static final List<Line> LINES = new ArrayList<>();

    // Панели
    static final Flag INFO = new Flag("info", true);
    static final Flag COORDS = new Flag("coords", true);
    static final Flag TOTEMS = new Flag("totems", true);
    static final Flag SUPPLIES = new Flag("supplies", true);
    static final Flag ARMOR = new Flag("armor", true);
    static final Flag EFFECTS = new Flag("effects", true);
    static final Flag TOASTS = new Flag("toasts", true);

    // Цель
    static final Flag TIMERS = new Flag("timers", true);
    static final Flag POPS = new Flag("pops", true);

    // Автосвап
    static final Flag SWAP = new Flag("autoSwap", true);
    static final Flag SWAP_SPHERE = new Flag("swapSphere", false);
    static final Line SWAP_FIRST = new Line("swapFirst");
    static final Line SWAP_SECOND = new Line("swapSecond");
    static final Number SWAP_PAUSE = new Number("swapPause", 2, 1, 6);

    // Аукцион
    static final Flag AUCTION = new Flag("auctionOn", true);
    static final Number AH_MODE = new Number("ahMode", 0, 0, Ranking.Mode.values().length - 1);
    static final Flag AH_TAGS = new Flag("ahTags", true);
    static final Flag AH_DIM = new Flag("ahDim", false);
    static final Flag AH_SKIP_WORN = new Flag("ahSkipWorn", true);
    static final Flag AH_SOUND = new Flag("ahSound", true);
    static final Number AH_ALERT = new Number("ahAlert", 30, 10, 80);
    static final Line AH_BUDGET = new Line("ahBudget");
    static final Line AH_RECENT = new Line("ahRecent"); // последние запросы, каждый с новой строки

    // Полезное
    static final Flag BRIGHT = new Flag("bright", false);
    static final Number OLD_GAMMA = new Number("oldGamma", 50, 0, 100);

    // Тема
    static final Number HUE = new Number("themeHue", 195, 0, 359);
    static final Number SATURATION = new Number("themeSaturation", 45, 0, 100);
    static final Number OPACITY = new Number("themeOpacity", 60, 20, 100);
    static final Number RADIUS = new Number("themeRadius", 6, 0, 9);
    static final Flag LIGHT = new Flag("themeLight", false);
    static final Flag RAINBOW = new Flag("themeRainbow", false); // цвет темы медленно плывёт по кругу
    static final Flag EDGE = new Flag("themeEdge", false);       // кромка панелей цвета темы

    // Окно меню: сдвиг от центра экрана и размер
    static final Number MENU_X = new Number("menuX", 0, -4000, 4000);
    static final Number MENU_Y = new Number("menuY", 0, -4000, 4000);
    static final Number MENU_SCALE = new Number("menuScale", 100, 60, 180);

    private static final Path FILE = file("fthelper.properties");

    static Path file(String name) {
        return FabricLoader.getInstance().getConfigDir().resolve(name);
    }

    static Ranking.Mode auctionMode() {
        return Ranking.Mode.values()[AH_MODE.value];
    }

    static void load() {
        if (!Files.exists(FILE)) return;
        Properties p = new Properties();
        try (Reader reader = Files.newBufferedReader(FILE)) {
            p.load(reader);
        } catch (IOException | IllegalArgumentException e) {
            System.err.println("[TrepHelper] Не удалось прочитать настройки: " + e);
            return;
        }
        for (Flag f : FLAGS) f.on = Boolean.parseBoolean(p.getProperty(f.id, String.valueOf(f.standard)));
        for (Number n : NUMBERS) n.set(number(p, n.id, n.standard));
        for (Line l : LINES) l.value = p.getProperty(l.id, "");
        Hud.load(p);
        Target.load(p);
    }

    static void save() {
        Properties p = new Properties();
        for (Flag f : FLAGS) p.setProperty(f.id, String.valueOf(f.on));
        for (Number n : NUMBERS) p.setProperty(n.id, String.valueOf(n.value));
        for (Line l : LINES) p.setProperty(l.id, l.value);
        Hud.store(p);
        Target.store(p);
        StringWriter text = new StringWriter();
        try {
            p.store(text, "TrepHelper");
        } catch (IOException e) {
            return; // StringWriter не падает
        }
        MarketMemory.write(FILE, text.toString());
    }

    static int number(Properties p, String name, int fallback) {
        try {
            return Integer.parseInt(p.getProperty(name, String.valueOf(fallback)).strip());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private Config() {}
}
