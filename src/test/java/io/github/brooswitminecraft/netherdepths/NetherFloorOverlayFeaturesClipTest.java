package io.github.brooswitminecraft.netherdepths;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MINECRAFT-632 (John's review comment 58208): a "no-boot" check of the
 * write-clipping DISPATCH half of {@link
 * NetherFloorOverlayFeatures#featureGuardedLevel} -- that a rejected
 * {@code setBlock} call truly never reaches the delegate, and an allowed
 * one truly does -- driven against a throwaway, Minecraft-free interface
 * with a recording delegate, through the EXACT same {@link
 * NetherFloorGlowstoneHandler#interceptingProxy} mechanism {@link
 * NetherFloorOverlayFeatures#featureGuardedLevel} itself reuses (not a
 * reimplementation of it), the same way {@code
 * NetherFloorInterceptingProxyTest} already does for the glowstone guard.
 * {@code NetherFloorOverlayFeaturesWriteGuardTest} already covers the pure
 * accept/reject decision ({@code shouldAllowWrite}) in isolation; this
 * covers only the dispatch layer around it.
 *
 * <p>Unlike {@code NetherFloorGlowstoneHandler#seamGuardedLevel}'s own
 * guard (which first filters on block type, since its guarded level is
 * shared with vanilla's own broader decoration body), {@link
 * NetherFloorOverlayFeatures#featureGuardedLevel}'s predicate considers
 * every intercepted {@code setBlock} call -- this test's fake predicate
 * mirrors that: it never looks at a block-type argument at all, only a
 * destination Y and an already-known deep-dark flag/seam, matching the
 * real production predicate's own shape.
 *
 * <p><b>What this does NOT cover</b> (needs the real engine): whether
 * {@code featureGuardedLevel} itself extracts the right {@code BlockPos}/
 * destination biome from a real {@code WorldGenLevel#setBlock} call, and
 * whether {@code ChunkGeneratorDecorationGuardMixin} is actually wired up
 * to invoke {@code placeBelowBandFeatures} during real chunk generation.
 */
class NetherFloorOverlayFeaturesClipTest {

    /** Same tiny stand-in {@code NetherFloorInterceptingProxyTest} uses, generalized to carry a destination Y, a deep-dark flag, and (review 58214) an outside-generating-chunk flag instead of a glowstone flag. */
    private interface FakeWriter {
        boolean setBlock(int destinationY, boolean destinationIsDeepDark, boolean destinationOutsideGeneratingChunk, int flags);

        boolean otherMethod();
    }

    private static final class RecordingFakeWriter implements FakeWriter {
        boolean setBlockReached;
        boolean otherMethodReached;

        @Override
        public boolean setBlock(int destinationY, boolean destinationIsDeepDark, boolean destinationOutsideGeneratingChunk, int flags) {
            setBlockReached = true;
            return true;
        }

        @Override
        public boolean otherMethod() {
            otherMethodReached = true;
            return true;
        }
    }

    /** Same shape as {@code featureGuardedLevel}'s own predicate: reject unless {@code shouldAllowWrite} says yes for the injected seam. */
    private static java.util.function.Predicate<Object[]> rejectUnlessAllowed(double seam) {
        return args -> !NetherFloorOverlayFeatures.shouldAllowWrite((boolean) args[1], (boolean) args[2], (int) args[0], seam);
    }

    @Test
    void writeAtOrAboveSeamNeverReachesTheDelegate() {
        RecordingFakeWriter recorder = new RecordingFakeWriter();
        FakeWriter guarded = NetherFloorGlowstoneHandler.interceptingProxy(
                FakeWriter.class, recorder, "setBlock", rejectUnlessAllowed(10.0));

        boolean result = guarded.setBlock(20, false, false, 3); // not Deep Dark, inside the generating chunk, but at/above the injected seam

        assertFalse(result, "a rejected call's own return value must be false");
        assertFalse(recorder.setBlockReached, "the delegate must never be invoked for a clipped write");
    }

    @Test
    void writeIntoDeepDarkNeverReachesTheDelegateEvenBelowSeam() {
        RecordingFakeWriter recorder = new RecordingFakeWriter();
        FakeWriter guarded = NetherFloorGlowstoneHandler.interceptingProxy(
                FakeWriter.class, recorder, "setBlock", rejectUnlessAllowed(10.0));

        boolean result = guarded.setBlock(5, true, false, 3); // strictly below the injected seam, inside the generating chunk, but Deep Dark

        assertFalse(result, "Deep Dark must take precedence even on an otherwise-eligible write");
        assertFalse(recorder.setBlockReached, "the delegate must never be invoked for a Deep Dark destination");
    }

    @Test
    void writeStrictlyBelowSeamAndNotDeepDarkReachesTheDelegate() {
        RecordingFakeWriter recorder = new RecordingFakeWriter();
        FakeWriter guarded = NetherFloorGlowstoneHandler.interceptingProxy(
                FakeWriter.class, recorder, "setBlock", rejectUnlessAllowed(10.0));

        boolean result = guarded.setBlock(5, false, false, 3); // strictly below the injected seam, not Deep Dark, inside the generating chunk

        assertTrue(result, "an allowed call must return the real delegate's own result");
        assertTrue(recorder.setBlockReached, "the delegate must actually be invoked for an allowed write");
    }

    @Test
    void writeOutsideTheGeneratingChunkNeverReachesTheDelegateEvenBelowSeamAndNotDeepDark() {
        // MINECRAFT-632 review (comment 58214): the adjacent-chunk border control John asked for.
        RecordingFakeWriter recorder = new RecordingFakeWriter();
        FakeWriter guarded = NetherFloorGlowstoneHandler.interceptingProxy(
                FakeWriter.class, recorder, "setBlock", rejectUnlessAllowed(10.0));

        boolean result = guarded.setBlock(5, false, true, 3); // strictly below the injected seam, not Deep Dark, but OUTSIDE the generating chunk

        assertFalse(result, "a write outside the generating chunk must never reach the delegate, even when otherwise eligible");
        assertFalse(recorder.setBlockReached, "the delegate must never be invoked for a write into a neighboring chunk");
    }

    @Test
    void aDifferentInterceptedMethodNameNeverReachesThePredicateAtAll() {
        RecordingFakeWriter recorder = new RecordingFakeWriter();
        FakeWriter guarded = NetherFloorGlowstoneHandler.interceptingProxy(
                FakeWriter.class, recorder, "setBlock", args -> {
                    throw new AssertionError("predicate must never run for a call to a different method name");
                });

        guarded.otherMethod();

        assertTrue(recorder.otherMethodReached, "only the named intercepted method is ever evaluated against the predicate");
    }
}
