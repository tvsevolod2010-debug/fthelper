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
    private static final long UNKNOWN_SHOW_MS = 15_000;
    private static final long POPS_SHOW_MS = 60_000;
    private static final int MAX_ROWS = 10;
    private static final int ROW_HEIGHT = 20;

    private record Key(UUID player, Item item) {}
    private record Use(String name, long time) {}
    private record Eating(Item item, int ticks) {}
    private record Pops(String name, int count, long time) {}
    // progress < 0 означает строку без полоски
    private record Row(Item icon, String text, int color, float progress) {}

    private static final Map<Key, Use> USES = new LinkedHashMap<>();
    private static final Map<UUID, Eating> EATING = new HashMap<>();
    private static final Map<UUID, Pops> POPS = new LinkedHashMap<>();
    private static final Map<Item, Long> DURATIONS = new HashMap<>();

    private static int panelWidth;
    private static int panelHeight;

    public static void learn(Identifier group, int ticks) {
        if (ticks > 0 && Registries.ITEM.containsId(group)) {
            DURATIONS.put(Registries.ITEM.get(group), ticks * 50L);
        }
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
    }

    private static List<Row> rows(MinecraftClient mc, boolean preview) {
        List<Row> rows = new ArrayList<>();
        if (FtHelper.totems) {
            int count = mc.player.getInventory().count(Items.TOTEM_OF_UNDYING);
            rows.add(new Row(Items.TOTEM_OF_UNDYING, "Мои тотемы: " + count,
                    count == 0 ? 0xFFFF5555 : 0xFFFFFFFF, -1));
        }
        if (!FtHelper.timers) return rows;

        long time = System.currentTimeMillis();
        for (Map.Entry<Key, Use> e : USES.entrySet()) {
            Item item = e.getKey().item();
            long passed = time - e.getValue().time();
            Long total = DURATIONS.get(item);
            if (total != null) {
                long left = Math.max(0, total - passed);
                rows.add(new Row(item, String.format("%s  %.1fс", e.getValue().name(), left / 1000.0),
                        0xFFFFFFFF, (float) left / total));
            } else {
                rows.add(new Row(item, String.format("%s  %dс назад", e.getValue().name(), passed / 1000),
                        0xFFAAAAAA, -1));
            }
        }
        for (Pops p : POPS.values()) {
            rows.add(new Row(Items.TOTEM_OF_UNDYING, p.name() + "  снято: " + p.count(),
                    0xFFFFDD55, -1));
        }
        if (preview && USES.isEmpty() && POPS.isEmpty()) {
            rows.add(new Row(Items.ENDER_PEARL, "Пример  8.4с", 0xFFFFFFFF, 0.6f));
            rows.add(new Row(Items.TOTEM_OF_UNDYING, "Пример  снято: 2", 0xFFFFDD55, -1));
        }
        return rows.size() > MAX_ROWS ? rows.subList(0, MAX_ROWS) : rows;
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
        int h = 18 + rows.size() * ROW_HEIGHT;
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
                ctx.fill(x + 26, rowY + 15, x + 26 + barWidth, rowY + 17, 0xFF333340);
                ctx.fill(x + 26, rowY + 15,
                        x + 26 + Math.round(barWidth * row.progress()), rowY + 17, 0xFFFFAA00);
            }
            rowY += ROW_HEIGHT;
        }
    }

    public static boolean isInside(double mouseX, double mouseY) {
        return mouseX >= FtHelper.hudX && mouseX < FtHelper.hudX + panelWidth
                && mouseY >= FtHelper.hudY && mouseY < FtHelper.hudY + panelHeight;
    }

    public static void clear() {
        USES.clear();
        EATING.clear();
        POPS.clear();
        DURATIONS.clear();
    }

    private EnemyCooldowns() {}
}
