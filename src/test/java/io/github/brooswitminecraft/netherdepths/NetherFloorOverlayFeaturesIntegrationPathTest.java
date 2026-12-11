package io.github.brooswitminecraft.netherdepths;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MINECRAFT-632 review (self-review finding on 2da8357): the focused
 * contract/integration-path regression that finding asked for --
 * {@code NetherFloorOverlayFeaturesWriteGuardTest} already covers the pure
 * clip decision in isolation, and {@code NetherFloorOverlayFeaturesClipTest}
 * covers the {@code interceptingProxy} dispatch mechanism against a
 * synthetic, Minecraft-free interface -- but neither exercised
 * {@link NetherFloorOverlayFeatures#placeBelowBandFeatures} itself: that
 * it resolves and invokes {@code entry.oreQuartzNetherFeature()}
 * specifically (not some other feature), that it does so exactly once per
 * call, that the level handed to that one call is genuinely the write-
 * guarded wrapper {@link NetherFloorOverlayFeatures#featureGuardedLevel}
 * produces (not the raw level), that the computed origin matches the
 * chunk's own min block X/Z and the level's own real min build height, and
 * that the per-chunk seeding is genuinely deterministic -- not merely
 * documented as such.
 *
 * <p>This is made possible without booting the real engine by the
 * {@code FeaturePlacer} seam {@link NetherFloorOverlayFeatures} now
 * exposes package-visibly for exactly this purpose: production always uses
 * the real {@code placeWithBiomeCheck} call (unchanged, see that class's
 * own Javadoc on why a real {@code PlacedFeature#placeWithBiomeCheck} call
 * itself needs the real engine and is NOT exercised here), while this test
 * injects a recording fake in its place to observe everything else the
 * method does around that one call. No {@code PlacedFeature}/{@code
 * ConfiguredFeature} instance is ever constructed or dereferenced here --
 * only a placeholder {@link Holder#direct} wrapper, compared by identity.
 *
 * <p><b>What this does NOT cover</b> (needs the real engine): whether a
 * real {@code PlacedFeature#placeWithBiomeCheck} call for the real
 * registered {@code minecraft:ore_quartz_nether} feature actually succeeds
 * against a real {@code BiomeFilter}/{@code ChunkGenerator}, and whether
 * {@code ChunkGeneratorDecorationGuardMixin} itself is correctly woven at
 * real Mixin/ModLauncher boot time -- both remain Tayne's Zippy
 * verification, consistent with every other "needs the real engine" case
 * already documented across this ticket.
 */
class NetherFloorOverlayFeaturesIntegrationPathTest {

    private static final Holder<PlacedFeature> QUARTZ_FEATURE_PLACEHOLDER = Holder.direct(null);

    private record RecordedCall(
            Holder<PlacedFeature> feature, WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos pos) {
    }

    /** A bare, Minecraft-free-behavior {@link WorldGenLevel} stand-in: just enough for {@code getMinBuildHeight()}/{@code getSeed()}, nothing else is ever invoked by the method under test before the fake placer intercepts. */
    private static WorldGenLevel fakeLevel(int minBuildHeight, long seed) {
        InvocationHandler handler = (proxy, method, args) -> switch (method.getName()) {
            case "getMinBuildHeight" -> minBuildHeight;
            case "getSeed" -> seed;
            default -> throw new AssertionError(
                    "placeBelowBandFeatures must not call WorldGenLevel#" + method.getName()
                            + " before handing control to the injected FeaturePlacer");
        };
        return (WorldGenLevel) Proxy.newProxyInstance(
                WorldGenLevel.class.getClassLoader(), new Class<?>[] {WorldGenLevel.class}, handler);
    }

    private static NetherFloorOverlayRegistry.Entry fakeEntry() {
        return new NetherFloorOverlayRegistry.Entry(
                new NetherFloorOverworldPreset.Bounds(-64.0, 0.0), null, null, QUARTZ_FEATURE_PLACEHOLDER);
    }

    @Test
    void invokesTheEntrysOwnQuartzFeatureExactlyOnce() {
        WorldGenLevel level = fakeLevel(-64, 123L);
        ChunkPos chunkPos = new ChunkPos(3, 5);
        NetherFloorOverlayRegistry.Entry entry = fakeEntry();
        List<RecordedCall> calls = new ArrayList<>();

        invokeWithRecordingPlacer(level, chunkPos, entry, calls);

        assertEquals(1, calls.size(), "exactly one placement call per invocation");
        assertSame(QUARTZ_FEATURE_PLACEHOLDER, calls.get(0).feature(),
                "must invoke the Entry's own resolved quartz feature holder, not some other one");
    }

    @Test
    void placesAtTheChunksOwnOriginAndTheLevelsRealMinBuildHeight() {
        WorldGenLevel level = fakeLevel(-256, 7L);
        ChunkPos chunkPos = new ChunkPos(2, -1);
        NetherFloorOverlayRegistry.Entry entry = fakeEntry();
        List<RecordedCall> calls = new ArrayList<>();

        invokeWithRecordingPlacer(level, chunkPos, entry, calls);

        BlockPos pos = calls.get(0).pos();
        assertEquals(chunkPos.getMinBlockX(), pos.getX());
        assertEquals(chunkPos.getMinBlockZ(), pos.getZ());
        assertEquals(-256, pos.getY(), "must place at the ACTIVE level's own real minBuildHeight, never a hardcoded assumption");
    }

    @Test
    void theLevelHandedToThePlacerIsTheGuardedWrapperNotTheRawLevel() {
        WorldGenLevel level = fakeLevel(-64, 1L);
        ChunkPos chunkPos = new ChunkPos(0, 0);
        NetherFloorOverlayRegistry.Entry entry = fakeEntry();
        List<RecordedCall> calls = new ArrayList<>();

        invokeWithRecordingPlacer(level, chunkPos, entry, calls);

        assertNotSame(level, calls.get(0).level(),
                "placeBelowBandFeatures must pass the write-guarded wrapper, never the raw level, to the real placement call");
    }

    @Test
    void perChunkSeedingIsGenuinelyDeterministic() {
        // Two independent invocations against level/chunk inputs with the exact same seed and
        // origin must produce RandomSource instances that draw the identical sequence -- proving
        // the documented determinism claim empirically, not merely by reading the source.
        ChunkPos chunkPos = new ChunkPos(10, -4);
        NetherFloorOverlayRegistry.Entry entry = fakeEntry();

        List<RecordedCall> firstCalls = new ArrayList<>();
        invokeWithRecordingPlacer(fakeLevel(-64, 42L), chunkPos, entry, firstCalls);
        List<RecordedCall> secondCalls = new ArrayList<>();
        invokeWithRecordingPlacer(fakeLevel(-64, 42L), chunkPos, entry, secondCalls);

        RandomSource firstRandom = firstCalls.get(0).random();
        RandomSource secondRandom = secondCalls.get(0).random();
        for (int i = 0; i < 20; i++) {
            assertEquals(firstRandom.nextInt(1_000_000), secondRandom.nextInt(1_000_000),
                    "same level seed + same chunk origin must draw the identical deterministic sequence (draw #" + i + ")");
        }
    }

    @Test
    void aDifferentChunkOriginProducesADifferentDeterministicSequence() {
        NetherFloorOverlayRegistry.Entry entry = fakeEntry();

        List<RecordedCall> firstCalls = new ArrayList<>();
        invokeWithRecordingPlacer(fakeLevel(-64, 42L), new ChunkPos(10, -4), entry, firstCalls);
        List<RecordedCall> secondCalls = new ArrayList<>();
        invokeWithRecordingPlacer(fakeLevel(-64, 42L), new ChunkPos(11, -4), entry, secondCalls);

        RandomSource firstRandom = firstCalls.get(0).random();
        RandomSource secondRandom = secondCalls.get(0).random();
        assertTrue(firstRandom.nextInt(1_000_000) != secondRandom.nextInt(1_000_000)
                        || firstRandom.nextInt(1_000_000) != secondRandom.nextInt(1_000_000),
                "a different chunk origin must not deterministically collide onto the exact same draw sequence");
    }

    private static void invokeWithRecordingPlacer(
            WorldGenLevel level, ChunkPos chunkPos, NetherFloorOverlayRegistry.Entry entry, List<RecordedCall> calls) {
        NetherFloorOverlayFeatures.placeBelowBandFeatures(level, null, chunkPos, entry,
                (feature, guardedLevel, generator, random, pos) -> {
                    calls.add(new RecordedCall(feature, guardedLevel, generator, random, pos));
                    return true;
                });
    }
}
