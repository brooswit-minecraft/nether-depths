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

### Known limitation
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
  Still true, and unrelated to that fix: the generator-wide blocked
  decoration loop described in the entry immediately above (Nether-
  exclusive features never getting a slot in the operator's own declared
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
