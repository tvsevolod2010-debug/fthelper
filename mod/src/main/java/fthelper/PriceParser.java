package fthelper;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Достаёт цену, продавца и чары сервера из описания лота. Не зависит от игры, поэтому проверяется отдельно. */
final class PriceParser {
    record Result(long total, String seller, List<String> stats) {}

    // Шаблоны работают со строкой после normalize(): маленькие русские буквы
    private static final String NUMBER =
            "([0-9][0-9 .,'_]*)(?:(ккк|кк|к|тыс|млрд|млн|м)(?!\\p{L}))?";
    private static final Pattern BY_WORD = Pattern.compile(
            "(?:цена|цену|ценой|стоимость|стоит|купить за|выкуп)[^0-9]*" + NUMBER);
    // "цена: 5 000 000 (78 125 за шт)": первое число за весь лот
    private static final Pattern TOTAL_THEN_UNIT = Pattern.compile(
            "(?:цена|цену|стоимость|стоит)[^0-9\\p{L}]*" + NUMBER
                    + "[^0-9\\p{L}]*[(\\[|/$¤₽;:-][^0-9\\p{L}]*[0-9][0-9 .,'_]*[^0-9]*(?:за\\s*(?:1\\s*)?(?:шт|ед)|/\\s*шт)");
    private static final Pattern MONEY_BEFORE = Pattern.compile("[$¤₽€⛃⛁]\\s*" + NUMBER);
    private static final Pattern MONEY_AFTER = Pattern.compile(
            NUMBER + "\\s*(?:[$¤₽€⛃⛁]|монет|рубл|коин)");
    // Запасные варианты только для аукциона: 1,000 или 1 000 000, либо строка из одного числа
    private static final Pattern BIG_NUMBER = Pattern.compile(
            "(?<![0-9])([0-9]{1,3}(?:[ .,'_][0-9]{3})+)()(?![0-9])");
    private static final Pattern LONE_NUMBER = Pattern.compile(
            "^[^\\p{L}0-9]*([0-9]{3,})()[^\\p{L}0-9]*$");

    private static final Pattern PER_ITEM = Pattern.compile(
            "за\\s*(?:1\\s*)?(?:шт|ед|предмет)|/\\s*шт|поштучно");
    private static final Pattern NOT_PRICE = Pattern.compile(
            "баланс|комисси|налог|средн|ставк|скидк|у вас|опыт|урон|прочност");
    private static final Pattern SELLER = Pattern.compile("продав|владел|sеllеr|sеллеr");
    private static final Pattern NICK = Pattern.compile("[A-Za-z0-9_]{3,16}");
    private static final Pattern STAT = Pattern.compile(
            "^[\\p{L}][\\p{L} \\-]{2,30} (?:[ivх]{1,5}|[0-9]{1,2})$");
    private static final Pattern SERVICE = Pattern.compile(
            "цен|прод|куп|наж|лот|осталось|истек|врем|через|колич|ставк|лкм|пкм|аукцион");

    private static final Pattern FORMAT = Pattern.compile("§.");
    private static final Pattern HIDDEN = Pattern.compile("[\\p{Cf}\\p{Mn}]");
    private static final Pattern GROUPED = Pattern.compile("[0-9]{1,3}(?:[ .,'_][0-9]{3})+");

    // Латинские и стилизованные буквы, похожие на русские
    private static final String LOOKALIKE = "aceopxyktmhbᴀᴄᴇᴏᴘᴋᴛᴍʜʙ";
    private static final String CYRILLIC = "асеорхуктмнвасеорктмнв";

    static Result parse(List<String> lore, int count, boolean auctionScreen) {
        List<String> whole = new ArrayList<>();
        List<String> perItem = new ArrayList<>();
        List<String> stats = new ArrayList<>();
        String seller = "";
        for (String raw : lore) {
            String s = normalize(raw);
            if (s.isEmpty()) continue;
            if (SELLER.matcher(s).find()) {
                String line = FORMAT.matcher(raw).replaceAll("");
                Matcher nick = NICK.matcher(line.substring(line.indexOf(':') + 1));
                if (nick.find()) seller = nick.group();
                continue;
            }
            if (STAT.matcher(s).matches() && !SERVICE.matcher(s).find()) stats.add(s);
            if (NOT_PRICE.matcher(s).find()) continue;
            (PER_ITEM.matcher(s).find() ? perItem : whole).add(s);
        }

        long total = search(whole, BY_WORD, MONEY_BEFORE, MONEY_AFTER);
        if (total <= 0) total = search(perItem, TOTAL_THEN_UNIT);
        if (total <= 0) {
            long unit = search(perItem, BY_WORD_PER_ITEM, MONEY_BEFORE, MONEY_AFTER, WORD_THEN_UNIT);
            if (unit > 0) total = unit * Math.max(1, count);
        }
        if (total <= 0 && auctionScreen) total = search(whole, BIG_NUMBER, LONE_NUMBER);
        return new Result(total > 0 ? total : -1, seller, stats);
    }

    // В строке "цена за 1 шт: 500" единица не цена, поэтому число ищем после двоеточия или конца слова
    private static final Pattern BY_WORD_PER_ITEM = Pattern.compile(
            "(?:шт|ед|предмет|поштучно)\\p{L}*[^0-9\\p{L}]*" + NUMBER);

    // "цена: 100 за 1 шт"
    private static final Pattern WORD_THEN_UNIT = Pattern.compile(
            "(?:цена|цену|стоимость|стоит)[^0-9\\p{L}]*" + NUMBER);

    private static long search(List<String> lines, Pattern... patterns) {
        for (Pattern pattern : patterns) {
            for (String line : lines) {
                Matcher m = pattern.matcher(line);
                if (!m.find()) continue;
                long value = number(m.group(1).strip(), m.group(2));
                if (value > 0) return value;
            }
        }
        return -1;
    }

    static String normalize(String text) {
        String s = Normalizer.normalize(FORMAT.matcher(text).replaceAll(""), Normalizer.Form.NFKC);
        s = HIDDEN.matcher(s).replaceAll("").toLowerCase(Locale.ROOT).replace("price", "цена");
        StringBuilder result = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            int index = LOOKALIKE.indexOf(c);
            if (index >= 0) result.append(CYRILLIC.charAt(index));
            else if (Character.isDigit(c)) result.append((char) ('0' + Character.digit(c, 10)));
            else if (Character.isWhitespace(c) || Character.isSpaceChar(c)) result.append(' ');
            else result.append(c);
        }
        return result.toString().strip();
    }

    private static long number(String number, String suffix) {
        try {
            if (suffix != null && !suffix.isEmpty()) {
                double multiplier = switch (suffix) {
                    case "к", "тыс" -> 1e3;
                    case "ккк", "млрд" -> 1e9;
                    default -> 1e6;
                };
                String n = number.strip();
                n = GROUPED.matcher(n).matches() && n.indexOf('.') < 0
                        ? n.replaceAll("[^0-9]", "")
                        : n.replaceAll("[^0-9.,]", "").replace(',', '.');
                return Math.round(Double.parseDouble(n) * multiplier);
            }
            return Long.parseLong(number
                    .replaceFirst("[.,][0-9]{1,2}$", "")
                    .replaceAll("[^0-9]", ""));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Бюджет из меню: "500к", "1.5кк", "2 000 000". Пустая строка или мусор дают 0. */
    static long budget(String text) {
        Matcher m = Pattern.compile("^" + NUMBER + "$").matcher(normalize(text));
        return m.matches() ? Math.max(0, number(m.group(1).strip(), m.group(2))) : 0;
    }

    /** 1234567 -> 1.2кк */
    static String compact(double value) {
        if (value < 1_000) return String.valueOf(Math.round(value));
        String[] units = {"к", "кк", "ккк"};
        int unit = -1;
        // 999 950 уже должно стать 1кк, а не 1000к
        while (unit < units.length - 1 && (value >= 999.5 || unit < 0)) {
            value /= 1_000;
            unit++;
        }
        String n = value < 10 ? String.format(Locale.ROOT, "%.1f", value) : String.valueOf(Math.round(value));
        if (n.endsWith(".0")) n = n.substring(0, n.length() - 2);
        return n + units[unit];
    }

    /** 1234567 -> 1 234 567 */
    static String full(double value) {
        return String.format(Locale.ROOT, "%,d", Math.round(value)).replace(',', ' ');
    }

    private PriceParser() {}
}
