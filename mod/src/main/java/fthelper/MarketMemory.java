package fthelper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/** Помнит цены, которые ты сам видел на аукционе, и считает обычную цену предмета. */
final class MarketMemory {
    static final int ENOUGH = 5;             // с меньшим числом лотов обычную цену не показываем
    private static final int MAX_PRICES = 40; // на предмет
    private static final int MAX_ITEMS = 2_000;
    private static final int MAX_SEEN = 8_000;
    private static final long FORGET_MS = 14L * 24 * 3_600_000;
    private static final long FRESH_MS = 30L * 60_000;

    private static final class Item {
        final ArrayDeque<Double> prices = new ArrayDeque<>();
        long updated;
        double lowest = -1; // самая низкая цена за последние полчаса
        long lowestTime;
        double median = -1; // -1 значит надо пересчитать
    }

    private final Map<String, Item> items = new LinkedHashMap<>(64, 0.75f, true);
    private final Map<String, Boolean> seen = new LinkedHashMap<>();
    private boolean dirty;

    /** lot отличает один лот от другого, чтобы не считать его дважды при обновлении страницы. */
    synchronized void add(String key, String lot, double unit, long now) {
        if (unit <= 0) return;
        Item item = items.computeIfAbsent(key, k -> new Item());
        if (item.lowest < 0 || unit <= item.lowest || now - item.lowestTime > FRESH_MS) {
            item.lowest = unit;
            item.lowestTime = now;
        }
        if (seen.put(key + "\n" + lot, true) != null) return;
        trim(seen, MAX_SEEN);
        item.prices.addLast(unit);
        if (item.prices.size() > MAX_PRICES) item.prices.removeFirst();
        item.updated = now;
        item.median = -1;
        dirty = true;
        trim(items, MAX_ITEMS);
    }

    synchronized double usual(String key) {
        Item item = items.get(key);
        if (item == null || item.prices.size() < ENOUGH) return -1;
        if (item.median < 0) {
            item.median = Ranking.median(item.prices.stream().mapToDouble(d -> d).sorted().toArray());
        }
        return item.median;
    }

    synchronized int count(String key) {
        Item item = items.get(key);
        return item == null ? 0 : item.prices.size();
    }

    synchronized double lowest(String key, long now) {
        Item item = items.get(key);
        return item == null || now - item.lowestTime > FRESH_MS ? -1 : item.lowest;
    }

    synchronized int size() {
        return items.size();
    }

    synchronized void clear() {
        items.clear();
        seen.clear();
        dirty = true;
    }

    /** Чуть дешевле самого дешёвого лота, но не за бесценок, если кто-то сильно продешевил. */
    double sellPrice(String key, long now) {
        double lowest = lowest(key, now);
        double usual = usual(key);
        double base = lowest > 0 ? Math.max(lowest, usual * 0.85) : usual;
        if (base <= 0) return -1;
        double price = base * 0.99;
        double step = Math.pow(10, Math.max(0, Math.floor(Math.log10(price)) - 2));
        return Math.max(1, Math.floor(price / step) * step);
    }

    private static void trim(Map<String, ?> map, int max) {
        Iterator<String> it = map.keySet().iterator();
        while (map.size() > max && it.hasNext()) {
            it.next();
            it.remove();
        }
    }

    // ---------- Файл: предмет, время, цены через табуляцию ----------

    /** Готовит текст сразу, чтобы писать файл можно было в другом потоке. null: сохранять нечего. */
    synchronized String dump() {
        if (!dirty) return null;
        dirty = false;
        StringBuilder out = new StringBuilder();
        items.forEach((key, item) -> {
            if (item.prices.isEmpty()) return;
            out.append(key.replaceAll("[\\t\\r\\n]", " ")).append('\t').append(item.updated);
            for (double price : item.prices) out.append('\t').append(Math.round(price * 100) / 100.0);
            out.append('\n');
        });
        return out.toString();
    }

    static synchronized void write(Path file, String text) {
        try {
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temp, text, StandardCharsets.UTF_8);
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            System.err.println("[TrepHelper] Не удалось сохранить " + file + ": " + e);
        }
    }

    synchronized void load(Path file, long now) {
        if (!Files.exists(file)) return;
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String[] parts = line.split("\t");
                if (parts.length < 3) continue;
                try {
                    Item item = new Item();
                    item.updated = Long.parseLong(parts[1]);
                    if (now - item.updated > FORGET_MS) continue;
                    for (int i = Math.max(2, parts.length - MAX_PRICES); i < parts.length; i++) {
                        double price = Double.parseDouble(parts[i]);
                        if (price > 0) item.prices.addLast(price);
                    }
                    if (!item.prices.isEmpty()) items.put(parts[0], item);
                } catch (NumberFormatException ignored) {
                    // битую строку пропускаем
                }
            }
        } catch (IOException e) {
            System.err.println("[TrepHelper] Не удалось прочитать " + file + ": " + e);
        }
    }
}
