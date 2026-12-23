bump: patch

### Changed
- The Overworld Nether-floor overlay's band now gets vanilla's own glowstone (`glowstone_extra`
  and `glowstone`) from the band feature pass, seeded and placed at generation time like the
  other Nether features, instead of a few unseeded attempts when a chunk first loads. Glowstone
  is now about as common on band ceilings as in the Nether and the same seed gives the same
  glowstone. Glowstone and weeping vines can now hang from the band's ceiling where it is the
  original Overworld stone, not only from netherrack. A chunk's glowstone stays inside that
  chunk, so it comes out the same whichever neighbour generates first; a cluster at a chunk
  border is cut there. Every other feature lands exactly where it did. The `nether_floor_overworld` preset,
  overlay worlds with `netherFloorOverlayNativeFeatures` off and the real Nether are unchanged;
  only newly generated chunks are affected.

### Fixed
- Magma, Nether gravel, blackstone, Nether gold ore, the basalt deltas' gold and quartz ore and
  soul sand blobs now actually generate in the overlay band. Vanilla's ore feature writes
  through section access, and the band pass handed it band heights as world heights, so it
  looked far above the band and placed nothing. Each ore block goes through the band's write
  guard, so veins stay in carved blocks and out of Deep Dark and fortresses. Newly generated
  chunks only.
