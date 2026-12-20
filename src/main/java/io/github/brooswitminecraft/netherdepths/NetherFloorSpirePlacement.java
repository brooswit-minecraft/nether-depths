package io.github.brooswitminecraft.netherdepths;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Optional;
import net.minecraft.core.Vec3i;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadType;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacementType;

/**
 * Placement for the Nether Spire: one candidate chunk per square region of
 * {@code netherFloorOverlaySpireRegionChunks} chunks, and one roll per region against
 * {@code netherFloorOverlaySpireChance}, both from the world seed, the region and this structure set's
 * fixed {@code salt} ({@link NetherFloorSpireMath}).
 *
 * <p>It is a {@link RandomSpreadStructurePlacement} so vanilla's {@code /locate structure} walks it region by
 * region, as it walks any random spread, but the region size and the chance come from the overlay config
 * instead of the datapack, so the test override can be switched on without editing data. A region whose
 * candidate fails the spire's own checks simply has no spire: no other chunk of the region is ever a
 * candidate. {@code /locate} reports the centre of the candidate chunk (locate offset 8, 0, 8), which is the
 * spire's centre column.
 */
public final class NetherFloorSpirePlacement extends RandomSpreadStructurePlacement {

    public static final MapCodec<NetherFloorSpirePlacement> CODEC = RecordCodecBuilder.<NetherFloorSpirePlacement>mapCodec(instance -> instance.group(
                    ExtraCodecs.NON_NEGATIVE_INT.fieldOf("salt").forGetter(NetherFloorSpirePlacement::spireSalt))
            .apply(instance, NetherFloorSpirePlacement::new));

    private final int spireSalt;

    public NetherFloorSpirePlacement(int salt) {
        // Spacing and separation here are placeholders: both are read from the config on every call below.
        super(new Vec3i(8, 0, 8), StructurePlacement.FrequencyReductionMethod.DEFAULT, 1.0F, salt, Optional.empty(),
                2, 1, RandomSpreadType.LINEAR);
        this.spireSalt = salt;
    }

    public int spireSalt() {
        return spireSalt;
    }

    @Override
    public int spacing() {
        return NetherFloorSpireMath.spacing(NetherFloorOverlayConfig.spireRegionChunks());
    }

    @Override
    public int separation() {
        return NetherFloorSpireMath.separation(NetherFloorOverlayConfig.spireRegionChunks());
    }

    @Override
    public ChunkPos getPotentialStructureChunk(long seed, int chunkX, int chunkZ) {
        int regionChunks = NetherFloorOverlayConfig.spireRegionChunks();
        int rx = NetherFloorSpireMath.region(chunkX, regionChunks);
        int rz = NetherFloorSpireMath.region(chunkZ, regionChunks);
        return new ChunkPos(NetherFloorSpireMath.candidateChunkX(seed, spireSalt, rx, rz, regionChunks),
                NetherFloorSpireMath.candidateChunkZ(seed, spireSalt, rx, rz, regionChunks));
    }

    @Override
    public boolean applyAdditionalChunkRestrictions(int chunkX, int chunkZ, long seed) {
        if (!NetherFloorOverlayConfig.spire()) {
            return false;
        }
        int regionChunks = NetherFloorOverlayConfig.spireRegionChunks();
        return NetherFloorSpireMath.rollPasses(seed, spireSalt, NetherFloorSpireMath.region(chunkX, regionChunks),
                NetherFloorSpireMath.region(chunkZ, regionChunks), NetherFloorOverlayConfig.spireChance());
    }

    @Override
    public StructurePlacementType<?> type() {
        return ModStructureTypes.NETHER_FLOOR_SPIRE_PLACEMENT.get();
    }
}
