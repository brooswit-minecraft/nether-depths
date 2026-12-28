package io.github.brooswitminecraft.netherdepths;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.RandomState;

import java.util.BitSet;

/**
 * MINECRAFT-632 (John's follow-up, comment 58136): the actual below-band
 * terrain overwrite for the new Mixin-wired overlay -- the "thin glue"
 * convention this ticket asks for keeps the Mixin's {@code @Inject} method
 * itself to a one-line delegation into this plain, mixin-free class, so
 * the real decision logic stays unit-testable (see class Javadoc on
 * {@link #blockStateAt} below for what actually IS and is NOT unit-tested
 * here, and why).
 *
 * <p><b>What this reuses, deliberately, rather than reinventing:</b> the
 * seam height itself is {@link NetherFloorOverworldPreset#seamHeight(RandomState, int, int, NetherFloorOverworldPreset.Bounds)}
 * -- the EXACT same contour formula every other seam-relative system in
 * this mod already uses, sampled off the ACTIVE dimension's own
 * {@code RandomState} (so it tracks that dimension's own continentalness,
 * not some independent noise). Below the seam, the actual terrain shape
 * comes from a real, seed-correct Nether {@link RandomState}'s own
 * {@code router().finalDensity()} -- the genuine vanilla Nether terrain
 * density function, at a Y coordinate remapped so this band's own floor
 * lines up with Nether's own {@code min_y} (0) -- not an invented shape.
 *
 * <p><b>What is a deliberate, documented approximation, not a byte-exact
 * reproduction of vanilla's own pipeline (see the final ticket report for
 * why, and what remains unverified without a real boot):</b> real vanilla
 * terrain placement ({@code NoiseBasedChunkGenerator#doFill} via
 * {@code NoiseChunk#getInterpolatedState}) interpolates between noise
 * cells and additionally consults an {@link net.minecraft.world.level.levelgen.Aquifer}
 * for fluid placement; reproducing that exactly for an arbitrary active
 * dimension's own cell grid was judged disproportionate for this slice.
 * This instead samples Nether's own real {@code finalDensity} at the exact
 * block position (no cell interpolation) and classifies solid-vs-air
 * against {@code 0.390625} -- the same threshold vanilla's own
 * {@code NoiseChunk#computePreliminarySurfaceLevel} already uses for an
 * analogous "is this column solid here" decision against an
 * initial-density-style function, reused here rather than an invented
 * constant. No fluid (lava/water) placement is attempted below the band;
 * the gap this leaves (no lava pools where real Nether would have them) is
 * called out explicitly in the final report, not silently shipped as
 * "fully equivalent" to a real Nether floor.
 */
public final class NetherFloorOverlayTerrain {

    /**
     * Vanilla's own solidity threshold, reused directly from
     * {@code NoiseChunk#computePreliminarySurfaceLevel}'s
     * {@code initialDensityNoJaggedness.compute(...) > 0.390625} check --
     * see class Javadoc for why this specific vanilla constant, not an
     * invented one, is reused here for an analogous decision against a
     * different (but structurally similar) density function.
     */
    static final double SOLID_THRESHOLD = 0.390625;

    /**
     * MINECRAFT-632 review kickback (self-review-opus, comment 58277):
     * "Booswrit must provide a composition/interception route with
     * matched vanilla/FreeTerraForged proof, or obtain an explicit
     * waiver" for the above-band block-state divergence Tayne's Zippy
     * test found (comments 58268/58271). The investigated full fix --
     * deferring this class's entire carve-out from {@code fillFromNoise}'s
     * RETURN to AFTER {@code ChunkGenerator#applyBiomeDecoration}
     * completes -- does NOT hold: {@code minecraft:ore_quartz_nether}'s
     * own vanilla {@code OreConfiguration} (confirmed against this
     * environment's own decompiled {@code net.minecraft.data.worldgen.features.OreFeatures}
     * bootstrap, {@code ruletest3 = new BlockMatchTest(Blocks.NETHERRACK)})
     * requires the EXACT block it replaces to already be Netherrack --
     * not "any stone-like block" -- so a full defer would make
     * {@code NetherFloorOverlayFeatures#placeBelowBandFeatures} (review
     * 58208's own below-band native marker) find zero eligible targets
     * for almost every chunk, since the carve that produces Netherrack
     * would no longer have run before that placement call.
     *
     * <p>This is the smaller variant that DOES hold, confirmed against
     * {@code net.minecraft.world.level.levelgen.placement.EnvironmentScanPlacement}'s
     * own decompiled source and its registered vanilla usages
     * ({@code net.minecraft.data.worldgen.placement.CavePlacements}/{@code
     * CaveFeatures}, every Overworld-relevant one at {@code max_steps == 12},
     * e.g. {@code CavePlacements#LUSH_CAVES_CLAY}): the root cause Tayne's
     * test found is strictly a NEAR-SEAM phenomenon -- a scanning feature
     * whose origin lands at or above the seam can only ever walk down, and
     * only up to {@code max_steps} blocks before giving up (the loop body
     * itself, {@code for (i = 0; i < maxSteps; i++) { ... move(down); }}),
     * so it can only ever observe this overlay's own carved terrain when
     * its origin is within {@code max_steps} blocks of the seam. Carving
     * that thin near-seam slice is deferred to run AFTER
     * {@code applyBiomeDecoration} completes instead ({@link #applyMarginOverlay},
     * wired from {@code ChunkGeneratorDecorationGuardMixin}'s own new
     * {@code TAIL} injection) while the much larger DEEP region (farther
     * from the seam than any such scan could ever reach) is still carved
     * at the original {@code fillFromNoise} RETURN site ({@link #applyDeepOverlay},
     * unchanged timing) -- so {@code ore_quartz_nether}'s own Netherrack
     * dependency is still satisfied for the deep region, which is where
     * the overwhelming majority of its own {@code RANGE_10_10}-anchored
     * candidates land anyway. {@link #SEAM_SCAN_MARGIN} (32) is deliberately
     * NOT the one observed {@code max_steps} value (12) but
     * {@code EnvironmentScanPlacement}'s own CODEC-ENFORCED upper bound
     * ({@code Codec.intRange(1, 32)}) -- so this guarantee holds for every
     * conceivable vanilla or datapack-registered scanning feature using
     * this placement modifier, not merely the one Tayne's test happened to
     * observe.
     *
     * <p><b>What this does NOT claim to close</b> (see the final ticket
     * report for the full honest assessment): only divergence caused by
     * {@code EnvironmentScanPlacement}-style "scan through air for a
     * floor/ceiling" features near the seam. A decoration mechanism that
     * reads blocks far below the seam to decide something far above it --
     * none found in this investigation -- would not be covered.
     *
     * <p><b>MINECRAFT-632 follow-up (comment 58291):</b> an earlier
     * revision of this split ran {@code ore_quartz_nether}'s own placement
     * at {@code applyBiomeDecoration}'s {@code HEAD}, BEFORE this margin
     * carve (which only runs at {@code TAIL}) -- meaning a shallow band
     * ({@code depth <= SEAM_SCAN_MARGIN}, where {@link #marginSplitY}
     * collapses to {@link #firstOverlayY} for every column, so {@link
     * #applyDeepOverlay} carves NOTHING) left quartz with zero Netherrack
     * anywhere below the seam to target at the moment it ran -- a real
     * correctness bug (quartz positive failing entirely at shallow depth),
     * not merely a yield trade-off. Fixed by moving the quartz pass's own
     * call site to run AFTER this margin carve, both at {@code TAIL}
     * within the same {@code ChunkGeneratorDecorationGuardMixin} injection
     * (see that class's own Javadoc) -- quartz candidates landing in the
     * near-seam slice now find real Netherrack there too, at every
     * configured depth, with no reduced-yield trade-off remaining from
     * this mechanism.
     *
     * <p><b>MINECRAFT-632 follow-up (comment 58288's own identified second
     * gap, now closed by {@link NetherFloorOverlayBiomes#BIOME_ZOOM_MARGIN}):</b>
     * that separate biome-zoom margin is only {@code 5} blocks -- strictly
     * smaller than this {@code SEAM_SCAN_MARGIN} ({@code 32}) -- so the
     * thin {@code [seam - 5, seam)} slice where the biome now reads
     * "original" is always fully NESTED inside this class's own
     * {@code [seam - 32, seam)} near-seam slice, which {@link
     * #applyMarginOverlay} still carves unconditionally (Deep Dark aside)
     * AFTER decoration completes. This is deliberately left as-is, not
     * given a third cascading margin: by the time {@link
     * #applyMarginOverlay} runs, every decoration-time {@code BiomeFilter}
     * check (including this mod's own quartz pass) has already observed
     * the CORRECT biome there (the biome-zoom fix's entire purpose), so no
     * decoration-divergence bug survives in this slice -- what remains is
     * purely cosmetic: those 5 blocks end up with the operator's original
     * (non-Nether) biome tag sitting over Netherrack terrain, the same
     * category of accepted trade-off as the quartz-yield loss already
     * documented above, not a new correctness defect. Adding a matching
     * terrain-side margin here would mean checking the NEW biome (now
     * "original" in that slice) via {@code shouldPreserveOriginal} and
     * skipping the carve too -- straightforward in principle, but not
     * pursued in this pass: it would leave a biome-correct-but-terrain-odd
     * thin pocket of original terrain sitting directly on top of this
     * overlay's own Nether floor, trading one small cosmetic mismatch for
     * a different one, with no net correctness gain. See the final ticket
     * report/changelog for this explicit, deliberate judgment call.
     *
     * <p><b>MINECRAFT-632 live Zippy re-run at exact head (comment 58370,
     * John Winstead): a THIRD, previously-unconsidered divergence vector,
     * now closed by {@link #applyDeepOverlay}'s own heightmap-bypassing
     * write path (see that method's Javadoc).</b> The {@code
     * EnvironmentScanPlacement}/{@code max_steps} mechanism above is a
     * block-scan phenomenon; this one is a HEIGHTMAP phenomenon and has NO
     * {@code max_steps}-style bound at all -- confirmed directly against
     * this environment's own decompiled {@code net.minecraft.world.level.chunk.ProtoChunk#setBlockState}
     * (lines ~114-168): every {@code ChunkAccess#setBlockState} call,
     * including every block {@link #applyDeepOverlay} itself writes at ANY
     * depth, unconditionally loops {@code this.getPersistedStatus().heightmapsAfter()}
     * and calls {@code heightmap.update(...)} for each live type, regardless
     * of the {@code isMoving} parameter (that method body never references
     * it for this purpose). {@code Heightmap#update} (decompiled {@code
     * net.minecraft.world.level.levelgen.Heightmap}, lines ~74-96) can move
     * a column's recorded value DOWN, not just up: writing a non-opaque
     * (air) state at exactly the column's current recorded top-minus-one
     * triggers a full downward rescan that adopts whatever the new
     * topmost-opaque block now is. A write by {@link #applyDeepOverlay} far
     * below an ORDINARY column's real surface is a correctness no-op here
     * ({@code if (y <= i - 2) return false;} in that same method -- more
     * than one block below the current top never does anything), but for a
     * column whose real, UNCARVED vanilla terrain already has its
     * topmost-relevant block sitting at or within one block of this
     * carve's own write range (a deep ocean trench, a ravine, a natural
     * noise-driven subsurface void -- all ordinary, unremarkable vanilla
     * terrain shapes), the carve's write silently rewrites that column's
     * heightmap to a value {@code finalDensity}-derived, not vanilla's own,
     * EVEN THOUGH {@link #applyDeepOverlay} never writes at or above Y=0
     * itself.
     *
     * <p>Decisive because of WHEN this matters, confirmed against decompiled
     * {@code net.minecraft.world.level.chunk.status.ChunkStatus}/{@code
     * ChunkStep}/{@code ChunkStatusTasks}: {@link #applyDeepOverlay} runs
     * inside {@code fillFromNoise}'s own returned future, strictly BEFORE
     * {@code ChunkStep#completeChunkGeneration} ever advances
     * {@code chunk.getPersistedStatus()} to {@code NOISE} (that happens in
     * a {@code .thenApply} chained ONTO the already-resolved future this
     * carve itself runs inside of) -- so at the exact moment this carve
     * writes, {@code getPersistedStatus()} is still the PRIOR status
     * ({@code BIOMES} or earlier), and {@code ChunkStatus}'s own registration
     * (`EMPTY` through `SURFACE`) gives every one of those statuses the
     * SAME {@code heightmapsAfter()} set, {@code WORLDGEN_HEIGHTMAPS =
     * EnumSet.of(OCEAN_FLOOR_WG, WORLD_SURFACE_WG)} -- not the FINAL
     * {@code OCEAN_FLOOR}/{@code WORLD_SURFACE}/{@code MOTION_BLOCKING}/{@code
     * MOTION_BLOCKING_NO_LEAVES} types, which only become live from
     * {@code CARVERS} onward. Those exact two WG types are precisely what
     * {@code net.minecraft.data.worldgen.placement.PlacementUtils#HEIGHTMAP_TOP_SOLID}/{@code
     * HEIGHTMAP_WORLD_SURFACE} resolve to ({@code HeightmapPlacement.onHeightmap(OCEAN_FLOOR_WG)}/{@code
     * onHeightmap(WORLD_SURFACE_WG)}) -- and {@code
     * net.minecraft.data.worldgen.features.MiscOverworldFeatures#DISK_CLAY}'s
     * own registered {@code PlacedFeature} (confirmed in decompiled {@code
     * net.minecraft.data.worldgen.placement.MiscOverworldPlacements}) is
     * placed via EXACTLY {@code HEIGHTMAP_TOP_SOLID} -- the real, decoration-time,
     * HEIGHTMAP-anchored "clay near water" feature John's witness observed
     * (distinct from the already-fixed {@code EnvironmentScanPlacement}/
     * {@code CavePlacements#LUSH_CAVES_CLAY} mechanism), run during {@code
     * applyBiomeDecoration} (status still {@code CARVERS} at that point --
     * WG types are no longer re-primed, but DISK_CLAY reads whatever
     * incremental value {@link #applyDeepOverlay}'s own earlier writes left
     * in {@code OCEAN_FLOOR_WG} for that column). This reconciles John's
     * exact witness: clay placed at Y=0 where OFF confirms real deepslate,
     * basalt deltas (a real Nether biome, consistent with carved terrain)
     * visible at Y=-42 nearby, bedrock at Y=-64 untouched (outside this
     * carve's own write range and this mechanism both) -- a HEIGHTMAP-driven
     * divergence, not a new terrain-write-range bug: {@link #applyDeepOverlay}
     * truly never writes at or above Y=0 (confirmed again below), yet can
     * still change what a Y=0 decoration decision sees.
     *
     * <p><b>Why FINAL-type heightmaps (re-primed wholesale at the START of
     * {@code ChunkStatusTasks#generateFeatures}, confirmed in that
     * decompiled source: {@code Heightmap.primeHeightmaps(chunk,
     * EnumSet.of(MOTION_BLOCKING, MOTION_BLOCKING_NO_LEAVES, OCEAN_FLOOR,
     * WORLD_SURFACE))}, BEFORE {@code applyBiomeDecoration} is even called)
     * are deliberately NOT given the same treatment here:</b> that prime
     * call rescans this chunk's own ACTUAL block data directly (not any
     * heightmap field) -- it would observe this carve's real written blocks
     * regardless of what this fix does to the WG-type heightmap fields, so
     * protecting only those fields could not change its outcome either way.
     * No vanilla decoration placement found in this investigation anchors
     * on the FINAL types via {@code HeightmapPlacement} (every registered
     * vanilla usage found uses the WG variants specifically, for exactly
     * this "before decoration, not yet final" reason); the FINAL types
     * exist for post-decoration consumers (mob spawning, sea level,
     * structure/light calculations) that correctly WANT to see this
     * overlay's real terrain, not vanilla's original. Reconstructing a
     * "what FINAL would have been without this carve" value and feeding it
     * back into those consumers would be wrong, not merely unnecessary.
     *
     * <p><b>Why {@link #applyMarginOverlay} needs no equivalent change:</b>
     * it runs at {@code applyBiomeDecoration}'s own {@code TAIL} --
     * strictly after {@code CARVERS} has already completed for this chunk
     * (confirmed via the same {@code ChunkStep#completeChunkGeneration}
     * sequencing above), so {@code getPersistedStatus()} is already {@code
     * CARVERS} by the time it writes, meaning its own {@code
     * heightmapsAfter()} is already the FINAL set, not the WG set -- its
     * writes cannot touch {@code OCEAN_FLOOR_WG}/{@code WORLD_SURFACE_WG}
     * at all, and every decoration-time consumer of those WG types (DISK_CLAY
     * included) has already run and already recorded its placement by the
     * time {@link #applyMarginOverlay} fires, so there is nothing left for
     * it to retroactively corrupt. Its own updates to the FINAL types are
     * exactly the correct, desired behavior described above.
     */
    static final int SEAM_SCAN_MARGIN = 32;

    private NetherFloorOverlayTerrain() {
    }

    /**
     * The DEEP half of the carve: every block strictly below this chunk's
     * own local seam MINUS {@link #SEAM_SCAN_MARGIN} (per-column, via
     * {@code entry.bounds()}), i.e. everything far enough from the seam
     * that no {@code EnvironmentScanPlacement}-style feature could ever
     * observe it during decoration -- see this class's own Javadoc for why
     * that split exists. Called exactly once, from
     * {@code NoiseBasedChunkGeneratorOverlayMixin}'s thin {@code @Inject}
     * glue on {@code fillFromNoise}'s return value, strictly after
     * vanilla's own noise fill for this chunk has already completed (see
     * that mixin's Javadoc for why that ordering is guaranteed) -- this is
     * the SAME timing the original, now-renamed {@code applyOverlay} always
     * used; only the per-column upper bound changed.
     *
     * <p>Review 58147 (CHANGES_REQUESTED): below the seam this used to
     * overwrite every block unconditionally, discarding whatever real
     * fill vanilla's own generator already placed there. Per the same
     * Deep Dark precedence required on the biome side
     * ({@link NetherFloorOverlayBiomes#resolve}), a block must be left
     * alone wherever its own column/quart-cell is already Deep Dark.
     * That is checked here via {@code chunk.getNoiseBiome} rather than by
     * re-deriving the original resolver's own decision: {@code chunk}'s
     * biome storage is guaranteed already filled by the time this method
     * runs, because vanilla's own {@code ChunkStatus} registration orders
     * {@code BIOMES} strictly before {@code NOISE}
     * ({@code NOISE = register("noise", BIOMES, ...)}), and
     * {@code ChunkStatusTasks#generateBiomes}/{@code generateNoise} invoke
     * {@code NoiseBasedChunkGenerator#createBiomes}/{@code #fillFromNoise}
     * (this method's own caller) in exactly that same order for a given
     * chunk -- confirmed directly against this project's own decompiled
     * {@code ChunkStatus}/{@code ChunkStatusTasks}/{@code NoiseBasedChunkGenerator}
     * sources for Minecraft 1.21.1 (NeoForge 21.1.250). So by the time
     * this runs, {@code chunk}'s own biome storage already reflects
     * {@link NetherFloorOverlayBiomes}'s Deep-Dark-preserving decision for
     * this exact chunk, and reading it back via {@code getNoiseBiome} is
     * both correct and far cheaper than re-sampling the original resolver
     * a second time per block.
     *
     * <p><b>MINECRAFT-632 live Zippy re-run (comment 58370): this method's
     * own writes now deliberately bypass the engine's own incremental
     * heightmap-update loop entirely</b> -- see {@link #SEAM_SCAN_MARGIN}'s
     * own Javadoc for the full decompiled-source investigation. Routed
     * through {@link #overwriteColumnRange}'s {@code bypassHeightmaps = true}
     * path, which writes directly via {@code ChunkAccess#getSection}/{@code
     * LevelChunkSection#setBlockState} instead of {@code ChunkAccess#setBlockState}
     * -- the exact same section-level call vanilla's own {@code
     * ProtoChunk#setBlockState} already makes internally, just without the
     * heightmap (and light-engine, itself already a no-op before {@code
     * INITIALIZE_LIGHT}) bookkeeping layered on top of it. This makes this
     * carve's blocks permanently invisible to {@code OCEAN_FLOOR_WG}/{@code
     * WORLD_SURFACE_WG} -- the only two heightmap types live at this
     * method's own call time -- exactly matching what those heightmaps
     * would have reported against the operator's own original, uncarved
     * terrain, while the blocks themselves are still really placed for
     * everything that reads them directly (quartz, the margin carve's own
     * Deep-Dark check, a real boot's own rendering).
     */
    public static void applyDeepOverlay(
            NetherFloorOverlayRegistry.Entry entry, RandomState activeRandomState, BiomeSource biomeSource, ChunkAccess chunk) {
        carve(entry, activeRandomState, biomeSource, chunk, true);
    }

    /**
     * Where the finished carve sits in a chunk: its lowest carved Y and, per column
     * ({@code dz * 16 + dx}), the first Y above the carved range.
     */
    public record CarveResult(int firstCarvedY, int[] carveTops) {
    }

    /**
     * The NEAR-SEAM half of the carve: the thin {@link #SEAM_SCAN_MARGIN}-
     * wide slice immediately below the seam that {@link #applyDeepOverlay}
     * deliberately left untouched -- see this class's own Javadoc for why.
     * Called exactly once per chunk, from
     * {@code ChunkGeneratorDecorationGuardMixin}'s own {@code TAIL}
     * injection on {@code applyBiomeDecoration}, strictly AFTER vanilla's
     * own native decoration body (and this mod's own quartz-ore pass) have
     * already run for this chunk against this slice's STILL-ORIGINAL
     * terrain -- the entire point of deferring it this far.
     *
     * <p><b>MINECRAFT-632 live Zippy re-run (comment 58370): deliberately
     * NOT given {@link #applyDeepOverlay}'s own heightmap bypass</b> -- by
     * this method's own call time {@code chunk.getPersistedStatus()} is
     * already {@code CARVERS} (committed before {@code FEATURES}, which is
     * the status this method itself runs under), so its own {@code
     * heightmapsAfter()} is already the FINAL set ({@code OCEAN_FLOOR}/{@code
     * WORLD_SURFACE}/{@code MOTION_BLOCKING}/{@code MOTION_BLOCKING_NO_LEAVES}),
     * never the WG types any decoration-time {@code HeightmapPlacement}
     * reads from -- every such read already happened before this method's
     * own {@code TAIL} timing. Updating the FINAL types correctly, as
     * {@code ChunkAccess#setBlockState} already does unmodified, is the
     * right, desired behavior here: those types are consumed by
     * post-decoration machinery (mob spawning, light, structures) that
     * should see this overlay's real terrain. See {@link #SEAM_SCAN_MARGIN}'s
     * own Javadoc for the full investigation this rests on.
     */
    public static CarveResult applyMarginOverlay(
            NetherFloorOverlayRegistry.Entry entry, RandomState activeRandomState, BiomeSource biomeSource, ChunkAccess chunk) {
        return carve(entry, activeRandomState, biomeSource, chunk, false);
    }

    /**
     * Shared body of {@link #applyDeepOverlay} ({@code deep = true}: rows
     * {@code [firstCarvedY, marginSplitY)}, heightmaps bypassed) and
     * {@link #applyMarginOverlay} ({@code deep = false}: rows
     * {@code [marginSplitY, seamFloor)}, normal writes). Both ranges are cut
     * off at the smoothed carve top, which never rises above the real seam,
     * and both blend toward the original terrain near Deep Dark cells and
     * just below the carve top (see {@link NetherFloorBoundarySmoothing}).
     */
    private static CarveResult carve(
            NetherFloorOverlayRegistry.Entry entry, RandomState activeRandomState, BiomeSource biomeSource,
            ChunkAccess chunk, boolean deep) {
        ChunkPos chunkPos = chunk.getPos();
        int minY = chunk.getMinBuildHeight();
        int firstOverlayY = firstOverlayY(minY);
        int firstCarvedY = NetherFloorBoundarySmoothing.firstCarvedY(minY, firstOverlayY);
        NetherFloorProfiledDensity netherDensity = NetherFloorProfiledDensity.of(entry);
        NetherFloorBoundaryField field = NetherFloorBoundaryField.build(
                chunkPos, entry, activeRandomState, biomeSource, firstCarvedY, (int) Math.ceil(entry.bounds().upperY()));
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        BitSet carvedAir = NetherFloorFluidExposure.newCarvedAirSet(chunk.getHeight());
        // Blocks an overlay fortress already wrote here (the near-seam pass runs after structures).
        BitSet fortress = NetherFloorFortressWrites.of(chunk);
        int[] carveTops = new int[256];
        double[] carveTopsExact = new double[256];
        for (int dx = 0; dx < 16; dx++) {
            int x = chunkPos.getMinBlockX() + dx;
            for (int dz = 0; dz < 16; dz++) {
                int z = chunkPos.getMinBlockZ() + dz;
                double seam = NetherFloorOverworldPreset.seamHeight(activeRandomState, x, z, entry.bounds());
                int seamFloor = (int) Math.floor(seam);
                int marginSplit = marginSplitY(firstOverlayY, seamFloor);
                double carveTop = field.carveTop(x, z, seam);
                int carveTopFloor = Math.min(seamFloor, (int) Math.floor(carveTop));
                int from = deep ? firstCarvedY : Math.max(firstCarvedY, marginSplit);
                int to = deep ? Math.min(marginSplit, carveTopFloor) : carveTopFloor;
                carveTops[dz * 16 + dx] = carveTopFloor;
                carveTopsExact[dz * 16 + dx] = carveTop;
                if (from < to) {
                    // Per-biome terrain shape of this column (NetherFloorTerrainProfiles).
                    NetherFloorTerrainProfiles.Column column = netherDensity.column(x, z);
                    overwriteColumnRange(chunk, netherDensity, column, field, pos, x, z, from, to, carveTop, deep, carvedAir, fortress);
                }
            }
        }
        if (!deep && NetherFloorOverlayConfig.nativeLava()) {
            // Optional Nether lava sea, before the surface so floors next to it are measured as in the Nether.
            NetherFloorNativeLava.fillSea(chunk, entry, field, firstCarvedY, carveTops, carveTopsExact, fortress);
        }
        if (!deep && NetherFloorOverlayConfig.nativeSurface()) {
            // The whole carved column is final only after the near-seam pass, so surface it once, here.
            NetherFloorNetherSurface.apply(chunk, entry, firstCarvedY, carveTops);
        }
        NetherFloorFluidUpdates.scheduleWithinChunk(chunk, carvedAir);
        NetherFloorFluidUpdates.rememberNewEdgeAir(chunk, carvedAir);
        return new CarveResult(firstCarvedY, carveTops);
    }

    /**
     * Pure boundary arithmetic shared by {@link #applyDeepOverlay} (which
     * carves {@code [firstOverlayY, marginSplitY)}) and
     * {@link #applyMarginOverlay} (which carves
     * {@code [marginSplitY, seamFloor)}) for the same column -- isolated
     * from {@code ChunkAccess}/{@code RandomState} so the split point
     * itself is directly unit-testable, the same "reduce to primitives"
     * convention {@link #firstOverlayY} already established. Clamped to
     * never go below {@code firstOverlayY} itself: a seam close enough to
     * the dimension's own floor that {@link #SEAM_SCAN_MARGIN} would
     * otherwise reach past it is not an error -- it just means the deep
     * half carves nothing for that column and the margin half carves the
     * whole (necessarily short) below-seam range instead.
     */
    static int marginSplitY(int firstOverlayY, int seamFloor) {
        return Math.max(firstOverlayY, seamFloor - SEAM_SCAN_MARGIN);
    }

    /**
     * The actual per-column write loop shared by {@link #applyDeepOverlay}
     * and {@link #applyMarginOverlay} -- identical Deep-Dark-preservation
     * and block-selection logic either way, only the {@code [fromYInclusive,
     * toYExclusive)} range and {@code bypassHeightmaps} differ between the
     * two callers. {@code bypassHeightmaps} selects which of
     * {@link #writeBlock}'s two write paths is used for every block in
     * this range -- see {@link #applyDeepOverlay}/{@link #applyMarginOverlay}'s
     * own Javadoc, and {@link #SEAM_SCAN_MARGIN}'s, for why they differ.
     */
    private static void overwriteColumnRange(
            ChunkAccess chunk, NetherFloorProfiledDensity profiledDensity, NetherFloorTerrainProfiles.Column column,
            NetherFloorBoundaryField field, BlockPos.MutableBlockPos pos, int x, int z, int fromYInclusive, int toYExclusive,
            double carveTop, boolean bypassHeightmaps, BitSet carvedAir, BitSet fortress) {
        int minY = chunk.getMinBuildHeight();
        int quartX = QuartPos.fromBlock(x);
        int quartZ = QuartPos.fromBlock(z);
        int quartY = Integer.MIN_VALUE;
        boolean preserved = false;
        for (int y = fromYInclusive; y < toYExclusive; y++) {
            if (NetherFloorFortressWrites.wrote(fortress, minY, x, y, z)) {
                continue;
            }
            if (QuartPos.fromBlock(y) != quartY) {
                quartY = QuartPos.fromBlock(y);
                preserved = shouldPreserveOriginal(chunk.getNoiseBiome(quartX, quartY, quartZ));
            }
            if (preserved) {
                continue;
            }
            double weight = Math.max(
                    field.deepDarkWeight(x, y, z), NetherFloorBoundarySmoothing.seamBlendWeight(y, carveTop));
            if (weight >= 1.0) {
                // All original: blendedSolid gives back the original's solidity whatever the density, and
                // keepOriginal then leaves the block alone.
                continue;
            }
            pos.set(x, y, z);
            BlockState state;
            boolean originalWasAir;
            if (weight <= 0.0) {
                state = profiledDensity.solid(column, x, y, z) ? Blocks.NETHERRACK.defaultBlockState() : Blocks.AIR.defaultBlockState();
                originalWasAir = state.isAir() && chunk.getBlockState(pos).isAir();
            } else {
                BlockState original = chunk.getBlockState(pos);
                originalWasAir = original.isAir();
                boolean originalSolid = !original.isAir() && original.getFluidState().isEmpty();
                boolean solid = NetherFloorBoundarySmoothing.blendedSolid(
                        profiledDensity.density(column, x, y, z), SOLID_THRESHOLD, originalSolid, weight);
                if (NetherFloorBoundarySmoothing.keepOriginal(solid, originalSolid, weight)) {
                    continue;
                }
                state = solid ? Blocks.NETHERRACK.defaultBlockState() : Blocks.AIR.defaultBlockState();
            }
            writeBlock(chunk, pos, state, bypassHeightmaps);
            if (NetherFloorFluidExposure.newlyOpened(originalWasAir, state.isAir())) {
                // Recorded so newly exposed neighbouring fluids get a tick (NetherFloorFluidUpdates). Air written
                // over existing cave air opens nothing and is not recorded.
                carvedAir.set(NetherFloorFluidExposure.index(x & 15, y - minY, z & 15));
            }
        }
    }

    /**
     * MINECRAFT-632 live Zippy re-run (comment 58370): the actual two write
     * paths {@link #overwriteColumnRange} picks between. {@code
     * bypassHeightmaps = false} is just {@code ChunkAccess#setBlockState}
     * unchanged -- the same call this class always made. {@code
     * bypassHeightmaps = true} writes directly to the backing {@link
     * LevelChunkSection} instead, via {@code ChunkAccess#getSection}/{@code
     * #getSectionIndex} and {@link SectionPos#sectionRelative} -- the same
     * real, public vanilla API {@code ProtoChunk#setBlockState} itself
     * calls internally (confirmed in that decompiled source) -- which
     * updates the section's own block/fluid bookkeeping exactly as before
     * but skips BOTH of the two things {@code ChunkAccess#setBlockState}
     * layers on top of it: the light-engine notification (already
     * unconditionally skipped at this call's own generation stage, since
     * {@code chunk}'s light engine is not yet installed before {@code
     * INITIALIZE_LIGHT}) and, the actual point of this path, the
     * incremental heightmap-update loop over {@code
     * getPersistedStatus().heightmapsAfter()} -- see {@link
     * #SEAM_SCAN_MARGIN}'s own Javadoc for the full investigation this
     * bypass exists to fix. No heightmap snapshot/restore is needed: never
     * running the update in the first place is simpler and strictly
     * equivalent to "restore to the value it would have had," without any
     * risk of the restored value itself drifting from a correct
     * reconstruction.
     */
    private static void writeBlock(ChunkAccess chunk, BlockPos pos, BlockState state, boolean bypassHeightmaps) {
        if (!bypassHeightmaps) {
            chunk.setBlockState(pos, state, false);
            return;
        }
        int y = pos.getY();
        LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(y));
        section.setBlockState(
                SectionPos.sectionRelative(pos.getX()),
                SectionPos.sectionRelative(y),
                SectionPos.sectionRelative(pos.getZ()),
                state);
    }

    /**
     * MINECRAFT-632 review (comment 58268): the first Y this overlay is
     * ever allowed to overwrite -- one block above the dimension's own
     * actual floor, so vanilla's own sealed bedrock row at {@code
     * minBuildHeight} itself is never touched, no matter how deep the
     * local seam reaches. Pure and engine-free so the exclusion itself is
     * directly unit-testable without a real chunk -- see
     * {@code NetherFloorOverlayTerrainBedrockPreservationTest}.
     */
    static int firstOverlayY(int minBuildHeight) {
        return minBuildHeight + 1;
    }

    /**
     * Pure Deep-Dark-precedence check for the terrain side, isolated from
     * {@code ChunkAccess} so it is directly unit-testable with a fake
     * {@link Holder} the same way {@link NetherFloorOverlayBiomes#selectBelowSeamBiome}
     * is: {@code true} means "leave this block exactly as vanilla's own
     * fill already left it" (i.e. do not overwrite with Netherrack/air).
     * Delegates to {@link NetherFloorOverlayBiomes#isDeepDark} so biome
     * and terrain never drift onto two independently-written Deep Dark
     * checks.
     */
    static boolean shouldPreserveOriginal(Holder<Biome> biomeAtBlock) {
        return NetherFloorOverlayBiomes.isDeepDark(biomeAtBlock);
    }

    /**
     * Pure (given an already-constructed {@link DensityFunction}) per-block
     * decision: Netherrack if the real Nether {@code finalDensity} at this
     * position (Y remapped so {@code bandLowerY} lines up with Nether's own
     * {@code min_y} 0) is above vanilla's own {@link #SOLID_THRESHOLD}, air
     * otherwise. Not unit-tested directly against a real seeded
     * {@code DensityFunction} (that needs a real registry/{@code RandomState}
     * bootstrap -- see {@code NetherFloorSeamArithmeticTest}'s class
     * Javadoc on why this mod's pure tests avoid that); the Y-remapping
     * arithmetic itself has no such dependency and could be pulled out
     * further if a future slice wants to unit test it in isolation.
     */
    static BlockState blockStateAt(DensityFunction netherFinalDensity, int x, int y, int z, double bandLowerY) {
        double density = netherDensityAt(netherFinalDensity, x, y, z, bandLowerY);
        return density > SOLID_THRESHOLD ? Blocks.NETHERRACK.defaultBlockState() : Blocks.AIR.defaultBlockState();
    }

    /** Nether {@code final_density} at this position, with Y remapped as in {@link #blockStateAt}. */
    static double netherDensityAt(DensityFunction netherFinalDensity, int x, int y, int z, double bandLowerY) {
        return NetherFloorTerrainProfiles.referenceDensity(
                NetherFloorProfiledDensity.sampler(netherFinalDensity), x, y, z, bandLowerY);
    }

    /**
     * The band's density with per-biome terrain profiles applied ({@link NetherFloorProfiledDensity}), for the
     * structure fits that predict the carve. {@code bandLowerY} must be the density's own band lower Y; it is kept
     * so these call sites read like the reference overload above.
     */
    static double netherDensityAt(NetherFloorProfiledDensity density, int x, int y, int z, double bandLowerY) {
        return density.at(x, y, z);
    }
}
