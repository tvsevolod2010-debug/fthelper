package fthelper;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.PlayerSkinDrawer;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/** Панели на экране. В чате их можно двигать мышкой и менять размер колёсиком. */
public final class Hud {
    private static final int SNAP = 4;
    private static final int GAP = 6;
    private static final int MAX_ROWS = 5;
    private static final int LOW_ARMOR = 10;          // проценты
    private static final int EFFECT_WARNING = 200;    // за 10 секунд до конца
    private static final int LONG_EFFECT = 600;       // короткие эффекты не напоминаем
    private static final String[] LEVELS = {"", " II", " III", " IV", " V", " VI", " VII", " VIII", " IX", " X"};
    private static final EquipmentSlot[] ARMOR = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    private static final Item[] SUPPLIES = {
            Items.ENCHANTED_GOLDEN_APPLE, Items.GOLDEN_APPLE, Items.ENDER_PEARL,
            Items.CHORUS_FRUIT, Items.EXPERIENCE_BOTTLE};

    private enum Panel {
        INFO("info", 6, 6, false, false),
        TOTEMS("totems", 6, 30, false, false),
        TARGET("enemies", 6, 58, false, false),
        EFFECTS("effects", 6, 6, true, false),
        ARMOR("armor", 6, 6, true, true);

        final String id;
        final int startX;
        final int startY;
        final boolean startRight;
        final boolean startBottom;
        // Отступ от своего края, поэтому панель не уезжает при смене размера окна
        int x;
        int y;
        boolean right;
        boolean bottom;
        int scale; // проценты
        // Где панель нарисована сейчас, w == 0 значит скрыта
        int drawX;
        int drawY;
        int w;
        int h;

        Panel(String id, int x, int y, boolean right, boolean bottom) {
            this.id = id;
            this.startX = x;
            this.startY = y;
            this.startRight = right;
            this.startBottom = bottom;
            reset();
        }

        void reset() {
            x = startX;
            y = startY;
            right = startRight;
            bottom = startBottom;
            scale = 100;
        }

        boolean contains(double mouseX, double mouseY) {
            return w > 0 && mouseX >= drawX && mouseX < drawX + w
                    && mouseY >= drawY && mouseY < drawY + h;
        }
    }

    private interface Painter {
        void paint(DrawContext ctx);
    }

    private record View(int w, int h, Painter painter) {}

    private static Panel dragged;
    private static double grabX;
    private static double grabY;

    private static int popDelay;
    private static final Map<EquipmentSlot, Integer> ARMOR_LEFT = new EnumMap<>(EquipmentSlot.class);
    private static final Map<Object, int[]> EFFECT_TIME = new HashMap<>(); // последнее и самое большое время

    // ---------- Напоминания ----------

    static void ownTotemPopped() {
        popDelay = 3; // инвентарь обновляется чуть позже
    }

    static void tick(MinecraftClient mc) {
        if (mc.player == null) return;
        if (popDelay > 0 && --popDelay == 0) {
            int left = mc.player.getInventory().count(Items.TOTEM_OF_UNDYING);
            Toasts.show(new ItemStack(Items.TOTEM_OF_UNDYING),
                    left == 0 ? "Тотемов больше нет!" : "Тотем сработал, осталось: " + left,
                    left == 0 ? Theme.RED : left == 1 ? Theme.YELLOW : Theme.GREEN);
        }
        for (EquipmentSlot slot : ARMOR) {
            ItemStack stack = mc.player.getEquippedStack(slot);
            int left = percent(stack);
            Integer before = ARMOR_LEFT.put(slot, left);
            if (left <= LOW_ARMOR && (before == null || before > LOW_ARMOR)) {
                Toasts.show(stack, "Броня ломается: " + left + "%", Theme.RED);
            }
        }
        Map<Object, int[]> now = new HashMap<>();
        for (StatusEffectInstance effect : mc.player.getStatusEffects()) {
            if (effect.isInfinite() || effect.isAmbient()) continue;
            int left = effect.getDuration();
            int[] before = EFFECT_TIME.get(effect.getEffectType());
            int longest = before == null || left > before[0] ? left : before[1];
            now.put(effect.getEffectType(), new int[]{left, longest});
            boolean crossed = before != null && before[0] > EFFECT_WARNING && left <= EFFECT_WARNING;
            if (crossed && longest >= LONG_EFFECT && effect.getEffectType().value().isBeneficial()) {
                Toasts.show(ItemStack.EMPTY, name(effect) + " закончится через 10с", Theme.YELLOW);
            }
        }
        EFFECT_TIME.clear();
        EFFECT_TIME.putAll(now);
    }

    static void clear() {
        popDelay = 0;
        ARMOR_LEFT.clear();
        EFFECT_TIME.clear();
    }

    private static int percent(ItemStack stack) {
        if (stack.isEmpty() || !stack.isDamageable() || stack.getMaxDamage() <= 0) return 100;
        return (stack.getMaxDamage() - stack.getDamage()) * 100 / stack.getMaxDamage();
    }

    private static String name(StatusEffectInstance effect) {
        int level = effect.getAmplifier();
        return effect.getEffectType().value().getName().getString()
                + (level > 0 && level < LEVELS.length ? LEVELS[level] : level > 0 ? " " + (level + 1) : "");
    }

    // ---------- Настройки ----------

    static void load(Properties p) {
        for (Panel panel : Panel.values()) {
            String id = "pos." + panel.id;
            panel.right = Boolean.parseBoolean(p.getProperty(id + ".right",
                    String.valueOf(p.containsKey(id + ".x") ? false : panel.startRight)));
            panel.bottom = Boolean.parseBoolean(p.getProperty(id + ".bottom",
                    String.valueOf(p.containsKey(id + ".y") ? false : panel.startBottom)));
            panel.x = Config.number(p, id + ".x", panel.startX);
            panel.y = Config.number(p, id + ".y", panel.startY);
            panel.scale = limitScale(Config.number(p, "scale." + panel.id, 100));
        }
    }

    static void store(Properties p) {
        for (Panel panel : Panel.values()) {
            String id = "pos." + panel.id;
            p.setProperty(id + ".x", String.valueOf(panel.x));
            p.setProperty(id + ".y", String.valueOf(panel.y));
            p.setProperty(id + ".right", String.valueOf(panel.right));
            p.setProperty(id + ".bottom", String.valueOf(panel.bottom));
            p.setProperty("scale." + panel.id, String.valueOf(panel.scale));
        }
    }

    static void resetLayout() {
        for (Panel panel : Panel.values()) panel.reset();
    }

    static int getScale() {
        return Panel.TARGET.scale;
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

    static void edit(DrawContext ctx, int mouseX, int mouseY) {
        int wide = ctx.getScaledWindowWidth();
        int high = ctx.getScaledWindowHeight();
        if (dragged != null) {
            Panel p = dragged;
            int left = snap((int) (mouseX - grabX), p.w, wide, true);
            int top = snap((int) (mouseY - grabY), p.h, high, false);
            p.right = left + p.w / 2 > wide / 2;
            p.bottom = top + p.h / 2 > high / 2;
            p.x = p.right ? wide - left - p.w : left;
            p.y = p.bottom ? high - top - p.h : top;
        }
        Panel p = dragged != null ? dragged : at(mouseX, mouseY);
        if (p == null) return;
        MatrixStack matrices = ctx.getMatrices();
        matrices.push();
        matrices.translate(0f, 0f, 300f); // выше значков на соседних панелях
        int radius = Config.RADIUS.value + 2;
        Theme.ring(ctx, p.drawX - 2, p.drawY - 2, p.w + 4, p.h + 4, radius, Theme.accent(), Theme.accent());
        String hint = "Тащи мышкой, колесо: размер " + p.scale + "%";
        int w = Theme.width(hint) + 12;
        int x = clamp(p.drawX + p.w / 2 - w / 2, wide - w);
        int y = p.drawY > 24 ? p.drawY - 21 : p.drawY + p.h + 5;
        Theme.glass(ctx, x, y, w, 16);
        Theme.text(ctx, hint, x + 6, y + 4, Theme.main());
        matrices.pop();
    }

    // Прилипание к краям, центру экрана и соседним панелям
    private static int snap(int value, int size, int max, boolean horizontal) {
        List<Integer> lines = new ArrayList<>(List.of(GAP, (max - size) / 2, max - size - GAP));
        for (Panel p : Panel.values()) {
            if (p == dragged || p.w == 0) continue;
            int start = horizontal ? p.drawX : p.drawY;
            int length = horizontal ? p.w : p.h;
            lines.add(start);
            lines.add(start + length - size);
            lines.add(start + length + GAP);
            lines.add(start - size - GAP);
        }
        for (int line : lines) {
            if (Math.abs(value - line) <= SNAP) return clamp(line, max - size);
        }
        return clamp(value, max - size);
    }

    private static int clamp(int value, int max) {
        return Math.max(0, Math.min(value, max));
    }

    // ---------- Отрисовка ----------

    private static boolean hidden(MinecraftClient mc) {
        // На F3 панели закрыли бы текст
        return mc.player == null || mc.options.hudHidden || mc.getDebugHud().shouldShowDebugHud();
    }

    /** true, если обычные значки эффектов рисовать не надо. */
    public static boolean replacesEffects() {
        return Config.EFFECTS.on && !hidden(MinecraftClient.getInstance());
    }

    static void render(DrawContext ctx) {
        MinecraftClient mc = MinecraftClient.getInstance();
        boolean edit = mc.currentScreen instanceof ChatScreen;
        for (Panel panel : Panel.values()) {
            panel.w = 0;
            panel.h = 0;
            if (hidden(mc)) continue;
            View view = view(panel, mc, edit);
            if (view != null) draw(ctx, panel, view);
        }
    }

    private static void draw(DrawContext ctx, Panel panel, View view) {
        float scale = panel.scale / 100f;
        panel.w = Math.round(view.w() * scale);
        panel.h = Math.round(view.h() * scale);
        int wide = ctx.getScaledWindowWidth();
        int high = ctx.getScaledWindowHeight();
        panel.drawX = clamp(panel.right ? wide - panel.w - panel.x : panel.x, wide - panel.w);
        panel.drawY = clamp(panel.bottom ? high - panel.h - panel.y : panel.y, high - panel.h);

        MatrixStack matrices = ctx.getMatrices();
        matrices.push();
        matrices.translate((float) panel.drawX, (float) panel.drawY, 0f);
        matrices.scale(scale, scale, 1f);
        Theme.glass(ctx, 0, 0, view.w(), view.h());
        view.painter().paint(ctx);
        matrices.pop();
    }

    private static View view(Panel panel, MinecraftClient mc, boolean edit) {
        return switch (panel) {
            case INFO -> Config.INFO.on ? info(mc) : null;
            case TOTEMS -> supplies(mc);
            case TARGET -> target(mc, edit);
            case EFFECTS -> Config.EFFECTS.on ? effects(mc, edit) : null;
            case ARMOR -> Config.ARMOR.on ? armor(mc, edit) : null;
        };
    }

    private static View info(MinecraftClient mc) {
        List<String> parts = new ArrayList<>();
        parts.add(mc.getCurrentFps() + " fps");
        PlayerListEntry me = mc.getNetworkHandler() == null ? null
                : mc.getNetworkHandler().getPlayerListEntry(mc.player.getUuid());
        if (me != null && me.getLatency() > 0) parts.add(me.getLatency() + " мс");
        LocalTime time = LocalTime.now();
        parts.add(String.format(Locale.ROOT, "%02d:%02d", time.getHour(), time.getMinute()));
        if (Config.COORDS.on) {
            parts.add((int) Math.floor(mc.player.getX()) + " " + (int) Math.floor(mc.player.getY())
                    + " " + (int) Math.floor(mc.player.getZ()));
        }
        int w = 28;
        for (String part : parts) w += Theme.width(part) + 11;
        return new View(w - 3, 18, ctx -> {
            Theme.round(ctx, 4, 4, 17, 10, 3, Theme.accent());
            ctx.drawText(Theme.font(), "FT", 7, 5, 0xFF101722, false);
            int x = 28;
            for (int i = 0; i < parts.size(); i++) {
                if (i > 0) Theme.round(ctx, x - 7, 8, 2, 2, 1, Theme.track());
                Theme.text(ctx, parts.get(i), x, 5, Theme.main());
                x += Theme.width(parts.get(i)) + 11;
            }
        });
    }

    // Тотемы видны всегда, остальное только если лежит в инвентаре
    private static View supplies(MinecraftClient mc) {
        List<ItemStack> icons = new ArrayList<>();
        List<String> counts = new ArrayList<>();
        int totems = mc.player.getInventory().count(Items.TOTEM_OF_UNDYING);
        if (Config.TOTEMS.on) {
            icons.add(new ItemStack(Items.TOTEM_OF_UNDYING));
            counts.add(String.valueOf(totems));
        }
        if (Config.SUPPLIES.on) {
            for (Item item : SUPPLIES) {
                int count = mc.player.getInventory().count(item);
                if (count == 0) continue;
                icons.add(new ItemStack(item));
                counts.add(String.valueOf(count));
            }
        }
        if (icons.isEmpty()) return null;
        int w = 4;
        for (String count : counts) w += 19 + Theme.width(count) + 7;
        return new View(w, 22, ctx -> {
            int x = 5;
            for (int i = 0; i < icons.size(); i++) {
                boolean totem = i == 0 && Config.TOTEMS.on;
                int color = !totem || totems > 1 ? Theme.main()
                        : Theme.strong(totems == 0 ? Theme.RED : Theme.YELLOW);
                ctx.drawItem(icons.get(i), x, 3);
                Theme.text(ctx, counts.get(i), x + 19, 7, color);
                x += 19 + Theme.width(counts.get(i)) + 7;
            }
        });
    }

    private static View target(MinecraftClient mc, boolean edit) {
        if (!Config.TIMERS.on && !Config.POPS.on || Target.id == null && !edit) return null;
        boolean example = Target.id == null;
        List<Target.Cooldown> rows = new ArrayList<>();
        if (Config.TIMERS.on) {
            rows.addAll(example ? List.of(
                    new Target.Cooldown(Items.ENDER_PEARL, 6_600, 8_400, 15_000),
                    new Target.Cooldown(Items.GOLDEN_APPLE, 20_000, 0, 20_000)) : Target.cooldowns());
            if (rows.size() > MAX_ROWS) rows = rows.subList(0, MAX_ROWS);
        }
        int pops = example ? 2 : Target.pops();
        boolean showPops = Config.POPS.on;
        String title = example ? "Твоя цель" : Target.name;
        PlayerListEntry entry = example || mc.getNetworkHandler() == null ? null
                : mc.getNetworkHandler().getPlayerListEntry(Target.id);

        List<Target.Cooldown> list = rows;
        List<String> names = new ArrayList<>();
        List<String> values = new ArrayList<>();
        int w = 28 + Theme.width(title) + 8;
        w = Math.max(w, 132);
        for (Target.Cooldown row : list) {
            String name = new ItemStack(row.item()).getName().getString();
            String value = row.left() < 0 ? row.passed() / 1000 + "с назад"
                    : row.left() == 0 ? "готов!"
                    : String.format(Locale.ROOT, "%.1fс", row.left() / 1000.0);
            names.add(Theme.cut(name, 110));
            values.add(value);
            w = Math.max(w, 26 + Theme.width(names.get(names.size() - 1)) + 10 + Theme.width(value) + 7);
        }
        int wide = w;
        int high = 28 + (list.isEmpty() ? 0 : 3 + list.size() * 19);
        return new View(wide, high, ctx -> {
            if (entry != null) {
                PlayerSkinDrawer.draw(ctx, entry.getSkinTextures(), 6, 6, 16);
            } else {
                Theme.round(ctx, 6, 6, 16, 16, 3, Theme.field(true));
                Theme.textCenter(ctx, "?", 14, 10, Theme.muted());
            }
            Theme.text(ctx, title, 27, showPops ? 5 : 10, Theme.accentText());
            if (showPops) {
                Theme.text(ctx, "снято тотемов: " + pops, 27, 15,
                        pops > 0 ? Theme.main() : Theme.muted());
            }
            if (list.isEmpty()) return;
            ctx.fill(6, 27, wide - 6, 28, Theme.track());
            for (int i = 0; i < list.size(); i++) {
                Target.Cooldown row = list.get(i);
                int y = 30 + i * 19;
                int color = row.left() < 0 ? Theme.muted()
                        : row.left() == 0 ? Theme.strong(Theme.RED) : Theme.main();
                ctx.drawItem(new ItemStack(row.item()), 6, y);
                Theme.text(ctx, names.get(i), 26, y + 3, color);
                Theme.textRight(ctx, values.get(i), wide - 7, y + 3, color);
                if (row.left() > 0) {
                    float part = (float) row.left() / row.total();
                    Theme.bar(ctx, 26, y + 14, wide - 33, part, part < 0.2f ? Theme.RED : Theme.accent());
                }
            }
        });
    }

    private static View effects(MinecraftClient mc, boolean edit) {
        List<StatusEffectInstance> list = new ArrayList<>(mc.player.getStatusEffects());
        list.removeIf(e -> !e.shouldShowIcon());
        if (list.isEmpty()) {
            if (!edit) return null;
            return new View(Theme.width("Эффекты появятся тут") + 14, 20,
                    ctx -> Theme.text(ctx, "Эффекты появятся тут", 7, 6, Theme.muted()));
        }
        list.sort(Comparator.comparingInt(e -> e.isInfinite() ? Integer.MAX_VALUE : e.getDuration()));
        List<String> names = new ArrayList<>();
        List<String> times = new ArrayList<>();
        int w = 90;
        for (StatusEffectInstance e : list) {
            int seconds = e.getDuration() / 20;
            String time = e.isInfinite() ? "∞" : seconds / 60 + ":" + String.format(Locale.ROOT, "%02d", seconds % 60);
            names.add(Theme.cut(name(e), 110));
            times.add(time);
            w = Math.max(w, 24 + Theme.width(names.get(names.size() - 1)) + 10 + Theme.width(time) + 7);
        }
        int wide = w;
        return new View(wide, 5 + list.size() * 16, ctx -> {
            for (int i = 0; i < list.size(); i++) {
                StatusEffectInstance e = list.get(i);
                int y = 3 + i * 16;
                boolean ending = !e.isInfinite() && e.getDuration() <= EFFECT_WARNING;
                boolean blink = ending && System.currentTimeMillis() / 400 % 2 == 0;
                ctx.drawSpriteStretched(RenderLayer::getGuiTextured,
                        mc.getStatusEffectSpriteManager().getSprite(e.getEffectType()), 5, y, 14, 14);
                Theme.text(ctx, names.get(i), 23, y + 3, e.getEffectType().value().isBeneficial()
                        ? Theme.main() : Theme.strong(Theme.RED));
                Theme.textRight(ctx, times.get(i), wide - 7, y + 3,
                        blink ? Theme.strong(Theme.YELLOW) : Theme.muted());
            }
        });
    }

    private static View armor(MinecraftClient mc, boolean edit) {
        List<ItemStack> items = new ArrayList<>();
        for (EquipmentSlot slot : ARMOR) {
            ItemStack stack = mc.player.getEquippedStack(slot);
            if (!stack.isEmpty()) items.add(stack);
        }
        ItemStack hand = mc.player.getMainHandStack();
        if (!hand.isEmpty() && hand.isDamageable()) items.add(hand);
        if (items.isEmpty()) {
            if (!edit) return null;
            return new View(Theme.width("Броня появится тут") + 14, 20,
                    ctx -> Theme.text(ctx, "Броня появится тут", 7, 6, Theme.muted()));
        }
        return new View(6 + items.size() * 27, 35, ctx -> {
            for (int i = 0; i < items.size(); i++) {
                ItemStack stack = items.get(i);
                int x = 3 + i * 27;
                ctx.drawItem(stack, x + 5, 3);
                if (!stack.isDamageable()) continue;
                int left = percent(stack);
                int color = left <= LOW_ARMOR ? Theme.RED : left <= 35 ? Theme.YELLOW : Theme.GREEN;
                Theme.textCenter(ctx, String.valueOf(left), x + 13, 20,
                        left <= 35 ? Theme.strong(color) : Theme.main());
                Theme.bar(ctx, x + 4, 30, 19, left / 100f, color);
            }
        });
    }

    private Hud() {}
}
