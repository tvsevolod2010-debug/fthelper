package fthelper;

import fthelper.mixin.HandledScreenAccessor;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ContainerComponent;
import net.minecraft.component.type.ItemEnchantmentsComponent;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.screen.slot.Slot;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;

/** Помощник для аукциона: лучшие лоты, цена за штуку, обычная цена предмета. */
public final class Auction {
    static final int[] COLORS = {Theme.GREEN, Theme.YELLOW, Theme.ORANGE};
    private static final String[] PLACES = {"1", "2", "3"};

    private static final int MAX_WIDTH = 146;
    private static final int MIN_WIDTH = 104;
    private static final int MAX_ROWS = 5;
    private static final int LOT_SLOTS = 45;     // в окне на 54 слота нижний ряд обычно занят кнопками
    private static final int WORN = 50;          // прочность в процентах
    private static final long COMMAND_MS = 4_000; // сколько ждём окно после /ah
    private static final long PAGE_MS = 1_500;    // перерыв между страницами
    private static final int CACHE = 600;
    private static final int RECENT = 6;
    private static final long LOADING_MS = 400;   // новая страница сначала приходит пустой

    private record Info(PriceParser.Result price, String key, int durability) {
        long total() {
            return price.total();
        }
    }

    private record Row(int slot, ItemStack stack, String name, int place, String price, Integer discount) {}
    private record Button(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mouseX, double mouseY) {
            return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        }
    }

    static final MarketMemory MEMORY = new MarketMemory();
    private static final Path FILE = Config.file("fthelper-market.tsv");

    private static final Map<ItemStack, Info> INFOS = new IdentityHashMap<>();
    private static final Set<String> ANNOUNCED = new HashSet<>();

    // Что сейчас открыто
    private static Screen current;
    private static boolean marketScreen; // это точно аукцион, а не обычный сундук
    private static boolean active;       // есть что показывать
    private static String market = "ah";
    private static long commandTime;
    private static long lastMarketTime;
    private static long openTime;
    private static long rankedTime; // когда на странице появились новые лучшие лоты
    private static List<ItemStack> scanned = List.of();
    private static String scannedSettings = "";

    private static Map<Integer, Integer> places = Map.of();
    private static Map<Integer, Integer> discounts = Map.of();
    private static Map<Integer, Info> lots = Map.of();
    private static List<Row> rows = List.of();
    private static int items;

    private static final List<Button> BUTTONS = new ArrayList<>();
    private static int panelX;
    private static int panelY;
    private static int panelW;
    private static int panelH;
    private static int recentH; // высота панели "Недавно искал" вместе с отступом
    private static int hovered = -1;
    private static final Theme.Smooth MODE = new Theme.Smooth(0);

    // ---------- Что открыто ----------

    static void load() {
        MEMORY.load(FILE, System.currentTimeMillis());
    }

    static void saveMemory() {
        String text = MEMORY.dump();
        if (text != null) CompletableFuture.runAsync(() -> MarketMemory.write(FILE, text));
    }

    // Игра закрывается: другой поток может не успеть
    static void saveNow() {
        String text = MEMORY.dump();
        if (text != null) MarketMemory.write(FILE, text);
    }

    static void onCommand(String command) {
        String root = command.strip().split(" ", 2)[0].toLowerCase(Locale.ROOT);
        String[] words = command.strip().split("\\s+", 3);
        // После /ah sell аукцион не открывается, и следующий сундук за него принимать нельзя
        String found = words.length > 1 && words[1].equalsIgnoreCase("sell") ? null : switch (root) {
            case "ah", "auc", "auction", "аукцион" -> "ah";
            case "dm", "dah" -> "dm";
            default -> null;
        };
        commandTime = found == null ? 0 : System.currentTimeMillis();
        lastMarketTime = 0;
        if (found == null) return;
        market = found;
        if (found.equals("ah") && words.length == 3 && words[1].equalsIgnoreCase("search")) remember(words[2]);
    }

    private static List<String> recent() {
        return Config.AH_RECENT.value.isEmpty() ? List.of() : List.of(Config.AH_RECENT.value.split("\n"));
    }

    private static void remember(String query) {
        List<String> list = new ArrayList<>(recent());
        list.removeIf(old -> old.equalsIgnoreCase(query));
        list.add(0, query);
        Config.AH_RECENT.value = String.join("\n", list.subList(0, Math.min(RECENT, list.size())));
        Config.save();
    }

    static void tick(MinecraftClient mc) {
        if (!Config.AUCTION.on || !(mc.currentScreen instanceof GenericContainerScreen screen)) {
            close();
            return;
        }
        long now = System.currentTimeMillis();
        if (screen != current) {
            current = screen;
            openTime = now;
            scanned = List.of();
            INFOS.clear(); // цены в новом окне читаем заново
            String title = PriceParser.normalize(screen.getTitle().getString());
            boolean named = title.contains("аукцион") || title.contains("поиск:")
                    || title.contains("маркет") || title.contains("аuсtiоn");
            boolean opened = now - commandTime < COMMAND_MS;
            boolean nextPage = now - lastMarketTime < PAGE_MS;
            if (named && !opened && !nextPage) market = "ah";
            marketScreen = named || opened || nextPage;
        }
        if (marketScreen) lastMarketTime = now;
        scan(screen, now);
    }

    private static void close() {
        if (current == null) return;
        current = null;
        active = false;
        marketScreen = false;
        places = Map.of();
        discounts = Map.of();
        lots = Map.of();
        rows = List.of();
        scanned = List.of();
        items = 0;
        hovered = -1;
        panelW = 0;
        BUTTONS.clear();
        INFOS.clear();
        saveMemory();
    }

    // ---------- Разбор страницы ----------

    private static void scan(GenericContainerScreen screen, long now) {
        List<Slot> slots = new ArrayList<>();
        for (Slot slot : screen.getScreenHandler().slots) {
            if (!(slot.inventory instanceof PlayerInventory)) slots.add(slot);
        }

        // Считаем заново, только если на странице или в настройках что-то поменялось
        List<ItemStack> stacks = new ArrayList<>(slots.size());
        for (Slot slot : slots) stacks.add(slot.getStack());
        String settings = Config.AH_MODE.value + "|" + Config.AH_SKIP_WORN.on + "|" + Config.AH_BUDGET.value
                + "|" + MEMORY.size();
        if (settings.equals(scannedSettings) && same(stacks, scanned)) return;
        // Пока предметы не пришли, панель не дёргаем, но старую подсветку убираем
        if (now - openTime < LOADING_MS && stacks.stream().allMatch(ItemStack::isEmpty)) {
            places = Map.of();
            lots = Map.of();
            return;
        }
        scanned = stacks;
        scannedSettings = settings;

        List<Ranking.Lot> found = new ArrayList<>();
        Map<Integer, Info> infos = new HashMap<>();
        Map<Integer, ItemStack> bySlot = new HashMap<>();
        items = 0;
        for (Slot slot : slots) {
            ItemStack stack = slot.getStack();
            if (stack.isEmpty()) continue;
            items++;
            Info info = info(stack);
            // Внизу обычно кнопки: лотом считаем только то, у чего есть продавец
            boolean button = slots.size() == 54 && slot.id >= LOT_SLOTS && info.price().seller().isEmpty();
            if (button) items--;
            if (button || info.total() <= 0) continue;
            infos.put(slot.id, info);
            bySlot.put(slot.id, stack);
            found.add(new Ranking.Lot(slot.id, info.key(), itemId(stack), stack.getCount(),
                    info.total(), info.durability() < WORN));
        }
        active = marketScreen || found.size() >= 2;
        if (!active) {
            places = Map.of();
            discounts = Map.of();
            lots = Map.of();
            rows = List.of();
            return;
        }

        Ranking.Mode mode = Config.auctionMode();
        Ranking.Result result = Ranking.rank(found, key -> MEMORY.usual(market + "|" + key), mode,
                Config.AH_SKIP_WORN.on, PriceParser.budget(Config.AH_BUDGET.value));
        if (!result.places().equals(places)) rankedTime = now;
        places = result.places();
        discounts = result.discounts();
        lots = infos;

        List<Row> list = new ArrayList<>();
        for (Ranking.Lot lot : found) {
            Integer place = places.get(lot.slot());
            if (place == null) continue;
            boolean whole = mode == Ranking.Mode.TOTAL || lot.count() == 1;
            String price = PriceParser.compact(whole ? lot.total() : lot.unit()) + (whole ? "" : "/шт");
            ItemStack stack = bySlot.get(lot.slot());
            // Значки вроде [★] в начале съедают место у названия
            String name = stack.getName().getString().replaceAll("§.", "")
                    .replaceFirst("^[^\\p{L}\\p{N}]+", "").strip();
            list.add(new Row(lot.slot(), stack, name, place, price, discounts.get(lot.slot())));
        }
        list.sort((a, b) -> Integer.compare(a.place(), b.place()));
        rows = list.size() > MAX_ROWS ? list.subList(0, MAX_ROWS) : list;

        announce(found);
        // Чужие окна с двумя ценами показываем, но в память кладём только настоящий аукцион.
        // Битые вещи дешевле обычных и испортили бы среднюю цену
        if (marketScreen) {
            for (Ranking.Lot lot : found) {
                if (lot.worn()) continue;
                Info info = infos.get(lot.slot());
                MEMORY.add(market + "|" + lot.key(),
                        lot.total() + "|" + lot.count() + "|" + info.price().seller(), lot.unit(), now);
            }
            scannedSettings = Config.AH_MODE.value + "|" + Config.AH_SKIP_WORN.on + "|"
                    + Config.AH_BUDGET.value + "|" + MEMORY.size();
        }
    }

    private static boolean same(List<ItemStack> a, List<ItemStack> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            if (a.get(i) != b.get(i)) return false;
        }
        return true;
    }

    // Звук, если лот намного дешевле обычной цены, которую мод уже знает
    private static void announce(List<Ranking.Lot> found) {
        if (!Config.AH_SOUND.on || !marketScreen) return;
        boolean fresh = false;
        if (ANNOUNCED.size() > 2_000) ANNOUNCED.clear();
        for (Ranking.Lot lot : found) {
            Integer discount = discounts.get(lot.slot());
            if (discount == null || discount < Config.AH_ALERT.value || !places.containsKey(lot.slot())) continue;
            if (MEMORY.usual(market + "|" + lot.key()) <= 0) continue;
            Info info = lots.get(lot.slot());
            fresh |= ANNOUNCED.add(lot.key() + "|" + lot.total() + "|" + info.price().seller());
        }
        // Одного звука на страницу хватит
        if (fresh) {
            MinecraftClient.getInstance().getSoundManager().play(
                    PositionedSoundInstance.master(SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 1.5f));
        }
    }

    private static Info info(ItemStack stack) {
        Info known = INFOS.get(stack);
        if (known != null) return known;
        if (INFOS.size() > CACHE) INFOS.clear();
        LoreComponent lore = stack.get(DataComponentTypes.LORE);
        List<String> lines = new ArrayList<>();
        if (lore != null) {
            for (Text line : lore.lines()) lines.add(line.getString());
        }
        PriceParser.Result price = PriceParser.parse(lines, stack.getCount(),
                marketScreen && market.equals("ah"));
        int durability = !stack.isDamageable() || stack.getMaxDamage() <= 0 ? 100
                : (stack.getMaxDamage() - stack.getDamage()) * 100 / stack.getMaxDamage();
        Info info = new Info(price, key(stack, price.stats()), durability);
        INFOS.put(stack, info);
        return info;
    }

    private static String itemId(ItemStack stack) {
        return Registries.ITEM.getId(stack.getItem()).toString();
    }

    // Одинаковый ключ значит одинаковый предмет: тип, название, чары, зелье, содержимое шалкера
    private static String key(ItemStack stack, List<String> stats) {
        StringBuilder key = new StringBuilder(itemId(stack)).append('|')
                .append(PriceParser.normalize(stack.getName().getString()));
        Set<String> parts = new TreeSet<>(stats);
        enchants(stack.get(DataComponentTypes.ENCHANTMENTS), parts);
        enchants(stack.get(DataComponentTypes.STORED_ENCHANTMENTS), parts);
        PotionContentsComponent potion = stack.get(DataComponentTypes.POTION_CONTENTS);
        if (potion != null) {
            for (StatusEffectInstance e : potion.getEffects()) {
                parts.add(e.getEffectType().getIdAsString() + ":" + e.getAmplifier() + ":" + e.getDuration());
            }
        }
        ContainerComponent container = stack.get(DataComponentTypes.CONTAINER);
        if (container != null) {
            Map<String, Integer> content = new HashMap<>();
            for (ItemStack inner : container.iterateNonEmpty()) {
                content.merge(itemId(inner) + "~" + inner.getName().getString(), inner.getCount(), Integer::sum);
            }
            content.forEach((name, count) -> parts.add(name + "x" + count));
        }
        if (!parts.isEmpty()) key.append('|').append(String.join(",", parts));
        // Длинное содержимое шалкера в файле не нужно
        return key.length() <= 300 ? key.toString()
                : key.substring(0, 260) + "#" + Integer.toHexString(key.toString().hashCode());
    }

    private static void enchants(ItemEnchantmentsComponent enchants, Set<String> parts) {
        if (enchants == null) return;
        for (RegistryEntry<Enchantment> e : enchants.getEnchantments()) {
            parts.add(e.getIdAsString().replace("minecraft:", "") + ":" + enchants.getLevel(e));
        }
    }

    // ---------- Рисование на слотах ----------

    private static boolean drawable(Slot slot) {
        return active && Config.AUCTION.on && !(slot.inventory instanceof PlayerInventory);
    }

    public static void underItem(DrawContext ctx, Slot slot) {
        if (!drawable(slot)) return;
        Integer place = places.get(slot.id);
        if (place == null) return;
        int color = COLORS[place];
        float pop = appear(place);
        if (pop <= 0) return;
        // Первое место мягко светится вокруг клетки
        if (place == 0) {
            float glow = (float) (0.32 + 0.18 * Math.sin(System.currentTimeMillis() / 260.0)) * pop;
            Theme.round(ctx, slot.x - 3, slot.y - 3, 22, 22, 6, Theme.alpha(color, glow * 0.5f));
            Theme.round(ctx, slot.x - 2, slot.y - 2, 20, 20, 5, Theme.alpha(color, glow));
        }
        Theme.round(ctx, slot.x - 1, slot.y - 1, 18, 18, 3,
                Theme.alpha(Theme.dark(color, 0.45f), pop), Theme.alpha(Theme.dark(color, 0.75f), pop));
        Theme.ring(ctx, slot.x - 1, slot.y - 1, 18, 18, 3, 1f, Theme.alpha(color, pop), Theme.alpha(color, pop));
    }

    // Лучшие лоты загораются по очереди, когда открылась страница
    private static float appear(int place) {
        return Math.min(1, (System.currentTimeMillis() - rankedTime - place * 70) / 160f);
    }

    public static void overItem(DrawContext ctx, Slot slot) {
        if (!drawable(slot)) return;
        Info info = lots.get(slot.id);
        boolean best = places.containsKey(slot.id);
        boolean dim = Config.AH_DIM.on && !best && !places.isEmpty() && slot.hasStack() && info != null;
        boolean tag = Config.AH_TAGS.on && info != null;
        boolean mark = slot.id == hovered;
        if (!dim && !tag && !mark) return;

        MatrixStack matrices = ctx.getMatrices();
        matrices.push();
        matrices.translate(0f, 0f, 320f); // выше предмета и числа, но ниже подсказки
        if (dim) ctx.fill(slot.x, slot.y, slot.x + 16, slot.y + 16, 0xA0101318);
        if (mark) Theme.ring(ctx, slot.x - 2, slot.y - 2, 20, 20, 4, 0xFFFFFFFF, 0xFFFFFFFF);
        if (tag) {
            double value = info.total();
            if (Config.auctionMode() != Ranking.Mode.TOTAL) value /= Math.max(1, slot.getStack().getCount());
            String text = PriceParser.compact(value);
            Integer discount = discounts.get(slot.id);
            // У лучших ценник цветной, у остальных тёмный с подсказкой цветом букв
            int back = best ? COLORS[places.get(slot.id)] : 0xC8141820;
            int color = best ? 0xFF10151C : discount == null ? 0xFFFFFFFF
                    : discount > 0 ? 0xFFA6F2BF : 0xFFFFA8A8;
            matrices.translate(slot.x - 0.5f, slot.y - 0.5f, 0f);
            // Длинная цена сжимается, чтобы не залезть на соседнюю клетку
            float size = Math.min(0.5f, 17f / (Theme.width(text) + 5));
            matrices.scale(size, size, 1f);
            Theme.round(ctx, 0, 0, Theme.width(text) + 5, 11, 3, back, back, 1); // тут всё вдвое мельче
            ctx.drawText(Theme.font(), text, 3, 2, color, false);
        }
        matrices.pop();
    }

    // ---------- Панель слева от аукциона ----------

    public static void panel(DrawContext ctx, HandledScreen<?> screen, int mouseX, int mouseY) {
        BUTTONS.clear();
        panelW = 0;
        recentH = 0;
        if (!active || screen != current || !Config.AUCTION.on) return;
        HandledScreenAccessor gui = (HandledScreenAccessor) screen;
        int left = gui.fthelper$getLeft();
        int top = gui.fthelper$getTop();
        int w = Math.min(MAX_WIDTH, left - 12);
        if (w < MIN_WIDTH) {
            hovered = -1;
            return; // на маленьком экране остаётся только подсветка
        }

        panelW = w;
        panelX = left - w - 6;
        panelY = Math.max(4, top);
        boolean failed = marketScreen && !scanned.isEmpty() && items > 0 && lots.isEmpty();
        long budget = PriceParser.budget(Config.AH_BUDGET.value);
        int body = failed ? 50 : rows.isEmpty() ? 27 : rows.size() * 27;
        // Без цен кнопки внизу ничего не делают, поэтому их нет
        panelH = failed ? 43 + body : 43 + body + (budget > 0 ? 12 : 0) + 25;

        MatrixStack matrices = ctx.getMatrices();
        matrices.push();
        matrices.translate((float) -left, (float) -top, 0f);
        int x = panelX;
        int y = panelY;
        Theme.glass(ctx, x, y, w, panelH);
        Theme.logo(ctx, x + 6, y + 5);
        Theme.text(ctx, market.equals("dm") ? "Донат" : "Аукцион", x + 27, y + 7, Theme.main());
        String found = lots.size() + "/" + items;
        Theme.small(ctx, found, x + w - 8 - Theme.smallWidth(found), y + 8.5f, Theme.muted());

        // Что считать лучшим: три варианта рядом
        Ranking.Mode[] modes = Ranking.Mode.values();
        int part = (w - 12) / modes.length;
        Theme.box(ctx, x + 6, y + 21, part * modes.length, 16, Theme.field(false));
        float chosen = MODE.to(Config.AH_MODE.value, 20);
        Theme.box(ctx, x + 6 + Math.round(chosen * part), y + 21, part, 16, Theme.alpha(Theme.accent(), 0.42f));
        for (Ranking.Mode mode : modes) {
            Button button = new Button(x + 6 + mode.ordinal() * part, y + 21, part, 16,
                    () -> Config.AH_MODE.set(mode.ordinal()));
            String title = Theme.smallCut(mode.title, part - 4);
            Theme.small(ctx, title, button.x() + (part - Theme.smallWidth(title)) / 2f, y + 26,
                    mode == Config.auctionMode() || button.contains(mouseX, mouseY) ? Theme.main() : Theme.muted());
            BUTTONS.add(button);
        }

        int rowY = y + 43;
        int over = -1;
        if (failed) {
            Theme.box(ctx, x + 5, rowY, w - 10, 25, Theme.alpha(Theme.RED, 0.2f));
            Theme.round(ctx, x + 5, rowY + 5, 2, 15, 1, Theme.RED);
            Theme.text(ctx, "Цены не узнал", x + 12, rowY + 4, Theme.main());
            Theme.small(ctx, Theme.smallCut("отправь отчёт в чат с Claude", w - 22), x + 12, rowY + 15, Theme.muted());
            button(ctx, x + 6, rowY + 28, w - 12, 16, "Скопировать отчёт", true, mouseX, mouseY, Auction::copyReport);
        } else if (rows.isEmpty()) {
            Theme.box(ctx, x + 5, rowY, w - 10, 25, Theme.field(false));
            Theme.text(ctx, items == 0 ? "Лотов нет" : "Лучших нет", x + 12, rowY + 4, Theme.main());
            String why = items == 0 ? "страница пустая" : budget > 0 ? "в бюджет ничего не влезло"
                    : "сравнивать не с чем";
            Theme.small(ctx, Theme.smallCut(why, w - 22), x + 12, rowY + 15, Theme.muted());
        }
        for (Row row : rows) {
            boolean hover = mouseX >= x + 4 && mouseX < x + w - 4 && mouseY >= rowY && mouseY < rowY + 25;
            if (hover) over = row.slot();
            int color = COLORS[row.place()];
            Theme.box(ctx, x + 5, rowY, w - 10, 25, Theme.field(hover));
            Theme.round(ctx, x + 5, rowY, w - 10, 25, Math.min(4, Config.RADIUS.value),
                    Theme.alpha(color, hover ? 0.26f : 0.15f), Theme.alpha(color, 0.03f));
            Theme.round(ctx, x + 5, rowY + 5, 2, 15, 1, color);
            ctx.drawItem(row.stack(), x + 10, rowY + 4);
            int right = x + w - 9;
            if (row.discount() != null) {
                boolean cheap = row.discount() > 0;
                right -= Theme.chipRight(ctx, (cheap ? "-" : "+") + Math.abs(row.discount()) + "%", right,
                        rowY + 7, cheap ? Theme.GREEN : Theme.RED);
            } else {
                right -= Theme.chipRight(ctx, PLACES[row.place()], right, rowY + 7, color);
            }
            Theme.text(ctx, Theme.cut(row.price(), right - x - 32), x + 30, rowY + 4, Theme.main());
            Theme.small(ctx, Theme.smallCut(row.name(), right - x - 32), x + 30, rowY + 15, Theme.muted());
            rowY += 27;
        }
        hovered = over;

        if (!failed) {
            int bottom = y + panelH - 22;
            if (budget > 0) {
                Theme.text(ctx, "Бюджет: " + PriceParser.compact(budget), x + 8, bottom - 11, Theme.muted());
            }
            int half = (w - 15) / 2;
            button(ctx, x + 6, bottom, half, 16, "Ценники", Config.AH_TAGS.on, mouseX, mouseY,
                    () -> Config.AH_TAGS.on = !Config.AH_TAGS.on);
            button(ctx, x + w - 6 - half, bottom, half, 16, "Фокус", Config.AH_DIM.on, mouseX, mouseY,
                    () -> Config.AH_DIM.on = !Config.AH_DIM.on);
        }
        recentPanel(ctx, mouseX, mouseY);
        matrices.pop();
    }

    // Последние запросы: клик ищет снова
    private static void recentPanel(DrawContext ctx, int mouseX, int mouseY) {
        List<String> list = recent();
        int y = panelY + panelH + 5;
        int count = Math.min(list.size(), (ctx.getScaledWindowHeight() - 4 - y - 24) / 16);
        if (!marketScreen || !market.equals("ah") || count < 1) return;
        int h = 23 + count * 16;
        recentH = h + 5;
        Theme.glass(ctx, panelX, y, panelW, h);
        Theme.small(ctx, "Недавно искал", panelX + 8, y + 8, Theme.muted());
        for (int i = 0; i < count; i++) {
            String query = list.get(i);
            int rowY = y + 19 + i * 16;
            int rowX = panelX + 6;
            int rowW = panelW - 12;
            Button search = new Button(rowX, rowY, rowW - 14, 14, () -> {
                MinecraftClient mc = MinecraftClient.getInstance();
                if (mc.player != null) mc.player.networkHandler.sendChatCommand("ah search " + query);
            });
            Button forget = new Button(rowX + rowW - 14, rowY, 14, 14, () -> forget(query));
            boolean over = search.contains(mouseX, mouseY);
            boolean cross = forget.contains(mouseX, mouseY);
            Theme.box(ctx, rowX, rowY, rowW, 14, Theme.field(over));
            Theme.text(ctx, Theme.cut(query, rowW - 24), rowX + 6, rowY + 3, over ? Theme.accentText() : Theme.main());
            // Крестик виден, только когда мышка на строке
            if (over || cross) {
                Theme.textCenter(ctx, "×", rowX + rowW - 7, rowY + 3, cross ? Theme.strong(Theme.RED) : Theme.muted());
            }
            BUTTONS.add(search);
            BUTTONS.add(forget);
        }
    }

    private static void forget(String query) {
        List<String> list = new ArrayList<>(recent());
        list.remove(query);
        Config.AH_RECENT.value = String.join("\n", list);
    }

    private static void button(DrawContext ctx, int x, int y, int w, int h, String text, boolean on,
                               int mouseX, int mouseY, Runnable action) {
        Button button = new Button(x, y, w, h, action);
        Theme.box(ctx, x, y, w, h, Theme.field(button.contains(mouseX, mouseY)));
        if (on) Theme.box(ctx, x, y, w, h, Theme.alpha(Theme.accent(), 0.38f));
        Theme.textCenter(ctx, Theme.cut(text, w - 4), x + w / 2, y + (h - 8) / 2, Theme.main());
        BUTTONS.add(button);
    }

    /** true, если клик пришёлся на панель и игре его отдавать не надо. */
    static boolean click(double mouseX, double mouseY, int mouseButton) {
        if (panelW == 0 || mouseX < panelX || mouseX >= panelX + panelW
                || mouseY < panelY || mouseY >= panelY + panelH + recentH) return false;
        if (mouseButton != 0) return true;
        for (Button button : List.copyOf(BUTTONS)) {
            if (!button.contains(mouseX, mouseY)) continue;
            button.action().run();
            Config.save();
            MinecraftClient.getInstance().getSoundManager().play(
                    PositionedSoundInstance.master(SoundEvents.UI_BUTTON_CLICK, 1f));
            break;
        }
        return true;
    }

    // ---------- Подсказка предмета ----------

    static void tooltip(ItemStack stack, List<Text> lines) {
        MinecraftClient mc = MinecraftClient.getInstance();
        // Поиск в творческом режиме читает подсказки всех предметов из другого потока
        if (!Config.AUCTION.on || !mc.isOnThread() || mc.player == null || stack.isEmpty()
                || !(mc.currentScreen instanceof HandledScreen<?>)) return;
        Info info = info(stack);
        int count = stack.getCount();
        String place = active ? market : "ah";
        double usual = MEMORY.usual(place + "|" + info.key());
        List<Text> extra = new ArrayList<>();

        String each = count > 1 ? " за шт" : "";
        if (active && info.total() > 0) {
            double unit = (double) info.total() / count;
            if (count > 1) extra.add(line("За штуку ", PriceParser.full(unit), Formatting.WHITE));
            if (usual > 0) {
                extra.add(line("Обычно ", PriceParser.full(usual) + each, Formatting.WHITE));
                int percent = (int) Math.round((1 - unit / usual) * 100);
                if (percent >= Ranking.MIN_DISCOUNT) {
                    extra.add(line("▼ ", "дешевле на " + percent + "%", Formatting.GREEN));
                } else if (percent <= -Ranking.MIN_DISCOUNT) {
                    extra.add(line("▲ ", "дороже на " + -percent + "%", Formatting.RED));
                } else {
                    extra.add(line("● ", "обычная цена", Formatting.YELLOW));
                }
            }
            if (info.durability() < WORN) {
                extra.add(line("Прочность ", info.durability() + "%", Formatting.RED));
            }
        } else if (usual > 0) {
            extra.add(line("На аукционе ~", PriceParser.full(usual) + each, Formatting.WHITE));
            if (count > 1) extra.add(line("Весь стак ~", PriceParser.full(usual * count), Formatting.WHITE));
        }
        if (extra.isEmpty()) return;
        lines.add(Text.literal(""));
        lines.addAll(extra);
    }

    // Подпись серая, значение яркое
    private static Text line(String label, String value, Formatting color) {
        return Text.literal(label).formatted(value.isEmpty() ? color : Formatting.GRAY)
                .append(Text.literal(value).formatted(color));
    }

    // ---------- Поиск и продажа ----------

    static ItemStack hoveredStack(Screen screen) {
        if (!(screen instanceof HandledScreen<?>)) return ItemStack.EMPTY;
        Slot slot = ((HandledScreenAccessor) screen).fthelper$getFocusedSlot();
        return slot == null ? ItemStack.EMPTY : slot.getStack();
    }

    static void search(MinecraftClient mc, ItemStack stack) {
        if (mc.player == null) return;
        String name = stack.isEmpty() ? "" : stack.getName().getString().replaceAll("§.", "")
                .replaceAll("[^\\p{L}\\p{N} -]", " ").replaceAll("\\s+", " ").strip();
        if (name.isEmpty()) {
            Toasts.show("hand", ItemStack.EMPTY, "Рука пустая", "возьми предмет", Theme.YELLOW);
            return;
        }
        mc.player.networkHandler.sendChatCommand("ah search " + name);
    }

    // Только подставляет команду в чат: отправляешь её ты сам
    static void sell(MinecraftClient mc) {
        if (mc.player == null) return;
        ItemStack stack = mc.player.getMainHandStack();
        if (stack.isEmpty()) {
            Toasts.show("hand", ItemStack.EMPTY, "Рука пустая", "возьми предмет", Theme.YELLOW);
            return;
        }
        double unit = MEMORY.sellPrice("ah|" + info(stack).key(), System.currentTimeMillis());
        if (unit <= 0) {
            Toasts.show("hand", stack, "Цену не знаю", "найди этот предмет на /ah", Theme.YELLOW);
            mc.setScreen(new ChatScreen("/ah sell "));
            return;
        }
        mc.setScreen(new ChatScreen("/ah sell " + Math.round(unit * stack.getCount())));
    }

    // ---------- Отчёт, если цены не читаются ----------

    static void copyReport() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (current == null) {
            Toasts.show("report", ItemStack.EMPTY, "Открой аукцион", "отчёт делается по нему", Theme.YELLOW);
            return;
        }
        StringBuilder out = new StringBuilder("TrepHelper, отчёт об аукционе\n");
        out.append("Окно: ").append(readable(current.getTitle().getString())).append('\n');
        out.append("Предметов: ").append(items).append(", с ценой: ").append(lots.size()).append('\n');
        int shown = 0;
        for (ItemStack stack : scanned) {
            LoreComponent lore = stack.get(DataComponentTypes.LORE);
            if (stack.isEmpty() || lore == null || lore.lines().isEmpty()) continue;
            out.append("\n[").append(itemId(stack)).append(" x").append(stack.getCount()).append("] ")
                    .append(readable(stack.getName().getString())).append('\n');
            for (Text line : lore.lines()) out.append("> ").append(readable(line.getString())).append('\n');
            if (++shown == 3) break;
        }
        mc.keyboard.setClipboard(out.toString());
        Toasts.show("report", ItemStack.EMPTY, "Скопировано", "вставь в чат с Claude", Theme.GREEN);
    }

    // Необычные символы показываем кодом, чтобы их было видно
    private static String readable(String text) {
        StringBuilder result = new StringBuilder();
        for (char c : text.toCharArray()) {
            boolean normal = c >= ' ' && c <= '~' || c >= 'А' && c <= 'я' || c == 'ё' || c == 'Ё';
            if (normal) result.append(c);
            else result.append(String.format("<%04X>", (int) c));
        }
        return result.toString();
    }

    private Auction() {}
}
