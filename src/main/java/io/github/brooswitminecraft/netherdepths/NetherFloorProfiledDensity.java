package io.github.brooswitminecraft.netherdepths;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * The overlay band's terrain density with the per-biome shapes of {@link NetherFloorTerrainProfiles} applied.
 *
 * <p>Everything that decides or predicts where the band is solid goes through this: the carve itself
 * ({@link NetherFloorOverlayTerrain}) and the structure fits that walk the band before it is carved (fossils,
 * ruined portals, portal frames, and {@link NetherFloorOverlayFinalTerrain} for fortress and bastion pieces), so
 * they keep agreeing with the carve.
 *
 * <p>Inputs are the world seed (through the overlay's Nether {@link RandomState}) and the block position only:
 * the biome of a quart column comes from the Nether climate sampler, never from a chunk, and nothing is loaded.
 * A Basalt Deltas column (or any column whose whole blend window is Basalt Deltas, or every column when
 * {@code netherFloorOverlayBiomeTerrain} is off) takes the exact density call the band always used.
 *
 * <p>Not thread-safe: make one per chunk carve or structure fit. It keeps the fields of the last few chunks it
 * was asked about.
 */
public final class NetherFloorProfiledDensity {

    private static final int MAX_FIELDS = 64;
    private static final NetherFloorTerrainProfiles.Noise3D NO_ROUGH = (x, y, z) -> 0.0;
    private static final Map<RandomState, Noises> NOISES = Collections.synchronizedMap(new WeakHashMap<>());

    private final NetherFloorOverlayRegistry.Entry entry;
    private final NetherFloorTerrainProfiles.NetherSampler sampler;
    private final double lowerY;
    private final boolean enabled;
    private final Noises noises;
    private final Long2ObjectOpenHashMap<NetherFloorTerrainProfiles.Field> fields = new Long2ObjectOpenHashMap<>();
    private NetherFloorTerrainProfiles.Column lastColumn;
    private int lastColumnX;
    private int lastColumnZ;
    private final double[] scratch = new double[NetherFloorTerrainProfiles.PARAM_COUNT];

    private NetherFloorProfiledDensity(NetherFloorOverlayRegistry.Entry entry, boolean enabled) {
        this.entry = entry;
        this.sampler = keepingLast(sampler(entry.netherRandomState().router().finalDensity()));
        this.lowerY = entry.bounds().lowerY();
        this.enabled = enabled;
        this.noises = enabled ? NOISES.computeIfAbsent(entry.netherRandomState(), Noises::create) : null;
    }

    /** Profiled density for {@code entry}, following the {@code netherFloorOverlayBiomeTerrain} setting. */
    public static NetherFloorProfiledDensity of(NetherFloorOverlayRegistry.Entry entry) {
        return new NetherFloorProfiledDensity(entry, NetherFloorOverlayConfig.biomeTerrain());
    }

    /** As {@link #of}, with the setting given explicitly (QA comparisons of old and new shapes). */
    public static NetherFloorProfiledDensity of(NetherFloorOverlayRegistry.Entry entry, boolean biomeTerrain) {
        return new NetherFloorProfiledDensity(entry, biomeTerrain);
    }

    /** Adapts a density function to the band's sampler: the exact call the band always made. */
    static NetherFloorTerrainProfiles.NetherSampler sampler(DensityFunction finalDensity) {
        return (x, netherY, z) -> finalDensity.compute(new DensityFunction.SinglePointContext(x, netherY, z));
    }

    /**
     * {@code sampler}, answering the position it was asked last from memory. A squeezed profile (Soul Sand Valley
     * above the floor) rounds neighbouring blocks to the same Nether height, so a column asks for the same sample
     * twice in a row. Not thread-safe, like the density it serves.
     */
    static NetherFloorTerrainProfiles.NetherSampler keepingLast(NetherFloorTerrainProfiles.NetherSampler sampler) {
        return new NetherFloorTerrainProfiles.NetherSampler() {
            private boolean held;
            private int lastX;
            private int lastY;
            private int lastZ;
            private double last;

            @Override
            public double at(int x, int netherY, int z) {
                if (held && netherY == lastY && x == lastX && z == lastZ) {
                    return last;
                }
                last = sampler.at(x, netherY, z);
                lastX = x;
                lastY = netherY;
                lastZ = z;
                held = true;
                return last;
            }
        };
    }

    /** Density at a block. */
    public double at(int x, int y, int z) {
        return density(column(x, z), x, y, z);
    }

    /** True when the block is solid Nether terrain before any boundary blending. */
    public boolean solid(int x, int y, int z) {
        return solid(column(x, z), x, y, z);
    }

    /** Density at {@code y} in an already resolved column (see {@link #column}). */
    public double density(NetherFloorTerrainProfiles.Column column, int x, int y, int z) {
        return column.density(sampler, noises == null ? NO_ROUGH : noises.rough, x, y, z, lowerY);
    }

    /** {@link #solid(int, int, int)} at {@code y} in an already resolved column. */
    public boolean solid(NetherFloorTerrainProfiles.Column column, int x, int y, int z) {
        return column.solid(sampler, noises == null ? NO_ROUGH : noises.rough, x, y, z, lowerY,
                NetherFloorOverlayTerrain.SOLID_THRESHOLD);
    }

    /** The resolved profile of column (x, z). */
    public NetherFloorTerrainProfiles.Column column(int x, int z) {
        if (!enabled) {
            return NetherFloorTerrainProfiles.Column.IDENTITY;
        }
        NetherFloorTerrainProfiles.Field field = fieldFor(x >> 4, z >> 4);
        if (field.allIdentity()) {
            return NetherFloorTerrainProfiles.Column.IDENTITY;
        }
        if (lastColumn == null || lastColumnX != x || lastColumnZ != z) {
            lastColumn = NetherFloorTerrainProfiles.Column.of(field.paramsAt(x, z, scratch), noises.roll, noises.pillar, x, z);
            lastColumnX = x;
            lastColumnZ = z;
        }
        return lastColumn;
    }

    private NetherFloorTerrainProfiles.Field fieldFor(int chunkX, int chunkZ) {
        long key = ChunkPos.asLong(chunkX, chunkZ);
        NetherFloorTerrainProfiles.Field field = fields.get(key);
        if (field == null) {
            if (fields.size() >= MAX_FIELDS) {
                fields.clear();
            }
            field = NetherFloorTerrainProfiles.forChunk(chunkX << 4, chunkZ << 4, this::profileOrdinalAt);
            fields.put(key, field);
        }
        return field;
    }

    private int profileOrdinalAt(int quartX, int quartZ) {
        return PROFILE_CACHE.get().profile(entry, quartX, quartZ);
    }

    /** The profile of the Nether biome that the overlay's Nether climate gives quart column (qx, qz). */
    public static NetherFloorTerrainProfiles.Profile profileAt(NetherFloorOverlayRegistry.Entry entry, int quartX, int quartZ) {
        return NetherFloorTerrainProfiles.Profile.byOrdinal(PROFILE_CACHE.get().profile(entry, quartX, quartZ));
    }

    /**
     * The Nether biome of a quart column. The Nether's temperature and vegetation noises have {@code y_scale} 0
     * and its other climate parameters are constant, so the quart Y does not matter; 0 is used.
     */
    static Holder<Biome> netherBiomeAt(NetherFloorOverlayRegistry.Entry entry, int quartX, int quartZ) {
        Climate.TargetPoint point = entry.netherRandomState().sampler().sample(quartX, 0, quartZ);
        return entry.netherPreset().value().parameters().findValue(point);
    }

    /** Which profile a biome uses; anything other than the five vanilla Nether biomes keeps the reference. */
    static NetherFloorTerrainProfiles.Profile profileOf(Holder<Biome> biome) {
        if (biome.is(Biomes.NETHER_WASTES)) {
            return NetherFloorTerrainProfiles.Profile.NETHER_WASTES;
        }
        if (biome.is(Biomes.CRIMSON_FOREST)) {
            return NetherFloorTerrainProfiles.Profile.CRIMSON_FOREST;
        }
        if (biome.is(Biomes.WARPED_FOREST)) {
            return NetherFloorTerrainProfiles.Profile.WARPED_FOREST;
        }
        if (biome.is(Biomes.SOUL_SAND_VALLEY)) {
            return NetherFloorTerrainProfiles.Profile.SOUL_SAND_VALLEY;
        }
        return NetherFloorTerrainProfiles.Profile.BASALT_DELTAS;
    }

    /** Seeded 2D noises for rolling floors and pillars, made once per Nether random state. */
    private record Noises(NetherFloorTerrainProfiles.Noise2D roll, NetherFloorTerrainProfiles.Noise2D pillar,
            NetherFloorTerrainProfiles.Noise3D rough) {
        static Noises create(RandomState state) {
            PositionalRandomFactory factory = state.getOrCreateRandomFactory(
                    ResourceLocation.fromNamespaceAndPath(NetherDepthsMod.MODID, "terrain_profiles"));
            NormalNoise roll = NormalNoise.create(factory.fromHashOf("roll"), new NormalNoise.NoiseParameters(-6, 1.0, 0.5));
            NormalNoise pillar = NormalNoise.create(factory.fromHashOf("pillar"), new NormalNoise.NoiseParameters(-3, 1.0, 0.5));
            NormalNoise rough = NormalNoise.create(factory.fromHashOf("rough"), new NormalNoise.NoiseParameters(-4, 1.0, 0.5, 0.25));
            return new Noises(
                    (x, z) -> roll.getValue(x, 0.0, z),
                    (x, z) -> pillar.getValue(x, 0.0, z),
                    (x, y, z) -> rough.getValue(x, y, z));
        }
    }

    private static final int CACHE_COLUMNS = 1 << 14;
    private static final ThreadLocal<ProfileCache> PROFILE_CACHE = ThreadLocal.withInitial(ProfileCache::new);

    /** Per-thread cache of recent quart-column profiles, cleared when another overlay is asked about. */
    private static final class ProfileCache {
        private RandomState state;
        private final LinkedHashMap<Long, Byte> columns = new LinkedHashMap<>(CACHE_COLUMNS * 4 / 3, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Long, Byte> eldest) {
                return size() > CACHE_COLUMNS;
            }
        };

        int profile(NetherFloorOverlayRegistry.Entry entry, int quartX, int quartZ) {
            if (entry.netherRandomState() != state) {
                columns.clear();
                state = entry.netherRandomState();
            }
            long key = ((long) quartX << 32) | (quartZ & 0xFFFFFFFFL);
            Byte cached = columns.get(key);
            if (cached != null) {
                return cached;
            }
            int ordinal = profileOf(netherBiomeAt(entry, quartX, quartZ)).ordinal();
            columns.put(key, (byte) ordinal);
            return ordinal;
        }
    }
}
