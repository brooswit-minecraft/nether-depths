bump: minor

### Added
- An overlay-only Nether fortress (`netherdepths:nether_floor_overlay_fortress`) in the
  Overworld Nether-floor overlay's band. It uses vanilla's fortress pieces, so it brings
  nether brick corridors, nether wart on soul sand, blaze spawners, fortress loot and the
  fortress spawn list (blazes, wither skeletons) to the band. It only starts where every
  piece, across its whole footprint, fits between the band's first carved row and the
  terrain's own carve top, and where no piece is in, under or beside preserved Deep Dark.
  The later carve, native lava and band feature passes leave the blocks it placed alone.
  On by default (`netherFloorOverlayFortress`); only newly generated chunks get it. The real
  Nether and the `nether_floor_overworld` preset are unchanged.
- `/netherdepths fortress [radius]` reports, from loaded chunks only, whether the overlay
  fortress can start in the current dimension, each fortress's pieces, the fit re-checked
  live, its nether brick, wart, soul sand, chests and spawners, and whether blazes are in the
  natural spawn list inside it.
