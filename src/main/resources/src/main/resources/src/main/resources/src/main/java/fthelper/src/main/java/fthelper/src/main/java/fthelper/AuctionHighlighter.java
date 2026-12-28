package fthelper;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.slot.Slot;
import net.minecraft.text.Text;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class AuctionHighlighter {
    // Если сервер изменит строку цены, правь этот шаблон
    private static final Pattern PRICE = Pattern.compile(
            "цена[^0-9]*([0-9][0-9 .,'\\u00A0\\u202F]*)(?:(кк|kk|к|k|тыс|млн|м|m)(?!\\p{L}))?",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern PER_ITEM = Pattern.compile(
            "за\\s*(1|шт|ед)", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern FORMAT = Pattern.compile("§.");

    // Самый дешёвый, чуть дороже, ещё чуть дороже
    private static final int[] COLORS = {0xB000FF55, 0xA0FFDD00, 0xA0FF7A1A};

    private record Kind(Item item, String name, Object enchants, Object book,
                        Object potion, Object container) {}
    private record Lot(int slotId, ItemStack stack, double unitPrice) {}

    private static Map<Integer, Integer> colors = Map.of();
    private static Map<ItemStack, Integer> discounts = Map.of();

    public static long price(ItemStack stack) {
        LoreComponent lore = stack.get(DataComponentTypes.LORE);
        if (lore == null) return -1;
        for (Text line : lore.lines()) {
            String s = FORMAT.matcher(line.getString()).replaceAll("");
            if (PER_ITEM.matcher(s).find()) continue;
            Matcher m = PRICE.matcher(s);
            if (!m.find()) continue;
            long value = parse(m.group(1).strip(), m.group(2));
            if (value > 0) return value;
        }
        return -1;
    }

    private static long parse(String number, String suffix) {
        try {
            if (suffix != null) {
                double multiplier = switch (suffix.toLowerCase(Locale.ROOT)) {
                    case "к", "k", "тыс" -> 1_000;
                    default -> 1_000_000;
                };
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
            colors = Map.of();
            discounts = Map.of();
            return;
        }

        List<Lot> all = new ArrayList<>();
        Set<Item> items = new HashSet<>();
        for (Slot slot : screen.getScreenHandler().slots) {
            if (slot.inventory instanceof PlayerInventory || !slot.hasStack()) continue;
            ItemStack stack = slot.getStack();
            long price = price(stack);
            if (price <= 0) continue;
            all.add(new Lot(slot.id, stack, (double) price / stack.getCount()));
            items.add(stack.getItem());
        }

        Collection<List<Lot>> groups;
        if (items.size() == 1) {
            groups = List.of(all); // поиск одного предмета: сравниваем всю страницу
        } else {
            Map<Kind, List<Lot>> byKind = new HashMap<>();
            for (Lot lot : all) {
                byKind.computeIfAbsent(kind(lot.stack()), k -> new ArrayList<>()).add(lot);
            }
            groups = byKind.values();
        }

        Map<Integer, Integer> newColors = new HashMap<>();
        Map<ItemStack, Integer> newDiscounts = new IdentityHashMap<>();
        for (List<Lot> lots : groups) {
            if (lots.size() < 2) continue; // не с чем сравнивать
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
        colors = newColors;
        discounts = newDiscounts;
    }

    private static double median(List<Lot> sorted) {
        int mid = sorted.size() / 2;
        return sorted.size() % 2 == 1
                ? sorted.get(mid).unitPrice()
                : (sorted.get(mid - 1).unitPrice() + sorted.get(mid).unitPrice()) / 2;
    }

    public static int color(Slot slot) {
        return colors.getOrDefault(slot.id, 0);
    }

    // На сколько процентов лот дешевле обычной цены на странице, 0 если не дешевле
    public static int discount(ItemStack stack) {
        return discounts.getOrDefault(stack, 0);
    }

    private AuctionHighlighter() {}
}
