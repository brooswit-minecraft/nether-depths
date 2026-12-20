package io.github.brooswitminecraft.netherdepths;

import com.mojang.logging.LogUtils;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.random.WeightedRandomList;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.StructureSpawnOverride;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;

/**
 * QA-only runtime smoke for the combined build (branch qa/runtime-smoke, never merged or shipped).
 *
 * <p>Boots the real game test server, whose Overworld this branch swaps to a vanilla noise Overworld (the
 * QA data override of {@code minecraft:flat}), with the overlay enabled for the Overworld by the CI job's
 * default config. It then loads a bounded 5 by 5 block of chunks away from the test structure and, at three
 * band heights in each, prints the real NeoForge MONSTER candidate list: the same two calls
 * {@code NaturalSpawner.mobsAt} makes (the biome or fortress list, then
 * {@code EventHooks.getPotentialSpawns}, which runs this mod's spawn handler). It writes nothing to the
 * world and touches no save outside the throwaway game test world.
 */
@GameTestHolder(NetherDepthsMod.MODID)
@PrefixGameTestTemplate(false)
public final class QaRuntimeSmokeGameTest {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int[] BAND_YS = {-24, -40, -56};

    private QaRuntimeSmokeGameTest() {
    }

    @GameTest(template = "qa_empty", timeoutTicks = 400)
    public static void monsterCandidateListsInTheBand(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        StructureManager structures = level.structureManager();
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        NetherFloorOverlayRegistry.Entry entry = NetherFloorOverlayRegistry.activeFor(generator);
        LOGGER.info("NDQA boot seed={} generator={} overlayActive={} band={} origin={}",
                level.getSeed(), generator.getClass().getName(), entry != null,
                entry == null ? "none" : entry.bounds().lowerY() + ".." + entry.bounds().upperY(), origin.toShortString());
        if (entry == null) {
            helper.fail("NDQA overlay is not active for the game test Overworld");
            return;
        }

        int baseChunkX = (origin.getX() >> 4) + 6;
        int baseChunkZ = (origin.getZ() >> 4) + 6;
        Map<String, String> firstListPerBiome = new LinkedHashMap<>();
        int samples = 0;
        int activeSamples = 0;
        int netherActive = 0;
        int padded = 0;
        for (int dx = 0; dx < 5; dx++) {
            for (int dz = 0; dz < 5; dz++) {
                int cx = baseChunkX + dx;
                int cz = baseChunkZ + dz;
                level.getChunk(cx, cz);
                for (int y : BAND_YS) {
                    BlockPos pos = new BlockPos((cx << 4) + 8, y, (cz << 4) + 8);
                    samples++;
                    boolean active = NetherFloorOverworldPreset.isActiveBelowZero(level, pos.getX(), pos.getY(), pos.getZ());
                    Holder<Biome> biome = level.getBiome(pos);
                    String biomeId = biome.unwrapKey().map(k -> k.location().toString()).orElse("?");
                    boolean nether = biome.is(BiomeTags.IS_NETHER);
                    WeightedRandomList<MobSpawnSettings.SpawnerData> before = baseList(level, structures, generator, pos, biome);
                    WeightedRandomList<MobSpawnSettings.SpawnerData> after =
                            EventHooks.getPotentialSpawns(level, MobCategory.MONSTER, pos, before);
                    String beforeText = describe(before.unwrap());
                    String afterText = describe(after.unwrap());
                    boolean changed = !beforeText.equals(afterText);
                    LOGGER.info("NDQA sample {} active={} biome={} deepDark={} candidates=[{}]{}",
                            pos.toShortString(), active, biomeId, NetherFloorOverlayBiomes.isDeepDark(biome), afterText,
                            changed ? " beforeHandler=[" + beforeText + "]" : "");
                    if (active) {
                        activeSamples++;
                        if (nether) {
                            netherActive++;
                            if (changed) {
                                padded++;
                            }
                        }
                        firstListPerBiome.putIfAbsent(biomeId, pos.toShortString() + " -> [" + afterText + "]"
                                + (changed ? " (handler added to [" + beforeText + "])" : ""));
                    }
                }
            }
        }
        firstListPerBiome.forEach((biomeId, list) -> LOGGER.info("NDQA biome {} first loaded MONSTER list at {}", biomeId, list));
        LOGGER.info("NDQA summary samples={} activeBelowSeam={} netherBiomeSamples={} netherListsChangedByHandler={} biomes={}",
                samples, activeSamples, netherActive, padded, firstListPerBiome.keySet());
        if (netherActive == 0) {
            helper.fail("NDQA no sampled band position below the seam was in a Nether biome");
            return;
        }
        if (padded > 0) {
            helper.fail("NDQA the spawn handler changed " + padded + " Nether-biome MONSTER lists");
            return;
        }
        helper.succeed();
    }

    /** The list NeoForge's patched {@code NaturalSpawner.mobsAt} hands to the event: fortress override, else biome. */
    private static WeightedRandomList<MobSpawnSettings.SpawnerData> baseList(
            ServerLevel level, StructureManager structures, ChunkGenerator generator, BlockPos pos, Holder<Biome> biome) {
        if (NaturalSpawner.isInNetherFortressBounds(pos, level, MobCategory.MONSTER, structures)) {
            StructureSpawnOverride override = structures.registryAccess().registryOrThrow(Registries.STRUCTURE)
                    .getOrThrow(BuiltinStructures.FORTRESS).spawnOverrides().get(MobCategory.MONSTER);
            if (override != null) {
                return override.spawns();
            }
        }
        return generator.getMobsAt(biome, structures, MobCategory.MONSTER, pos);
    }

    private static String describe(List<MobSpawnSettings.SpawnerData> list) {
        return list.stream()
                .map(d -> BuiltInRegistries.ENTITY_TYPE.getKey(d.type) + "*" + d.getWeight().asInt()
                        + "(" + d.minCount + "-" + d.maxCount + ")")
                .collect(Collectors.joining(", "));
    }
}
