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
    private static final int EAT_TICKS = 30;          // полная еда = 32 тика, запас на лаг
    private static final long UNKNOWN_SHOW_MS = 15_000;
    private static final int MAX_LINES = 10;

    private record Key(UUID player, Item item) {}
    private record Use(String name, long time) {}
    private record Eating(Item item, int ticks) {}

    private static final Map<Key, Use> USES = new LinkedHashMap<>();
    private static final Map<UUID, Eating> EATING = new HashMap<>();
    // Длительности, увиденные на собственных предметах
    private static final Map<Item, Long> DURATIONS = new HashMap<>();

    public static void learn(Identifier group, int ticks) {
        if (ticks > 0 && Registries.ITEM.containsId(group)) {
            DURATIONS.put(Registries.ITEM.get(group), ticks * 50L);
        }
    }

    public static void record(PlayerEntity player, Item item) {
        MinecraftClient mc = MinecraftClient.getInstance();
        // Только те, кого ты реально видишь
        if (mc.player == null || player == mc.player
                || player.isInvisible() || !mc.player.canSee(player)) return;
        Key key = new Key(player.getUuid(), item);
        USES.remove(key);
        USES.put(key, new Use(player.getName().getString(), System.currentTimeMillis()));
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
    }

    public static void render(DrawContext ctx) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.options.hudHidden) return;

        int totems = mc.player.getInventory().count(Items.TOTEM_OF_UNDYING);
        int x = 6, y = 40;
        ctx.drawItem(new ItemStack(Items.TOTEM_OF_UNDYING), x, y);
        ctx.drawTextWithShadow(mc.textRenderer, "x" + totems, x + 20, y + 4,
                totems == 0 ? 0xFFFF5555 : 0xFFFFFFFF);
        y += 20;

        long time = System.currentTimeMillis();
        int lines = 0;
        for (var e : USES.entrySet()) {
            if (lines++ >= MAX_LINES) break;
            Item item = e.getKey().item();
            long passed = time - e.getValue().time();
            Long total = DURATIONS.get(item);
            String text = total != null
                    ? String.format("%s: %.1fс", e.getValue().name(),
                            Math.max(0, total - passed) / 1000.0)
                    : String.format("%s: %dс назад", e.getValue().name(), passed / 1000);
            ctx.drawItem(new ItemStack(item), x, y);
            ctx.drawTextWithShadow(mc.textRenderer, text, x + 20, y + 4,
                    total != null ? 0xFFFFAA00 : 0xFFAAAAAA);
            y += 18;
        }
    }

    public static void clear() {
        USES.clear();
        EATING.clear();
        DURATIONS.clear();
    }

    private EnemyCooldowns() {}
}
