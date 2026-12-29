package fthelper;

import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.lwjgl.glfw.GLFW;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;

/** Свап по кнопке: тотем - тотем или сфера - тотем, из любого слота инвентаря. */
final class AutoSwap {
    private static final int OFFHAND_BUTTON = 40; // номер левой руки

    private static int waiting; // сколько тиков остановки осталось
    private static Field selectedField;

    static void switchMode() {
        Config.SWAP_SPHERE.on = !Config.SWAP_SPHERE.on;
        Config.SWAP_FIRST.value = ""; // тип первого предмета поменялся
    }

    private static KeyBinding[] moveKeys(MinecraftClient mc) {
        return new KeyBinding[]{mc.options.forwardKey, mc.options.backKey,
                mc.options.leftKey, mc.options.rightKey, mc.options.jumpKey};
    }

    // Начало тика: пока идёт остановка, держим кнопки движения отпущенными
    static void holdStill(MinecraftClient mc) {
        if (waiting == 0) return;
        for (KeyBinding key : moveKeys(mc)) key.setPressed(false);
    }

    // Конец тика: остановка закончилась, меняем предмет и бежим дальше
    static void tick(MinecraftClient mc) {
        if (waiting == 0 || --waiting > 0) return;
        swap(mc);
        if (mc.currentScreen == null) {
            for (KeyBinding key : moveKeys(mc)) key.setPressed(isHeld(mc, key));
        }
    }

    // Зажата ли кнопка на самом деле
    static boolean isHeld(MinecraftClient mc, KeyBinding binding) {
        InputUtil.Key key = KeyBindingHelper.getBoundKeyOf(binding);
        if (key.getCode() < 0) return false;
        long window = mc.getWindow().getHandle();
        if (key.getCategory() == InputUtil.Type.MOUSE) {
            return GLFW.glfwGetMouseButton(window, key.getCode()) == GLFW.GLFW_PRESS;
        }
        return key.getCategory() == InputUtil.Type.KEYSYM
                && InputUtil.isKeyPressed(window, key.getCode());
    }

    static void press(MinecraftClient mc) {
        if (mc.player == null || waiting > 0) return;
        int slot = target(mc.player.getInventory(), mc.player.getOffHandStack());
        boolean moving = mc.player.isSprinting();
        for (KeyBinding key : moveKeys(mc)) moving |= key.isPressed();

        // Из глубины инвентаря на бегу меняем после короткой остановки
        if (slot >= 9 && moving) waiting = Config.SWAP_PAUSE.value;
        else swap(mc);
    }

    private static void swap(MinecraftClient mc) {
        ClientPlayerEntity player = mc.player;
        if (player == null || mc.interactionManager == null || player.isSpectator()) return;
        if (player.currentScreenHandler != player.playerScreenHandler) return;

        PlayerInventory inventory = player.getInventory();
        int slot = target(inventory, player.getOffHandStack());
        if (slot < 0) {
            boolean picked = !Config.SWAP_FIRST.value.isEmpty() || !Config.SWAP_SECOND.value.isEmpty();
            Toasts.show("swap", ItemStack.EMPTY, "Нечего свапать",
                    picked ? "выбранного в меню нет в инвентаре" : "нет второго предмета", Theme.RED);
            return;
        }

        int selected = slot < 9 ? selected(inventory, player.getMainHandStack()) : -1;
        if (selected >= 0) {
            handSwap(player, slot, selected);
        } else {
            // В окне инвентаря хотбар занимает слоты 36-44
            mc.interactionManager.clickSlot(player.playerScreenHandler.syncId,
                    slot < 9 ? slot + 36 : slot, OFFHAND_BUTTON, SlotActionType.SWAP, player);
        }
    }

    // Предмет уже в хотбаре: выбрать слот, нажать F, вернуться обратно
    private static void handSwap(ClientPlayerEntity player, int slot, int selected) {
        if (slot != selected) {
            player.networkHandler.sendPacket(new UpdateSelectedSlotC2SPacket(slot));
        }
        player.networkHandler.sendPacket(new PlayerActionC2SPacket(
                PlayerActionC2SPacket.Action.SWAP_ITEM_WITH_OFFHAND,
                BlockPos.ORIGIN, Direction.DOWN));
        if (slot != selected) {
            player.networkHandler.sendPacket(new UpdateSelectedSlotC2SPacket(selected));
        }
    }

    // Номер выбранного слота. Поле закрыто в новых версиях, поэтому читаем его так
    private static int selected(PlayerInventory inventory, ItemStack hand) {
        try {
            if (selectedField == null) {
                String name = FabricLoader.getInstance().getMappingResolver().mapFieldName(
                        "intermediary", "net.minecraft.class_1661", "field_7545", "I");
                Field field = PlayerInventory.class.getDeclaredField(name);
                field.setAccessible(true);
                selectedField = field;
            }
            return selectedField.getInt(inventory);
        } catch (ReflectiveOperationException e) {
            if (hand.isEmpty()) return -1;
            for (int i = 0; i < 9; i++) {
                if (inventory.getStack(i) == hand) return i;
            }
            return -1;
        }
    }

    private static int target(PlayerInventory inventory, ItemStack hand) {
        boolean handFirst = isFirst(hand);
        boolean handSecond = isSecond(hand);
        if (handFirst && handSecond) {
            // Тотем на тотем: сначала ищем с другим названием, потом с другими чарами
            Predicate<ItemStack> any = s -> isFirst(s) || isSecond(s);
            int slot = find(inventory, any.and(s -> !name(s).equals(name(hand))));
            return slot >= 0 ? slot : find(inventory,
                    any.and(s -> !ItemStack.areItemsAndComponentsEqual(s, hand)));
        }
        if (handFirst) return find(inventory, AutoSwap::isSecond);
        int slot = find(inventory, AutoSwap::isFirst);
        return slot >= 0 || handSecond ? slot : find(inventory, AutoSwap::isSecond);
    }

    // Среди голов сначала берём ту, где в названии есть "сфера"
    private static int find(PlayerInventory inventory, Predicate<ItemStack> filter) {
        int fallback = -1;
        for (int i = 0; i < 36; i++) {
            ItemStack stack = inventory.getStack(i);
            if (!filter.test(stack)) continue;
            if (!isSphere(stack)
                    || name(stack).toLowerCase(Locale.ROOT).contains("сфер")) return i;
            if (fallback < 0) fallback = i;
        }
        return fallback;
    }

    private static boolean isFirst(ItemStack stack) {
        String wanted = Config.SWAP_FIRST.value;
        return isFirstType(stack) && (wanted.isEmpty() || wanted.equals(name(stack)));
    }

    private static boolean isSecond(ItemStack stack) {
        String wanted = Config.SWAP_SECOND.value;
        return isTotem(stack) && (wanted.isEmpty() || wanted.equals(name(stack)));
    }

    static boolean isFirstType(ItemStack stack) {
        return Config.SWAP_SPHERE.on ? isSphere(stack) : isTotem(stack);
    }

    static boolean isTotem(ItemStack stack) {
        return stack.isOf(Items.TOTEM_OF_UNDYING)
                && (stack.hasEnchantments() || stack.hasGlint());
    }

    private static boolean isSphere(ItemStack stack) {
        return stack.isOf(Items.PLAYER_HEAD);
    }

    private static String name(ItemStack stack) {
        return stack.getName().getString();
    }

    // Следующий вариант из инвентаря: любой, потом названия по порядку
    static String next(String current, Predicate<ItemStack> type) {
        Set<String> names = new LinkedHashSet<>();
        names.add("");
        ClientPlayerEntity player = MinecraftClient.getInstance().player;
        if (player != null) {
            if (type.test(player.getOffHandStack())) names.add(name(player.getOffHandStack()));
            for (int i = 0; i < 36; i++) {
                ItemStack stack = player.getInventory().getStack(i);
                if (type.test(stack)) names.add(name(stack));
            }
        }
        List<String> list = new ArrayList<>(names);
        return list.get((list.indexOf(current) + 1) % list.size());
    }

    private AutoSwap() {}
}
