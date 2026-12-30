package trepstudio;

import net.minecraft.client.render.item.ItemRenderer;
import net.minecraft.item.Item;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Что можно менять: вещи по разделам и их текстуры в игре. */
final class Catalog {
    static final String BLOCKS = "textures/atlas/blocks.png";
    static final String GUI = "textures/atlas/gui.png";
    static final String PARTICLES = "textures/atlas/particles.png";
    static final String SHIELDS = "textures/atlas/shield_patterns.png";

    enum Group {
        WEAPONS("Оружие", "netherite_sword"), ARMOR("Броня", "netherite_chestplate"),
        STUFF("Предметы", "totem_of_undying"), WORLD("Мир", "grass_block"),
        INTERFACE("Интерфейс", "item_frame"), SOUNDS("Звуки", "note_block"), PACKS("Паки", "painting"), BUILDS("Сборки", "bundle");

        final String title;
        final String icon;

        Group(String title, String icon) {
            this.title = title;
            this.icon = icon;
        }
    }

    /** atlas == null: обычный файл. Иначе sprite это имя внутри общего листа. */
    record Tex(String atlas, String sprite, String file) {
        static Tex item(String name) {
            return new Tex(BLOCKS, "item/" + name, "textures/item/" + name + ".png");
        }

        static Tex block(String name) {
            return new Tex(BLOCKS, "block/" + name, "textures/block/" + name + ".png");
        }

        static Tex gui(String name) {
            return new Tex(GUI, name, "textures/gui/sprites/" + name + ".png");
        }

        static Tex shield(String name) {
            return new Tex(SHIELDS, "entity/" + name, "textures/entity/" + name + ".png");
        }

        static Tex particle(String name) {
            return new Tex(PARTICLES, name, "textures/particle/" + name + ".png");
        }

        static Tex file(String path) {
            return new Tex(null, null, "textures/" + path + ".png");
        }
    }

    /** Вещь каталога. textures пустой, если меняется только цвет (небо, вода, контур). */
    record Thing(String key, String title, Group group, String icon, Shapes.Kind shapes, boolean glint,
                 List<Tex> textures) {
        boolean colorOnly() {
            return textures.isEmpty();
        }

        /** Как эту вещь можно сделать незаметнее в бою. */
        Pixels.Trim trim() {
            if (key.endsWith("_sword")) return Pixels.Trim.SWORD;
            if (key.equals("fire") || key.equals("soul_fire")) return Pixels.Trim.LOW;
            return group == Group.STUFF ? Pixels.Trim.SMALL : Pixels.Trim.NONE;
        }

        /** Картинка для карточек и Студии: у брони это значок, а не развёртка. */
        Tex main() {
            for (Tex t : textures) if (t.sprite() != null) return t;
            return textures.get(0);
        }

        Item item() {
            return Icons.of(icon);
        }
    }

    private static final List<Thing> ALL = new ArrayList<>();
    private static final Map<String, Thing> BY_KEY = new HashMap<>();

    static final String SKY = "color/sky";
    static final String NIGHT = "color/night";
    static final String CLOUDS = "color/clouds";
    static final String WATER = "color/water";
    static final String GLOW = "color/glow";

    static {
        String[][] metals = {{"netherite", "Незеритов"}, {"diamond", "Алмазн"}, {"iron", "Железн"},
                {"golden", "Золот"}, {"stone", "Каменн"}, {"wooden", "Деревянн"}};
        for (String[] m : metals) sword(m[0] + "_sword", male(m[1]) + " меч");
        for (String[] m : metals) {
            add(m[0] + "_axe", male(m[1]) + " топор", Group.WEAPONS, m[0] + "_axe", Shapes.Kind.AXE, Tex.item(m[0] + "_axe"));
        }
        for (int i = 0; i < 4; i++) weapon(metals[i][0] + "_pickaxe", metals[i][1] + "ая кирка");
        for (int i = 0; i < 4; i++) weapon(metals[i][0] + "_shovel", metals[i][1] + "ая лопата");
        add("bow", "Лук", Group.WEAPONS, "bow", Shapes.Kind.NONE, Tex.item("bow"),
                Tex.item("bow_pulling_0"), Tex.item("bow_pulling_1"), Tex.item("bow_pulling_2"));
        add("crossbow", "Арбалет", Group.WEAPONS, "crossbow", Shapes.Kind.NONE, Tex.item("crossbow_standby"),
                Tex.item("crossbow_pulling_0"), Tex.item("crossbow_pulling_1"), Tex.item("crossbow_pulling_2"),
                Tex.item("crossbow_arrow"), Tex.item("crossbow_firework"));
        add("trident", "Трезубец", Group.WEAPONS, "trident", Shapes.Kind.NONE, Tex.item("trident"),
                Tex.file("entity/trident"));
        weapon("mace", "Булава");
        add("shield", "Щит", Group.WEAPONS, "shield", Shapes.Kind.NONE, Tex.shield("shield_base"),
                Tex.shield("shield_base_nopattern"));
        add("fishing_rod", "Удочка", Group.WEAPONS, "fishing_rod", Shapes.Kind.NONE,
                Tex.item("fishing_rod"), Tex.item("fishing_rod_cast"));
        add("arrow", "Стрела", Group.WEAPONS, "arrow", Shapes.Kind.NONE, Tex.item("arrow"),
                Tex.file("entity/projectiles/arrow"));

        armor("netherite", "netherite", "Незеритовая броня");
        armor("diamond", "diamond", "Алмазная броня");
        armor("iron", "iron", "Железная броня");
        armor("golden", "gold", "Золотая броня");
        armor("chainmail", "chainmail", "Кольчуга");
        add("elytra", "Элитры", Group.ARMOR, "elytra", Shapes.Kind.NONE, Tex.item("elytra"),
                Tex.item("elytra_broken"), Tex.item("broken_elytra"), Tex.file("entity/equipment/wings/elytra"));
        ALL.add(new Thing("glint", "Блеск чар", Group.ARMOR, "enchanted_book", Shapes.Kind.NONE, true,
                List.of(new Tex(null, null, ItemRenderer.ITEM_ENCHANTMENT_GLINT.getPath()),
                        new Tex(null, null, ItemRenderer.ENTITY_ENCHANTMENT_GLINT.getPath()))));

        add("totem_of_undying", "Тотем", Group.STUFF, "totem_of_undying", Shapes.Kind.TOTEM,
                Tex.item("totem_of_undying"));
        stuff("golden_apple", "Золотое яблоко");
        orb("ender_pearl", "Эндер-жемчуг");
        orb("ender_eye", "Око Эндера");
        stuff("chorus_fruit", "Плод хоруса");
        stuff("experience_bottle", "Пузырёк опыта");
        add("firework_rocket", "Фейерверк", Group.STUFF, "firework_rocket", Shapes.Kind.NONE,
                Tex.item("firework_rocket"));
        stuff("potion", "Бутылка зелья");
        stuff("splash_potion", "Взрывное зелье");
        stuff("end_crystal", "Кристалл Энда");
        orb("snowball", "Снежок");
        stuff("netherite_ingot", "Незеритовый слиток");
        stuff("diamond", "Алмаз");
        stuff("emerald", "Изумруд");
        stuff("gold_ingot", "Золотой слиток");
        stuff("cooked_beef", "Стейк");
        stuff("golden_carrot", "Золотая морковь");
        stuff("sugar", "Сахар");
        stuff("gunpowder", "Порох");
        stuff("book", "Книга");
        stuff("enchanted_book", "Чародейская книга");
        stuff("name_tag", "Бирка");

        color(SKY, "Небо днём", "light_blue_dye");
        color(NIGHT, "Небо ночью", "black_dye");
        color(CLOUDS, "Облака", "white_wool");
        color(WATER, "Вода", "water_bucket");
        color(GLOW, "Контур игроков", "glowstone_dust");
        add("fire", "Огонь", Group.WORLD, "flint_and_steel", Shapes.Kind.NONE, Tex.block("fire_0"), Tex.block("fire_1"));
        add("soul_fire", "Огонь душ", Group.WORLD, "soul_torch", Shapes.Kind.NONE,
                Tex.block("soul_fire_0"), Tex.block("soul_fire_1"));
        add("lava", "Лава", Group.WORLD, "lava_bucket", Shapes.Kind.NONE, Tex.block("lava_still"), Tex.block("lava_flow"));
        add("obsidian", "Обсидиан", Group.WORLD, "obsidian", Shapes.Kind.NONE, Tex.block("obsidian"));
        add("tnt", "Динамит", Group.WORLD, "tnt", Shapes.Kind.NONE, Tex.block("tnt_side"), Tex.block("tnt_top"),
                Tex.block("tnt_bottom"));
        add("cobweb", "Паутина", Group.WORLD, "cobweb", Shapes.Kind.NONE, Tex.block("cobweb"));
        add("crystal_entity", "Кристалл в мире", Group.WORLD, "end_crystal", Shapes.Kind.NONE,
                Tex.file("entity/end_crystal/end_crystal"));
        add("sun", "Солнце", Group.WORLD, "sunflower", Shapes.Kind.NONE, Tex.file("environment/sun"));
        add("moon", "Луна", Group.WORLD, "clock", Shapes.Kind.NONE, Tex.file("environment/moon_phases"));

        particles("crit", "Частицы крита", "iron_sword", "critical_hit", 0);
        particles("magic_crit", "Частицы чар", "enchanted_book", "enchanted_hit", 0);
        particles("sweep", "Взмах меча", "diamond_sword", "sweep_", 8);
        particles("damage", "Частицы урона", "red_dye", "damage", 0);
        particles("totem_particles", "Частицы тотема", "totem_of_undying", "glitter_", 8);
        particles("effects", "Частицы зелий", "potion", "effect_", 8);

        add("crosshair", "Прицел", Group.INTERFACE, "spyglass", Shapes.Kind.CROSSHAIR, Tex.gui("hud/crosshair"));
        add("hotbar", "Хотбар", Group.INTERFACE, "chest", Shapes.Kind.NONE, Tex.gui("hud/hotbar"),
                Tex.gui("hud/hotbar_offhand_left"), Tex.gui("hud/hotbar_offhand_right"));
        add("selection", "Выбранный слот", Group.INTERFACE, "item_frame", Shapes.Kind.NONE,
                Tex.gui("hud/hotbar_selection"));
        add("hearts", "Сердечки", Group.INTERFACE, "red_dye", Shapes.Kind.NONE, Tex.gui("hud/heart/full"),
                Tex.gui("hud/heart/half"));
        add("absorption", "Жёлтые сердечки", Group.INTERFACE, "yellow_dye", Shapes.Kind.NONE,
                Tex.gui("hud/heart/absorbing_full"), Tex.gui("hud/heart/absorbing_half"));
        add("food", "Голод", Group.INTERFACE, "chicken", Shapes.Kind.NONE, Tex.gui("hud/food_full"),
                Tex.gui("hud/food_half"));
        add("armor_bar", "Полоска брони", Group.INTERFACE, "iron_chestplate", Shapes.Kind.NONE,
                Tex.gui("hud/armor_full"), Tex.gui("hud/armor_half"));
        add("experience", "Полоска опыта", Group.INTERFACE, "experience_bottle", Shapes.Kind.NONE,
                Tex.gui("hud/experience_bar_progress"));
        List<Tex> bars = new ArrayList<>();
        for (String c : new String[]{"purple", "pink", "blue", "red", "green", "yellow", "white"}) {
            bars.add(Tex.gui("boss_bar/" + c + "_progress"));
        }
        add("boss_bar", "Полоска босса", Group.INTERFACE, "dragon_head", Shapes.Kind.NONE, bars.toArray(new Tex[0]));
        add("inventory", "Инвентарь", Group.INTERFACE, "crafting_table", Shapes.Kind.NONE,
                Tex.file("gui/container/inventory"));
        add("containers", "Сундуки и шалкеры", Group.INTERFACE, "ender_chest", Shapes.Kind.NONE,
                Tex.file("gui/container/generic_54"), Tex.file("gui/container/shulker_box"));

        for (Thing t : ALL) BY_KEY.put(t.key(), t);
    }

    private static void add(String key, String title, Group group, String icon, Shapes.Kind shapes, Tex... textures) {
        ALL.add(new Thing(key, title, group, icon, shapes, false, List.of(textures)));
    }

    private static String male(String metal) {
        return metal + (metal.equals("Золот") ? "ой" : "ый");
    }

    private static void sword(String name, String title) {
        add(name, title, Group.WEAPONS, name, Shapes.Kind.SWORD, Tex.item(name));
    }

    private static void weapon(String name, String title) {
        add(name, title, Group.WEAPONS, name, Shapes.Kind.NONE, Tex.item(name));
    }

    private static void stuff(String name, String title) {
        add(name, title, Group.STUFF, name, Shapes.Kind.NONE, Tex.item(name));
    }

    private static void orb(String name, String title) {
        add(name, title, Group.STUFF, name, Shapes.Kind.ORB, Tex.item(name));
    }

    private static void color(String key, String title, String icon) {
        add(key, title, Group.WORLD, icon, Shapes.Kind.NONE);
    }

    // frames == 0: одна картинка, иначе столько кадров с номерами. Самый наглядный кадр средний
    private static void particles(String key, String title, String icon, String name, int frames) {
        List<Tex> list = new ArrayList<>();
        if (frames == 0) list.add(Tex.particle(name));
        for (int i = 0; i < frames; i++) list.add(Tex.particle(name + (i + frames / 2) % frames));
        add(key, title, Group.WORLD, icon, Shapes.Kind.NONE, list.toArray(new Tex[0]));
    }

    private static void armor(String item, String file, String title) {
        add(item + "_armor", title, Group.ARMOR, item + "_chestplate", Shapes.Kind.NONE,
                Tex.item(item + "_chestplate"), Tex.item(item + "_helmet"), Tex.item(item + "_leggings"),
                Tex.item(item + "_boots"), Tex.file("entity/equipment/humanoid/" + file),
                Tex.file("entity/equipment/humanoid_leggings/" + file));
    }

    static List<Thing> of(Group group) {
        return ALL.stream().filter(t -> t.group() == group).toList();
    }

    static List<Thing> all() {
        return ALL;
    }

    static Thing get(String key) {
        return BY_KEY.get(key);
    }

    private Catalog() {}
}
