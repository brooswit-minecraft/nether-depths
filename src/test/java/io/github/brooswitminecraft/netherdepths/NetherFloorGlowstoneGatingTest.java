package io.github.brooswitminecraft.netherdepths;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MINECRAFT-632 review follow-up (comment 58151): a "no-boot" check of
 * {@link NetherFloorGlowstoneHandler}'s durable pending-decoration state
 * machine -- plain JUnit, no {@code @GameTest}, no server, no
 * {@code ChunkAccess}/{@code ServerLevel}/registry dependency at all, same
 * shape as {@code NetherFloorBedrockSealStateTest} (which this exact
 * decision mirrors -- {@link NetherFloorGlowstoneHandler#shouldMarkPendingAndQueue}
 * is identical to {@link NetherFloorBedrockFloorHandler#shouldMarkPendingAndQueue}).
 *
 * <p>Exercises the full new/pending/already-decorated/no-retrofit matrix
 * described in the bug report, especially the case that was actually
 * broken before this fix: an OLD chunk that predates this handler ever
 * being active on its dimension (not new right now, durable pending flag
 * still at its default {@code false}) must never be enqueued or written.
 *
 * <p><b>What this does NOT cover</b> (needs the real engine): whether
 * {@code ChunkEvent.Load}/{@code ModAttachments}/{@code ServerLevel} wire
 * this pure decision up correctly in a real chunk-loading sequence, or
 * whether {@code decorate} itself actually flips the attachment back
 * to {@code false} after running. This only confirms the gating decision
 * itself is correct once the relevant booleans are already known.
 */
class NetherFloorGlowstoneGatingTest {

    @Test
    void freshlyGeneratedChunkAlwaysQueuesRegardlessOfExistingFlag() {
        // isNewChunk=true is the only moment a chunk is ever marked
        // pending -- the existing (always-default-false, for a genuinely
        // new chunk) flag value must not matter.
        assertTrue(NetherFloorGlowstoneHandler.shouldMarkPendingAndQueue(true, false));
        assertTrue(NetherFloorGlowstoneHandler.shouldMarkPendingAndQueue(true, true));
    }

    @Test
    void chunkWithAnInterruptedPendingDecorationIsRetriedOnItsNextLoad() {
        // A prior attempt was queued (isNewChunk fired once, flag set true)
        // but never completed -- unload or server stop before its one-
        // per-tick turn. The NEXT load of that same chunk is no longer
        // "new", but the durable flag is still true: this must still
        // queue a retry.
        assertTrue(NetherFloorGlowstoneHandler.shouldMarkPendingAndQueue(false, true));
    }

    /**
     * The exact regression this fix exists for: an old, pre-existing chunk
     * that predates this handler (or the generic overlay) ever being
     * active on its dimension. {@code isNewChunk} is false (it is not
     * being generated right now) and the durable pending flag is still at
     * its default {@code false} (this handler never previously touched
     * it). Before the fix, the handler read a plain "undecorated"
     * attachment -- also default {@code false} for this exact chunk --
     * and enqueued/wrote/{@code setUnsaved} it anyway. This must now be a
     * complete no-op decision.
     */
    @Test
    void oldPreExistingChunkIsNeverEnqueuedOrWritten() {
        assertFalse(NetherFloorGlowstoneHandler.shouldMarkPendingAndQueue(false, false));
    }

    @Test
    void alreadyDecoratedChunkWhoseFlagWasFlippedBackIsNeverTouchedOnALaterOrdinaryLoad() {
        // decorate() flips the durable flag back to false once decoration
        // has actually been applied -- an ordinary later load of that same
        // chunk (not new, not pending) must stay a no-op, same as the
        // pre-existing-chunk case above (same (false, false) inputs).
        assertFalse(NetherFloorGlowstoneHandler.shouldMarkPendingAndQueue(false, false));
    }

    @Test
    void overlayWorldsWithTheBandPassLeaveNewChunksToIt() {
        // Overlay world, band feature pass on: vanilla glowstone is placed at generation, the handler stays out.
        assertFalse(NetherFloorGlowstoneHandler.placesInNewChunks(false, true, true));
        // Band feature pass off: the handler still places, so the band keeps its glowstone.
        assertTrue(NetherFloorGlowstoneHandler.placesInNewChunks(false, true, false));
        // The preset and the biome-source route are unchanged.
        assertTrue(NetherFloorGlowstoneHandler.placesInNewChunks(true, false, true));
        assertTrue(NetherFloorGlowstoneHandler.placesInNewChunks(true, true, true));
        // A chunk already pending from before is still finished even when new chunks are not ours.
        assertTrue(NetherFloorGlowstoneHandler.shouldMarkPendingAndQueue(false, true));
        assertFalse(NetherFloorGlowstoneHandler.shouldMarkPendingAndQueue(false, false));
    }
}
