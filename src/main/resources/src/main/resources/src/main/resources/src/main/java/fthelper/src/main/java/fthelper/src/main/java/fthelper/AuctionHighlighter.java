package fthelper;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.slot.Slot;
import net.minecraft.text.Text;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class AuctionHighlighter {
    // Если сервер изменит строку цены, правь этот шаблон
    private static final Pattern PRICE = Pattern.compile(
            "цена[^0-9]*([0-9][0-9 .,'\\u00A0\\u202F]*)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern PER_ITEM = Pattern.compile(
            "за\\s*(1|шт|ед)", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final int[] COLORS = {0xAA00FF55, 0x88FFDD00, 0x66FF8800};

    private record Lot(int slotId, double unitPrice) {}
    private static Map<Integer, Integer> colors = Map.of();

    public static long price(ItemStack stack) {
        LoreComponent lore = stack.get(DataComponentTypes.LORE);
        if (lore == null) return -1;
        for (Text line : lore.lines()) {
            String s = line.getString().replaceAll("§.", "");
            if (PER_ITEM.matcher(s).find()) continue;
            Matcher m = PRICE.matcher(s);
            if (!m.find()) continue;
            String digits = m.group(1).strip()
                    .replaceFirst("[.,][0-9]{1,2}$", "")
                    .replaceAll("[^0-9]", "");
            try {
                return Long.parseLong(digits);
            } catch (NumberFormatException ignored) {
            }
        }
        return -1;
    }

    public static void tick(MinecraftClient mc) {
        if (!(mc.currentScreen instanceof HandledScreen<?> screen)) {
            colors = Map.of();
            return;
        }
        Map<String, List<Lot>> groups = new HashMap<>();
        for (Slot slot : screen.getScreenHandler().slots) {
            if (slot.inventory instanceof PlayerInventory || !slot.hasStack()) continue;
            ItemStack stack = slot.getStack();
            long price = price(stack);
            if (price <= 0) continue;
            String key = stack.getItem() + "|" + stack.getName().getString();
            groups.computeIfAbsent(key, k -> new ArrayList<>())
                    .add(new Lot(slot.id, (double) price / stack.getCount()));
        }

        Map<Integer, Integer> result = new HashMap<>();
        for (List<Lot> lots : groups.values()) {
            if (lots.size() < 2) continue;            // не с чем сравнивать
            lots.sort(Comparator.comparingDouble(Lot::unitPrice));
            for (int i = 0; i < Math.min(COLORS.length, lots.size()); i++) {
                result.put(lots.get(i).slotId(), COLORS[i]);
            }
        }
        colors = result;
    }

    public static int color(Slot slot) {
        return colors.getOrDefault(slot.id, 0);
    }

    private AuctionHighlighter() {}
}
