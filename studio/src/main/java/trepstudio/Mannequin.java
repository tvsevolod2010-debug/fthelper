package trepstudio;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.network.OtherClientPlayerEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.ItemStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Модель твоего игрока с выбранной вещью. В мир не добавляется. */
final class Mannequin {
    private OtherClientPlayerEntity player;
    private String worn = "";
    private boolean broken;
    /** На сколько градусов игрока повернули мышью. */
    float turn;

    boolean fits(Catalog.Thing t) {
        return MinecraftClient.getInstance().world != null && !broken
                && (t.group() == Catalog.Group.WEAPONS || t.group() == Catalog.Group.ARMOR || t.glint() || t.group().items());
    }

    /** look: куда смотрит голова, от -1 до 1. Координаты экрана, а не окна меню. */
    void render(DrawContext ctx, Catalog.Thing t, int x1, int y1, int x2, int y2, float look) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ctx.enableScissor(x1, y1, x2, y2);
        try {
            if (player == null) {
                player = new OtherClientPlayerEntity(mc.world, mc.getGameProfile());
                player.setPosition(0, -5000, 0); // далеко от камеры, чтобы не рисовался ник
            }
            if (!worn.equals(t.key())) {
                worn = t.key();
                dress(t);
            }
            // Элитры видно только со спины, остальное показываем чуть сбоку
            float body = (t.key().equals("elytra") ? 0 : 180) + turn + look * 14 + (t.key().equals("elytra") ? 24 : 0);
            player.bodyYaw = body;
            player.headYaw = body + look * 22;
            player.prevHeadYaw = player.headYaw;
            player.setYaw(player.headYaw);
            player.setPitch(-4);
            float size = (y2 - y1) * 0.44f;
            InventoryScreen.drawEntity(ctx, (x1 + x2) / 2f, (y1 + y2) / 2f, size, new Vector3f(0, 0.96f, 0),
                    new Quaternionf().rotateZ((float) Math.PI), null, player);
        } catch (RuntimeException e) {
            broken = true; // другой мод мог поменять отрисовку игрока, меню должно работать дальше
            Log.warn("Манекен выключен: " + e);
        }
        ctx.disableScissor();
    }

    private void dress(Catalog.Thing t) {
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            if (slot != EquipmentSlot.BODY) player.equipStack(slot, ItemStack.EMPTY);
        }
        if (t.glint() || t.shapes() == Shapes.Kind.ARMOR) {
            String metal = t.glint() ? "netherite" : Catalog.METALS[t.metal()];
            put(EquipmentSlot.HEAD, metal + "_helmet", t.glint());
            put(EquipmentSlot.CHEST, metal + "_chestplate", t.glint());
            put(EquipmentSlot.LEGS, metal + "_leggings", t.glint());
            put(EquipmentSlot.FEET, metal + "_boots", t.glint());
            if (t.glint()) put(EquipmentSlot.MAINHAND, "netherite_sword", true);
        } else {
            put(t.key().equals("elytra") ? EquipmentSlot.CHEST : EquipmentSlot.MAINHAND, t.icon(), false);
        }
    }

    private void put(EquipmentSlot slot, String name, boolean shines) {
        ItemStack stack = new ItemStack(Icons.of(name));
        if (shines) stack.set(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
        player.equipStack(slot, stack);
    }
}
