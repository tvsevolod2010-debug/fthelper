package trepstudio;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.network.OtherClientPlayerEntity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

/** Маленькая модель твоего игрока с выбранной вещью. В мир не добавляется. */
final class Mannequin {
    private OtherClientPlayerEntity player;
    private String worn = "";
    private boolean broken;

    boolean fits(Catalog.Thing t) {
        return MinecraftClient.getInstance().world != null && !broken && !t.glint()
                && (t.group() == Catalog.Group.WEAPONS || t.group() == Catalog.Group.ARMOR
                || t.group() == Catalog.Group.STUFF);
    }

    void render(DrawContext ctx, Catalog.Thing t, int x1, int y1, int x2, int y2, MenuScreen menu) {
        MinecraftClient mc = MinecraftClient.getInstance();
        try {
            if (player == null) {
                player = new OtherClientPlayerEntity(mc.world, mc.getGameProfile());
                player.setPosition(0, -5000, 0); // далеко от камеры, чтобы не рисовался ник
            }
            if (!worn.equals(t.key())) {
                worn = t.key();
                dress(t);
            }
            int size = Math.round((y2 - y1) * 0.46f);
            float lookX = (x1 + x2) / 2f + (float) (menu.lookAt(x1, x2) * 40);
            InventoryScreen.drawEntity(ctx, x1, y1, x2, y2, size, 0.0625f, lookX, (y1 + y2) / 2f, player);
        } catch (RuntimeException e) {
            broken = true; // другой мод мог поменять отрисовку игрока, меню должно работать дальше
            Log.warn("Манекен выключен: " + e);
        }
    }

    private void dress(Catalog.Thing t) {
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            if (slot != EquipmentSlot.BODY) player.equipStack(slot, ItemStack.EMPTY);
        }
        if (t.key().endsWith("_armor")) {
            String metal = t.key().replace("_armor", "");
            put(EquipmentSlot.HEAD, metal + "_helmet");
            put(EquipmentSlot.CHEST, metal + "_chestplate");
            put(EquipmentSlot.LEGS, metal + "_leggings");
            put(EquipmentSlot.FEET, metal + "_boots");
        } else if (t.key().equals("elytra")) {
            put(EquipmentSlot.CHEST, "elytra");
        } else {
            Item item = t.item();
            player.equipStack(EquipmentSlot.MAINHAND, new ItemStack(item));
        }
    }

    private void put(EquipmentSlot slot, String name) {
        player.equipStack(slot, new ItemStack(Icons.of(name)));
    }
}
