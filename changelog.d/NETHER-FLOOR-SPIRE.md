bump: minor

### Added
- A rare Nether Spire (`netherdepths:nether_floor_overlay_spire`) for the Overworld
  Nether-floor overlay: a huge tapering spire of blackstone, polished basalt ribs, magma
  spirals, wart bands and an obsidian crown, rooted on the band's first carved row and rising
  as one solid body through the Overworld to `min(surface + 100, build height - 1)`. One
  candidate site per region (`netherFloorOverlaySpireRegionChunks`, default 64 chunks) from
  the world seed and a fixed salt, tried only when the region's roll passes
  `netherFloorOverlaySpireChance` (default 0.2); a site that fails its checks (surface too
  low, too little room under the build height, band not carved, Deep Dark nearby) means no
  spire in that region. It skips other structures' pieces on its flanks, Deep Dark and bedrock, and
  writes nothing at all when another structure's piece crosses its core, so its body is never
  cut in two; and the
  later band passes leave its blocks alone. On by default (`netherFloorOverlaySpire`); only
  newly generated chunks get it; never in the real Nether, the preset or an overlay-off world.
  `netherFloorOverlaySpireTestEveryRegion` makes every region's roll pass, for testing.
- `/netherdepths spire [radius]` reports, from loaded chunks only, each spire's root Y against
  the band, surface and top Y against the cap, blocks found against expected in the band, the
  Overworld rock and above the surface, and whether the centre column is unbroken, and whether another structure crosses the core.
  `/netherdepths spire candidates [regions]` lists nearby regions' candidate sites, rolls and
  site checks from noise alone.
