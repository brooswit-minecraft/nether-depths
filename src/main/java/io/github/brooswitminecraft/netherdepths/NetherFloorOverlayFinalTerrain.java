package io.github.brooswitminecraft.netherdepths;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;

/**
 * A view of a level, for an overlay structure placing its pieces, in which the overlay band reads as the
 * terrain it will finally hold.
 *
 * <p>Vanilla places structures during decoration, and the overlay's near-seam carve runs at the end of
 * decoration, so while a structure places its pieces the band's upper rows still hold the original Overworld
 * terrain. Pieces that read terrain (a fortress filling pillars down to the floor, a ruined portal spreading
 * netherrack over the ground and dripping it below) would act on stone that is about to become Nether air or
 * netherrack. Below the carve top's blend taper the carve writes the pure Nether terrain whichever pass
 * carves it ({@link NetherFloorOverlayStructureFit#unblendedTop}), so in those rows this view answers block and
 * fluid reads with that terrain: netherrack where the Nether's density is solid, air elsewhere. Blocks a
 * structure already wrote, rows above the taper, rows below the band's first carved row, and everything
 * outside the overlay read the level unchanged. Writes always go to the level. Deep Dark is not handled
 * here: every overlay structure keeps its boxes clear of Deep Dark before it may start.
 */
public final class NetherFloorOverlayFinalTerrain {

    private NetherFloorOverlayFinalTerrain() {
    }

    /** {@code level} with the overlay band's unblended rows reading as their final terrain, or {@code level}. */
    public static WorldGenLevel view(WorldGenLevel level) {
        if (!(level.getChunkSource() instanceof ServerChunkCache cache)) {
            return level;
        }
        NetherFloorOverlayRegistry.Entry entry = NetherFloorOverlayFortressStructure.activeEntry(cache.getGenerator());
        if (entry == null) {
            return level;
        }
        Resolver resolver = new Resolver(level, entry, cache.randomState());
        InvocationHandler handler = (proxy, method, args) -> {
            if (args != null && args.length >= 1 && args[0] instanceof BlockPos pos) {
                switch (method.getName()) {
                    case "getBlockState" -> {
                        if (args.length == 1) {
                            BlockState state = resolver.finalState(pos);
                            if (state != null) {
                                return state;
                            }
                        }
                    }
                    case "getFluidState" -> {
                        if (args.length == 1 && resolver.finalState(pos) != null) {
                            return Fluids.EMPTY.defaultFluidState();
                        }
                    }
                    case "isEmptyBlock" -> {
                        if (args.length == 1) {
                            BlockState state = resolver.finalState(pos);
                            if (state != null) {
                                return state.isAir();
                            }
                        }
                    }
                    case "isStateAtPosition" -> {
                        if (args.length == 2 && args[1] instanceof Predicate<?> predicate) {
                            BlockState state = resolver.finalState(pos);
                            if (state != null) {
                                @SuppressWarnings("unchecked")
                                Predicate<BlockState> test = (Predicate<BlockState>) predicate;
                                return test.test(state);
                            }
                        }
                    }
                    case "isFluidAtPosition" -> {
                        if (args.length == 2 && args[1] instanceof Predicate<?> predicate) {
                            if (resolver.finalState(pos) != null) {
                                @SuppressWarnings("unchecked")
                                Predicate<FluidState> test = (Predicate<FluidState>) predicate;
                                return test.test(Fluids.EMPTY.defaultFluidState());
                            }
                        }
                    }
                    default -> {
                    }
                }
            }
            try {
                return method.invoke(level, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        };
        return (WorldGenLevel) Proxy.newProxyInstance(
                WorldGenLevel.class.getClassLoader(), new Class<?>[] {WorldGenLevel.class}, handler);
    }

    /** Final band terrain for one placement, with the carve tops of each chunk asked about computed once. */
    private static final class Resolver {
        private final WorldGenLevel level;
        private final NetherFloorOverlayRegistry.Entry entry;
        private final RandomState randomState;
        private final DensityFunction density;
        private final int firstCarvedY;
        private final Long2ObjectOpenHashMap<NetherFloorOverlayFortressFit.CarveTops> topsByChunk = new Long2ObjectOpenHashMap<>();

        Resolver(WorldGenLevel level, NetherFloorOverlayRegistry.Entry entry, RandomState randomState) {
            this.level = level;
            this.entry = entry;
            this.randomState = randomState;
            this.density = entry.netherRandomState().router().finalDensity();
            this.firstCarvedY = NetherFloorOverlayFortressStructure.firstCarvedY(level.getMinBuildHeight());
        }

        /** The block the overlay will finally hold here, or {@code null} where the level itself answers. */
        BlockState finalState(BlockPos pos) {
            int y = pos.getY();
            if (y < firstCarvedY || y >= entry.bounds().upperY()) {
                return null;
            }
            int chunkX = pos.getX() >> 4;
            int chunkZ = pos.getZ() >> 4;
            NetherFloorOverlayFortressFit.CarveTops tops = topsByChunk.computeIfAbsent(ChunkPos.asLong(chunkX, chunkZ),
                    key -> NetherFloorOverlayFortressFit.CarveTops.over(chunkX << 4, chunkZ << 4, (chunkX << 4) + 15, (chunkZ << 4) + 15,
                            (x, z) -> NetherFloorOverworldPreset.seamHeight(randomState, x, z, entry.bounds())));
            if (y >= NetherFloorOverlayStructureFit.unblendedTop(tops, pos.getX(), pos.getZ())) {
                return null;
            }
            ChunkAccess chunk = level.getChunk(chunkX, chunkZ, ChunkStatus.EMPTY, false);
            if (chunk != null && NetherFloorFortressWrites.wrote(chunk, pos)) {
                return null;
            }
            return NetherFloorOverlayTerrain.netherDensityAt(density, pos.getX(), y, pos.getZ(), entry.bounds().lowerY())
                    > NetherFloorOverlayTerrain.SOLID_THRESHOLD
                    ? Blocks.NETHERRACK.defaultBlockState()
                    : Blocks.AIR.defaultBlockState();
        }
    }
}
