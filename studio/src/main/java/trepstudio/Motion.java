package trepstudio;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Порядок и скорость кадров из файла .mcmeta рядом с картинкой. */
record Motion(int[] order, int[] times, int total) {
    private static final Pattern SPEED = Pattern.compile("\"frametime\"\\s*:\\s*(\\d{1,5})");
    private static final Pattern FRAMES = Pattern.compile("\"frames\"\\s*:\\s*\\[(.*?)]", Pattern.DOTALL);
    private static final Pattern FRAME = Pattern.compile("\\{([^}]*)}|(\\d{1,5})");
    private static final Pattern INDEX = Pattern.compile("\"index\"\\s*:\\s*(\\d{1,5})");
    private static final Pattern TIME = Pattern.compile("\"time\"\\s*:\\s*(\\d{1,5})");

    /** count: сколько кадров в картинке. json может быть null, тогда кадры идут подряд. */
    static Motion read(String json, int count) {
        String text = json == null ? "" : json;
        int speed = Math.max(1, number(SPEED, text, 1));
        List<int[]> frames = new ArrayList<>();
        Matcher list = FRAMES.matcher(text);
        if (list.find()) {
            Matcher one = FRAME.matcher(list.group(1));
            while (one.find()) {
                boolean plain = one.group(2) != null;
                int index = plain ? Integer.parseInt(one.group(2)) : number(INDEX, one.group(1), 0);
                int time = plain ? speed : Math.max(1, number(TIME, one.group(1), speed));
                if (index < count) frames.add(new int[]{index, time});
            }
        }
        if (frames.isEmpty()) for (int i = 0; i < count; i++) frames.add(new int[]{i, speed});
        int[] order = frames.stream().mapToInt(f -> f[0]).toArray();
        int[] times = frames.stream().mapToInt(f -> f[1]).toArray();
        int total = 0;
        for (int t : times) total += t;
        return new Motion(order, times, total);
    }

    private static int number(Pattern pattern, String text, int other) {
        Matcher m = pattern.matcher(text);
        return m.find() ? Integer.parseInt(m.group(1)) : other;
    }

    /** Какой кадр показывать. Время в секундах, в игре 20 тактов в секунду. */
    int at(float seconds) {
        int tick = (int) ((long) (seconds * 20) % total);
        for (int i = 0; i < order.length; i++) {
            tick -= times[i];
            if (tick < 0) return order[i];
        }
        return order[0];
    }
}
