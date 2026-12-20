bump: patch

### Changed
- The Overworld Nether-floor overlay's band now gets vanilla's own glowstone (`glowstone_extra`
  and `glowstone`) from the band feature pass, seeded and placed at generation time like the
  other Nether features, instead of a few unseeded attempts when a chunk first loads. Glowstone
  is now about as common on band ceilings as in the Nether and the same seed gives the same
  glowstone. Every other feature lands exactly where it did. The `nether_floor_overworld` preset,
  overlay worlds with `netherFloorOverlayNativeFeatures` off and the real Nether are unchanged;
  only newly generated chunks are affected.
