package ndprobe;

import etcodehome.freeterraforged.data.worldgen.Datapacks;
import etcodehome.freeterraforged.data.worldgen.preset.settings.Presets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.server.MinecraftServer;

/** Writes FreeTerraForged's default preset with the same call the Sickos pack's own check uses. */
final class PresetWriter {
    static void write(MinecraftServer server) throws Exception {
        Path work = Files.createDirectories(Path.of("preset-work"));
        Datapacks.makePreset(Presets.makeFTFDefault(), server.registryAccess(), work, work.resolve("output"), "Default").run();
    }
}
