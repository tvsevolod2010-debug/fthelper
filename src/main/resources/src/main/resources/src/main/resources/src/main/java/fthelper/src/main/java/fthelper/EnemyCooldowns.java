package fthelper;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

import java.util.*;

public final class EnemyCooldowns {
    private static final Set<Item> FOOD = Set.of(
            Items.GOLDEN_APPLE, Items.ENCHANTED_GOLDEN_APPLE, Items.CHORUS_FRUIT);
    private static final int EAT_TICKS = 30;
    private static final int MIN_COOLDOWN_TICKS = 21; // короче секунды не показываем
    private static final long UNKNOWN_SHOW_MS = 15_000;
    private static final long POPS_SHOW_MS = 60_000;
    private static final int ROW_HEIGHT = 18;
    private static final String PREFIX = "cd.";

    private static final int WHITE = 0xFFFFFFFF;
    private static final int GRAY = 0xFFC4CCD6;
    private static final int RED = 0xFFFF6B6B;
    private static final int YELLOW = 0xFFFFE08A;
    private static final int ACCENT = 0xFF8FE3FF;

    // Каждая панель двигается отдельно
    private enum Panel {
        TOTEMS("totems", null, 6, 40),
        OWN("own", "Мои кулдауны", 6, 70),
        ENEMIES("enemies", "Противники", 6, 148),
        POPS("pops", "Снятые тотемы", 130, 40);

        final String id;
        final String title;
        final int defaultX;
        final int defaultY;
        int x;
        int y;
        // Где панель нарисована сейчас, w == 0 значит скрыта
        int drawX;
        int drawY;
        int w;
        int h;

        Panel(String id, String title, int defaultX, int defaultY) {
            this.id = id;
            this.title = title;
            this.defaultX = defaultX;
            this.defaultY = defaultY;
            this.x = defaultX;
            this.y = defaultY;
        }

        boolean enabled() {
            return switch (this) {
                case TOTEMS -> FtHelper.totems;
                case OWN -> FtHelper.own;
                case ENEMIES, POPS -> FtHelper.timers;
            };
        }

        boolean contains(double mouseX, double mouseY) {
            return w > 0 && mouseX >= drawX && mouseX < drawX + w
                    && mouseY >= drawY && mouseY < drawY + h;
        }
    }

    private record Key(UUID player, Item item) {}
    private record Use(String name, long time) {}
    private record Eating(Item item, int ticks) {}
    private record Pops(String name, int count, long time) {}
    private record Own(long start, long total) {}
    // progress < 0 означает строку без полоски
    private record Row(Item icon, String text, String value, int color, float progress) {}

    private static final Map<Key, Use> USES = new LinkedHashMap<>();
    private static final Map<UUID, Eating> EATING = new HashMap<>();
    private static final Map<UUID, Pops> POPS = new LinkedHashMap<>();
    private static final Map<Item, Own> OWN = new LinkedHashMap<>();
    private static final Map<Item, Long> DURATIONS = new HashMap<>();

    private static Panel dragged;
    private static double grabX;
    private static double grabY;

    // ---------- Данные ----------

    // Вызывается, когда сервер ставит кулдаун тебе
    public static void learn(Identifier group, int ticks) {
        MinecraftClient.getInstance().execute(() -> {
            if (!Registries.ITEM.containsId(group)) return;
            Item item = Registries.ITEM.get(group);
            OWN.remove(item);
            if (ticks < MIN_COOLDOWN_TICKS) return;

            long total = ticks * 50L;
            OWN.put(item, new Own(System.currentTimeMillis(), total));
            Long old = DURATIONS.put(item, total);
            if (old == null || old != total) FtHelper.save();
        });
    }

    // Только те, кого ты реально видишь
    private static boolean visible(PlayerEntity player) {
        MinecraftClient mc = MinecraftClient.getInstance();
        return mc.player != null && player != mc.player
                && !player.isInvisible() && mc.player.canSee(player);
    }

    public static void record(PlayerEntity player, Item item) {
        if (!visible(player)) return;
        Key key = new Key(player.getUuid(), item);
        USES.remove(key);
        USES.put(key, new Use(player.getName().getString(), System.currentTimeMillis()));
    }

    public static void totemPopped(PlayerEntity player) {
        if (!visible(player)) return;
        Pops old = POPS.remove(player.getUuid());
        POPS.put(player.getUuid(), new Pops(player.getName().getString(),
                old == null ? 1 : old.count() + 1, System.currentTimeMillis()));
    }

    public static void tick(MinecraftClient mc) {
        if (mc.world == null || mc.player == null) return;
        Set<UUID> present = new HashSet<>();

        for (PlayerEntity p : mc.world.getPlayers()) {
            if (p == mc.player) continue;
            UUID id = p.getUuid();
            present.add(id);
            if (!p.isAlive()) POPS.remove(id);

            Eating before = EATING.get(id);
            Item item = p.isUsingItem() ? p.getActiveItem().getItem() : null;
            Eating now = item != null && FOOD.contains(item)
                    ? new Eating(item, p.getItemUseTime()) : null;

            boolean stopped = before != null && (now == null
                    || now.item() != before.item() || now.ticks() < before.ticks());
            if (stopped && before.ticks() >= EAT_TICKS) record(p, before.item());

            if (now == null) EATING.remove(id);
            else EATING.put(id, now);
        }
        EATING.keySet().retainAll(present);

        long time = System.currentTimeMillis();
        USES.entrySet().removeIf(e -> time - e.getValue().time()
                > DURATIONS.getOrDefault(e.getKey().item(), UNKNOWN_SHOW_MS));
        POPS.values().removeIf(p -> time - p.time() > POPS_SHOW_MS);
        OWN.values().removeIf(o -> time - o.start() >= o.total());
    }

    // Длительности кулдаунов не трогаем, они хранятся в настройках
    public static void clear() {
        USES.clear();
        EATING.clear();
        POPS.clear();
        OWN.clear();
    }

    // ---------- Настройки ----------

    static void load(Properties p) {
        for (String name : p.stringPropertyNames()) {
            if (!name.startsWith(PREFIX)) continue;
            Identifier id = Identifier.tryParse(name.substring(PREFIX.length()));
            if (id == null || !Registries.ITEM.containsId(id)) continue;
            int ms = number(p, name, 0);
            if (ms > 0) DURATIONS.put(Registries.ITEM.get(id), (long) ms);
        }
        for (Panel panel : Panel.values()) {
            panel.x = number(p, "pos." + panel.id + ".x", panel.defaultX);
            panel.y = number(p, "pos." + panel.id + ".y", panel.defaultY);
        }
    }

    static void store(Properties p) {
        DURATIONS.forEach((item, ms) ->
                p.setProperty(PREFIX + Registries.ITEM.getId(item), String.valueOf(ms)));
        for (Panel panel : Panel.values()) {
            p.setProperty("pos." + panel.id + ".x", String.valueOf(panel.x));
            p.setProperty("pos." + panel.id + ".y", String.valueOf(panel.y));
        }
    }

    private static int number(Properties p, String name, int fallback) {
        try {
            return Integer.parseInt(p.getProperty(name, String.valueOf(fallback)));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    static void resetLayout() {
        for (Panel panel : Panel.values()) {
            panel.x = panel.defaultX;
            panel.y = panel.defaultY;
        }
    }

    // ---------- Перетаскивание в чате ----------

    static boolean grab(double mouseX, double mouseY) {
        Panel[] panels = Panel.values();
        for (int i = panels.length - 1; i >= 0; i--) { // верхняя панель первая
            if (!panels[i].contains(mouseX, mouseY)) continue;
            dragged = panels[i];
            grabX = mouseX - dragged.drawX;
            grabY = mouseY - dragged.drawY;
            return true;
        }
        return false;
    }

    static void release() {
        dragged = null;
    }

    static void drag(DrawContext ctx, int mouseX, int mouseY) {
        if (dragged != null) {
            dragged.x = clamp((int) (mouseX - grabX), ctx.getScaledWindowWidth() - dragged.w);
            dragged.y = clamp((int) (mouseY - grabY), ctx.getScaledWindowHeight() - dragged.h);
            return;
        }
        for (Panel p : Panel.values()) {
            if (p.contains(mouseX, mouseY)) outline(ctx, p.drawX - 2, p.drawY - 2, p.w + 4, p.h + 4);
        }
    }

    private static int clamp(int value, int max) {
        return Math.max(0, Math.min(value, max));
    }

    // ---------- Отрисовка ----------

    public static void render(DrawContext ctx) {
        MinecraftClient mc = MinecraftClient.getInstance();
        boolean edit = mc.currentScreen instanceof ChatScreen;
        for (Panel panel : Panel.values()) {
            panel.w = 0;
            panel.h = 0;
            if (mc.player == null || mc.options.hudHidden || !panel.enabled()) continue;
            List<Row> rows = rows(panel, mc, edit);
            if (!rows.isEmpty()) draw(ctx, mc, panel, rows);
        }
    }

    // Сначала самые свежие записи
    private static <T> List<T> newest(Collection<T> source, int limit) {
        List<T> list = new ArrayList<>(source);
        Collections.reverse(list);
        return list.size() > limit ? list.subList(0, limit) : list;
    }

    private static List<Row> rows(Panel panel, MinecraftClient mc, boolean edit) {
        List<Row> rows = new ArrayList<>();
        long time = System.currentTimeMillis();
        switch (panel) {
            case TOTEMS -> {
                int count = mc.player.getInventory().count(Items.TOTEM_OF_UNDYING);
                rows.add(new Row(Items.TOTEM_OF_UNDYING, "Тотемы", String.valueOf(count),
                        count == 0 ? RED : WHITE, -1));
            }
            case OWN -> {
                for (Map.Entry<Item, Own> e : newest(OWN.entrySet(), 3)) {
                    long total = e.getValue().total();
                    long left = Math.max(0, total - (time - e.getValue().start()));
                    rows.add(new Row(e.getKey(), new ItemStack(e.getKey()).getName().getString(),
                            seconds(left), WHITE, (float) left / total));
                }
                if (edit && rows.isEmpty()) {
                    rows.add(new Row(Items.ENDER_PEARL, "Пример", "8.4с", WHITE, 0.6f));
                }
            }
            case ENEMIES -> {
                for (Map.Entry<Key, Use> e : newest(USES.entrySet(), 4)) {
                    Item item = e.getKey().item();
                    long passed = time - e.getValue().time();
                    Long total = DURATIONS.get(item);
                    if (total != null) {
                        long left = Math.max(0, total - passed);
                        rows.add(new Row(item, e.getValue().name(), seconds(left),
                                WHITE, (float) left / total));
                    } else {
                        rows.add(new Row(item, e.getValue().name(),
                                passed / 1000 + "с назад", GRAY, -1));
                    }
                }
                if (edit && rows.isEmpty()) {
                    rows.add(new Row(Items.GOLDEN_APPLE, "Игрок", "5.2с", WHITE, 0.4f));
                }
            }
            case POPS -> {
                for (Pops p : newest(POPS.values(), 3)) {
                    rows.add(new Row(Items.TOTEM_OF_UNDYING, p.name(), "-" + p.count(), YELLOW, -1));
                }
                if (edit && rows.isEmpty()) {
                    rows.add(new Row(Items.TOTEM_OF_UNDYING, "Игрок", "-2", YELLOW, -1));
                }
            }
        }
        return rows;
    }

    private static String seconds(long ms) {
        return String.format(Locale.ROOT, "%.1fс", ms / 1000.0);
    }

    private static void draw(DrawContext ctx, MinecraftClient mc, Panel panel, List<Row> rows) {
        int titleHeight = panel.title == null ? 0 : 14;
        int w = panel.title == null ? 84 : 104;
        if (panel.title != null) w = Math.max(w, mc.textRenderer.getWidth(panel.title) + 16);
        for (Row row : rows) {
            w = Math.max(w, 27 + mc.textRenderer.getWidth(row.text()) + 10
                    + mc.textRenderer.getWidth(row.value()) + 7);
        }
        int h = 4 + titleHeight + rows.size() * ROW_HEIGHT + 2;
        int x = clamp(panel.x, ctx.getScaledWindowWidth() - w);
        int y = clamp(panel.y, ctx.getScaledWindowHeight() - h);
        panel.drawX = x;
        panel.drawY = y;
        panel.w = w;
        panel.h = h;

        glass(ctx, x, y, w, h);
        if (panel.title != null) {
            ctx.drawTextWithShadow(mc.textRenderer, panel.title, x + 8, y + 6, ACCENT);
        }

        int rowY = y + 4 + titleHeight;
        for (Row row : rows) {
            ctx.drawItem(new ItemStack(row.icon()), x + 6, rowY);
            ctx.drawTextWithShadow(mc.textRenderer, row.text(), x + 27, rowY + 4, row.color());
            ctx.drawTextWithShadow(mc.textRenderer, row.value(),
                    x + w - 7 - mc.textRenderer.getWidth(row.value()), rowY + 4, row.color());
            if (row.progress() >= 0) {
                int barWidth = w - 34;
                ctx.fill(x + 27, rowY + 14, x + 27 + barWidth, rowY + 16, 0x40FFFFFF);
                ctx.fill(x + 27, rowY + 14,
                        x + 27 + Math.round(barWidth * row.progress()), rowY + 16, ACCENT);
            }
            rowY += ROW_HEIGHT;
        }
    }

    // Матовое стекло: тень, полупрозрачное тело, блик сверху и светлая кромка
    private static void glass(DrawContext ctx, int x, int y, int w, int h) {
        rounded(ctx, x - 1, y - 1, w + 2, h + 2, 0x30000000, 0x40000000);
        rounded(ctx, x, y, w, h, 0x8C64728A, 0x9C2A3242);
        ctx.fillGradient(x + 1, y + 4, x + w - 1, y + h / 2, 0x30FFFFFF, 0x00FFFFFF);

        ctx.fill(x + 4, y, x + w - 4, y + 1, 0xA0FFFFFF);
        ctx.fill(x + 2, y + 1, x + 4, y + 2, 0x80FFFFFF);
        ctx.fill(x + w - 4, y + 1, x + w - 2, y + 2, 0x80FFFFFF);
        ctx.fill(x + 1, y + 2, x + 2, y + 4, 0x70FFFFFF);
        ctx.fill(x + w - 2, y + 2, x + w - 1, y + 4, 0x70FFFFFF);
        ctx.fillGradient(x, y + 4, x + 1, y + h - 4, 0x70FFFFFF, 0x20FFFFFF);
        ctx.fillGradient(x + w - 1, y + 4, x + w, y + h - 4, 0x70FFFFFF, 0x20FFFFFF);
        ctx.fill(x + 4, y + h - 1, x + w - 4, y + h, 0x38FFFFFF);
    }

    private static void rounded(DrawContext ctx, int x, int y, int w, int h, int top, int bottom) {
        int[] insets = {4, 2, 1, 1};
        for (int i = 0; i < insets.length; i++) {
            int inset = insets[i];
            ctx.fill(x + inset, y + i, x + w - inset, y + i + 1, top);
            ctx.fill(x + inset, y + h - i - 1, x + w - inset, y + h - i, bottom);
        }
        ctx.fillGradient(x, y + 4, x + w, y + h - 4, top, bottom);
    }

    private static void outline(DrawContext ctx, int x, int y, int w, int h) {
        ctx.fill(x, y, x + w, y + 1, ACCENT);
        ctx.fill(x, y + h - 1, x + w, y + h, ACCENT);
        ctx.fill(x, y + 1, x + 1, y + h - 1, ACCENT);
        ctx.fill(x + w - 1, y + 1, x + w, y + h - 1, ACCENT);
    }

    private EnemyCooldowns() {}
}
