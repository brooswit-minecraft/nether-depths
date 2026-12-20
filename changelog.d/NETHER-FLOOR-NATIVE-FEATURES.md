bump: minor

### Added
- The Overworld Nether-floor overlay now places the five Nether biomes' own
  vanilla features in its carved band: crimson and warped fungi, roots,
  weeping and twisting vines and sprouts in the forests, basalt columns and
  basalt and blackstone blobs in basalt deltas, basalt pillars, soul fire and
  soul sand in soul sand valleys, and mushrooms, fire, magma and Nether ores.
  Placement is band-relative and stays inside the carve. Lava springs and
  delta lava pools are not part of this.
- `/netherdepths features [radius]` shows, per Nether biome, the feature
  blocks in the band near you and how often each feature was placed.
- New config `netherFloorOverlayNativeFeatures` (default on); it only affects
  newly generated chunks.
