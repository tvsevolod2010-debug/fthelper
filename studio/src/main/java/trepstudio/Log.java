package trepstudio;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;

import java.util.ArrayList;
import java.util.List;

/** Запоминает ошибки мода, чтобы их можно было скопировать одной кнопкой. */
final class Log {
    private static final List<String> LINES = new ArrayList<>();

    static synchronized void warn(String text) {
        System.err.println("[TrepStudio] " + text);
        if (LINES.size() < 60 && !LINES.contains(text)) LINES.add(text);
    }

    /** Без имени игрока, сервера и путей к папкам: только то, что нужно для починки. */
    static synchronized String report() {
        MinecraftClient mc = MinecraftClient.getInstance();
        String version = FabricLoader.getInstance().getModContainer("trepstudio")
                .map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("?");
        StringBuilder out = new StringBuilder("TrepStudio " + version + "\n");
        out.append("Модов: ").append(FabricLoader.getInstance().getAllMods().size());
        for (String other : new String[]{"sodium", "iris", "entity_texture_features", "citresewn", "skyboxify", "nuit"}) {
            if (FabricLoader.getInstance().isModLoaded(other)) out.append(", ").append(other);
        }
        out.append("\nМасштаб: ").append(mc.getWindow().getScaleFactor());
        out.append("\nПаков: ").append(Packs.all().size()).append(", своих видов: ").append(Config.LOOKS.size());
        out.append("\nОшибки: ").append(LINES.isEmpty() ? "нет" : LINES.size()).append('\n');
        LINES.forEach(line -> out.append("- ").append(line.replace(System.getProperty("user.home"), "~")).append('\n'));
        return out.toString();
    }

    private Log() {}
}
