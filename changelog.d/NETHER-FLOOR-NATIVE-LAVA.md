bump: minor

### Added
- Optional native Nether lava in the Overworld Nether-floor overlay's band:
  a still lava sea below band Y 32, floor lava holes, and the Nether biomes'
  lava springs and basalt delta lava pools. The sea is rimmed with netherrack
  wherever it would touch an Overworld cave or Deep Dark, and gets no fluid
  update. Off by default (`netherFloorOverlayNativeLava`); it only affects
  newly generated chunks.
- `/netherdepths features` now also reports lava blocks, sea and rim counts
  and lava holes.
- Docs account for lava and for the four Nether structure adapters, which do
  not generate under the overlay.
