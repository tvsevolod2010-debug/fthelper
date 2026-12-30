package trepstudio;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Где та же картинка лежала в старых версиях игры: многие PvP паки сделаны ещё для 1.8. */
final class OldNames {
    /** crop: {x, y, ширина, высота} на общем листе или null, если это целый файл. */
    record Place(String path, int[] crop) {}

    private static final Map<String, String> ITEMS = Map.ofEntries(
            Map.entry("bow", "bow_standby"), Map.entry("fishing_rod", "fishing_rod_uncast"),
            Map.entry("golden_apple", "apple_golden"), Map.entry("golden_carrot", "carrot_golden"),
            Map.entry("cooked_beef", "beef_cooked"), Map.entry("potion", "potion_bottle_drinkable"),
            Map.entry("splash_potion", "potion_bottle_splash"), Map.entry("firework_rocket", "fireworks"),
            Map.entry("book", "book_normal"), Map.entry("enchanted_book", "book_enchanted"),
            Map.entry("totem_of_undying", "totem"), Map.entry("elytra_broken", "broken_elytra"));

    private static final Map<String, String> BLOCKS = Map.of("fire_0", "fire_layer_0", "fire_1", "fire_layer_1",
            "cobweb", "web");

    private static final Map<String, int[]> ICONS = Map.of(
            "hud/crosshair", new int[]{0, 0, 15, 15},
            "hud/heart/full", new int[]{52, 0, 9, 9}, "hud/heart/half", new int[]{61, 0, 9, 9},
            "hud/heart/absorbing_full", new int[]{160, 0, 9, 9}, "hud/heart/absorbing_half", new int[]{169, 0, 9, 9},
            "hud/food_full", new int[]{52, 27, 9, 9}, "hud/food_half", new int[]{61, 27, 9, 9},
            "hud/armor_full", new int[]{34, 9, 9, 9}, "hud/armor_half", new int[]{25, 9, 9, 9},
            "hud/experience_bar_progress", new int[]{0, 69, 182, 5});

    private static final Map<String, int[]> WIDGETS = Map.of(
            "hud/hotbar", new int[]{0, 0, 182, 22}, "hud/hotbar_selection", new int[]{0, 22, 24, 23},
            "hud/hotbar_offhand_left", new int[]{24, 22, 29, 24}, "hud/hotbar_offhand_right", new int[]{53, 22, 29, 24});

    private static final List<String> BARS = List.of("pink", "blue", "red", "green", "yellow", "purple", "white");

    private static final Map<String, String> FILES = Map.of(
            "entity/equipment/wings/elytra", "entity/elytra",
            "entity/projectiles/arrow", "entity/arrow",
            "entity/end_crystal/end_crystal", "entity/endercrystal/endercrystal",
            "misc/enchanted_glint_item", "misc/enchanted_item_glint",
            "misc/enchanted_glint_entity", "misc/enchanted_item_glint",
            "misc/enchanted_glint_armor", "misc/enchanted_item_glint");

    /** Клетка на старом листе частиц particles.png: там 16 на 16 клеток. */
    private static int[] particle(String name) {
        int number = switch (name) {
            case "critical_hit" -> 65;
            case "enchanted_hit" -> 66;
            case "damage" -> 67;
            default -> name.startsWith("effect_") ? 128 + name.charAt(7) - '0'
                    : name.startsWith("glitter_") ? 176 + name.charAt(8) - '0' : -1;
        };
        return number < 0 ? null : new int[]{number % 16 * 16, number / 16 * 16, 16, 16};
    }

    /** Все места по очереди, начиная с нового. file вида textures/item/bow.png. */
    static List<Place> places(String file) {
        String path = file.substring("textures/".length(), file.length() - ".png".length());
        List<Place> out = new ArrayList<>();
        add(out, path);
        // В старых паках незерита нет, и вещь из него берёт алмазный рисунок
        if (path.contains("netherite") && !path.endsWith("ingot")) add(out, path.replace("netherite", "diamond"));
        return out;
    }

    private static void add(List<Place> out, String path) {
        out.add(new Place(path + ".png", null));
        int slash = path.lastIndexOf('/');
        String name = path.substring(slash + 1);
        if (path.startsWith("item/")) {
            String old = ITEMS.getOrDefault(name, name.replaceFirst("^golden_", "gold_").replaceFirst("^wooden_", "wood_"));
            out.add(new Place("item/" + old + ".png", null));
            out.add(new Place("items/" + old + ".png", null));
            out.add(new Place("items/" + name + ".png", null));
        } else if (path.startsWith("block/")) {
            out.add(new Place("blocks/" + BLOCKS.getOrDefault(name, name) + ".png", null));
        } else if (path.startsWith("entity/equipment/humanoid/")) {
            out.add(new Place("models/armor/" + name + "_layer_1.png", null));
        } else if (path.startsWith("entity/equipment/humanoid_leggings/")) {
            out.add(new Place("models/armor/" + name + "_layer_2.png", null));
        } else if (path.startsWith("gui/sprites/")) {
            sheet(out, path.substring("gui/sprites/".length()));
        } else if (path.startsWith("particle/sweep_")) { // взмах: 8 кадров, по 4 в ряд
            int i = name.charAt(6) - '0';
            out.add(new Place("entity/sweep.png", new int[]{i % 4 * 64, i / 4 * 32, 64, 32}));
        } else if (path.startsWith("particle/") && particle(name) != null) {
            out.add(new Place("particle/particles.png", particle(name)));
        } else if (FILES.containsKey(path)) {
            out.add(new Place(FILES.get(path) + ".png", null));
        }
    }

    private static void sheet(List<Place> out, String sprite) {
        if (ICONS.containsKey(sprite)) out.add(new Place("gui/icons.png", ICONS.get(sprite)));
        if (WIDGETS.containsKey(sprite)) out.add(new Place("gui/widgets.png", WIDGETS.get(sprite)));
        if (sprite.startsWith("boss_bar/")) {
            int row = BARS.indexOf(sprite.replace("boss_bar/", "").replace("_progress", ""));
            if (row >= 0) out.add(new Place("gui/bars.png", new int[]{0, row * 10 + 5, 182, 5}));
        }
    }

    private OldNames() {}
}
