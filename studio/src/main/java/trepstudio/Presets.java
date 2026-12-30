package trepstudio;

import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/** Готовые наборы: один цвет и узор на оружие, броню и главное на экране. */
final class Presets {
    record Preset(String title, int palette, Look.Pattern weapon, Look.Pattern armor, int sword, int totem, int crosshair) {
        Look look(Catalog.Thing t) {
            Look look = new Look();
            look.palette = palette;
            look.pattern = switch (t.group()) {
                case WEAPONS -> weapon;
                case ARMOR -> armor;
                default -> Look.Pattern.PLAIN;
            };
            if (t.shapes() == Shapes.Kind.SWORD) look.shape = sword;
            if (t.shapes() == Shapes.Kind.TOTEM) look.shape = totem;
            if (t.shapes() == Shapes.Kind.AXE) look.shape = 1 + sword % (Shapes.names(Shapes.Kind.AXE).length - 1);
            if (t.shapes() == Shapes.Kind.ORB) look.shape = totem;
            if (t.shapes() == Shapes.Kind.CROSSHAIR) {
                look = new Look();
                look.shape = crosshair;
            }
            return look;
        }

        void wear() {
            Config.LOOKS.clear();
            for (Catalog.Thing t : Catalog.all()) {
                boolean fits = t.group() == Catalog.Group.WEAPONS || t.group() == Catalog.Group.ARMOR
                        || EXTRA.contains(t.key());
                if (fits) Config.setLook(t.key(), look(t));
            }
        }
    }

    private static final Set<String> EXTRA = Set.of("totem_of_undying", "ender_pearl", "crosshair", "selection",
            "experience", "fire");

    static final Preset[] ALL = {
            new Preset("Пожар", 0, Look.Pattern.WAVE, Look.Pattern.DIAGONAL, 2, 1, 3),
            new Preset("Мороз", 1, Look.Pattern.SCAN, Look.Pattern.PLAIN, 3, 3, 2),
            new Preset("Ночной клуб", 2, Look.Pattern.FLOW, Look.Pattern.DIAGONAL, 1, 4, 4),
            new Preset("Джунгли", 5, Look.Pattern.HALVES, Look.Pattern.PLAIN, 8, 3, 6),
            new Preset("Сакура", 8, Look.Pattern.TWINKLE, Look.Pattern.PLAIN, 1, 1, 1),
            new Preset("Могила", 13, Look.Pattern.CRACKS, Look.Pattern.CRACKS, 7, 2, 5)};

    /** Случайный набор: одна палитра на всё, чтобы вещи сочетались. */
    static Preset random() {
        Look.Pattern[] patterns = Look.Pattern.values();
        return new Preset("Случайный", pick(Palette.ALL.length), patterns[pick(patterns.length)],
                patterns[pick(patterns.length)], pick(Shapes.names(Shapes.Kind.SWORD).length),
                pick(Shapes.names(Shapes.Kind.TOTEM).length), pick(Shapes.names(Shapes.Kind.CROSSHAIR).length));
    }

    private static int pick(int count) {
        return ThreadLocalRandom.current().nextInt(count);
    }

    private Presets() {}
}
