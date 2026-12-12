package io.github.brooswitminecraft.netherdepths.mixin;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import javax.annotation.Nullable;
import java.util.function.Supplier;

/**
 * MINECRAFT-632 (John Winstead, comment 58493): replaces -- does not add
 * to -- the now-removed {@code NetherFloorOverlayTerrain} TRACE
 * instrumentation from commit 9050efe. That diagnostic could only ever
 * log THIS MOD'S OWN carve writes, which (confirmed again while removing
 * it: {@code NetherFloorOverlayTerrain#firstOverlayY}/{@code
 * applyMarginOverlay}'s own {@code seamFloor} bound) never write at or
 * above Y=0 under any configuration -- structurally incapable of
 * identifying who actually wrote the Y=0 clay block John's live Zippy
 * witness found (seed 500500500, vanilla Overworld, depth 64, overlay ON
 * clay / OFF deepslate at {@code (-99, 0, -144)}, Y=0 being the seam
 * itself). This replacement instead taps the one native mechanism that
 * sees EVERY feature/structure write during decoration, not just this
 * mod's own.
 *
 * <p><b>Why {@link WorldGenRegion}, confirmed directly against this
 * environment's own decompiled source:</b> {@code WorldGenRegion} is the
 * concrete {@code WorldGenLevel} vanilla's own
 * {@code ChunkGenerator#applyBiomeDecoration} passes to every placed
 * feature/structure's own {@code placeWithBiomeCheck}/{@code place} call,
 * and its {@code setBlock(BlockPos, BlockState, int, int)} (here, {@code
 * HEAD}) is the actual write path every one of those calls funnels
 * through ({@code ensureCanWrite} then {@code
 * chunkaccess.setBlockState(pos, state, false)}). Decompiled {@code
 * ChunkGenerator#applyBiomeDecoration} calls {@code
 * level.setCurrentlyGenerating(supplier1)} -- a description of the
 * specific {@code PlacedFeature}/structure about to be placed --
 * immediately before every single placement call, so at the exact
 * moment ANY feature writes a block via this method, {@code
 * WorldGenRegion}'s own {@code currentlyGenerating} field (already read
 * the same way, for the same "who is writing" purpose, by that class's
 * own {@code ensureCanWrite} crash-report path at line ~269) already
 * holds the receipt this ticket needs. No accessor/reflection is needed
 * to read it: Mixin merges an {@code @Inject} method's body directly
 * into the target class, so {@code this.currentlyGenerating} here is an
 * ordinary private-field access on the SAME class instance, exactly like
 * {@code ensureCanWrite}'s own existing read of it. {@code
 * WorldGenRegion} is a concrete, non-final class -- mixing into it
 * directly (rather than needing an interface/accessor-mixin detour) was
 * confirmed to work the same way this project's existing mixins already
 * mix into vanilla's own {@code ChunkGenerator}/{@code
 * NoiseBasedChunkGenerator}.
 *
 * <p><b>Gate, cheapest check first:</b> {@code LOGGER.isTraceEnabled()}
 * is checked BEFORE any position comparison runs, so this costs nothing
 * -- not even the two int comparisons below -- unless an operator
 * explicitly raises this class's log level for a targeted, disposable
 * retest. Once TRACE is confirmed on, the gate is a plain column match
 * ({@code x == WITNESS_X && z == WITNESS_Z}) plus a narrow Y window
 * ({@link #WITNESS_Y_MIN}..{@link #WITNESS_Y_MAX} inclusive, 7 blocks
 * centered on the witness's own Y=0) -- "the minimum matched origin
 * context needed," not a broad area: wide enough to catch a
 * `RandomOffsetPlacement`-style vertical nudge landing a block or two off
 * the exact reported Y, narrow enough that even a left-on-by-accident
 * TRACE level still only evaluates two cheap int comparisons per block
 * write anywhere else in the world and logs nothing for the overwhelming
 * majority of writes even within the witness's own chunk.
 *
 * <p>Logged when both checks pass: the chunk position, the exact
 * {@code (x, y, z)}, the incoming {@code state}, the block state ALREADY
 * THERE before this write (read cheaply off the same {@code
 * ChunkAccess} this method itself is about to write through -- no extra
 * chunk lookup), that chunk's own {@code getPersistedStatus()} at this
 * exact moment, and {@code currentlyGenerating == null ? "none" :
 * currentlyGenerating.get()} -- the actual receipt this ticket asked
 * for.
 *
 * <p><b>Attempt vs. first successful write (review 58501, John Winstead):</b>
 * the HEAD injection above fires on every CALL to {@code setBlock} for a
 * matching position, before {@code ensureCanWrite(pos)} has even run --
 * so by itself it is an "attempted write" log, not proof the write
 * actually landed ({@code ensureCanWrite} can return {@code false} for a
 * position outside this region's own writable area, in which case
 * {@code chunkaccess.setBlockState} is never reached at all). A second
 * {@code @Inject} at {@code RETURN} below, reading the same {@code
 * CallbackInfoReturnable<Boolean>}'s actual return value, distinguishes
 * this explicitly: {@code outcome=true} means this exact call really
 * reached {@code chunkaccess.setBlockState}; {@code outcome=false} means
 * {@code ensureCanWrite} rejected it and nothing was written. Matching a
 * HEAD "attempt" line with its RETURN "outcome" line by identical
 * {@code pos} (both fire on the same call) tells a reader of the trace
 * output exactly which logged attempt(s) actually produced the block
 * state later read back in-game -- the LAST {@code outcome=true} call for
 * this position before generation moves on to the next chunk status.
 *
 * <p><b>Safe feature-label extraction:</b> {@code currentlyGenerating.get()}
 * runs arbitrary code supplied by whichever feature/structure is
 * currently placing (ordinarily a cheap {@code Supplier<String>} built
 * from a registry key, per {@code ChunkGenerator#applyBiomeDecoration},
 * but not something this mixin controls) inside vanilla's own hot
 * generation path -- an uncaught exception here would corrupt that
 * chunk's generation, not just this diagnostic. Both logging call sites
 * below wrap the whole log line (including the {@code .get()} call) in a
 * {@code try/catch (Throwable)} that falls back to a fixed
 * {@code "<unavailable: " + throwable + ">"} label rather than ever
 * propagating out of this {@code @Inject} method.
 */
@Mixin(WorldGenRegion.class)
public abstract class WorldGenRegionWriteDiagnosticMixin {

    /**
     * Shadows {@code WorldGenRegion}'s own private {@code
     * currentlyGenerating} field (decompiled source, field around line
     * 77; set via {@code setCurrentlyGenerating}, read the same way by
     * that class's own {@code ensureCanWrite} crash-report path around
     * line 269) -- the actual "who is writing right now" receipt {@code
     * ChunkGenerator#applyBiomeDecoration} populates immediately before
     * every placed feature/structure's own placement call. A
     * {@code @Shadow} field, not a plain field access, because Mixin
     * only resolves an otherwise-private target-class field this way;
     * the body below reads it exactly like any ordinary field on this
     * same merged class.
     */
    @Shadow
    @Nullable
    private Supplier<String> currentlyGenerating;

    @Unique
    private static final Logger netherdepths$LOGGER = LogUtils.getLogger();

    /**
     * The witness column (John's live Zippy re-run, comment 58370/58493):
     * seed 500500500, vanilla Overworld, overlay ON at depth 64, {@code
     * (-99, 0, -144)}.
     */
    @Unique
    private static final int netherdepths$WITNESS_X = -99;

    @Unique
    private static final int netherdepths$WITNESS_Z = -144;

    /**
     * Narrow Y window around the witness's own Y=0 -- wide enough to
     * catch a small vertical placement-modifier offset (e.g.
     * {@code RandomOffsetPlacement}) landing the actual write a block or
     * two away from the reported Y, narrow enough to stay "the minimum
     * matched origin context needed" rather than a broad area scan.
     */
    @Unique
    private static final int netherdepths$WITNESS_Y_MIN = -3;

    @Unique
    private static final int netherdepths$WITNESS_Y_MAX = 3;

    @Inject(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z", at = @At("HEAD"))
    private void netherdepths$traceNativeWriteAttemptAtWitness(
            BlockPos pos, BlockState state, int flags, int recursionLeft, CallbackInfoReturnable<Boolean> cir) {
        if (!netherdepths$isWitnessPosition(pos)) {
            return;
        }
        try {
            WorldGenRegion self = (WorldGenRegion) (Object) this;
            ChunkAccess chunk = self.getChunk(pos);
            BlockState previous = chunk.getBlockState(pos);
            netherdepths$LOGGER.trace(
                    "netherdepths native-write ATTEMPT chunk=({},{}) pos=({},{},{}) incomingState={} previousState={} persistedStatus={} currentlyGenerating={}",
                    pos.getX() >> 4, pos.getZ() >> 4,
                    pos.getX(), pos.getY(), pos.getZ(),
                    state, previous, chunk.getPersistedStatus(),
                    netherdepths$describeCurrentlyGenerating());
        } catch (Throwable t) {
            netherdepths$LOGGER.trace("netherdepths native-write ATTEMPT logging failed pos={} error={}", pos, t.toString());
        }
    }

    /**
     * See this class's own Javadoc ("Attempt vs. first successful
     * write") -- fires on the SAME call as the HEAD injection above, so
     * matching {@code pos} across the two lines tells a reader whether
     * that attempt actually reached {@code chunkaccess.setBlockState}
     * ({@code outcome=true}) or was rejected by {@code ensureCanWrite}
     * before ever writing anything ({@code outcome=false}).
     */
    @Inject(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z", at = @At("RETURN"))
    private void netherdepths$traceNativeWriteOutcomeAtWitness(
            BlockPos pos, BlockState state, int flags, int recursionLeft, CallbackInfoReturnable<Boolean> cir) {
        if (!netherdepths$isWitnessPosition(pos)) {
            return;
        }
        try {
            netherdepths$LOGGER.trace(
                    "netherdepths native-write OUTCOME chunk=({},{}) pos=({},{},{}) incomingState={} outcome={} currentlyGenerating={}",
                    pos.getX() >> 4, pos.getZ() >> 4,
                    pos.getX(), pos.getY(), pos.getZ(),
                    state, cir.getReturnValue(),
                    netherdepths$describeCurrentlyGenerating());
        } catch (Throwable t) {
            netherdepths$LOGGER.trace("netherdepths native-write OUTCOME logging failed pos={} error={}", pos, t.toString());
        }
    }

    @Unique
    private boolean netherdepths$isWitnessPosition(BlockPos pos) {
        if (!netherdepths$LOGGER.isTraceEnabled()) {
            return false;
        }
        if (pos.getX() != netherdepths$WITNESS_X || pos.getZ() != netherdepths$WITNESS_Z) {
            return false;
        }
        int y = pos.getY();
        return y >= netherdepths$WITNESS_Y_MIN && y <= netherdepths$WITNESS_Y_MAX;
    }

    /**
     * Safe extraction (review 58501): {@code currentlyGenerating.get()}
     * runs feature-supplied code inside vanilla's own generation path, so
     * this never lets an exception out of this diagnostic -- any failure
     * becomes a fixed, descriptive fallback string instead.
     */
    @Unique
    private String netherdepths$describeCurrentlyGenerating() {
        Supplier<String> generating = this.currentlyGenerating;
        if (generating == null) {
            return "none";
        }
        try {
            return generating.get();
        } catch (Throwable t) {
            return "<unavailable: " + t + ">";
        }
    }
}
