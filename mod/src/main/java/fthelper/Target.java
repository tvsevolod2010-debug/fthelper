package fthelper;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

/** Кого ты бьёшь: его кулдауны и снятые тотемы. */
public final class Target {
    private static final Set<Item> FOOD = Set.of(
            Items.GOLDEN_APPLE, Items.ENCHANTED_GOLDEN_APPLE, Items.CHORUS_FRUIT);
    private static final int EAT_TICKS = 30;
    private static final int MIN_COOLDOWN_TICKS = 21; // короче секунды не показываем
    private static final long UNKNOWN_SHOW_MS = 15_000;
    private static final long READY_SHOW_MS = 2_000;   // сколько горит "готов!"
    private static final long POPS_SHOW_MS = 60_000;
    private static final long HIT_LOCK_MS = 15_000;    // после удара прицел цель не меняет
    private static final long LOST_MS = 30_000;        // забываем цель, если её не видно
    private static final String PREFIX = "cd.";

    private record Key(UUID player, Item item) {}
    private record Eating(Item item, int ticks) {}
    private record Pops(int count, long time) {}

    /** left < 0: длительность неизвестна, тогда passed показывает, сколько прошло. */
    record Cooldown(Item item, long passed, long left, long total) {}

    private static final Map<Key, Long> USES = new LinkedHashMap<>();
    private static final Map<UUID, Eating> EATING = new HashMap<>();
    private static final Map<UUID, Pops> POPS = new HashMap<>();
    private static final Map<Item, Long> DURATIONS = new HashMap<>();

    static UUID id;
    static String name = "";
    private static long seen;
    private static long lastHit;

    // Сервер поставил кулдаун тебе: запоминаем, сколько он длится у этого предмета
    public static void learn(Identifier group, int ticks) {
        if (ticks < MIN_COOLDOWN_TICKS) return;
        MinecraftClient.getInstance().execute(() -> {
            if (!Registries.ITEM.containsId(group)) return;
            long total = ticks * 50L;
            Long old = DURATIONS.put(Registries.ITEM.get(group), total);
            if (old == null || old != total) Config.save();
        });
    }

    // Только те, кого ты реально видишь
    private static boolean visible(PlayerEntity player) {
        MinecraftClient mc = MinecraftClient.getInstance();
        return mc.player != null && player != mc.player
                && !player.isInvisible() && mc.player.canSee(player);
    }

    static void used(PlayerEntity player, Item item) {
        if (!visible(player)) return;
        Key key = new Key(player.getUuid(), item);
        USES.remove(key);
        USES.put(key, System.currentTimeMillis());
    }

    public static void totemPopped(PlayerEntity player) {
        if (player == MinecraftClient.getInstance().player) {
            Hud.ownTotemPopped();
            return;
        }
        if (!visible(player)) return;
        Pops old = POPS.get(player.getUuid());
        POPS.put(player.getUuid(),
                new Pops(old == null ? 1 : old.count() + 1, System.currentTimeMillis()));
    }

    static void hit(PlayerEntity player) {
        if (player == MinecraftClient.getInstance().player) return;
        lastHit = System.currentTimeMillis();
        set(player);
    }

    private static void set(PlayerEntity player) {
        id = player.getUuid();
        name = player.getName().getString();
        seen = System.currentTimeMillis();
    }

    /** Цель ушла далеко, и её кулдауны могли поменяться без нас. */
    static boolean lost() {
        return id != null && System.currentTimeMillis() - seen > 1_500;
    }

    static int pops() {
        Pops pops = id == null ? null : POPS.get(id);
        return pops == null ? 0 : pops.count();
    }

    static List<Cooldown> cooldowns() {
        List<Cooldown> list = new ArrayList<>();
        long now = System.currentTimeMillis();
        USES.forEach((key, start) -> {
            if (!key.player().equals(id)) return;
            long passed = now - start;
            Long total = DURATIONS.get(key.item());
            list.add(total == null ? new Cooldown(key.item(), passed, -1, -1)
                    : new Cooldown(key.item(), passed, Math.max(0, total - passed), total));
        });
        Collections.reverse(list); // свежие сверху
        return list;
    }

    static void tick(MinecraftClient mc) {
        if (mc.world == null || mc.player == null) return;
        long now = System.currentTimeMillis();

        if (mc.targetedEntity instanceof PlayerEntity aimed && visible(aimed)
                && (id == null || now - lastHit > HIT_LOCK_MS)) {
            set(aimed);
        }

        Set<UUID> present = new HashSet<>();
        for (PlayerEntity p : mc.world.getPlayers()) {
            if (p == mc.player) continue;
            UUID player = p.getUuid();
            present.add(player);
            if (!p.isAlive()) {
                POPS.remove(player);
                if (player.equals(id)) id = null;
            }

            Eating before = EATING.get(player);
            Item item = p.isUsingItem() ? p.getActiveItem().getItem() : null;
            Eating eating = item != null && FOOD.contains(item)
                    ? new Eating(item, p.getItemUseTime()) : null;
            boolean stopped = before != null && (eating == null
                    || eating.item() != before.item() || eating.ticks() < before.ticks());
            if (stopped && before.ticks() >= EAT_TICKS) used(p, before.item());

            if (eating == null) EATING.remove(player);
            else EATING.put(player, eating);
        }
        EATING.keySet().retainAll(present);

        if (id != null) {
            if (present.contains(id)) seen = now;
            else if (now - seen > LOST_MS) id = null;
        }
        USES.entrySet().removeIf(e -> {
            Long total = DURATIONS.get(e.getKey().item());
            return now - e.getValue() > (total == null ? UNKNOWN_SHOW_MS : total + READY_SHOW_MS);
        });
        POPS.values().removeIf(p -> now - p.time() > POPS_SHOW_MS);
    }

    // Длительности кулдаунов не трогаем, они хранятся в настройках
    static void clear() {
        USES.clear();
        EATING.clear();
        POPS.clear();
        id = null;
        lastHit = 0;
    }

    static int learned() {
        return DURATIONS.size();
    }

    static void forget() {
        DURATIONS.clear();
    }

    static void load(Properties p) {
        for (String key : p.stringPropertyNames()) {
            if (!key.startsWith(PREFIX)) continue;
            Identifier item = Identifier.tryParse(key.substring(PREFIX.length()));
            if (item == null || !Registries.ITEM.containsId(item)) continue;
            int ms = Config.number(p, key, 0);
            if (ms > 0) DURATIONS.put(Registries.ITEM.get(item), (long) ms);
        }
    }

    static void store(Properties p) {
        DURATIONS.forEach((item, ms) ->
                p.setProperty(PREFIX + Registries.ITEM.getId(item), String.valueOf(ms)));
    }

    private Target() {}
}
