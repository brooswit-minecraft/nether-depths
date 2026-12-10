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
