package fthelper;

import fthelper.FtHelper.Theme;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

import java.lang.reflect.Method;
import java.util.*;

public final class EnemyCooldowns {
    private static final Set<Item> FOOD = Set.of(
            Items.GOLDEN_APPLE, Items.ENCHANTED_GOLDEN_APPLE, Items.CHORUS_FRUIT);
    private static final int EAT_TICKS = 30;
    private static final int MIN_COOLDOWN_TICKS = 21; // короче секунды не показываем
    private static final long UNKNOWN_SHOW_MS = 15_000;
    private static final long POPS_SHOW_MS = 60_000;
    private static final long HIT_LOCK_MS = 15_000;    // после удара прицел цель не меняет
    private static final long TARGET_LOST_MS = 30_000; // забываем цель, если её не видно
    private static final int MAX_ROWS = 5;
    private static final int ROW_HEIGHT = 18;
    private static final String PREFIX = "cd.";
    private static final int RED = 0xFFFF6B6B;

    private enum Panel {
        TOTEMS("totems", 6, 40),
        ENEMIES("enemies", 6, 70),
        POPS("pops", 130, 40);

        final String id;
        final int defaultX;
        final int defaultY;
        int x;
        int y;
        int scale = 100; // проценты
        // Где панель нарисована сейчас, w == 0 значит скрыта
        int drawX;
        int drawY;
        int w;
        int h;

        Panel(String id, int defaultX, int defaultY) {
            this.id = id;
            this.defaultX = defaultX;
            this.defaultY = defaultY;
            this.x = defaultX;
            this.y = defaultY;
        }

        boolean enabled() {
            return switch (this) {
                case TOTEMS -> FtHelper.totems;
                case ENEMIES -> FtHelper.timers;
                case POPS -> FtHelper.pops;
            };
        }

        boolean contains(double mouseX, double mouseY) {
            return w > 0 && mouseX >= drawX && mouseX < drawX + w
                    && mouseY >= drawY && mouseY < drawY + h;
        }
    }

    private record Key(UUID player, Item item) {}
    private record Eating(Item item, int ticks) {}
    private record Pops(int count, long time) {}
    // progress < 0 означает строку без полоски
    private record Row(Item icon, String text, String value, int color, float progress) {}

    private static final Map<Key, Long> USES = new LinkedHashMap<>();
    private static final Map<UUID, Eating> EATING = new HashMap<>();
    private static final Map<UUID, Pops> POPS = new HashMap<>();
    private static final Map<Item, Long> DURATIONS = new HashMap<>();

    private static UUID target;
    private static String targetName = "";
    private static long targetSeen;
    private static long lastHit;

    private static Panel dragged;
    private static double grabX;
    private static double grabY;

    // ---------- Данные ----------

    // Сервер поставил кулдаун тебе: запоминаем, сколько он длится у этого предмета
    public static void learn(Identifier group, int ticks) {
        if (ticks < MIN_COOLDOWN_TICKS) return;
        MinecraftClient.getInstance().execute(() -> {
            if (!Registries.ITEM.containsId(group)) return;
            long total = ticks * 50L;
            Long old = DURATIONS.put(Registries.ITEM.get(group), total);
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
        USES.put(key, System.currentTimeMillis());
    }

    public static void totemPopped(PlayerEntity player) {
        if (!visible(player)) return;
        Pops old = POPS.get(player.getUuid());
        POPS.put(player.getUuid(),
                new Pops(old == null ? 1 : old.count() + 1, System.currentTimeMillis()));
    }

    static void hit(PlayerEntity player) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (player == mc.player) return;
        lastHit = System.currentTimeMillis();
        setTarget(player);
    }

    private static void setTarget(PlayerEntity player) {
        target = player.getUuid();
        targetName = player.getName().getString();
        targetSeen = System.currentTimeMillis();
    }

    public static void tick(MinecraftClient mc) {
        if (mc.world == null || mc.player == null) return;
        long time = System.currentTimeMillis();

        if (mc.targetedEntity instanceof PlayerEntity aimed && visible(aimed)
                && (target == null || time - lastHit > HIT_LOCK_MS)) {
            setTarget(aimed);
        }

        Set<UUID> present = new HashSet<>();
        for (PlayerEntity p : mc.world.getPlayers()) {
            if (p == mc.player) continue;
            UUID id = p.getUuid();
            present.add(id);
            if (!p.isAlive()) {
                POPS.remove(id);
                if (id.equals(target)) target = null;
            }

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

        if (target != null) {
            if (present.contains(target)) targetSeen = time;
            else if (time - targetSeen > TARGET_LOST_MS) target = null;
        }
        USES.entrySet().removeIf(e -> time - e.getValue()
                > DURATIONS.getOrDefault(e.getKey().item(), UNKNOWN_SHOW_MS));
        POPS.values().removeIf(p -> time - p.time() > POPS_SHOW_MS);
    }

    // Длительности кулдаунов не трогаем, они хранятся в настройках
    public static void clear() {
        USES.clear();
        EATING.clear();
        POPS.clear();
        target = null;
        lastHit = 0;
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
            panel.scale = limitScale(number(p, "scale." + panel.id, 100));
        }
    }

    static void store(Properties p) {
        DURATIONS.forEach((item, ms) ->
                p.setProperty(PREFIX + Registries.ITEM.getId(item), String.valueOf(ms)));
        for (Panel panel : Panel.values()) {
            p.setProperty("pos." + panel.id + ".x", String.valueOf(panel.x));
            p.setProperty("pos." + panel.id + ".y", String.valueOf(panel.y));
            p.setProperty("scale." + panel.id, String.valueOf(panel.scale));
        }
    }

    static int number(Properties p, String name, int fallback) {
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
            panel.scale = 100;
        }
    }

    static int getScale() {
        return Panel.ENEMIES.scale;
    }

    static void setScale(int percent) {
        for (Panel panel : Panel.values()) panel.scale = limitScale(percent);
    }

    private static int limitScale(int percent) {
        return Math.max(50, Math.min(200, percent));
    }

    // ---------- Перетаскивание и размер в чате ----------

    private static Panel at(double mouseX, double mouseY) {
        Panel[] panels = Panel.values();
        for (int i = panels.length - 1; i >= 0; i--) { // верхняя панель первая
            if (panels[i].contains(mouseX, mouseY)) return panels[i];
        }
        return null;
    }

    static boolean grab(double mouseX, double mouseY) {
        dragged = at(mouseX, mouseY);
        if (dragged == null) return false;
        grabX = mouseX - dragged.drawX;
        grabY = mouseY - dragged.drawY;
        return true;
    }

    static void release() {
        dragged = null;
    }

    static boolean resize(double mouseX, double mouseY, double amount) {
        Panel panel = at(mouseX, mouseY);
        if (panel == null) return false;
        panel.scale = limitScale(panel.scale + (amount > 0 ? 5 : -5));
        return true;
    }

    static void drag(DrawContext ctx, int mouseX, int mouseY) {
        if (dragged != null) {
            dragged.x = clamp((int) (mouseX - grabX), ctx.getScaledWindowWidth() - dragged.w);
            dragged.y = clamp((int) (mouseY - grabY), ctx.getScaledWindowHeight() - dragged.h);
            return;
        }
        Panel p = at(mouseX, mouseY);
        if (p != null) outline(ctx, p.drawX - 2, p.drawY - 2, p.w + 4, p.h + 4);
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
            boolean showTarget = panel == Panel.ENEMIES && target != null;
            if (!rows.isEmpty() || showTarget) draw(ctx, mc, panel, rows);
        }
    }

    private static List<Row> rows(Panel panel, MinecraftClient mc, boolean edit) {
        List<Row> rows = new ArrayList<>();
        switch (panel) {
            case TOTEMS -> {
                int count = mc.player.getInventory().count(Items.TOTEM_OF_UNDYING);
                rows.add(new Row(Items.TOTEM_OF_UNDYING, "Тотемы", String.valueOf(count),
                        count == 0 ? RED : Theme.main(), -1));
            }
            case ENEMIES -> {
                long time = System.currentTimeMillis();
                for (Map.Entry<Key, Long> e : USES.entrySet()) {
                    if (!e.getKey().player().equals(target)) continue;
                    Item item = e.getKey().item();
                    String name = new ItemStack(item).getName().getString();
                    long passed = time - e.getValue();
                    Long total = DURATIONS.get(item);
                    if (total != null) {
                        long left = Math.max(0, total - passed);
                        rows.add(new Row(item, name,
                                String.format(Locale.ROOT, "%.1fс", left / 1000.0),
                                Theme.main(), (float) left / total));
                    } else {
                        rows.add(new Row(item, name, passed / 1000 + "с назад",
                                Theme.muted(), -1));
                    }
                }
                Collections.reverse(rows); // свежие сверху
                if (rows.size() > MAX_ROWS) rows = rows.subList(0, MAX_ROWS);
                if (edit && rows.isEmpty()) {
                    rows.add(new Row(Items.ENDER_PEARL, "Пример", "8.4с", Theme.main(), 0.6f));
                    rows.add(new Row(Items.GOLDEN_APPLE, "Пример", "3с назад", Theme.muted(), -1));
                }
            }
            case POPS -> {
                Pops pops = target == null ? null : POPS.get(target);
                if (pops != null || edit) {
                    rows.add(new Row(Items.TOTEM_OF_UNDYING, "Снято у цели",
                            String.valueOf(pops == null ? 2 : pops.count()),
                            Theme.main(), -1));
                }
            }
        }
        return rows;
    }

    private static void draw(DrawContext ctx, MinecraftClient mc, Panel panel, List<Row> rows) {
        String title = panel != Panel.ENEMIES ? null : target == null ? "Цель" : targetName;
        int titleHeight = title == null ? 0 : 14;
        int w = title == null ? 84 : Math.max(110, mc.textRenderer.getWidth(title) + 16);
        for (Row row : rows) {
            w = Math.max(w, 27 + mc.textRenderer.getWidth(row.text()) + 10
                    + mc.textRenderer.getWidth(row.value()) + 7);
        }
        int h = 4 + titleHeight + rows.size() * ROW_HEIGHT + 2;

        float scale = Scaler.failed ? 1 : panel.scale / 100f;
        panel.w = Math.round(w * scale);
        panel.h = Math.round(h * scale);
        panel.drawX = clamp(panel.x, ctx.getScaledWindowWidth() - panel.w);
        panel.drawY = clamp(panel.y, ctx.getScaledWindowHeight() - panel.h);

        boolean scaled = Scaler.begin(ctx, panel.drawX, panel.drawY, scale);
        int x = scaled ? 0 : panel.drawX;
        int y = scaled ? 0 : panel.drawY;

        Theme.glass(ctx, x, y, w, h);
        if (title != null) {
            Theme.text(ctx, mc.textRenderer, title, x + 8, y + 6, Theme.accentText());
        }
        int rowY = y + 4 + titleHeight;
        for (Row row : rows) {
            ctx.drawItem(new ItemStack(row.icon()), x + 6, rowY);
            Theme.text(ctx, mc.textRenderer, row.text(), x + 27, rowY + 4, row.color());
            Theme.text(ctx, mc.textRenderer, row.value(),
                    x + w - 7 - mc.textRenderer.getWidth(row.value()), rowY + 4, row.color());
            if (row.progress() >= 0) {
                int barWidth = w - 34;
                ctx.fill(x + 27, rowY + 14, x + 27 + barWidth, rowY + 16, Theme.track());
                ctx.fill(x + 27, rowY + 14,
                        x + 27 + Math.round(barWidth * row.progress()), rowY + 16, Theme.accent());
            }
            rowY += ROW_HEIGHT;
        }
        if (scaled) Scaler.end(ctx);
    }

    private static void outline(DrawContext ctx, int x, int y, int w, int h) {
        int color = Theme.accent();
        ctx.fill(x, y, x + w, y + 1, color);
        ctx.fill(x, y + h - 1, x + w, y + h, color);
        ctx.fill(x, y + 1, x + 1, y + h - 1, color);
        ctx.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
    }

    // Масштаб работает по-разному до 1.21.6 и после, поэтому методы ищем при запуске
    private static final class Scaler {
        static boolean failed;
        private static boolean flat; // true для новых версий с двумерной матрицей
        private static Method push;
        private static Method pop;
        private static Method translate;
        private static Method scale;

        static boolean begin(DrawContext ctx, float x, float y, float factor) {
            if (failed || factor == 1) return false;
            Object matrices = ctx.getMatrices();
            try {
                if (push == null) find(matrices.getClass());
                push.invoke(matrices);
                if (flat) {
                    translate.invoke(matrices, x, y);
                    scale.invoke(matrices, factor, factor);
                } else {
                    translate.invoke(matrices, x, y, 0f);
                    scale.invoke(matrices, factor, factor, 1f);
                }
                return true;
            } catch (ReflectiveOperationException e) {
                failed = true;
                System.err.println("[FT Helper] Размер панелей недоступен: " + e);
                return false;
            }
        }

        static void end(DrawContext ctx) {
            try {
                pop.invoke(ctx.getMatrices());
            } catch (ReflectiveOperationException e) {
                failed = true;
            }
        }

        private static void find(Class<?> type) throws NoSuchMethodException {
            Class<?> f = float.class;
            Method start;
            try {
                start = type.getMethod("pushMatrix");
                flat = true;
            } catch (NoSuchMethodException e) {
                start = type.getMethod(mapped("method_22903", "()V"));
                flat = false;
            }
            if (flat) {
                pop = type.getMethod("popMatrix");
                translate = type.getMethod("translate", f, f);
                scale = type.getMethod("scale", f, f);
            } else {
                pop = type.getMethod(mapped("method_22909", "()V"));
                translate = type.getMethod(mapped("method_46416", "(FFF)V"), f, f, f);
                scale = type.getMethod(mapped("method_22905", "(FFF)V"), f, f, f);
            }
            push = start;
        }

        private static String mapped(String name, String descriptor) {
            return FabricLoader.getInstance().getMappingResolver().mapMethodName(
                    "intermediary", "net.minecraft.class_4587", name, descriptor);
        }
    }

    private EnemyCooldowns() {}
}
