package trepstudio;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.sound.SoundInstance;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.random.Random;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Подменяет звуки ударов и тотема. Звуки игры подставляются сразу, а звуки из паков
 * и свои файлы .ogg попадают в игру через ресурспак мода, см. PackWriter.
 */
public final class Sounds {
    /** Что подменяем: ключ, название, звуки игры. */
    record Slot(String key, String title, List<String> files, String... ids) {}

    /** На что: id звука, название и высота. */
    record Choice(String title, String id, float pitch) {
        String code() {
            return id + "@" + Math.round(pitch * 100);
        }
    }

    static final Slot[] SLOTS = {
            new Slot("hit", "Обычный удар", List.of("entity/player/attack/strong:6", "entity/player/attack/weak:4",
                    "entity/player/attack/knockback:4", "entity/player/attack/sweep:7"), "entity.player.attack.strong", "entity.player.attack.weak",
                    "entity.player.attack.knockback", "entity.player.attack.sweep"),
            new Slot("crit", "Критический удар", List.of("entity/player/attack/crit:3"), "entity.player.attack.crit"),
            new Slot("totem", "Снос тотема", List.of("item/totem/use_totem:0"), "item.totem.use"),
            new Slot("hurt", "Урон игрокам", List.of("damage/hit:3"), "entity.player.hurt")};

    static final Choice[] CHOICES = {
            new Choice("Колокольчик", "block.note_block.bell", 1.6f),
            new Choice("Аметист", "block.amethyst_block.chime", 1.3f),
            new Choice("Опыт", "entity.experience_orb.pickup", 1.4f),
            new Choice("Уровень", "entity.player.levelup", 1.5f),
            new Choice("Наковальня", "block.anvil.land", 1.4f),
            new Choice("Стекло", "block.glass.break", 1.2f),
            new Choice("Щёлк", "block.lever.click", 1.8f),
            new Choice("Бочка", "block.barrel.close", 1.5f),
            new Choice("Трезубец", "item.trident.hit", 1.1f),
            new Choice("Щит", "item.shield.block", 1.2f),
            new Choice("Гром", "entity.lightning_bolt.impact", 1.5f),
            new Choice("Маяк", "block.beacon.activate", 1.8f),
            new Choice("Бас", "block.note_block.bass", 1f),
            new Choice("Пиксель", "block.note_block.bit", 1.6f),
            new Choice("Кот", "entity.cat.ambient", 1.3f),
            new Choice("Слизь", "entity.slime.squish", 1.2f),
            new Choice("Дракон", "entity.ender_dragon.hurt", 1.3f),
            new Choice("Портал", "block.end_portal_frame.fill", 1.3f)};

    /** Вызывает миксин перед каждым звуком игры. */
    public static SoundInstance replace(SoundInstance sound) {
        if (!Config.enabled || Config.SOUNDS.isEmpty() || sound == null) return sound;
        Identifier id = sound.getId();
        if (!id.getNamespace().equals("minecraft")) return sound;
        for (Slot slot : SLOTS) {
            for (String own : slot.ids()) {
                if (!own.equals(id.getPath())) continue;
                Choice choice = find(Config.SOUNDS.get(slot.key()));
                return choice == null ? sound : new PositionedSoundInstance(event(choice), sound.getCategory(),
                        0.9f, choice.pitch(), Random.create(), sound.getX(), sound.getY(), sound.getZ());
            }
        }
        return sound;
    }

    static Choice find(String code) {
        for (Choice c : CHOICES) if (c.code().equals(code)) return c;
        return null;
    }

    // ---------- Звуки из паков и свои файлы ----------

    private static final String OWN = "o/";
    private static final int MAX = 5_000_000;

    /** Звук из файла: source это пак или свой .ogg. */
    record Other(String source, String title) {}

    static Path folder() {
        return Config.dir().resolve("sounds");
    }

    /** Свои файлы и паки, в которых есть звук для этого случая. */
    static List<Other> others(Slot slot) {
        List<Other> out = new ArrayList<>();
        if (Files.isDirectory(folder())) {
            try (Stream<Path> files = Files.list(folder())) {
                for (Path file : files.sorted().toList()) {
                    String name = file.getFileName().toString();
                    if (name.toLowerCase(Locale.ROOT).endsWith(".ogg")) {
                        out.add(new Other(OWN + name, name.substring(0, name.length() - 4)));
                    }
                }
            } catch (IOException e) {
                Log.warn("Не читается папка звуков: " + e);
            }
        }
        for (Packs.Pack pack : Packs.all()) {
            if (paths(slot).stream().anyMatch(p -> sound(Packs.bytes(pack.source(), p)))) {
                out.add(new Other(pack.source(), pack.title()));
            }
        }
        return out;
    }

    /** Имена файлов игры для этого случая. "strong:6" значит от strong1 до strong6. */
    private static List<String> paths(Slot slot) {
        List<String> out = new ArrayList<>();
        for (String file : slot.files()) {
            String[] p = file.split(":");
            int count = Integer.parseInt(p[1]);
            if (count == 0) out.add("assets/minecraft/sounds/" + p[0] + ".ogg");
            for (int i = 1; i <= count; i++) out.add("assets/minecraft/sounds/" + p[0] + i + ".ogg");
        }
        return out;
    }

    /** Кладёт выбранные звуки в ресурспак мода. Возвращает число файлов. */
    static int write(Path root) throws IOException {
        int count = 0;
        for (Slot slot : SLOTS) {
            String source = Config.SOUNDS.get(slot.key());
            if (source == null || find(source) != null) continue;
            byte[] own = source.startsWith(OWN) ? own(source.substring(OWN.length())) : null;
            for (String path : paths(slot)) {
                byte[] bytes = own != null ? own : Packs.bytes(source, path);
                if (!sound(bytes)) continue;
                Path file = root.resolve(path);
                Files.createDirectories(file.getParent());
                Files.write(file, bytes);
                count++;
            }
        }
        return count;
    }

    private static byte[] own(String name) throws IOException {
        if (!Files.isDirectory(folder())) return null;
        // Берём только файл, который правда лежит в папке: имя могло прийти из чужой сборки
        try (Stream<Path> files = Files.list(folder())) {
            Path file = files.filter(f -> f.getFileName().toString().equals(name)).findFirst().orElse(null);
            return file == null || Files.size(file) > MAX ? null : Files.readAllBytes(file);
        }
    }

    // Файл правда .ogg: иначе игра промолчит
    private static boolean sound(byte[] b) {
        return b != null && b.length > 64 && b.length <= MAX && b[0] == 'O' && b[1] == 'g' && b[2] == 'g' && b[3] == 'S';
    }

    /** Добавляет свой звук. false, если это не .ogg или он больше 5 МБ. */
    static boolean add(Path file) {
        try {
            if (Files.size(file) > MAX || !sound(Files.readAllBytes(file))) return false;
            Files.createDirectories(folder());
            Files.copy(file, folder().resolve(file.getFileName().toString()), StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    static void preview(Choice choice) {
        MinecraftClient.getInstance().getSoundManager().play(
                PositionedSoundInstance.master(event(choice), choice.pitch()));
    }

    private static SoundEvent event(Choice choice) {
        return SoundEvent.of(Identifier.of(choice.id()));
    }

    private Sounds() {}
}
