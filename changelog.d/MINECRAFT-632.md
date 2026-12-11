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
- A fail-safe bounds check (`NetherFloorOverworldPreset#isSafeOverlayBand`):
  an invalid or out-of-range band (non-positive depth, inverted bounds, or
  a band that doesn't fit the active dimension's real height) now disables
  the overlay for that dimension (logged once) instead of applying a
  divergent seam.

### Fixed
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

### Known limitation
- Native per-biome decoration exclusive to real Nether biomes (e.g.
  `glowstone_extra`, Nether quartz ore) does not occur below the band
  under the new generic overlay specifically (the original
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
  candidate-biome set before the per-biome feature loop runs. This mod's
  own explicit direct placement (`NetherFloorGlowstoneHandler`'s
  `Feature.GLOWSTONE_BLOB` call) and the Deep-Dark-preserving
  terrain/biome substitution itself are unaffected -- only decoration
  that depends on vanilla's own native per-biome feature selection is
  not reproduced below the band. No small, below-band-only correction
  exists: the only way to make vanilla's own machinery select Nether
  features would be to amend `BiomeSource#possibleBiomes()` itself, which
  is also consulted by structure-placement eligibility and
  locate-biome/structure-search machinery well above the band, so doing
  so would not stay scoped to below the band (review 58204).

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
