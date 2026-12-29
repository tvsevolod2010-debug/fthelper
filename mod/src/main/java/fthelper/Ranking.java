package fthelper;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;

/** Выбирает три лучших лота на странице. Не зависит от игры, поэтому проверяется отдельно. */
final class Ranking {
    static final int TOP = 3;
    static final int MIN_DISCOUNT = 5; // меньшая разница не считается выгодой

    enum Mode {
        DEALS("Выгодные"), UNIT("Дешёвые за шт."), TOTAL("Дешёвые за лот");

        final String title;

        Mode(String title) {
            this.title = title;
        }

        Mode next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    record Lot(int slot, String key, String item, int count, long total, boolean worn) {
        double unit() {
            return (double) total / Math.max(1, count);
        }
    }

    /** places: слот -> место с нуля, по порядку. discounts: слот -> на сколько процентов дешевле обычного. */
    record Result(Map<Integer, Integer> places, Map<Integer, Integer> discounts) {}

    static Result rank(List<Lot> lots, ToDoubleFunction<String> market, Mode mode,
                       boolean skipWorn, long budget) {
        Map<String, List<Lot>> groups = new HashMap<>();
        for (Lot lot : lots) {
            // Битые вещи дешевле и сбили бы обычную цену
            if (!lot.worn()) groups.computeIfAbsent(lot.key(), k -> new ArrayList<>()).add(lot);
        }

        Map<Integer, Integer> discounts = new HashMap<>();
        for (Lot lot : lots) {
            double usual = market.applyAsDouble(lot.key());
            List<Lot> group = groups.get(lot.key());
            if (usual <= 0 && group != null && group.size() >= 3) usual = median(group);
            if (usual <= 0) continue;
            int percent = (int) Math.round((1 - lot.unit() / usual) * 100);
            if (Math.abs(percent) >= MIN_DISCOUNT) discounts.put(lot.slot(), percent);
        }

        List<Lot> pool = new ArrayList<>();
        for (Lot lot : lots) {
            if (skipWorn && lot.worn()) continue;
            if (budget > 0 && lot.total() > budget) continue;
            pool.add(lot);
        }

        Map<Integer, Integer> places = new LinkedHashMap<>();
        if (mode == Mode.TOTAL) cheapest(pool, Lot::total, places);
        else if (mode == Mode.UNIT) cheapest(pool, Lot::unit, places);
        else deals(pool, groups, discounts, places);
        return new Result(places, discounts);
    }

    private static void deals(List<Lot> pool, Map<String, List<Lot>> groups,
                              Map<Integer, Integer> discounts, Map<Integer, Integer> places) {
        // Искали один предмет: важна просто цена за штуку
        String same = most(pool, Lot::key);
        if (same != null) {
            cheapest(pool.stream().filter(l -> l.key().equals(same)).toList(), Lot::unit, places);
            return;
        }
        // Предмет один, но чары или названия разные, а обычных цен ещё не знаем
        String main = most(pool, Lot::item);
        if (main != null && pool.stream().noneMatch(l -> discounts.getOrDefault(l.slot(), 0) >= MIN_DISCOUNT)) {
            cheapest(pool.stream().filter(l -> l.item().equals(main)).toList(), Lot::unit, places);
            return;
        }

        List<Lot> good = new ArrayList<>(pool.stream()
                .filter(l -> discounts.getOrDefault(l.slot(), 0) >= MIN_DISCOUNT).toList());
        good.sort(Comparator.comparingInt((Lot l) -> -discounts.get(l.slot())));
        for (Lot lot : good) add(lot, places);

        // Не набралось: добавляем самые дешёвые среди одинаковых предметов
        List<Lot> best = new ArrayList<>();
        for (List<Lot> group : groups.values()) {
            List<Lot> allowed = group.stream().filter(pool::contains)
                    .sorted(Comparator.comparingDouble(Lot::unit)).toList();
            if (allowed.size() < 2) continue;
            Lot first = allowed.get(0);
            if (first.unit() < allowed.get(allowed.size() - 1).unit()) best.add(first);
        }
        best.sort(Comparator.comparingDouble((Lot l) -> {
            double usual = median(groups.get(l.key()));
            return l.unit() / usual;
        }));
        for (Lot lot : best) add(lot, places);

        if (places.isEmpty()) cheapest(pool, Lot::total, places);
    }

    private static void add(Lot lot, Map<Integer, Integer> places) {
        if (places.size() < TOP && !places.containsKey(lot.slot())) places.put(lot.slot(), places.size());
    }

    // То, что занимает больше 60% страницы
    private static String most(List<Lot> pool, Function<Lot, String> what) {
        if (pool.size() < 2) return null;
        Map<String, Integer> counts = new HashMap<>();
        for (Lot lot : pool) counts.merge(what.apply(lot), 1, Integer::sum);
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            if (e.getValue() >= 2 && e.getValue() > pool.size() * 0.6) return e.getKey();
        }
        return null;
    }

    // Одинаковая цена получает одинаковое место
    private static void cheapest(List<Lot> pool, ToDoubleFunction<Lot> price, Map<Integer, Integer> places) {
        if (pool.size() < 2) return; // не с чем сравнивать
        List<Lot> sorted = new ArrayList<>(pool);
        sorted.sort(Comparator.comparingDouble(price));
        int place = 0;
        double level = price.applyAsDouble(sorted.get(0));
        for (Lot lot : sorted) {
            double value = price.applyAsDouble(lot);
            if (value > level * 1.0001) {
                place++;
                level = value;
            }
            if (place >= TOP) break;
            places.put(lot.slot(), place);
        }
    }

    static double median(List<Lot> lots) {
        double[] units = lots.stream().mapToDouble(Lot::unit).sorted().toArray();
        return median(units);
    }

    static double median(double[] sorted) {
        int mid = sorted.length / 2;
        if (sorted.length == 0) return -1;
        return sorted.length % 2 == 1 ? sorted[mid] : (sorted[mid - 1] + sorted[mid]) / 2;
    }

    private Ranking() {}
}
