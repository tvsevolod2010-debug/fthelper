package trepstudio;

import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

import java.util.HashMap;
import java.util.Map;

/** Предметы игры по имени, с запоминанием. */
final class Icons {
    private static final Map<String, Item> ITEMS = new HashMap<>();

    static Item of(String name) {
        return ITEMS.computeIfAbsent(name, n -> Registries.ITEM.get(Identifier.of(n)));
    }

    private Icons() {}
}
