package fthelper;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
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
    private static final int MAX_OWN = 3;
    private static final int MAX_USES = 4;
    private static final int MAX_POPS = 3;
    private static final int ROW_HEIGHT = 18;
    private static final String PREFIX = "cd.";

    private record Key(UUID player, Item item) {}
    private record Use(String name, long time) {}
    private record Eating(Item item, int ticks) {}
    private record Pops(String name, int count, long time) {}
    private record Own(long start, long total) {}
    // progress < 0 означает строку без полоски
    private record Row(Item icon, String text, int color, float progress) {}

    private static final Map<Key, Use> USES = new LinkedHashMap<>();
    private static final Map<UUID, Eating> EATING = new HashMap<>();
    private static final Map<UUID, Pops> POPS = new LinkedHashMap<>();
    private static final Map<Item, Own> OWN = new LinkedHashMap<>();
    private static final Map<Item, Long> DURATIONS = new HashMap<>();

    private static int panelWidth;
    private static int panelHeight;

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

    static void loadDurations(Properties p) {
        for (String name : p.stringPropertyNames()) {
            if (!name.startsWith(PREFIX)) continue;
            Identifier id = Identifier.tryParse(name.substring(PREFIX.length()));
            if (id == null || !Registries.ITEM.containsId(id)) continue;
            try {
                long ms = Long.parseLong(p.getProperty(name));
                if (ms > 0) DURATIONS.put(Registries.ITEM.get(id), ms);
            } catch (NumberFormatException ignored) {
            }
        }
    }

    static void saveDurations(Properties p) {
        DURATIONS.forEach((item, ms) ->
                p.setProperty(PREFIX + Registries.ITEM.getId(item), String.valueOf(ms)));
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

    // Сначала самые свежие записи
    private static <T> List<T> newest(Collection<T> source, int limit) {
        List<T> list = new ArrayList<>(source);
        Collections.reverse(list);
        return list.size() > limit ? list.subList(0, limit) : list;
    }

    private static List<Row> rows(MinecraftClient mc, boolean preview) {
        List<Row> rows = new ArrayList<>();
        long time = System.currentTimeMillis();

        if (FtHelper.totems) {
            int count = mc.player.getInventory().count(Items.TOTEM_OF_UNDYING);
            rows.add(new Row(Items.TOTEM_OF_UNDYING, "Мои тотемы: " + count,
                    count == 0 ? 0xFFFF5555 : 0xFFFFFFFF, -1));
        }
        if (FtHelper.own) {
            for (Map.Entry<Item, Own> e : newest(OWN.entrySet(), MAX_OWN)) {
                long total = e.getValue().total();
                long left = Math.max(0, total - (time - e.getValue().start()));
                rows.add(new Row(e.getKey(), String.format("Мой КД  %.1fс", left / 1000.0),
                        0xFF55FFAA, (float) left / total));
            }
        }
        if (FtHelper.timers) {
            for (Map.Entry<Key, Use> e : newest(USES.entrySet(), MAX_USES)) {
                Item item = e.getKey().item();
                long passed = time - e.getValue().time();
                Long total = DURATIONS.get(item);
                if (total != null) {
                    long left = Math.max(0, total - passed);
                    rows.add(new Row(item,
                            String.format("%s  %.1fс", e.getValue().name(), left / 1000.0),
                            0xFFFFFFFF, (float) left / total));
                } else {
                    rows.add(new Row(item,
                            String.format("%s  %dс назад", e.getValue().name(), passed / 1000),
                            0xFFAAAAAA, -1));
                }
            }
            for (Pops p : newest(POPS.values(), MAX_POPS)) {
                rows.add(new Row(Items.TOTEM_OF_UNDYING, p.name() + "  снято: " + p.count(),
                        0xFFFFDD55, -1));
            }
        }
        if (preview && USES.isEmpty() && POPS.isEmpty()) {
            rows.add(new Row(Items.ENDER_PEARL, "Пример  8.4с", 0xFFFFFFFF, 0.6f));
            rows.add(new Row(Items.TOTEM_OF_UNDYING, "Пример  снято: 2", 0xFFFFDD55, -1));
        }
        return rows;
    }

    public static void render(DrawContext ctx, boolean preview) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || (mc.options.hudHidden && !preview)) return;

        List<Row> rows = rows(mc, preview);
        if (rows.isEmpty()) {
            panelWidth = 0;
            panelHeight = 0;
            return;
        }

        int w = 110;
        for (Row row : rows) w = Math.max(w, mc.textRenderer.getWidth(row.text()) + 34);
        int h = 19 + rows.size() * ROW_HEIGHT;
        int x = Math.max(0, Math.min(FtHelper.hudX, ctx.getScaledWindowWidth() - w));
        int y = Math.max(0, Math.min(FtHelper.hudY, ctx.getScaledWindowHeight() - h));
        if (preview) {
            FtHelper.hudX = x;
            FtHelper.hudY = y;
        }
        panelWidth = w;
        panelHeight = h;

        ctx.fill(x, y, x + w, y + h, 0xB0101018);
        ctx.fill(x, y, x + w, y + 2, 0xFF55FFAA);
        ctx.drawTextWithShadow(mc.textRenderer, "FT Helper", x + 6, y + 6, 0xFF55FFAA);

        int rowY = y + 17;
        for (Row row : rows) {
            ctx.drawItem(new ItemStack(row.icon()), x + 5, rowY);
            ctx.drawTextWithShadow(mc.textRenderer, row.text(), x + 26, rowY + 4, row.color());
            if (row.progress() >= 0) {
                int barWidth = w - 32;
                ctx.fill(x + 26, rowY + 14, x + 26 + barWidth, rowY + 16, 0xFF333340);
                ctx.fill(x + 26, rowY + 14,
                        x + 26 + Math.round(barWidth * row.progress()), rowY + 16, 0xFFFFAA00);
            }
            rowY += ROW_HEIGHT;
        }
    }

    public static boolean isInside(double mouseX, double mouseY) {
        return mouseX >= FtHelper.hudX && mouseX < FtHelper.hudX + panelWidth
                && mouseY >= FtHelper.hudY && mouseY < FtHelper.hudY + panelHeight;
    }

    // Длительности кулдаунов не трогаем, они хранятся в настройках
    public static void clear() {
        USES.clear();
        EATING.clear();
        POPS.clear();
        OWN.clear();
    }

    private EnemyCooldowns() {}
}
