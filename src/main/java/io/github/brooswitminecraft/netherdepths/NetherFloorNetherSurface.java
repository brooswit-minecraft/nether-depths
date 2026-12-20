package io.github.brooswitminecraft.netherdepths;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Noises;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import io.github.brooswitminecraft.netherdepths.NetherFloorSurfaceRules.Material;
import io.github.brooswitminecraft.netherdepths.NetherFloorSurfaceRules.NetherBiome;

/**
 * Applies the Nether's own surface materials ({@link NetherFloorSurfaceRules})
 * to the overlay's carved netherrack, per column, in the five Nether biomes.
 *
 * <p>Runs once per chunk, at decoration time right after the near-seam
 * carve, when the whole carved column is final. It only ever replaces
 * netherrack inside the carved range ({@code [firstCarvedY, carveTop)}) whose
 * biome is one of the five Nether biomes. Preserved Deep Dark cells, original
 * blocks kept by the boundary blend, the floor rows and everything above the
 * carve top are never touched. Stone depths are measured the way vanilla's
 * surface system measures them, over the column's solid blocks. Noises come
 * from the overlay's Nether {@link RandomState}, so they follow the world seed.
 *
 * <p>Floor lava holes are not placed; they are counted
 * ({@link #lavaHolesSkipped()}) for the separate lava accounting.
 */
public final class NetherFloorNetherSurface {

    private static final ResourceLocation SURFACE_RANDOM = ResourceLocation.withDefaultNamespace("surface");
    private static final java.util.concurrent.atomic.AtomicLong LAVA_HOLES_SKIPPED = new java.util.concurrent.atomic.AtomicLong();
    private static final java.util.concurrent.atomic.AtomicLong LAVA_HOLES_PLACED = new java.util.concurrent.atomic.AtomicLong();

    /**
     * How far above the carve top the stone depth is counted. Every Nether rule only cares whether that depth is at
     * most a surface depth (12 at most) or below 35, so 64 is plenty.
     */
    private static final int MAX_STONE_ABOVE_SCAN = 64;

    private NetherFloorNetherSurface() {
    }

    /**
     * Floor lava holes vanilla would have placed in carved surfaces since server start that were left as
     * netherrack: all of them while native lava is off, and with it on, those that would flow into air.
     */
    public static long lavaHolesSkipped() {
        return LAVA_HOLES_SKIPPED.get();
    }

    /** Floor lava holes placed since server start (native lava on, sealed on every side it could flow to). */
    public static long lavaHolesPlaced() {
        return LAVA_HOLES_PLACED.get();
    }

    /**
     * @param carveTopFloor per column ({@code dz * 16 + dx}), the first Y above the carved range
     */
    public static void apply(ChunkAccess chunk, NetherFloorOverlayRegistry.Entry entry, int firstCarvedY, int[] carveTopFloor) {
        RandomState nether = entry.netherRandomState();
        NormalNoise surface = nether.getOrCreateNoise(Noises.SURFACE);
        NormalNoise patch = nether.getOrCreateNoise(Noises.PATCH);
        NormalNoise stateSelector = nether.getOrCreateNoise(Noises.NETHER_STATE_SELECTOR);
        NormalNoise netherrack = nether.getOrCreateNoise(Noises.NETHERRACK);
        NormalNoise netherWart = nether.getOrCreateNoise(Noises.NETHER_WART);
        NormalNoise soulSandLayer = nether.getOrCreateNoise(Noises.SOUL_SAND_LAYER);
        NormalNoise gravelLayer = nether.getOrCreateNoise(Noises.GRAVEL_LAYER);
        PositionalRandomFactory random = nether.getOrCreateRandomFactory(SURFACE_RANDOM);
        double bandLowerY = entry.bounds().lowerY();
        // Without native lava the band has no lava sea below Nether Y 32, so low forest floors get nylium too.
        boolean lavaSea = NetherFloorOverlayConfig.nativeLava();

        ChunkPos chunkPos = chunk.getPos();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        long holes = 0;
        // Blocks an overlay structure wrote here keep exactly what it wrote.
        java.util.BitSet structureWrites = NetherFloorFortressWrites.of(chunk);
        int minBuildHeight = chunk.getMinBuildHeight();
        for (int dx = 0; dx < 16; dx++) {
            int x = chunkPos.getMinBlockX() + dx;
            for (int dz = 0; dz < 16; dz++) {
                int z = chunkPos.getMinBlockZ() + dz;
                int top = carveTopFloor[dz * 16 + dx];
                if (top <= firstCarvedY) {
                    continue;
                }
                int surfaceDepth = NetherFloorSurfaceRules.surfaceDepth(
                        surface.getValue(x, 0.0, z), random.at(x, 0, z).nextDouble());
                double patchValue = patch.getValue(x, 0.0, z);
                double selectorValue = stateSelector.getValue(x, 0.0, z);
                double netherrackValue = netherrack.getValue(x, 0.0, z);
                double wartValue = netherWart.getValue(x, 0.0, z);
                double soulSandValue = soulSandLayer.getValue(x, 0.0, z);
                double gravelValue = gravelLayer.getValue(x, 0.0, z);

                // Same walk as vanilla's SurfaceSystem#buildSurface, from the top of the column part we may change
                // (plus the block above it, so a solid cap above the carve counts toward stone depth) downwards.
                int stoneAbove = 0;
                for (int y = top; y < top + MAX_STONE_ABOVE_SCAN && isSolid(chunk.getBlockState(probe.set(x, y, z))); y++) {
                    stoneAbove++;
                }
                int nextCeilingStoneY = Integer.MAX_VALUE;
                for (int y = top - 1; y >= firstCarvedY; y--) {
                    BlockState state = chunk.getBlockState(pos.set(x, y, z));
                    if (state.isAir()) {
                        stoneAbove = 0;
                        continue;
                    }
                    if (!state.getFluidState().isEmpty()) {
                        continue;
                    }
                    if (nextCeilingStoneY >= y) {
                        nextCeilingStoneY = Integer.MIN_VALUE / 2;
                        for (int y2 = y - 1; y2 >= firstCarvedY - 1; y2--) {
                            if (!isSolid(chunk.getBlockState(probe.set(x, y2, z)))) {
                                nextCeilingStoneY = y2 + 1;
                                break;
                            }
                        }
                    }
                    stoneAbove++;
                    int stoneBelow = y - nextCeilingStoneY + 1;
                    if (!state.is(Blocks.NETHERRACK)
                            || NetherFloorFortressWrites.wrote(structureWrites, minBuildHeight, x, y, z)) {
                        continue;
                    }
                    NetherBiome biome = netherBiome(chunk.getNoiseBiome(
                            QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z)));
                    if (biome == null) {
                        continue;
                    }
                    Material material = NetherFloorSurfaceRules.apply(biome, new NetherFloorSurfaceRules.Sample(
                            (int) Math.round(y - bandLowerY), stoneAbove, stoneBelow, surfaceDepth,
                            patchValue, selectorValue, netherrackValue, wartValue, soulSandValue, gravelValue),
                            lavaSea);
                    if (material == Material.LAVA_HOLE) {
                        if (NetherFloorOverlayConfig.nativeLava() && NetherFloorNativeLava.holeIsSealed(chunk, pos)) {
                            chunk.setBlockState(pos, Blocks.LAVA.defaultBlockState(), false);
                            LAVA_HOLES_PLACED.incrementAndGet();
                        } else {
                            holes++;
                        }
                        continue;
                    }
                    if (material != Material.NETHERRACK) {
                        chunk.setBlockState(pos, blockFor(material), false);
                    }
                }
            }
        }
        if (holes > 0) {
            LAVA_HOLES_SKIPPED.addAndGet(holes);
        }
    }

    static NetherBiome netherBiome(Holder<Biome> biome) {
        if (biome.is(Biomes.NETHER_WASTES)) {
            return NetherBiome.NETHER_WASTES;
        }
        if (biome.is(Biomes.SOUL_SAND_VALLEY)) {
            return NetherBiome.SOUL_SAND_VALLEY;
        }
        if (biome.is(Biomes.BASALT_DELTAS)) {
            return NetherBiome.BASALT_DELTAS;
        }
        if (biome.is(Biomes.CRIMSON_FOREST)) {
            return NetherBiome.CRIMSON_FOREST;
        }
        if (biome.is(Biomes.WARPED_FOREST)) {
            return NetherBiome.WARPED_FOREST;
        }
        return null;
    }

    static BlockState blockFor(Material material) {
        return switch (material) {
            case NETHERRACK, LAVA_HOLE -> Blocks.NETHERRACK.defaultBlockState();
            case BASALT -> Blocks.BASALT.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
            case BLACKSTONE -> Blocks.BLACKSTONE.defaultBlockState();
            case GRAVEL -> Blocks.GRAVEL.defaultBlockState();
            case SOUL_SAND -> Blocks.SOUL_SAND.defaultBlockState();
            case SOUL_SOIL -> Blocks.SOUL_SOIL.defaultBlockState();
            case CRIMSON_NYLIUM -> Blocks.CRIMSON_NYLIUM.defaultBlockState();
            case WARPED_NYLIUM -> Blocks.WARPED_NYLIUM.defaultBlockState();
            case NETHER_WART_BLOCK -> Blocks.NETHER_WART_BLOCK.defaultBlockState();
            case WARPED_WART_BLOCK -> Blocks.WARPED_WART_BLOCK.defaultBlockState();
        };
    }

    private static boolean isSolid(BlockState state) {
        return !state.isAir() && state.getFluidState().isEmpty();
    }
}
