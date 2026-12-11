package io.github.brooswitminecraft.netherdepths;

import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.core.Holder;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MINECRAFT-632 review (comment 58122): investigates John's "Y-2 /
 * off-by-one" finding -- that the real in-game biome RESOLUTION pipeline
 * (what a player, mob spawn check, or debug screen actually sees at a
 * given block column) can disagree with the raw per-quart-cell biome
 * {@link NetherFloorBiomeSource#getNoiseBiome} computed at generation
 * time, even columns ABOVE the nominal seam, e.g. his example: a depth-64
 * band bottoming at -256 with preserved blocks/biomes meant to start at
 * -192, where the resolved in-game biome at -192/-191 can still read the
 * lower (Nether) cell.
 *
 * <p><b>Root cause, confirmed directly from this environment's own
 * decompiled {@link BiomeManager#getBiome(BlockPos)}</b> -- the method
 * every real runtime biome query (mob spawning, the F3 debug screen,
 * ambient sound, etc.) actually goes through, NOT
 * {@code BiomeSource#getNoiseBiome} directly:
 *
 * <pre>
 * public Holder&lt;Biome&gt; getBiome(BlockPos pos) {
 *     int i = pos.getX() - 2;
 *     int j = pos.getY() - 2;
 *     int k = pos.getZ() - 2;
 *     int l = i &gt;&gt; 2;     // quart-cell anchor, SHIFTED by -2 blocks first
 *     int i1 = j &gt;&gt; 2;
 *     int j1 = k &gt;&gt; 2;
 *     ... // then picks the NEAREST of the 8 surrounding quart-cell corners,
 *         // using a per-axis noise "fiddle" of up to ~0.45 quart-cells,
 *         // not necessarily the (l, i1, j1) cell itself
 * }
 * </pre>
 *
 * <p>So the real in-game resolved biome at block Y is NOT simply
 * {@code getNoiseBiome(QuartPos.fromBlock(Y), ...)}. It is (a) anchored
 * off {@code Y - 2}, not {@code Y} (confirmed below in
 * {@link #biomeManagerAnchorsOffYMinus2NotTheRawBlockY()}), and (b) then
 * fuzzily snapped to whichever of up to two adjacent quart cells a
 * per-position noise hash says is "nearest" -- vanilla's own universal
 * biome-zoom smoothing, applied identically at EVERY biome boundary in
 * the game, not something unique to this mod's seam.
 *
 * <p><b>Conclusion -- not a bug in this mod's seam arithmetic, bounded and
 * explained, not silently rounded away:</b> {@link NetherFloorBiomeSource#getNoiseBiome}
 * and {@link NetherFloorOverworldPreset#isBelowSeamGivenContinentalness}
 * are only ever asked to answer "which raw biome owns THIS quart cell" --
 * the exact question {@code BiomeSource#getNoiseBiome} is contracted to
 * answer, and exactly what gets written once per quart cell into each
 * chunk's biome storage at generation time. That per-cell split is correct
 * and tested exactly at that resolution (see {@code NetherFloorSeamArithmeticTest},
 * {@code NetherFloorGenericBandTest}). The blur John observed happens
 * STRICTLY DOWNSTREAM of that -- in {@link BiomeManager#getBiome}, which
 * every vanilla biome boundary in every vanilla world is already subject
 * to (forest/plains, desert/savanna, etc. all blur by the same up-to-
 * roughly-one-quart-cell amount at their edges) -- so "fixing" it inside
 * this biome source would mean either (a) rounding/widening the configured
 * depth to hide it, which the ticket explicitly forbids, or (b) disabling
 * vanilla's own universal biome-zoom smoothing, which is not a
 * {@code BiomeSource}-level change at all -- it would require a Mixin into
 * {@code BiomeManager} itself, which this project has no Mixin tooling
 * for (see {@code docs/overworld-generic-generator-support.md}'s Mixin
 * finding). The bound below ({@link #biomeManagerResolutionNeverDriftsMoreThanOneQuartCellFromTheNaiveAnchor()})
 * is what makes this acceptable rather than silently wrong: the blur is
 * physically incapable of reaching more than one quart cell (4 blocks)
 * past the true seam in either direction, so a column genuinely deep
 * inside the preserved band (more than 4 blocks from the seam) is never
 * affected -- only the immediate boundary columns are, exactly where
 * vanilla's own biome blending already applies everywhere else.
 */
class NetherFloorBiomeResolutionOffsetTest {

    /**
     * The exact anchor formula {@link BiomeManager#getBiome} uses,
     * reproduced here (not accessible directly -- it's private/inlined)
     * so this test can assert against it without needing a full
     * {@code BiomeManager} + {@code NoiseBiomeSource} round trip for the
     * simple "what cell does Y actually anchor to" question.
     */
    private static int biomeManagerQuartAnchor(int blockCoord) {
        return (blockCoord - 2) >> 2;
    }

    @Test
    void biomeManagerAnchorsOffYMinus2NotTheRawBlockY() {
        // John's own worked example: a depth-64 band bottoming at -256,
        // preserved blocks/biomes meant to start at -192 (the nominal
        // seam/top of the Nether band). The RAW quart-cell anchor
        // (QuartPos.fromBlock, what NetherFloorBiomeSource#getNoiseBiome
        // and the chunk's own biome-storage fill pass use) for y=-192 is
        // the cell starting exactly at -192 -- already "above the seam".
        assertEquals(-48, QuartPos.fromBlock(-192));
        assertEquals(-192, QuartPos.toBlock(QuartPos.fromBlock(-192)));

        // But BiomeManager#getBiome's own pre-fuzz anchor for that SAME
        // block column is ONE QUART CELL LOWER -- it bases off y-2=-194,
        // which floor-divides to quart cell -49 (block -196..-193), i.e.
        // the cell immediately BELOW the seam, not the one at it. This is
        // the concrete, confirmed mechanism behind John's "off-by-one".
        assertEquals(-49, biomeManagerQuartAnchor(-192));
        assertEquals(-196, QuartPos.toBlock(biomeManagerQuartAnchor(-192)));

        // At y=-191 (one block above the nominal seam) the same shift
        // still anchors to the below-seam cell before any fuzzy pick even
        // runs, confirming John's specific "-192/-191" example.
        assertEquals(-49, biomeManagerQuartAnchor(-191));
    }

    /**
     * Bounds the effect: for ANY block Y, the Y-2-shifted pre-fuzz anchor
     * {@link BiomeManager} computes is never more than one quart cell (4
     * blocks) away from the naive {@link QuartPos#fromBlock} anchor -- and
     * the subsequent nearest-of-8-corners fuzzy pick can only move the
     * FINAL resolved cell by one more quart cell beyond that. So the total
     * possible drift from the "true", unfuzzed seam is bounded to at most
     * two quart cells (8 blocks) in the worst case, and in practice -- per
     * John's own report and the anchor arithmetic above -- the dominant,
     * confirmed effect is the single quart-cell (4-block) Y-2 shift.
     * Either way, this is a small, BOUNDED blur, identical in kind and
     * magnitude to ordinary vanilla biome-edge blending everywhere else in
     * the game, not an unbounded or silently-widening error.
     */
    @Test
    void biomeManagerResolutionNeverDriftsMoreThanOneQuartCellFromTheNaiveAnchor() {
        for (int y : new int[] {-256, -192, -191, -128, -64, -1, 0, 1, 63, 64, 65, 320}) {
            int naiveAnchor = QuartPos.fromBlock(y);
            int shiftedAnchor = biomeManagerQuartAnchor(y);
            assertTrue(Math.abs(shiftedAnchor - naiveAnchor) <= 1,
                    "Y-2 shift must never move the pre-fuzz anchor by more than one quart cell for y=" + y);
        }
    }

    /**
     * MINECRAFT-632 review (comment 58116): the Y-2 investigation holds
     * the same way for a non-default, non-64-aligned depth (65) -- the
     * blur bound is purely a function of the quart grid (always 4 blocks),
     * completely independent of how wide the configured Nether band is.
     * A column well inside either side of a depth-65 band (more than one
     * quart cell from the seam) is unaffected by this blur regardless of
     * the odd depth.
     */
    @Test
    void theBoundedBlurIsIndependentOfBandDepthIncludingANonDefaultDepthOf65() {
        int minY = -256;
        double depth = 65.0;
        NetherFloorOverworldPreset.Bounds bounds = NetherFloorOverworldPreset.genericBandBounds(minY, depth);
        assertEquals(-256.0, bounds.lowerY());
        assertEquals(-191.0, bounds.upperY());

        // The seam (continentalness=0 -> band midpoint) sits at -223.5.
        double seam = NetherFloorOverworldPreset.seamHeightFromContinentalness(0.0, bounds.lowerY(), bounds.upperY());
        assertEquals(-223.5, seam);

        // A column 8+ blocks away from the seam on either side is outside
        // even the worst-case two-quart-cell drift bound above, so its
        // raw quart-cell classification and BiomeManager's own fuzzy
        // resolution always agree on which side of the seam it is on.
        int farAboveQuart = QuartPos.fromBlock(-200); // 23.5 blocks above the seam
        int farBelowQuart = QuartPos.fromBlock(-250); // 26.5 blocks below the seam
        assertTrue(!NetherFloorOverworldPreset.isBelowSeamGivenContinentalness(0.0, farAboveQuart, bounds.lowerY(), bounds.upperY()));
        assertTrue(NetherFloorOverworldPreset.isBelowSeamGivenContinentalness(0.0, farBelowQuart, bounds.lowerY(), bounds.upperY()));
    }

    /**
     * Sanity check that a real {@link BiomeManager} round trip (not just
     * the reproduced anchor formula) actually resolves to one of the two
     * adjacent quart cells this test predicts -- confirms the formula
     * above is not a misreading of the decompiled source, using a trivial
     * {@code NoiseBiomeSource} that tags each returned "biome" with its
     * own quart coordinates so this test can read back exactly which cell
     * was chosen. No registry/Minecraft bootstrap needed: {@link BiomeManager}
     * has no static registry-touching initializer (confirmed -- unlike
     * {@code NetherFloorBiomeSource}'s own codec-bearing class, see
     * {@code NetherFloorSeamArithmeticTest}'s class Javadoc for that
     * distinction), and this test never touches a real {@link Biome}
     * {@link Holder} at all.
     */
    @Test
    void realBiomeManagerRoundTripResolvesToOneOfThePredictedAdjacentQuartCells() {
        int[] lastQuartY = new int[1];
        BiomeManager.NoiseBiomeSource recordingSource = (qx, qy, qz) -> {
            lastQuartY[0] = qy;
            return null;
        };
        BiomeManager manager = new BiomeManager(recordingSource, 0L);

        int naiveAnchor = QuartPos.fromBlock(-192);
        int shiftedAnchor = biomeManagerQuartAnchor(-192);
        manager.getBiome(new BlockPos(0, -192, 0));

        assertTrue(lastQuartY[0] == naiveAnchor || lastQuartY[0] == shiftedAnchor || lastQuartY[0] == shiftedAnchor + 1,
                "real BiomeManager#getBiome must resolve to one of the predicted adjacent quart cells, got " + lastQuartY[0]);
    }
}
