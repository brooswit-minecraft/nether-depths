bump: minor

### Added
- A true Nether-floor OVERLAY: a new, opt-in server config
  (`netherFloorOverlayDimensions`, `netherFloorOverlayDepth`) lets an
  operator enable a configurable bottom band on `minecraft:overworld`
  without picking any special World Type, dimension JSON, or
  chunk-generator subclass -- the operator's own already-selected
  generator, noise settings, and biome source are left completely
  untouched above the configured band. Implemented via two minimal
  Mixins into vanilla's own `NoiseBasedChunkGenerator`/`ChunkGenerator`
  (new Mixin tooling for this repo, wired through `neoforge.mods.toml`'s
  `[[mixins]]` table), overwriting terrain and biome selection strictly
  below the band's own seam for newly-generated chunks only, and
  extending the existing glowstone write-guard to vanilla Nether biomes'
  own native decoration for this path too.
- A separate, explicit, deterministic below-band NATIVE feature pass
  (`NetherFloorOverlayFeatures`), covering real vanilla Nether quartz ore
  (`minecraft:ore_quartz_nether`) as its first marker: one per-chunk
  `PlacedFeature#placeWithBiomeCheck` call (seeded via vanilla's own
  `WorldgenRandom#setDecorationSeed`, keyed off the real level seed and the
  chunk's own origin) against that feature's own placement-modifier chain.
  This sidesteps the generator-wide blocked decoration loop described
  below entirely instead of unblocking it, by calling the feature
  directly -- its own trailing `BiomeFilter` checks the real,
  per-position-resolved biome (already a real Nether biome below the seam
  via this overlay's own biome substitution), not the blocked index. A new
  write-time guard (`NetherFloorOverlayFeatures#featureGuardedLevel`,
  reusing `NetherFloorGlowstoneHandler#interceptingProxy`) clips every
  candidate write to strictly below that column's own local seam, with
  Deep Dark precedence preserved exactly as biome selection and terrain
  already guarantee -- needed because this feature's own height-range
  placement modifier is relative to the active dimension's full real
  build-height range, not this overlay's configured band. Wired into
  `ChunkGeneratorDecorationGuardMixin`'s `applyBiomeDecoration` injection
  (which already receives a real `WorldGenLevel`), not the terrain/biome
  mixin's `fillFromNoise` injection (which never does). A focused
  integration-path regression (`NetherFloorOverlayFeaturesIntegrationPathTest`,
  via an injectable `FeaturePlacer` seam production never uses) confirms
  the real `placeBelowBandFeatures` call resolves and invokes the Entry's
  own quartz feature exactly once, hands the real write-guarded level (not
  the raw one) to that call, computes the origin from the chunk's own
  position and the level's real `minBuildHeight`, and that the per-chunk
  seeding is genuinely deterministic across repeated calls with the same
  inputs -- not merely documented as such.
- `NetherFloorOverlayFeatures#featureGuardedLevel` also rejects any write
  outside the chunk actually being generated right now (review 58214):
  `ore_quartz_nether`'s own `InSquarePlacement` modifier can spread a
  candidate write into a neighboring chunk whose own new-chunk provenance
  this guard has no way to establish -- unlike `NetherFloorGlowstoneHandler`
  (protected by a separate durable pending-flag/`ChunkEvent.Load` gate),
  this write-time guard is quartz's only retrofit protection, so for this
  first bounded pass a write outside the generating chunk is rejected
  outright rather than trusted.
- `NetherFloorOverlayRegistry`'s own `minecraft:ore_quartz_nether` key is
  now covered by a focused no-boot registry-lookup contract
  (`NetherFloorOverlayRegistryLookupContractTest`), and
  `ChunkGeneratorDecorationGuardMixin`'s own registry-lookup/null-check/
  delegate dispatch for the quartz feature pass is extracted into a plain,
  independently-tested method (`NetherFloorOverlayFeatures#dispatch`,
  `NetherFloorOverlayFeaturesDispatchTest`) instead of living untested
  inside the Mixin's own `@Inject` body.
- A fail-safe bounds check (`NetherFloorOverworldPreset#isSafeOverlayBand`):
  an invalid or out-of-range band (non-positive depth, inverted bounds, or
  a band that doesn't fit the active dimension's real height) now disables
  the overlay for that dimension (logged once) instead of applying a
  divergent seam.

### Fixed
- `NetherFloorOverlayTerrain#applyOverlay` no longer overwrites the active
  dimension's own sealed bedrock row at its actual floor (`minBuildHeight`)
  -- confirmed by a real disposable Zippy test (comment 58268) that
  21,504/79,616 Y=floor cells across 311 matched interior chunks had
  become Netherrack where vanilla's own fill, with the overlay off, left
  solid bedrock. The overlay's below-seam write loop now starts one block
  above the floor (`NetherFloorOverlayTerrain#firstOverlayY`), leaving
  vanilla's own sealed floor completely untouched regardless of how deep
  the local seam reaches.
- The overlay's own opt-in config (`NetherFloorOverlayConfig`) now registers
  under an explicit, unique file name instead of colliding with
  `NetherFloorBoundaryConfig`'s own default-derived SERVER-type config
  file, which crashed the loader on startup with a "config file conflict"
  error whenever both specs were registered (review 58182).
- `NetherFloorGlowstoneHandler` no longer enqueues, marks, or writes an
  old chunk that predates this mod/overlay ever being active on its
  dimension -- first-time decoration work is now gated to a genuine
  `ChunkEvent.Load#isNewChunk()` event (or an already-pending retry this
  handler itself marked), mirroring `NetherFloorBedrockFloorHandler`'s own
  durable-pending pattern (review 58151).
- Live seam-height helpers used directly by glowstone placement, mob
  spawning, and zombification now resolve the same validated bounds
  (including the active overlay's real configured depth) generation
  itself uses, instead of silently assuming the default 64-block depth
  for every live caller (review 58151).
- The overlay's own band (`NetherFloorOverlayRegistry#prime`) no longer
  routes through `NetherFloorOverworldPreset#bandBoundsFor`, which
  deliberately defers to the UNRELATED legacy `NetherFloorBoundaryConfig`
  TOML whenever the active dimension's `(minY, depth)` happens to equal
  `(-64, 64)` -- a vanilla Overworld overlay left at its own default depth
  could previously have silently inherited whatever band an operator
  customized for the legacy preset alone. The overlay now always derives
  its band purely from its own configured depth via `genericBandBounds`
  (review 58204).
- The above-band block-state divergence Tayne's Zippy test found (comments
  58268/58271) and review 58277 (self-review-opus kickback) rejected as an
  acceptable documented limitation is now genuinely closed for its
  confirmed root cause: `EnvironmentScanPlacement`-based native decoration
  (e.g. `CavePlacements#LUSH_CAVES_CLAY`) scanning down through air near
  the seam for a solid floor. `NetherFloorOverlayTerrain`'s terrain carve
  is now split in two -- the DEEP region (farther from the seam than any
  `EnvironmentScanPlacement` feature could ever reach, confirmed against
  its own decompiled source and its own CODEC-enforced `max_steps` upper
  bound of 32) still carves at the original `fillFromNoise` RETURN timing
  (`applyDeepOverlay`), while a thin `SEAM_SCAN_MARGIN`-wide (32 blocks)
  slice immediately below the seam is deferred to a new
  `ChunkGeneratorDecorationGuardMixin` injection at `applyBiomeDecoration`'s
  own `TAIL` (`applyMarginOverlay`), running strictly AFTER vanilla's own
  native decoration (and this mod's own quartz-ore pass) have already
  completed for that chunk against this slice's still-original terrain.
  A full defer of the ENTIRE carve to after decoration (the first
  hypothesis investigated) was confirmed NOT to work:
  `minecraft:ore_quartz_nether`'s own vanilla `OreConfiguration` requires
  the block it replaces to already be Netherrack specifically
  (`BlockMatchTest(Blocks.NETHERRACK)`, confirmed against this
  environment's own decompiled `OreFeatures` bootstrap), so a full defer
  would starve that review-58208-required feature of eligible targets
  almost everywhere below the band. The narrower near-seam-only defer
  keeps the deep region's Netherrack available for quartz placement while
  still letting decoration run against original terrain wherever an
  `EnvironmentScanPlacement`-style scan could actually reach. One small,
  accepted trade-off: `ore_quartz_nether` candidates landing inside the
  deferred near-seam slice itself find no Netherrack there during
  decoration and simply don't place (reduced yield in a thin band, not a
  correctness regression). As with every other claim on this ticket, the
  real proof is Tayne's own paired-seed Zippy re-run against both vanilla
  and FreeTerraForged; this fix is backed by decompiled-source evidence
  for the mechanism, not a live boot.
- A SECOND, independent root cause behind the same above-band divergence
  (comment 58288's own follow-up, John's 58281 point, confirmed
  independently against this environment's own decompiled
  `net.minecraft.world.level.biome.BiomeManager`): `BiomeFilter` -- gating
  nearly every vanilla-placed feature, including this mod's own quartz
  pass -- never queries this overlay's biome override directly; it goes
  through `LevelReader#getBiome(BlockPos) -> BiomeManager#getBiome`, which
  fuzzily "zooms" between a query position's own quart cell and one of two
  adjacent quart cells per axis (seed-dependent, codec-free, a fixed
  engine constant). Because this overlay's biome override creates a hard
  Nether/original discontinuity exactly at the seam, a `BiomeFilter` check
  at a position strictly above the seam could still land on the
  Nether-substituted neighbor within the zoom's reach and get a wrong
  (suppressed or substituted) placement decision -- entirely independent
  of the terrain-timing mechanism above, since the biome override happens
  unconditionally at `BIOMES` status regardless of when any terrain carve
  runs.
  Derived the exact structural bound directly from `BiomeManager#getBiome`'s
  own fixed arithmetic (`pos.getY() - 2`, `>> 2`, two Y-axis quart
  candidates `i1`/`i1 + 1`): the lower candidate's own block anchor can
  land up to exactly 5 blocks below the query position (`i1`'s anchor
  ranges over `[yQuery - 5, yQuery - 2]`), and this bound is tight/exact,
  not an estimate -- a margin of 4 provably fails the exact case
  `yQuery == seam`, `seam mod 4 == 1`. New
  `NetherFloorOverlayBiomes.BIOME_ZOOM_MARGIN` (5) mirrors the terrain
  fix's deep/near-seam split applied to biome selection instead:
  `NetherFloorOverlayBiomes#resolve` now keeps the operator's own original
  biome (not just above the seam, but also) within the thin
  `[seam - 5, seam)` margin slice immediately below it, so no hard
  discontinuity ever sits within the zoom's structural reach of an
  above-seam query. Deep Dark precedence is unaffected: the margin slice
  returns the real `originalBiome` unconditionally (same as the existing
  above-seam path), so Deep Dark wherever the operator's own biome source
  already legitimately placed it is preserved exactly as before, and the
  existing `selectBelowSeamBiome` Deep-Dark check is only reached for the
  genuinely-deep-Nether zone, unchanged.
  Two accepted, documented trade-offs, smaller in scope than the gap they
  close: (1) `NetherFloorOverlayTerrain`'s own near-seam carve
  (`applyMarginOverlay`, 32-block margin, strictly larger than and nesting
  this new 5-block biome margin) still unconditionally carves this thin
  slice into Netherrack/air after decoration completes, so those 5 blocks
  end up with the operator's original (non-Nether) biome tag sitting over
  Netherrack terrain -- purely cosmetic (every decoration-time
  `BiomeFilter` check has already observed the correct biome there by the
  time that carve runs, so no decoration-divergence bug survives), not
  given a third cascading terrain margin in this pass; (2) this also
  further narrows the "really Nether" biome zone the quartz pass's own
  `BiomeFilter` relies on by this same 5 blocks -- a further small
  reduction in an already-thin-band quartz yield, not a correctness bug.
- Review comment 58291 found a real correctness bug in the deep/near-seam
  carve split above: at a shallow configured band (`depth <=
  SEAM_SCAN_MARGIN`, 32), the deep carve (`applyDeepOverlay`) carves
  nothing at all, so the quartz-ore pass -- which ran at
  `applyBiomeDecoration`'s `HEAD`, before the near-seam margin carve
  (`applyMarginOverlay`, `TAIL`) had run -- found zero Netherrack anywhere
  below the seam to target, failing the quartz-positive requirement
  entirely at shallow depth (not merely a yield trade-off). Fixed by
  moving the quartz pass's own call site to run immediately after the
  margin carve, both now in the same `TAIL` injection
  (`ChunkGeneratorDecorationGuardMixin#netherdepths$applySeamMarginOverlayThenQuartz`)
  in explicit statement order -- vanilla's own native decoration has
  already fully run by `TAIL` regardless, so this only changes when THIS
  mod's own quartz pass runs relative to its own carve, never reintroducing
  the near-seam decoration-scan divergence the split exists to prevent.
  Quartz coverage in the near-seam slice now strictly improves (every
  candidate there has real Netherrack to target) at every configured
  depth; no yield trade-off remains from this specific mechanism.
- A THIRD, independent root cause behind the same above-band divergence
  family, found by a LIVE Zippy re-run at exact head 680e4f5 (comment
  58370, John Winstead): `minecraft:disk_clay` (registered via
  `PlacementUtils#HEIGHTMAP_TOP_SOLID` = `HeightmapPlacement.onHeightmap(OCEAN_FLOOR_WG)`,
  confirmed against decompiled `net.minecraft.data.worldgen.placement.MiscOverworldPlacements`/
  `features.MiscOverworldFeatures`) placed clay at Y=0 where a read-only
  decode of the matched OFF chunk confirmed real deepslate -- even though
  `NetherFloorOverlayTerrain#applyDeepOverlay`/`applyMarginOverlay` never
  write at or above Y=0 under any configuration. Root-caused to a THIRD
  mechanism, unrelated to `EnvironmentScanPlacement`'s `max_steps` bound
  or `BiomeManager`'s zoom, and with NO such bound at all: confirmed
  directly against decompiled `net.minecraft.world.level.chunk.ProtoChunk#setBlockState`
  that every `ChunkAccess#setBlockState` call unconditionally loops
  `getPersistedStatus().heightmapsAfter()` and updates each live
  `Heightmap`, and confirmed against decompiled `Heightmap#update` that a
  write can move a column's recorded heightmap value DOWN (not just up)
  when it lands at/above the column's own current recorded top. Confirmed
  against decompiled `ChunkStatus`/`ChunkStep`/`ChunkStatusTasks` that
  `applyDeepOverlay`'s own call time (inside `fillFromNoise`'s returned
  future, strictly before that chunk's status is ever advanced to `NOISE`)
  leaves `OCEAN_FLOOR_WG`/`WORLD_SURFACE_WG` -- exactly DISK_CLAY's own
  anchor type -- live and incrementally updated by every write, for any
  column whose real, uncarved terrain already has its topmost-relevant
  block within reach of the carve's own write range (a deep trench,
  ravine, or natural subsurface void -- ordinary vanilla terrain shapes,
  not an edge case). Fixed by giving `applyDeepOverlay`'s own writes a
  heightmap-bypassing write path (`NetherFloorOverlayTerrain#writeBlock`,
  `bypassHeightmaps = true`): writes go directly through
  `ChunkAccess#getSection`/`LevelChunkSection#setBlockState` -- the same
  real, public section-level call `ProtoChunk#setBlockState` itself makes
  internally -- instead of through `ChunkAccess#setBlockState`, which
  skips the heightmap-update loop (and the light-engine notification,
  already unconditionally a no-op at this call's own generation stage)
  entirely, making this carve's own blocks permanently invisible to
  `OCEAN_FLOOR_WG`/`WORLD_SURFACE_WG` while still really placed for
  everything that reads blocks directly. `applyMarginOverlay` is
  deliberately NOT given this same bypass: by its own `TAIL`-of-
  `applyBiomeDecoration` call time the chunk's status is already `CARVERS`,
  so its own live heightmap set is already the FINAL types
  (`OCEAN_FLOOR`/`WORLD_SURFACE`/`MOTION_BLOCKING`/`MOTION_BLOCKING_NO_LEAVES`),
  never the WG types any decoration-time `HeightmapPlacement` reads from
  -- every such read has already happened by then, and those FINAL types
  are correctly, desirably updated to reflect this overlay's real terrain
  for post-decoration consumers (mob spawning, light, structures). The
  FINAL types' own wholesale re-prime at the very start of
  `ChunkStatusTasks#generateFeatures` (confirmed in that decompiled
  source, running before `applyBiomeDecoration` and thus before
  `applyMarginOverlay` too) rescans this chunk's own actual block data
  directly, not any heightmap field, so it is unaffected by (and
  unfixable via) either heightmap-field change -- no vanilla decoration
  placement found in this investigation anchors on a FINAL type via
  `HeightmapPlacement` in the first place. New no-boot regression:
  `NetherFloorOverlayTerrainHeightmapBypassTest`, asserting against the
  real vanilla `Heightmap.Types` enum (no registry bootstrap needed) that
  the two types this fix protects are exactly the two types the engine
  itself classifies as WORLDGEN-only (`keepAfterWorldgen() == false`).

### Investigation (no fix shipped)
- A live disposable Zippy re-run at exact head bcd6225 (seed 500500500,
  vanilla Overworld, depth 64) found YET ANOTHER reproducible above-band
  divergence surviving all three previously-fixed mechanisms: at
  `(-99, 0, -144)`, overlay ON reads clay, overlay OFF reads deepslate
  (both report biome "lush caves"; bedrock at `(-99,-64,-144)` correct in
  both); a broader 5-chunk comparison found ~0.78% of above-band block
  states differing (ores, rock/clay, cave vegetation, spruce), with no
  biome differences and no Nether-block leakage above the band. Bounded
  investigation (no boot available in this environment; decompiled-source
  reading only), scoped to confirm/refute one specific hypothesis and
  ship diagnostics -- explicitly NOT authorized to ship a speculative
  margin-width change without a live trace proving the mechanism:
  - The specific hypothesis investigated -- that `CavePlacements#LUSH_CAVES_CLAY`'s
    `EnvironmentScanPlacement` scan (candidate Y anywhere in
    `[bottom, 256]` via `PlacementUtils#RANGE_BOTTOM_TO_MAX_TERRAIN_HEIGHT`,
    a plain uniform `HeightRangePlacement`, confirmed NOT heightmap-anchored)
    scans down into this overlay's own `applyMarginOverlay` zone
    (`[marginSplitY, seamFloor)`, `[-32, 0)` for this exact witness) before
    that zone has been carved -- does NOT hold under careful timing
    analysis: `applyMarginOverlay` runs at `applyBiomeDecoration`'s own
    `TAIL`, strictly AFTER vanilla's native decoration body (including
    `LUSH_CAVES_CLAY`) has already run; at scan time the margin zone,
    like the seam block itself (`Y=0`, never written by either carve
    under any configuration), is still untouched, original terrain,
    bit-identical between ON and OFF. This witness's own geometry was
    checked explicitly: `marginSplitY(-63, 0) = -32`, so the scan's
    found-solid position (`Y=-1`, implied by `RandomOffsetPlacement.vertical(+1)`
    placing clay at `Y=0`) sits inside the margin zone, which is
    unmodified at native-decoration time either way.
  - Checked, and refuted, the RNG-divergence alternative the hypothesis
    also asked about: confirmed directly against decompiled
    `ChunkGenerator#applyBiomeDecoration` that `WorldgenRandom#setFeatureSeed(decorationSeed, globalFeatureIndex, step)`
    is called fresh immediately before every single placed feature's own
    placement call, fully reseeding the RNG from values intrinsic to that
    feature alone (the decoration seed, that feature's own fixed global
    index in `ChunkGenerator#featuresPerStep`, and the step) -- never
    accumulated across features or dependent on which OTHER features ran
    before it. `NetherFloorOverlayTerrain`'s own carve uses only
    `DensityFunction#compute` (no `RandomSource` at all, confirmed by
    reading `blockStateAt`), and nothing in this mod touches vanilla's
    decoration `WorldgenRandom` before or during the native decoration
    body (`applyMarginOverlay`/quartz dispatch both run at `TAIL`, after
    that body has already finished). So `LUSH_CAVES_CLAY`'s own candidate
    draws for a given chunk are provably bit-identical ON vs OFF.
  - A genuinely new, confirmed-from-source structural fact surfaced during
    this reading, NOT previously documented on this ticket and not fully
    explaining this exact witness either: `ChunkGenerator#applyBiomeDecoration`
    builds its per-chunk decoration feature-inclusion set by scanning
    EVERY `LevelChunkSection` (the chunk's entire height, not just near
    the seam) across a 3x3-chunk neighborhood, collecting every biome
    present anywhere in that volume. Since this overlay substitutes real
    Nether biomes below the seam, that collected set genuinely differs
    between ON and OFF for the same chunk (and, via the 3x3 neighborhood,
    for its neighbors' own decoration passes too) -- but each feature's
    own seed/RNG draws remain independent of that set's contents (see
    above), so this changes only WHICH features are even considered, not
    how an already-included feature behaves. Flagged here as a
    real, source-confirmed divergence vector worth a future look, not
    claimed as this witness's root cause.
  - Net conclusion: **inconclusive, needs a live trace** -- the specific
    scan-into-margin-zone mechanism this task asked to check does not
    hold for this witness's own timing/geometry, and RNG sharing is ruled
    out by source, but no alternative mechanism in this pass fully
    reconciles "decoration-time content at the scanned positions is
    provably identical between ON and OFF" with "the live Zippy run
    observed a real difference in the feature's own outcome." Per this
    ticket owner's explicit instruction, no margin-width or other
    speculative terrain change is shipped without a live trace actually
    showing which specific read diverges and when.
  - A first diagnostic pass (`NetherFloorOverlayTerrain`, TRACE-gated
    logging of this mod's own carve writes) was added to an earlier
    revision of this entry, then REPLACED here (John Winstead, comment
    58493) rather than kept or added to: it could only ever log this
    mod's OWN below-seam writes (`applyDeepOverlay`/`applyMarginOverlay`,
    both strictly below Y=0 under every configuration), and this witness
    is a block written AT Y=0 itself -- the seam -- which neither carve
    pass ever touches. That diagnostic was structurally incapable of
    identifying the actual writer and has been removed in full, not left
    alongside the replacement below.
  - Its replacement (`WorldGenRegionWriteDiagnosticMixin`, new) instead
    taps vanilla's own native "who is writing right now" mechanism:
    `ChunkGenerator#applyBiomeDecoration` calls `WorldGenRegion#setCurrentlyGenerating`
    with a description of the specific placed feature/structure
    immediately before every single placement call, and every one of
    those placements writes through `WorldGenRegion#setBlock` -- so a
    Mixin `@Inject` at that method's own `HEAD` can read
    `WorldGenRegion`'s own `currentlyGenerating` field (shadowed, the
    same field that class's own `ensureCanWrite` crash-report path
    already reads) at the exact moment of any native write, not just
    this mod's own. Gated, cheapest check first, so it costs nothing
    unless explicitly enabled: `Logger#isTraceEnabled()` is checked
    before any position comparison runs; once TRACE is on, a plain
    column match against the witness `(x=-99, z=-144)` plus a narrow
    `[-3, 3]` Y window around the witness's own Y=0 (wide enough to
    catch a small vertical placement-modifier offset, narrow enough to
    stay the minimum matched origin context needed) gates the actual
    log line -- two cheap int comparisons per block write everywhere
    else in the world even if TRACE is left on by accident. When both
    checks pass, logs: the chunk position, the exact `(x,y,z)`, the
    incoming block state, the block state already there before the
    write (read off the same `ChunkAccess`, no extra lookup), that
    chunk's own `getPersistedStatus()` at that exact moment, and
    `currentlyGenerating` (or `"none"` if unset) -- the actual
    native-write receipt this ticket asked for. Intended for exactly one
    more disposable Zippy re-run against this witness, not as a
    permanent feature. No mechanism is claimed confirmed by adding this
    diagnostic -- this remains an open investigation; only the
    diagnostic itself changed.
  - Review refinement (comment 58501, John Winstead), applied to the same
    `WorldGenRegionWriteDiagnosticMixin` before any test build used it:
    the original single `HEAD` injection logged every CALL to `setBlock`
    for a matching position, which is an "attempted write," not proof a
    write actually landed -- `ensureCanWrite(pos)` runs AFTER that `HEAD`
    point and can return `false`, in which case `chunkaccess.setBlockState`
    is never reached. A second `@Inject` at `RETURN`, reading the same
    `CallbackInfoReturnable<Boolean>`'s real return value, now logs an
    explicit `outcome=true/false` line for the same call (matched by
    identical `pos`), so a trace reader can tell which logged attempt(s)
    actually produced the block state read back in-game. Also hardened:
    `currentlyGenerating.get()` runs a `Supplier<String>` supplied by
    whichever feature/structure is currently placing -- code this mod
    does not control, inside vanilla's own hot generation path -- so both
    log call sites now wrap that extraction (and the whole log line) in
    `try/catch (Throwable)`, falling back to a fixed
    `"<unavailable: ...>"` label rather than ever letting an exception
    escape this diagnostic and corrupt real chunk generation.

### Known limitation
- A FOURTH above-band divergence, found by John's live Zippy re-run at
  exact head b31b33c with the diagnostic-only mixin applied (comment
  58520), parked here rather than given another speculative fix, per
  explicit instruction ("no more boots" for this investigation; do a
  bounded no-boot source check, then report the smallest fix or
  recommend parking it): at `(-99, 0, -144)`, overlay ON's saved chunk
  shows clay CONTINUOUSLY from `Y=-3` to `Y=3` (7 blocks); the matched
  OFF save shows deepslate `Y=-3..0` and clay `Y=1..3` (3 blocks) --
  same lush caves biome both sides, bedrock intact at `Y=-64`. The
  replacement diagnostic mixin (`WorldGenRegionWriteDiagnosticMixin`)
  stayed silent on this run -- production NeoForge's own logging setup
  overwrote the launcher's log XML before TRACE could be captured for
  this specific logger, so no first-writer receipt was obtained; no
  further boots are being requested for this investigation.
  - Ruled out, confirmed directly from decompiled source:
    `minecraft:disk_clay` (`Feature.DISK`, `DiskConfiguration`) -- its
    own registered `target` predicate is
    `BlockPredicate.matchesBlocks(List.of(Blocks.DIRT, Blocks.CLAY))`,
    which never matches deepslate, so it cannot be the feature
    replacing deepslate with clay here regardless of any heightmap
    question. (This also means the bcd6225 heightmap-bypass fix, aimed
    at exactly this feature, was never going to touch this particular
    witness -- consistent with Tayne's repeated finding that the
    witness survived that fix.)
  - Identified, also confirmed from decompiled source: the real
    responsible feature is `minecraft:lush_caves_clay`
    (`Feature.RANDOM_BOOLEAN_SELECTOR` between `clay_with_dripleaves`
    and `clay_pool_with_dripleaves`, both `VegetationPatchConfiguration`/
    `VegetationPatchFeature` or `WaterloggedVegetationPatchFeature`).
    Read `VegetationPatchFeature#placeGroundPatch`/`placeGround`
    directly: each application finds a "floor" via a bounded air-then-
    solid scan (`verticalRange`, 2 or 5 depending on which of the two
    sub-features), then digs DOWNWARD from that floor a FIXED number of
    blocks (`depth = ConstantInt.of(3)` for both, plus at most one more
    via `extraBottomBlockChance = 0.8F`) -- so a single application can
    place AT MOST 4 clay blocks, never 7. The observed 7-block column
    cannot be one application; it requires either two independently-
    originated applications landing on overlapping columns, or a
    terrain-content difference at one application's own floor-finding/
    validity check -- and distinguishing those needs to see the actual
    candidate origins and real block content at this exact seed/column,
    which requires a live trace, not source reading.
  - A structural fact that reopens an assumption several earlier passes
    on this ticket made without checking it: `NetherFloorOverworldPreset#seamHeight`
    is NOT a flat plane at the configured depth's nominal boundary --
    confirmed directly in that class's own `seamHeightFromContinentalness`:
    `Mth.lerp((clamp(continentalness, -1, 1) + 1) * 0.5, lowerY, upperY)`,
    sampling the REAL `continentalness` density function per column. For
    this witness's depth-64 config (`lowerY=-64`, `upperY=0`), the local
    seam for THIS specific column could sit anywhere in `[-64, 0]`
    depending on local continentalness -- NOT necessarily at `Y=0`. Every
    margin/deep-carve-boundary reasoning on this ticket so far (including
    this entry's own earlier ones) implicitly assumed a seam near `Y=0`
    for worked examples; the ACTUAL per-column seam, and therefore the
    real `marginSplitY`/deep-zone boundary for this exact column, is not
    determinable from source alone -- it requires evaluating the real
    noise function for this seed, which this environment cannot do
    without booting.
  - **Recommendation: park this as a known limitation**, not ship
    another speculative fix. Unlike the three previously-confirmed
    mechanisms (`EnvironmentScanPlacement` margin, `BiomeManager` zoom,
    heightmap corruption), this one has no small, source-verifiable
    correction available without either a live trace (ruled out for
    this investigation) or evaluating the real per-column seam height
    for this seed (also effectively requires booting). In scope, it
    matches the character of the already-accepted near-seam trade-offs
    on this ticket: one native decoration feature, one extra patch-
    depth-sized layer (at most ~4 blocks per the feature's own hard
    cap), immediately adjacent to the band's own fluctuating edge -- not
    a systemic leak and not Nether-block content appearing where it
    shouldn't (the opposite: native content persisting slightly further
    than native-only generation would place it). If this needs to be
    closed later, the next concrete step is a live, instrumented trace
    specifically at this feature's own candidate-origin and floor-
    finding calls (not another general write-receipt mixin), or
    accepting it as documented.
- Native per-biome decoration exclusive to real Nether biomes still does
  not occur below the band via vanilla's OWN generator-wide decoration
  loop under the new generic overlay specifically (the original
  `nether_floor_overworld` preset is unaffected). Vanilla's chunk
  generator builds its entire feature-selection machinery
  (`ChunkGenerator#featuresPerStep`, and `applyBiomeDecoration`'s own
  `set.retainAll(biomeSource.possibleBiomes())`) from the generator's
  real, DECLARED `BiomeSource#possibleBiomes()` -- which this overlay
  deliberately never replaces (that's the whole point: the operator's own
  selected generator/biome source stay untouched). Since a vanilla
  Overworld's own biome source never declares any Nether biome as
  possible, Nether-exclusive features are never assigned a slot in that
  machinery at all, and are additionally stripped from each chunk's own
  candidate-biome set before the per-biome feature loop runs. No small,
  below-band-only correction to THAT generator-wide machinery exists: the
  only way to make it select Nether features would be to amend
  `BiomeSource#possibleBiomes()` itself, which is also consulted by
  structure-placement eligibility and locate-biome/structure-search
  machinery well above the band, so doing so would not stay scoped to
  below the band (review 58204). Review comment 58208 asked for -- and the
  "Added" section above now covers -- a SEPARATE, explicit, deterministic
  path around that specific blocked loop, starting with one native marker
  (`minecraft:ore_quartz_nether`); this limitation entry now describes only
  the generator-wide loop itself, not every native feature's
  reachability. Other native Nether-exclusive features (e.g.
  `glowstone_extra`) remain unreachable below the band until given the
  same explicit treatment. This mod's own pre-existing explicit direct
  placement (`NetherFloorGlowstoneHandler`'s `Feature.GLOWSTONE_BLOB` call)
  and the Deep-Dark-preserving terrain/biome substitution itself were
  already, and remain, unaffected by any of this.
- ~~A real disposable Zippy test (comments 58268/58271) found above-band
  block states could diverge from the operator's own original generator
  (e.g. `lush_caves_clay`/redstone ore) despite above-band biome selection
  matching exactly, root-caused to `EnvironmentScanPlacement`-based
  decoration scanning into this overlay's own rewritten sub-surface
  terrain near the seam.~~ Fixed above (review 58277's kickback): this is
  no longer an open limitation for that confirmed mechanism -- see the
  "Fixed" entry above for the deep/near-seam carve split that closes it.
  ~~A second, independent root cause behind the same divergence (comment
  58288/John's 58281 point): `BiomeManager#getBiome`'s own zoom could
  observe this overlay's hard biome discontinuity at the seam from an
  above-seam query.~~ Also fixed above: the `BIOME_ZOOM_MARGIN` split.
  ~~A THIRD, independent root cause (comment 58370, found by a LIVE Zippy
  re-run at exact head 680e4f5, which had already shipped both fixes
  above and was rejected anyway): `ChunkAccess#setBlockState`'s own
  unconditional heightmap-update loop let `applyDeepOverlay`'s below-seam
  writes silently corrupt `OCEAN_FLOOR_WG`/`WORLD_SURFACE_WG` for any
  column whose real terrain already reached into the carve's range,
  feeding a wrong Y into `minecraft:disk_clay` and any other
  `HeightmapPlacement`-on-a-WG-type decoration feature.~~ Also fixed
  above: `applyDeepOverlay`'s own heightmap-bypassing write path.
  **Honest assessment, corrected from this changelog's own prior wording:**
  this entry previously read as though the Zippy-observed above-band
  divergence was fully closed once the `EnvironmentScanPlacement` and
  `BiomeManager`-zoom mechanisms were fixed. A live re-run at that exact
  head (680e4f5) showed that framing was premature -- a third,
  independent mechanism (the heightmap one just above) was still live and
  producing a real, witnessed divergence at that same head. Three
  confirmed root causes are now fixed, each with decompiled-source
  evidence and no-boot unit tests for the pure arithmetic/classification
  involved. This is still NOT claimed as a byte-exact, 100%-closed
  guarantee, for reasons that have not changed in kind across any of
  these passes: (a) none of the three fixes has yet been re-validated by
  Tayne's own live, paired-seed Zippy re-run against vanilla and
  FreeTerraForged -- every claim here rests on decompiled-source
  derivation and unit tests, not a real boot, and this exact category of
  gap (a mechanism this investigation did not find) is precisely how the
  heightmap mechanism itself was missed in the prior pass; (b) a
  decoration/placement mechanism with a structural reach none of these
  three investigations found would not be covered by any of the three
  fixes; (c) two small, deliberately accepted, documented trade-offs
  remain by design, not by oversight: a thin 5-block slice just below the
  seam now has the operator's original biome tag sitting over this
  overlay's own Netherrack terrain (cosmetic only -- decoration has
  already observed the correct biome there before that terrain is
  carved), and quartz-ore yield is further (slightly) reduced in that
  same thin slice. Still true, and unrelated to any of the three
  terrain/biome fixes: the generator-wide blocked decoration loop
  described in the entry immediately above (Nether-exclusive features
  never getting a slot in the operator's own declared
  `BiomeSource#possibleBiomes()`) remains a separate, still-open
  limitation of its own.

### Changed
- `NetherFloorNetherClimate`'s `min_y` mismatch check (between a
  `NetherFloorBiomeSource`'s own decoded `min_y` and its level's real
  build height) now disables the Nether-floor seam for that dimension on
  mismatch, rather than only warning and continuing with divergent seams.
- The `nether_floor_generic_overworld` demo world preset and
  `NetherFloorBiomeSource`'s generic delegate-`BiomeSource` codec from the
  previous revision on this branch are superseded by the overlay above as
  the supported way to apply the Nether floor to an operator's own
  already-selected generator (review 58135: swapping a dimension JSON's
  generator/biome source is not an acceptable final answer for this
  ticket) -- left in place, unmodified, for backward compatibility with
  any save already using them.
