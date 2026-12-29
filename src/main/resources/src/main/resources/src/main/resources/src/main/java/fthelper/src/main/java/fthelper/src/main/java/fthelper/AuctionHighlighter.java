package fthelper;

import fthelper.FtHelper.Theme;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.slot.Slot;
import net.minecraft.text.Text;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class AuctionHighlighter {
    // Самый дешёвый, чуть дороже, ещё чуть дороже
    static final int[] COLORS = {0xC000FF55, 0xB0FFDD00, 0xB0FF7A1A};

    // Шаблоны работают со строкой после normalize(): маленькие русские буквы
    private static final String NUMBER =
            "([0-9][0-9 .,'_]*)(?:(кк|к|тыс|млн|м)(?!\\p{L}))?";
    private static final Pattern BY_WORD = Pattern.compile(
            "(?:цена|цену|стоимость|стоит|купить за|выкуп)[^0-9]*" + NUMBER);
    private static final Pattern MONEY_BEFORE = Pattern.compile("[$¤₽€]\\s*" + NUMBER);
    private static final Pattern MONEY_AFTER = Pattern.compile(
            NUMBER + "\\s*(?:[$¤₽€]|монет)");
    // Запасной вариант только для /ah: любое число вида 1,000 или 1 000 000
    private static final Pattern BIG_NUMBER = Pattern.compile(
            "(?<![0-9])([0-9]{1,3}(?:[ .,'_][0-9]{3})+)()(?![0-9])");
    private static final Pattern PER_ITEM = Pattern.compile("за\\s*(?:1\\s*)?(?:шт|ед)");
    private static final Pattern NOT_PRICE = Pattern.compile("баланс|комисси|налог");
    private static final Pattern FORMAT = Pattern.compile("§.");
    private static final Pattern HIDDEN = Pattern.compile("[\\p{Cf}\\p{Mn}]");

    // Латинские и стилизованные буквы, похожие на русские
    private static final String LOOKALIKE = "aceopxyktmhbᴀᴄᴇᴏᴘᴋᴛᴍʜʙ";
    private static final String CYRILLIC = "асеорхуктмнвасеорктмнв";

    private record Kind(Item item, String name, Object enchants, Object book,
                        Object potion, Object container) {}
    private record Lot(int slotId, ItemStack stack, double unitPrice) {}

    private static Map<Integer, Integer> colors = Map.of();
    private static Map<ItemStack, Integer> discounts = Map.of();
    // Цена считается один раз для каждого лота, а не каждый тик
    private static Map<ItemStack, Long> prices = new IdentityHashMap<>();
    private static boolean auctionScreen;
    private static long commandTime;

    // Для проверки
    static int lastItems;
    static int lastPrices;
    private static List<String> sample = List.of();

    static void onCommand(String command) {
        if (command.equals("ah") || command.startsWith("ah ")) {
            commandTime = System.currentTimeMillis();
        }
    }

    public static long price(ItemStack stack) {
        Long cached = prices.get(stack);
        return cached != null ? cached : read(stack);
    }

    private static long read(ItemStack stack) {
        LoreComponent lore = stack.get(DataComponentTypes.LORE);
        if (lore == null) return -1;
        List<String> whole = new ArrayList<>();
        List<String> perItem = new ArrayList<>();
        for (Text line : lore.lines()) {
            String s = normalize(line.getString());
            if (NOT_PRICE.matcher(s).find()) continue;
            (PER_ITEM.matcher(s).find() ? perItem : whole).add(s);
        }
        long value = search(whole, BY_WORD, MONEY_BEFORE, MONEY_AFTER);
        if (value > 0) return value;
        value = search(perItem, MONEY_BEFORE, MONEY_AFTER);
        if (value > 0) return value * stack.getCount();
        return auctionScreen ? search(whole, BIG_NUMBER) : -1;
    }

    private static long search(List<String> lines, Pattern... patterns) {
        for (Pattern pattern : patterns) {
            for (String line : lines) {
                Matcher m = pattern.matcher(line);
                if (!m.find()) continue;
                long value = parse(m.group(1).strip(), m.group(2));
                if (value > 0) return value;
            }
        }
        return -1;
    }

    private static String normalize(String text) {
        String s = Normalizer.normalize(FORMAT.matcher(text).replaceAll(""), Normalizer.Form.NFKC);
        s = HIDDEN.matcher(s).replaceAll("").toLowerCase(Locale.ROOT).replace("price", "цена");
        StringBuilder result = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            int index = LOOKALIKE.indexOf(c);
            if (index >= 0) result.append(CYRILLIC.charAt(index));
            else if (Character.isDigit(c)) result.append((char) ('0' + Character.digit(c, 10)));
            else result.append(c);
        }
        return result.toString();
    }

    private static long parse(String number, String suffix) {
        try {
            if (suffix != null && !suffix.isEmpty()) {
                double multiplier = suffix.equals("к") || suffix.equals("тыс") ? 1_000 : 1_000_000;
                String n = number.replaceAll("[^0-9.,]", "").replace(',', '.');
                return Math.round(Double.parseDouble(n) * multiplier);
            }
            return Long.parseLong(number
                    .replaceFirst("[.,][0-9]{1,2}$", "")
                    .replaceAll("[^0-9]", ""));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static Kind kind(ItemStack stack) {
        return new Kind(stack.getItem(), stack.getName().getString(),
                stack.get(DataComponentTypes.ENCHANTMENTS),
                stack.get(DataComponentTypes.STORED_ENCHANTMENTS),
                stack.get(DataComponentTypes.POTION_CONTENTS),
                stack.get(DataComponentTypes.CONTAINER));
    }

    public static void tick(MinecraftClient mc) {
        if (!FtHelper.auction || !(mc.currentScreen instanceof HandledScreen<?> screen)) {
            auctionScreen = false;
            if (!colors.isEmpty()) colors = Map.of();
            if (!discounts.isEmpty()) discounts = Map.of();
            if (!prices.isEmpty()) prices = new IdentityHashMap<>();
            return;
        }

        boolean container = screen instanceof GenericContainerScreen;
        String title = normalize(screen.getTitle().getString());
        boolean isAuction = container && (title.contains("аукцион") || title.contains("поиск")
                || System.currentTimeMillis() - commandTime < 60_000);
        if (isAuction != auctionScreen) prices = new IdentityHashMap<>();
        auctionScreen = isAuction;

        List<ItemStack> stacks = new ArrayList<>();
        List<Lot> lots = new ArrayList<>();
        Set<Item> items = new HashSet<>();
        Map<ItemStack, Long> newPrices = new IdentityHashMap<>();
        for (Slot slot : screen.getScreenHandler().slots) {
            if (slot.inventory instanceof PlayerInventory || !slot.hasStack()) continue;
            ItemStack stack = slot.getStack();
            long price = price(stack);
            stacks.add(stack);
            newPrices.put(stack, price);
            if (price <= 0) continue;
            lots.add(new Lot(slot.id, stack, (double) price / stack.getCount()));
            items.add(stack.getItem());
        }
        prices = newPrices;
        if (container && !stacks.isEmpty()) remember(stacks, lots.size());

        Map<Integer, Integer> newColors = new HashMap<>();
        Map<ItemStack, Integer> newDiscounts = new IdentityHashMap<>();
        if (items.size() > 1) {
            Map<Kind, List<Lot>> groups = new HashMap<>();
            for (Lot lot : lots) {
                groups.computeIfAbsent(kind(lot.stack()), k -> new ArrayList<>()).add(lot);
            }
            for (List<Lot> group : groups.values()) rank(group, newColors, newDiscounts);
        }
        // Один вид предмета на странице или одинаковых нет: 3 самых дешёвых на всей странице
        if (newColors.isEmpty()) {
            rank(lots, newColors, items.size() == 1 ? newDiscounts : new IdentityHashMap<>());
        }
        colors = newColors;
        discounts = newDiscounts;
    }

    private static void rank(List<Lot> lots, Map<Integer, Integer> newColors,
                             Map<ItemStack, Integer> newDiscounts) {
        if (lots.size() < 2) return; // не с чем сравнивать
        lots.sort(Comparator.comparingDouble(Lot::unitPrice));
        double median = median(lots);

        // Лоты с одинаковой ценой получают один цвет
        int level = 0;
        double levelPrice = lots.get(0).unitPrice();
        for (Lot lot : lots) {
            if (lot.unitPrice() > levelPrice * 1.0001) {
                level++;
                levelPrice = lot.unitPrice();
            }
            if (level < COLORS.length) newColors.put(lot.slotId(), COLORS[level]);

            int percent = (int) Math.round((1 - lot.unitPrice() / median) * 100);
            if (lots.size() >= 3 && percent >= 5) newDiscounts.put(lot.stack(), percent);
        }
    }

    private static double median(List<Lot> sorted) {
        int mid = sorted.size() / 2;
        return sorted.size() % 2 == 1
                ? sorted.get(mid).unitPrice()
                : (sorted.get(mid - 1).unitPrice() + sorted.get(mid).unitPrice()) / 2;
    }

    // Запоминаем предмет с самым длинным описанием, обычно это лот
    private static void remember(List<ItemStack> stacks, int priced) {
        lastItems = stacks.size();
        lastPrices = priced;
        ItemStack best = null;
        int most = 0;
        for (ItemStack stack : stacks) {
            LoreComponent lore = stack.get(DataComponentTypes.LORE);
            if (lore == null || lore.lines().size() <= most) continue;
            best = stack;
            most = lore.lines().size();
        }
        List<String> lines = new ArrayList<>();
        if (best != null) {
            lines.add(readable(best.getName().getString()));
            for (Text line : best.get(DataComponentTypes.LORE).lines()) {
                if (!line.getString().isBlank()) lines.add(readable(line.getString()));
            }
        }
        sample = lines;
    }

    // Необычные символы показываем кодом, чтобы их было видно на скрине
    private static String readable(String text) {
        StringBuilder result = new StringBuilder();
        for (char c : text.toCharArray()) {
            boolean normal = c >= ' ' && c <= '~' || c >= 'А' && c <= 'я' || c == 'ё' || c == 'Ё';
            if (normal) result.append(c);
            else result.append(String.format("<%04X>", (int) c));
        }
        return result.toString();
    }

    // Надпись поверх аукциона: сколько цен узнали, а если ни одной, то строки лота
    static void overlay(DrawContext ctx, MinecraftClient mc) {
        if (!FtHelper.auction || !auctionScreen) return;
        List<String> lines = new ArrayList<>();
        lines.add("FT Helper: предметов " + lastItems + ", с ценой " + lastPrices);
        if (lastPrices == 0 && lastItems > 0) {
            lines.add("Цену не узнал, пришли скрин:");
            lines.addAll(sample.size() > 16 ? sample.subList(0, 16) : sample);
        }
        int w = 0;
        for (String line : lines) w = Math.max(w, mc.textRenderer.getWidth(line));
        Theme.glass(ctx, 4, 4, w + 12, lines.size() * 10 + 8);
        for (int i = 0; i < lines.size(); i++) {
            Theme.text(ctx, mc.textRenderer, lines.get(i), 10, 9 + i * 10,
                    i == 0 ? Theme.accentText() : Theme.main());
        }
    }

    static void printSample(MinecraftClient mc) {
        if (mc.player == null) return;
        mc.player.sendMessage(Text.literal("[FT Helper] Предметов: " + lastItems
                + ", с ценой: " + lastPrices), false);
        if (sample.isEmpty()) {
            mc.player.sendMessage(Text.literal("Сначала открой аукцион"), false);
        }
        for (String line : sample) mc.player.sendMessage(Text.literal("> " + line), false);
    }

    public static int color(Slot slot) {
        int color = colors.getOrDefault(slot.id, 0);
        if (color != COLORS[0]) return color;
        // Самый дешёвый плавно мигает
        double wave = 0.5 + 0.5 * Math.sin(System.currentTimeMillis() / 200.0);
        return (int) (0x70 + 0x80 * wave) << 24 | color & 0xFFFFFF;
    }

    // На сколько процентов лот дешевле обычной цены на странице, 0 если не дешевле
    public static int discount(ItemStack stack) {
        return discounts.getOrDefault(stack, 0);
    }

    private AuctionHighlighter() {}
}
