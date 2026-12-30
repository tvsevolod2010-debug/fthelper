package trepstudio;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** Сборка: весь выбранный вид и звуки одной строкой, её можно скинуть другу. */
final class Builds {
    private static final String PREFIX = "TS1:";
    private static final int MAX = 4_000_000;

    static String write(Map<String, Look> looks, Map<String, String> sounds) {
        StringBuilder out = new StringBuilder();
        looks.forEach((key, look) -> out.append("l ").append(key).append(' ').append(look.write()).append('\n'));
        sounds.forEach((key, sound) -> out.append("s ").append(key).append(' ').append(sound).append('\n'));
        return PREFIX + Pixels.pack(out.toString().getBytes(StandardCharsets.UTF_8));
    }

    /** false, если это не код сборки. Тогда карты не меняются. */
    static boolean read(String code, Map<String, Look> looks, Map<String, String> sounds) {
        String text = code == null ? "" : code.strip();
        if (!text.startsWith(PREFIX)) return false;
        byte[] bytes = Pixels.unpackBytes(text.substring(PREFIX.length()), MAX);
        if (bytes == null) return false;
        Map<String, Look> newLooks = new LinkedHashMap<>();
        Map<String, String> newSounds = new LinkedHashMap<>();
        for (String line : new String(bytes, StandardCharsets.UTF_8).split("\n")) {
            String[] p = line.split(" ", 3);
            if (p.length != 3 || !p[1].matches("[a-z0-9_/.]+")) continue;
            if (p[0].equals("l")) {
                Look look = Look.read(p[2]);
                if (look != null) newLooks.put(p[1], look);
            } else if (p[0].equals("s") && p[2].matches("[a-z0-9_.:@]+|[fo]/[^/\\\\]{1,200}")) {
                newSounds.put(p[1], p[2]);
            }
        }
        looks.clear();
        looks.putAll(newLooks);
        sounds.clear();
        sounds.putAll(newSounds);
        return true;
    }

    /** Свободное название вида "Сборка 3". */
    static String freeName(Map<String, String> builds) {
        int i = builds.size() + 1;
        while (builds.containsKey("Сборка " + i)) i++;
        return "Сборка " + i;
    }

    private Builds() {}
}
