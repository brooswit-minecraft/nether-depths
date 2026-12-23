package io.github.brooswitminecraft.netherdepths;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.logging.LogUtils;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.RandomState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * {@code /netherdepths features [radius]}: read-only proof of the Nether features in the
 * overlay band.
 *
 * <p>Prints, per Nether biome, how many of each characteristic block sit in the band
 * (below the seam) of the loaded chunks around the player, then how many times each band
 * feature was tried and placed in this game process (every world opened since launch, so not a
 * per-world result). Stems, vines, sprouts, roots, fungi,
 * shroomlight, fire and mushrooms can only come from features; basalt, blackstone, soul sand and
 * gravel also come from the surface blocks. Deepslate ores come from the band's ore deposits, except for
 * Overworld ores left in original stone between a column's carve top and the seam.
 *
 * <p>Reads only chunks that are already loaded ({@code getChunkNow}) and writes nothing.
 * Requires permission level 2; radius 0 to 8 chunks.
 */
@EventBusSubscriber(modid = NetherDepthsMod.MODID)
public final class NetherFloorFeatureCommand {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final int DEFAULT_RADIUS = 4;
    static final int MAX_RADIUS = 8;
    private static final Set<Block> COUNTED = Set.of(
            Blocks.CRIMSON_STEM, Blocks.WARPED_STEM, Blocks.SHROOMLIGHT, Blocks.NETHER_WART_BLOCK, Blocks.WARPED_WART_BLOCK,
            Blocks.WEEPING_VINES, Blocks.WEEPING_VINES_PLANT, Blocks.TWISTING_VINES, Blocks.TWISTING_VINES_PLANT,
            Blocks.NETHER_SPROUTS, Blocks.CRIMSON_ROOTS, Blocks.WARPED_ROOTS, Blocks.CRIMSON_FUNGUS, Blocks.WARPED_FUNGUS,
            Blocks.BASALT, Blocks.BLACKSTONE, Blocks.SOUL_SAND, Blocks.SOUL_SOIL, Blocks.GRAVEL, Blocks.FIRE, Blocks.SOUL_FIRE,
            Blocks.BROWN_MUSHROOM, Blocks.RED_MUSHROOM, Blocks.MAGMA_BLOCK, Blocks.NETHER_GOLD_ORE, Blocks.NETHER_QUARTZ_ORE,
            Blocks.ANCIENT_DEBRIS, Blocks.GLOWSTONE, Blocks.LAVA,
            Blocks.DEEPSLATE_COAL_ORE, Blocks.DEEPSLATE_COPPER_ORE, Blocks.DEEPSLATE_IRON_ORE, Blocks.DEEPSLATE_GOLD_ORE,
            Blocks.DEEPSLATE_REDSTONE_ORE, Blocks.DEEPSLATE_LAPIS_ORE, Blocks.DEEPSLATE_DIAMOND_ORE, Blocks.DEEPSLATE_EMERALD_ORE);

    private NetherFloorFeatureCommand() {
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("netherdepths")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("features")
                        .executes(context -> run(context.getSource(), DEFAULT_RADIUS))
                        .then(Commands.argument("radius", IntegerArgumentType.integer(0, MAX_RADIUS))
                                .executes(context -> run(context.getSource(), IntegerArgumentType.getInteger(context, "radius"))))));
    }

    static int run(CommandSourceStack source, int radius) {
        ServerLevel level = source.getLevel();
        NetherFloorOverlayRegistry.Entry entry = NetherFloorOverlayRegistry.activeFor(level.getChunkSource().getGenerator());
        if (entry == null) {
            source.sendFailure(Component.literal("Nether Depths overlay is not active in this dimension."));
            return 0;
        }
        RandomState randomState = level.getChunkSource().randomState();
        BlockPos origin = BlockPos.containing(source.getPosition());
        int centerX = origin.getX() >> 4;
        int centerZ = origin.getZ() >> 4;
        int firstY = NetherFloorOverlayTerrain.firstOverlayY(level.getMinBuildHeight());

        Map<NetherFloorSurfaceRules.NetherBiome, Map<String, Long>> table =
                new EnumMap<>(NetherFloorSurfaceRules.NetherBiome.class);
        int scanned = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int cx = centerX - radius; cx <= centerX + radius; cx++) {
            for (int cz = centerZ - radius; cz <= centerZ + radius; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    continue;
                }
                scanned++;
                for (int dx = 0; dx < 16; dx++) {
                    for (int dz = 0; dz < 16; dz++) {
                        int x = chunk.getPos().getMinBlockX() + dx;
                        int z = chunk.getPos().getMinBlockZ() + dz;
                        int seamFloor = (int) Math.floor(NetherFloorOverworldPreset.seamHeight(randomState, x, z, entry.bounds()));
                        for (int y = firstY; y < seamFloor; y++) {
                            Block block = chunk.getBlockState(pos.set(x, y, z)).getBlock();
                            if (!COUNTED.contains(block)) {
                                continue;
                            }
                            NetherFloorSurfaceRules.NetherBiome biome = NetherFloorNetherSurface.netherBiome(chunk.getNoiseBiome(
                                    QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z)));
                            if (biome == null) {
                                continue;
                            }
                            String name = BuiltInRegistries.BLOCK.getKey(block).getPath();
                            table.computeIfAbsent(biome, b -> new TreeMap<>()).merge(name, 1L, Long::sum);
                        }
                    }
                }
            }
        }
        if (scanned == 0) {
            source.sendFailure(Component.literal("No loaded chunks within " + radius + " chunks."));
            return 0;
        }

        List<String> lines = new ArrayList<>();
        lines.add("Nether features in the band, " + scanned + " loaded chunks within " + radius + " chunks:");
        if (table.isEmpty()) {
            lines.add("No Nether biome blocks of interest found below the seam.");
        }
        for (Map.Entry<NetherFloorSurfaceRules.NetherBiome, Map<String, Long>> row : table.entrySet()) {
            StringBuilder line = new StringBuilder(row.getKey().name().toLowerCase(java.util.Locale.ROOT)).append(':');
            for (Map.Entry<String, Long> count : row.getValue().entrySet()) {
                line.append(' ').append(count.getKey()).append('=').append(count.getValue());
            }
            lines.add(line.toString());
        }
        Map<String, String> placements = NetherFloorBandFeatures.placementCounts();
        lines.add("Band feature placements in this game process, all worlds since launch (tried/placed): "
                + (placements.isEmpty() ? "none yet" : placements.toString()));
        lines.add("Band feature writes in this game process: kept " + NetherFloorBandFeatures.writesKept()
                + ", dropped outside the carve " + NetherFloorBandFeatures.writesDropped()
                + "; floor lava holes skipped by the surface " + NetherFloorNetherSurface.lavaHolesSkipped() + ".");
        lines.add("Band deepslate ore deposits " + (NetherFloorOverlayConfig.bandOres() ? "on" : "off")
                + ": vein blocks refused at a chunk border " + NetherFloorBandFeatures.oreWritesKeptHome() + " (since start).");
        lines.add("Native lava " + (NetherFloorOverlayConfig.nativeLava() ? "on" : "off")
                + ": sea blocks " + NetherFloorNativeLava.seaBlocks() + ", netherrack rim blocks " + NetherFloorNativeLava.rimBlocks()
                + ", floor lava holes placed " + NetherFloorNetherSurface.lavaHolesPlaced() + " (since start).");
        lines.add("Band lava pools and springs (" + NetherFloorOverlayConfig.lavaPools() + ", "
                + (NetherFloorBandLava.activeFor(level.getChunkSource().getGenerator()) ? "on" : "off")
                + " in this world), since start: " + NetherFloorBandLava.counts());
        for (String line : lines) {
            source.sendSuccess(() -> Component.literal(line), false);
            LOGGER.info("netherdepths features: {}", line);
        }
        return scanned;
    }
}
